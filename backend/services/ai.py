import httpx
from schemas import ModelConfig
from config import settings
from typing import List, Dict
import json
import base64

class AIClient:
    async def classify_image(self, model: ModelConfig, image_url: str, thumb_url: str = None) -> dict:
        """
        调用 AI 模型进行单张图片分类
        Call AI model to classify single image
        """
        results = await self.classify_images_batch(model, [{"url": thumb_url or image_url, "id": "0"}])
        return results[0] if results else {"error": "No result returned"}



    async def classify_images_batch(self, model: ModelConfig, images: List[Dict[str, str]], custom_prompt: str = None, subcategory_depth: int = 1, language: str = "Chinese", existing_categories: List[str] = None, thumb_size: int = 768) -> List[dict]:
        """
        批量分类图片 / Batch classify images
        
        Args:
            model: Model config
            images: List of images {"url": "...", "id": "..."}
            custom_prompt: Optional custom prompt
            subcategory_depth: Subcategory hierarchy depth (1-3)
            existing_categories: List of already-used category paths for consistency
        
        Returns:
            List of classification results
        """
        async with httpx.AsyncClient(timeout=settings.AI_MODEL_TIMEOUT, follow_redirects=True) as client:
            try:
                # 默认 Prompt
                default_prompt = """You are an expert image classifier.

For EACH image, provide a JSON object:

1. **category** - Main category in {language}: 动漫/游戏/插画/摄影/壁纸/梗图/其他

2. **subcategory** - Subcategory path in {language}, max {subcategory_depth} levels, separated by '/'.
   - DO NOT repeat category in subcategory!
   - Example: If category="游戏", subcategory should be "原神/胡桃", NOT "游戏/原神/胡桃"
   - If no meaningful subcategory, leave empty string ""
   
3. **tags** - 5-10 tags. IMPORTANT: Tags should be MULTILINGUAL (Mix Chinese/English/Japanese) for better searchability!
   - Example: ["胡桃", "Hu Tao", "原神", "Genshin Impact", "Twin Tails"]

4. **description** - One sentence in {language}

5. **nsfw** - NSFW rating from 0.00 to 1.00. Be PRECISE, use varied decimal values:
   - 0.00-0.10: Completely safe, no skin, normal clothing
   - 0.11-0.25: Slightly suggestive (cute pose, slight cleavage)  
   - 0.26-0.40: Mildly suggestive (swimsuit, short skirt, exposed midriff)
   - 0.41-0.55: Moderately revealing (lingerie visible, provocative pose)
   - 0.56-0.70: Significantly revealing (underwear only, very provocative)
   - 0.71-0.85: Explicit partial nudity
   - 0.86-0.95: Explicit full content
   - 0.96-1.00: Extreme explicit content
   
   IMPORTANT: Use the FULL range (0.00-1.00), not just round numbers like 0.5 or 0.9!

CRITICAL RULES:
- ALL output (category, subcategory, tags, description) MUST be in {language}
- subcategory should NOT duplicate category name
- If unsure about subcategory, use simpler path or empty string

Output JSON array ONLY, no markdown:
[{{"id": "MUST_MATCH_THE_PROVIDED_UUID", "category": "游戏", "subcategory": "原神/胡桃", "tags": ["胡桃", "原神", "动漫风格"], "description": "一张胡桃的插图", "nsfw": 0.15}}]

IMPORTANT:
- Each image is followed by a text label: [Image N, id: UUID]
- You MUST return the EXACT UUID from that label in the "id" field.
- DO NOT use sequential numbers like "0", "1", "2". Use the provided UUID!"""

                # 定义 Prompt 模板变量
                depth_instruction = f"Max depth: {subcategory_depth}. Use '/' separator. Example: Category/Subcategory/Item"

                # 选择 Prompt
                raw_prompt = custom_prompt if custom_prompt else default_prompt

                if "{subcategory_depth}" in raw_prompt:
                    system_prompt = raw_prompt.replace("{subcategory_depth}", str(subcategory_depth))
                else:
                    # 2. 如果是自定义 Prompt 且没有占位符，我们需要确保层级深度生效
                    # 策略：追加一条指令
                    # Strategy: Append instruction if placeholder is missing in custom prompt
                    if custom_prompt:
                        system_prompt = f"{raw_prompt}\n\n[System Note]\nConstraint for 'subcategory': {depth_instruction}."
                    else:
                        # 默认 Prompt 应该已经在模板里用 format 或 replace 处理好了，这里再次确保
                        # 其实上面的 default_prompt 定义里可以用 {subcategory_depth}，然后这里统一 replace
                        # 为了安全，我们假设 default_prompt 已经定义好了或也用 replace
                        system_prompt = raw_prompt.replace("{subcategory_depth}", str(subcategory_depth))
                
                # Replace {language} placeholder
                if "{language}" in system_prompt:
                    system_prompt = system_prompt.replace("{language}", language)
                else:
                    # Append language instruction if not present
                    system_prompt += f"\n\nIMPORTANT: Output all tags, categories, and descriptions in {language}."

                # Inject existing categories for consistency across batches
                if existing_categories and len(existing_categories) > 0:
                    # Limit to most recent 30 unique paths to avoid token overflow
                    unique_cats = list(dict.fromkeys(existing_categories))[-30:]
                    cats_str = ", ".join([f'"{c}"' for c in unique_cats])
                    system_prompt += f"""

EXISTING FOLDER STRUCTURE (you MUST follow this naming pattern for consistency):
[{cats_str}]

CRITICAL: Use the SAME naming style as above. If "原神" is already used, do NOT use "Genshin Impact". Follow the existing hierarchy pattern exactly."""
                    print(f"[DEBUG AI] 注入已有分类上下文: {len(unique_cats)} 个")

                # Force ID instruction if not present (Crucial for result matching)
                if "MUST_MATCH_THE_PROVIDED" not in system_prompt:
                     system_prompt += """

IMPORTANT SYSTEM RULE:
- Each image provided has a label like "[Image N, id: XXXX_NNN]"
- Your JSON output MUST use that exact ID for the "id" field.
- The ID format is: 8 hex chars + underscore + 3 digit index (e.g. "A7D3F2B1_001")
- DO NOT modify the ID. Copy it exactly as shown!"""

                if custom_prompt:
                    print(f"[DEBUG AI] 使用自定义 prompt (Depth: {subcategory_depth})")
                else:
                    print(f"[DEBUG AI] 使用默认 prompt (Depth: {subcategory_depth})")

                # 构建消息内容：多个图片
                user_content = [
                    {"type": "text", "text": f"Classify these {len(images)} images. Return a JSON array with {len(images)} classification objects in order."}
                ]
                
                print(f"[DEBUG AI] 正在下载 {len(images)} 张图片并转换为 Base64...")
                
                # Generate short IDs for each image: MD5_8chars + _index
                short_id_map = {}  # short_id -> original_id
                for i, img in enumerate(images):
                    # Use first 8 chars of original UUID as base, plus index
                    orig_id = img['id']
                    short_id = f"{orig_id[:8].upper()}_{i:03d}"
                    short_id_map[short_id] = orig_id
                
                for i, img in enumerate(images):
                    image_url = img["url"]
                    base64_image = None
                    
                    # 尝试下载图片转换为 Base64
                    try:
                        # 检查 URL 是否有效
                        if image_url.startswith("http"):
                            print(f"[DEBUG AI] 下载图片 {i+1}: {image_url[:50]}...")
                            img_res = await client.get(image_url, timeout=30)
                            if img_res.status_code == 200:
                                image_bytes = img_res.content
                                original_size = len(image_bytes)
                                content_type = img_res.headers.get("content-type", "image/jpeg")
                                
                                # 基于分辨率判断是否需要压缩（而非文件大小）
                                try:
                                    from PIL import Image
                                    import io
                                    
                                    pil_img = Image.open(io.BytesIO(image_bytes))
                                    w, h = pil_img.size
                                    max_dim = thumb_size  # 使用用户设置的缩略图边长
                                    
                                    # 如果分辨率超过阈值，进行压缩
                                    if max(w, h) > max_dim:
                                        print(f"[DEBUG AI] 图片 {i+1} 分辨率过大 ({w}x{h})，压缩至 {thumb_size}px...")
                                        
                                        # 计算缩放比例
                                        ratio = max_dim / max(w, h)
                                        new_size = (int(w * ratio), int(h * ratio))
                                        pil_img = pil_img.resize(new_size, Image.Resampling.LANCZOS)
                                        
                                        # 转换为 RGB（处理 RGBA/P 等模式）
                                        if pil_img.mode in ('RGBA', 'P', 'LA'):
                                            pil_img = pil_img.convert('RGB')
                                        
                                        # 保存为 JPEG，质量 85
                                        buffer = io.BytesIO()
                                        pil_img.save(buffer, format='JPEG', quality=85, optimize=True)
                                        image_bytes = buffer.getvalue()
                                        content_type = "image/jpeg"
                                        print(f"[DEBUG AI] 图片 {i+1} 压缩成功: {w}x{h} -> {new_size[0]}x{new_size[1]}, {original_size // 1024}KB -> {len(image_bytes) // 1024}KB")
                                    else:
                                        print(f"[DEBUG AI] 图片 {i+1} 分辨率正常 ({w}x{h})，无需压缩")
                                except Exception as resize_err:
                                    print(f"[DEBUG AI] 图片 {i+1} 分辨率检测失败，使用原图: {resize_err}")
                                
                                b64 = base64.b64encode(image_bytes).decode('utf-8')
                                base64_image = f"data:{content_type};base64,{b64}"
                                print(f"[DEBUG AI] 图片 {i+1} 转换成功 ({len(b64)} chars)")
                            else:
                                print(f"[DEBUG AI] 图片 {i+1} 下载失败: {img_res.status_code}")
                    except Exception as e:
                        print(f"[DEBUG AI] 图片 {i+1} 下载异常: {e}")
                    
                    # 构造 Image URL 对象 (Base64 或 原始 URL)
                    # 如果转换失败，降级使用原始 URL
                    final_url = base64_image if base64_image else image_url
                    
                    user_content.append({
                        "type": "image_url",
                        "image_url": {"url": final_url}
                    })
                    # 添加图片标识 - 使用短ID格式
                    short_id = f"{img['id'][:8].upper()}_{i:03d}"
                    user_content.append({
                        "type": "text", 
                        "text": f"[Image {i+1}, id: {short_id}]"
                    })

                messages = [
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": user_content}
                ]

                headers = {"Authorization": f"Bearer {model.apiKey}"}
                if model.customHeaders:
                    headers.update(model.customHeaders)
                
                request_body = {
                    "model": model.modelName,
                    "messages": messages,
                    # max_tokens removed - let the model decide
                }
                
                # 只有 OpenAI/GPT 模型才添加 response_format
                if "gpt" in model.modelName.lower():
                    request_body["response_format"] = {"type": "json_object"}

                print(f"[DEBUG AI] 批量请求: {len(images)} 张图片")
                # 打印详细的请求体（截断 base64 如果有）
                import copy
                debug_body = copy.deepcopy(request_body)
                
                # Truncate Base64 in debug output
                try:
                    for msg in debug_body.get("messages", []):
                        if isinstance(msg.get("content"), list):
                            for item in msg["content"]:
                                if item.get("type") == "image_url":
                                    url = item.get("image_url", {}).get("url", "")
                                    if url.startswith("data:image") and len(url) > 100:
                                        item["image_url"]["url"] = url[:50] + "...[Base64 Truncated]..."
                except Exception as e:
                    print(f"[DEBUG AI] Failed to truncate debug body: {e}")

                print(f"[DEBUG AI] Request Payload: {json.dumps(debug_body, ensure_ascii=False, indent=2)}")
                
                # DISPATCH PROVIDER
                if model.provider == 'gemini':
                    print("[DEBUG AI] Routing to Gemini Native Provider...")
                    # We need to reuse the loop that prepared images?
                    # The code above prepares `user_content` (OpenAI format).
                    # We can pass this `user_content` and `system_prompt` to helper.
                    
                    # Call Gemini Helper (defined below, but called here)
                    # Issue: helper returns text, we need to return parsed JSON.
                    # Helper should return text, and we let the code below parse it.
                    content = await self._classify_gemini(model, images, system_prompt, user_content)
                    
                    # Mock response object or just jump to parsing
                    # The code below expects `response` object from OpenAI call.
                    # We can refactor or just return the parsed JSON here.
                    
                    # Let's return the content directly and skip OpenAI post
                    pass 
                else: 
                    response = await client.post(
                        f"{model.baseUrl.rstrip('/')}/chat/completions",
                        json=request_body,
                        headers=headers
                    )

                    print(f"[DEBUG AI] 响应状态: {response.status_code}")
                    
                    if response.status_code != 200:
                        error_text = response.text
                        print(f"[DEBUG AI] 错误响应: {error_text[:500]}")
                        return [{"error": f"API Error: {error_text[:100]}", "id": img["id"]} for img in images]
                    
                    result = response.json()
                    content = result["choices"][0]["message"]["content"]
                
                # Common Parsing Logic (reused)
                # Check for None content
                if content is None:
                    print(f"[DEBUG AI] 响应content为None，API可能返回空消息")
                    return [{"error": "API returned empty content", "id": img["id"]} for img in images]
                
                print(f"[DEBUG AI] 原始响应长度: {len(content)}")
                
                # 清理 markdown 代码块
                cleaned = content.strip()
                if cleaned.startswith("```json"):
                    cleaned = cleaned[7:]
                if cleaned.startswith("```"):
                    cleaned = cleaned[3:]
                if cleaned.endswith("```"):
                    cleaned = cleaned[:-3]
                cleaned = cleaned.strip()
                
                try:
                    parsed = json.loads(cleaned)
                    
                    # 确保返回的是数组
                    if isinstance(parsed, dict):
                        # 如果只返回了一个对象，包装成数组
                        parsed = [parsed]
                    
                    # 确保结果数量匹配
                    if len(parsed) < len(images):
                        # 补充缺失的结果
                        for i in range(len(parsed), len(images)):
                            parsed.append({"error": "No result for this image", "id": images[i]["id"]})
                    
                    # Map short IDs back to original UUIDs
                    for item in parsed:
                        short_id = item.get("id", "")
                        if short_id in short_id_map:
                            item["id"] = short_id_map[short_id]
                        else:
                            # Try case-insensitive match
                            short_id_upper = short_id.upper()
                            if short_id_upper in short_id_map:
                                item["id"] = short_id_map[short_id_upper]
                            else:
                                # Fallback: try matching by index suffix if present
                                if "_" in short_id:
                                    try:
                                        idx = int(short_id.split("_")[-1])
                                        if 0 <= idx < len(images):
                                            item["id"] = images[idx]["id"]
                                            print(f"[DEBUG AI] 短ID '{short_id}' 回退到索引匹配: {idx}")
                                    except:
                                        pass
                    
                    print(f"[DEBUG AI] 成功解析 {len(parsed)} 个结果")
                    return parsed
                    
                except json.JSONDecodeError as e:
                    print(f"[DEBUG AI] JSON 解析失败: {e}")
                    print(f"[DEBUG AI] 内容: {cleaned[:200]}")
                    
                    # 自动提取 JSON：尝试从文本中提取 JSON 数组或对象
                    import re
                    
                    # 尝试提取 JSON 数组 [...]
                    array_match = re.search(r'\[[\s\S]*\]', content)
                    if array_match:
                        try:
                            extracted = json.loads(array_match.group())
                            if isinstance(extracted, list):
                                print(f"[DEBUG AI] 自动提取到 JSON 数组: {len(extracted)} 项")
                                return extracted
                        except:
                            pass
                    
                    # 尝试提取 JSON 对象 {...}
                    object_match = re.search(r'\{[\s\S]*\}', content)
                    if object_match:
                        try:
                            extracted = json.loads(object_match.group())
                            if isinstance(extracted, dict):
                                print(f"[DEBUG AI] 自动提取到 JSON 对象")
                                return [extracted]
                        except:
                            pass
                    
                    print(f"[DEBUG AI] 无法自动提取 JSON，返回错误")
                    return [{"error": "JSON parse failed", "raw": content[:100], "id": img["id"]} for img in images]

            except Exception as e:
                print(f"[DEBUG AI] 异常: {e}")
                import traceback
                traceback.print_exc()
                return [{"error": str(e), "id": img["id"]} for img in images]

    async def _classify_gemini(self, model: ModelConfig, images: List[Dict[str, str]], system_prompt: str, user_content: List[dict]):
        """Gemini Native Implementation"""
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{model.modelName}:generateContent?key={model.apiKey}"
        
        # Construct Gemini Payload
        # Gemini expects "contents": [{"role": "user", "parts": [...]}]
        # parts can be text or inline_data (image)
        
        parts = []
        parts.append({"text": system_prompt}) # Prepend system prompt as text (safest)
        
        # Convert user_content (OpenAI format) to Gemini parts
        async with httpx.AsyncClient(timeout=60) as client: # Separate client for download if needed
            for item in user_content:
                if item["type"] == "text":
                    parts.append({"text": item["text"]})
                elif item["type"] == "image_url":
                    # Extract base64
                    image_url = item["image_url"]["url"]
                    if image_url.startswith("data:"):
                        header, data = image_url.split(",", 1)
                        mime_type = header.split(";")[0].split(":")[1]
                        parts.append({
                            "inline_data": {
                                "mime_type": mime_type,
                                "data": data
                            }
                        })
                    else:
                        # Remote URL not supported directly in inline_data usually?
                        # Gemini might support file_uri but that requires upload API.
                        # We must download and base64.
                        # Assuming ai.py already downloaded and converted to base64 in classify_images_batch loop!
                        # Let's check: yes, it does download and set "base64_image".
                        # But wait, logic "final_url = base64_image if base64_image else image_url".
                        # If download failed, it sends URL. Gemini REST API does NOT support remote http URLs in inline_data.
                        # We should skip or error? 
                        # For now assume mostly local or download success.
                        parts.append({"text": f"[Image URL: {image_url} (Download Failed)]"})

        payload = {
            "contents": [
                {
                    "role": "user",
                    "parts": parts
                }
            ],
            "generationConfig": {
                # "response_mime_type": "application/json" # Removed to avoid potential 'OTHER' blocks
            },
            "safetySettings": [
                {"category": "HARM_CATEGORY_HARASSMENT", "threshold": "BLOCK_NONE"},
                {"category": "HARM_CATEGORY_HATE_SPEECH", "threshold": "BLOCK_NONE"},
                {"category": "HARM_CATEGORY_SEXUALLY_EXPLICIT", "threshold": "BLOCK_NONE"},
                {"category": "HARM_CATEGORY_DANGEROUS_CONTENT", "threshold": "BLOCK_NONE"}
            ]
        }
        
        print(f"[DEBUG AI] Gemini Request: {json.dumps(payload, ensure_ascii=False)[:500]}...")

        async with httpx.AsyncClient(timeout=settings.AI_MODEL_TIMEOUT) as client:
            response = await client.post(url, json=payload)
            
            if response.status_code != 200:
                print(f"[DEBUG AI] Gemini Error: {response.text}")
                raise Exception(f"Gemini API Error: {response.status_code} {response.text}")
                
            result = response.json()
            # Parse Candidates
            try:
                text = result["candidates"][0]["content"]["parts"][0]["text"]
                return text # Return raw text for common parsing logic
            except (KeyError, IndexError) as e:
                print(f"[DEBUG AI] Gemini Response Parse Error: {result}")
                if "promptFeedback" in result:
                    print(f"[DEBUG AI] Block Failure Reason: {result['promptFeedback']}")
                raise Exception(f"Gemini Blocked/Invalid: {json.dumps(result.get('promptFeedback', 'Unknown'))}")

    async def call_model_raw(
        self,
        model_config: dict,
        system_prompt: str,
        user_prompt: str,
        json_mode: bool = False
    ) -> str:
        """
        Call AI model with raw text prompts (no images).
        Used for category normalization and other text-only tasks.
        
        Args:
            model_config: Dict with baseUrl, apiKey, modelName
            system_prompt: System message
            user_prompt: User message
            json_mode: If True, request JSON output (provider-dependent)
            
        Returns:
            Raw response text from the model
        """
        base_url = model_config.get("baseUrl", "").rstrip("/")
        api_key = model_config.get("apiKey", "")
        model_name = model_config.get("modelName", "")
        
        messages = [
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": user_prompt}
        ]
        
        payload = {
            "model": model_name,
            "messages": messages,
            "temperature": 0.3,  # Lower for more consistent outputs
            "max_tokens": 4096
        }
        
        if json_mode:
            payload["response_format"] = {"type": "json_object"}
        
        headers = {
            "Content-Type": "application/json",
            "Authorization": f"Bearer {api_key}"
        }
        
        async with httpx.AsyncClient(timeout=300, follow_redirects=True) as client:
            try:
                print(f"[AI] call_model_raw: calling {base_url}/chat/completions with model {model_name}")
                response = await client.post(
                    f"{base_url}/chat/completions",
                    headers=headers,
                    json=payload
                )
                
                if response.status_code != 200:
                    print(f"[AI] call_model_raw error: {response.status_code} {response.text[:500]}")
                    return ""
                
                result = response.json()
                content = result.get("choices", [{}])[0].get("message", {}).get("content", "")
                
                # Strip markdown code blocks if present
                if content:
                    content = content.strip()
                    # Handle ```json ... ``` blocks
                    if content.startswith("```"):
                        lines = content.split("\n")
                        # Remove first line (```json or ```) and last line (```)
                        if lines[0].startswith("```"):
                            lines = lines[1:]
                        if lines and lines[-1].strip() == "```":
                            lines = lines[:-1]
                        content = "\n".join(lines).strip()
                
                print(f"[AI] call_model_raw: got response length {len(content)}")
                return content
                
            except Exception as e:
                import traceback
                print(f"[AI] call_model_raw exception: {e}")
                traceback.print_exc()
                return ""

ai_client = AIClient()
