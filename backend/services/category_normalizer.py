"""
Category Normalizer - AI-driven category deduplication and normalization.
Part of the Two-Pass Classification System (Phase 2).
"""
import json
import logging
from typing import List, Dict, Optional
from services.ai import ai_client

logger = logging.getLogger(__name__)


NORMALIZE_PROMPT_TEMPLATE = """你是一个文件夹结构助手。你的任务是规范化以下分类路径，主要目标是**统一层级结构**和**消除重复**。

当前分类列表 (JSON 数组):
{raw_categories_json}

规则:
1. **统一相同概念的层级位置**: 如果同一个词出现在不同路径的不同层级，应该统一。
   - 例如: "摄影/静物/水果" 和 "摄影/景色/静物"
   - "静物" 在第一个是第2层，在第二个是第3层
   - 应统一为: "摄影/静物/水果" 和 "摄影/静物/景色"（静物都在第2层）

2. **合并明确重复**: 同一概念同时出现在顶级和子目录时合并。
   - 例如: "vtuber" 和 "动漫/VTuber" → "动漫/VTuber"

3. **统一命名风格**: 大小写统一，同义词统一。
   - 例如: "vtuber" → "VTuber"

4. **保留层级深度**: 不要强制减少层级数量。

5. **如无上述问题，保持原样**: 不要过度修改。

输出格式 (严格 JSON):
{{
  "mapping": {{
    "原路径1": "规范化后路径1",
    "原路径2": "规范化后路径2"
  }},
  "merged": [
    {{"from": ["被合并的路径A", "被合并的路径B"], "to": "合并后的统一路径"}}
  ]
}}

注意:
- "mapping" 必须包含所有输入路径，即使路径不变也要列出。
- 只返回 JSON，不要返回任何解释文字。"""


class CategoryNormalizer:
    """
    AI-driven category normalization to eliminate redundancy.
    Collects all unique category paths and asks AI to merge/normalize them.
    """
    
    def __init__(self):
        self.last_mapping: Dict[str, str] = {}
        self.last_merged: List[Dict] = []
    
    async def normalize(
        self,
        raw_categories: List[str],
        model_config: dict,
        batch_size: int = 200
    ) -> Dict[str, str]:
        """
        Normalize a list of category paths using AI.
        
        Args:
            raw_categories: List of raw category paths (e.g., ["游戏/原神", "vtuber", "动漫/vtuber"])
            model_config: ModelConfig dict with baseUrl, apiKey, modelName
            batch_size: Max categories per AI call (to avoid token limits)
            
        Returns:
            Mapping of original path -> normalized path
        """
        if not raw_categories:
            return {}
        
        # Deduplicate and sort for consistency
        unique_categories = sorted(set(raw_categories))
        logger.info(f"[CategoryNormalizer] Normalizing {len(unique_categories)} unique categories...")
        
        # If small enough, process in one batch
        if len(unique_categories) <= batch_size:
            return await self._normalize_batch(unique_categories, model_config)
        
        # Process in batches and merge results
        all_mappings: Dict[str, str] = {}
        for i in range(0, len(unique_categories), batch_size):
            batch = unique_categories[i:i + batch_size]
            batch_mapping = await self._normalize_batch(batch, model_config)
            all_mappings.update(batch_mapping)
        
        # Second pass: Normalize the normalized paths (catch cross-batch conflicts)
        normalized_values = list(set(all_mappings.values()))
        if len(normalized_values) < len(unique_categories):
            # We already reduced, good. But run a second pass if needed.
            if len(normalized_values) > 50:
                second_pass = await self._normalize_batch(normalized_values, model_config)
                # Compose mappings: original -> first_normalized -> second_normalized
                for orig, first_norm in all_mappings.items():
                    if first_norm in second_pass:
                        all_mappings[orig] = second_pass[first_norm]
        
        self.last_mapping = all_mappings
        return all_mappings
    
    async def _normalize_batch(
        self,
        categories: List[str],
        model_config: dict
    ) -> Dict[str, str]:
        """Process a single batch of categories."""
        import time as time_module
        
        prompt = NORMALIZE_PROMPT_TEMPLATE.format(
            raw_categories_json=json.dumps(categories, ensure_ascii=False, indent=2)
        )
        
        print(f"[CategoryNormalizer] Calling AI with {len(categories)} categories: {categories}")
        start_time = time_module.time()
        
        try:
            # Use the existing ai_client to call the model
            response = await ai_client.call_model_raw(
                model_config=model_config,
                system_prompt="你是一个专业的文件夹结构整理助手。",
                user_prompt=prompt,
                json_mode=True
            )
            
            elapsed = time_module.time() - start_time
            print(f"[CategoryNormalizer] AI responded in {elapsed:.2f}s")
            
            if not response:
                logger.warning("[CategoryNormalizer] Empty response from AI, using identity mapping")
                return {cat: cat for cat in categories}
            
            # Parse JSON response
            result = json.loads(response)
            mapping = result.get("mapping", {})
            merged = result.get("merged", [])
            
            self.last_merged = merged
            
            # Validate: all input categories should be in mapping
            for cat in categories:
                if cat not in mapping:
                    logger.warning(f"[CategoryNormalizer] Missing mapping for: {cat}, using original")
                    mapping[cat] = cat
            
            logger.info(f"[CategoryNormalizer] Normalized {len(categories)} categories, {len(merged)} merges performed")
            return mapping
            
        except json.JSONDecodeError as e:
            logger.error(f"[CategoryNormalizer] Failed to parse AI response as JSON: {e}")
            return {cat: cat for cat in categories}
        except Exception as e:
            logger.error(f"[CategoryNormalizer] Normalization failed: {e}")
            return {cat: cat for cat in categories}
    
    def get_last_merged_summary(self) -> str:
        """Get a human-readable summary of the last normalization merges."""
        if not self.last_merged:
            return "无合并操作"
        
        lines = []
        for merge in self.last_merged:
            from_paths = merge.get("from", [])
            to_path = merge.get("to", "?")
            lines.append(f"  {', '.join(from_paths)} -> {to_path}")
        
        return "合并记录:\n" + "\n".join(lines)


# Singleton instance
category_normalizer = CategoryNormalizer()
