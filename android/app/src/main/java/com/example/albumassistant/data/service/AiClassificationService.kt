package com.example.albumassistant.data.service

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import android.util.Log
import com.example.albumassistant.data.model.ApiProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AI 分类结果
 */
data class ClassificationResult(
    val id: String,
    val category: String?,
    val subcategory: String?,
    val tags: List<String>,
    val description: String?,
    val confidence: Float,
    val nsfw: Float?,
    val error: String? = null
)

data class ProtocolProbeResult(
    val success: Boolean,
    val effectiveProvider: String,
    val endpointUrl: String,
    val latencyMs: Long,
    val summary: String,
    val detail: String? = null
)

data class AiTaxonomyJudgeResult(
    val merges: List<TaxonomyNormalizer.MergeRule> = emptyList(),
    val engineLabel: String = "未启用 AI",
    val evaluatedCandidates: Int = 0,
    val errorMessage: String? = null
)

/**
 * 2026 多协议 AI 分类服务：
 * - 生成式结构化输出：OpenAI Chat Completions (json_schema)、OpenAI Responses API、Google Gemini Native (response_schema)、Anthropic Claude (Tool Schema)
 * - 决策型零输出协议：TypeSafe Jev (/v1/systemone)、Google Gemini Decisions (/v1beta/decisions)、OpenAI Decisions (/v1/decisions)
 * - 智能协议纠偏：在 OpenAI 协议下配置 Jev/决策模型时自动转接对应决策协议，并支持网关 JSON Base64 与 Multipart 双向回退
 */
@Singleton
class AiClassificationService @Inject constructor() {
    
    companion object {
        private const val TAG = "AiClassificationService"
        private const val TIMEOUT_SECONDS = 120L
        private const val API_CALL_TIMEOUT_MS = 150_000L // 150s per API call attempt
        private const val MAX_RETRIES = 2
    }
    
    private val client = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .dispatcher(okhttp3.Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 32 // Increase from default 5 to allow high concurrency settings
        })
        .build()
    
    /**
     * 批量分类图片
     */
    suspend fun classifyImagesBatch(
        baseUrl: String,
        apiKey: String,
        modelName: String,
        images: List<Pair<String, ByteArray>>, // id to image bytes
        customPrompt: String? = null,
        subcategoryDepth: Int = 1,
        language: String = "Chinese",
        existingCategories: List<String> = emptyList(),
        thumbSize: Int = 768,
        subcategoryHints: String = "作品名、角色名",
        tagHints: String = "角色名、画风、内容描述、系列名、是否R18",
        provider: String = "openai",
        timeoutSeconds: Int = TIMEOUT_SECONDS.toInt(),
        maxRetries: Int = MAX_RETRIES,
        aiBackground: String = "white",
        gifImageIds: Set<String> = emptySet(),
        concurrency: Int = 3,
        customDecisionTags: List<String> = emptyList()
    ): List<ClassificationResult> = withContext(Dispatchers.IO) {
        try {
            val effectiveProvider = ApiProfile.resolveEffectiveProvider(provider, modelName, baseUrl)
            if (effectiveProvider != provider) {
                Log.i(TAG, "检测到决策模型/端点，自动将协议从 $provider 切换为 $effectiveProvider (model=$modelName)")
            }
            Log.d(TAG, "开始批量分类 ${images.size} 张图片 (Provider: $effectiveProvider, timeout=${timeoutSeconds}s, retries=$maxRetries)")
            
            // 为此次调用创建动态超时的客户端
            val callClient = client.newBuilder()
                .connectTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
                .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
                .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
                .build()
            val apiCallTimeoutMs = (timeoutSeconds * 1250L) // 1.25x timeout for overall call
            
            when (effectiveProvider) {
                ApiProfile.PROVIDER_OPENAI_RESPONSES -> return@withContext classifyImagesBatchOpenAiResponses(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    modelName = modelName,
                    images = images,
                    customPrompt = customPrompt,
                    subcategoryDepth = subcategoryDepth,
                    language = language,
                    existingCategories = existingCategories,
                    thumbSize = thumbSize,
                    subcategoryHints = subcategoryHints,
                    tagHints = tagHints,
                    aiBackground = aiBackground,
                    gifImageIds = gifImageIds,
                    maxRetries = maxRetries,
                    callClient = callClient,
                    apiCallTimeoutMs = apiCallTimeoutMs
                )
                ApiProfile.PROVIDER_GEMINI -> return@withContext classifyImagesBatchGemini(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    modelName = modelName,
                    images = images,
                    customPrompt = customPrompt,
                    subcategoryDepth = subcategoryDepth,
                    language = language,
                    existingCategories = existingCategories,
                    thumbSize = thumbSize,
                    subcategoryHints = subcategoryHints,
                    tagHints = tagHints,
                    aiBackground = aiBackground,
                    gifImageIds = gifImageIds,
                    maxRetries = maxRetries,
                    callClient = callClient,
                    apiCallTimeoutMs = apiCallTimeoutMs
                )
                ApiProfile.PROVIDER_ANTHROPIC -> return@withContext classifyImagesBatchAnthropic(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    modelName = modelName,
                    images = images,
                    customPrompt = customPrompt,
                    subcategoryDepth = subcategoryDepth,
                    language = language,
                    existingCategories = existingCategories,
                    thumbSize = thumbSize,
                    subcategoryHints = subcategoryHints,
                    tagHints = tagHints,
                    aiBackground = aiBackground,
                    gifImageIds = gifImageIds,
                    maxRetries = maxRetries,
                    callClient = callClient,
                    apiCallTimeoutMs = apiCallTimeoutMs
                )
                ApiProfile.PROVIDER_GEMINI_DECISIONS,
                ApiProfile.PROVIDER_TYPESAFE_JEV,
                ApiProfile.PROVIDER_OPENAI_DECISIONS -> {
                    val outcomes = classifyImagesWithDecisionModel(
                        provider = effectiveProvider,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        modelName = modelName,
                        images = images,
                        existingCategories = existingCategories,
                        thumbSize = thumbSize,
                        timeoutSeconds = timeoutSeconds,
                        maxRetries = maxRetries,
                        aiBackground = aiBackground,
                        gifImageIds = gifImageIds,
                        concurrency = concurrency,
                        includeDetailSignal = false,
                        allowOpenAiDecisionsFallback = (provider == ApiProfile.PROVIDER_OPENAI || provider == ApiProfile.PROVIDER_OPENAI_RESPONSES),
                        customDecisionTags = customDecisionTags
                    )
                    return@withContext outcomes.map { it.result }
                }
            }
            
            // 构建 System Prompt
            val systemPrompt = buildSystemPrompt(
                customPrompt, subcategoryDepth, language, existingCategories, subcategoryHints, tagHints
            )
            
            // 构建用户消息内容
            val userContent = JSONArray()
            userContent.put(JSONObject().apply {
                put("type", "text")
                put("text", "Classify these ${images.size} images. Return a JSON object {\"items\": [...]} containing ${images.size} classification objects in order.")
            })
            
            val validImageIds = mutableListOf<String>()
            val validImagesMap = mutableMapOf<String, Int>() // ID -> Original Index
            
            // 添加图片和标识
            images.forEachIndexed { index, (id, imageBytes) ->
                // 压缩图片
                val compressedBytes = compressImage(imageBytes, thumbSize, aiBackground)
                
                if (compressedBytes != null) {
                    val base64Image = Base64.encodeToString(compressedBytes, Base64.NO_WRAP)
                    val dataUrl = "data:image/jpeg;base64,$base64Image"
                    
                    // 添加图片
                    userContent.put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().apply {
                            put("url", dataUrl)
                        })
                    })
                    
                    // 添加图片标识
                    val shortId = "${id.take(8).uppercase()}_${String.format("%03d", index)}"
                    userContent.put(JSONObject().apply {
                        put("type", "text")
                        put("text", "[Image ${index + 1}, id: $shortId]")
                    })

                    if (gifImageIds.contains(id)) {
                        userContent.put(JSONObject().apply {
                            put("type", "text")
                            put(
                                "text",
                                "[GIF_STORYBOARD=true] This image is a time-ordered storyboard sampled from one GIF at 2fps. Describe as ONE continuous animated scene, not a collage/screenshot set."
                            )
                        })
                    }
                    
                    validImageIds.add(id)
                    validImagesMap[id] = index
                } else {
                    Log.e(TAG, "Skipping invalid/unsupported image: $id")
                }
            }
            
            if (validImageIds.isEmpty()) {
                return@withContext images.map { (id, _) ->
                    ClassificationResult(
                        id = id,
                        category = null,
                        subcategory = null,
                        tags = emptyList(),
                        description = null,
                        confidence = 0f,
                        nsfw = null,
                        error = "Image decode failed (unsupported format?)"
                    )
                }
            }
            
            val chatUrl = ClassificationEngine.resolveOpenAiChatUrl(baseUrl)
            Log.d(TAG, "发送请求到 $chatUrl")

            // Structured Outputs 降级档位：0 = strict json_schema, 1 = json_object, 2 = plain text JSON
            var formatMode = 0
            fun buildChatRequestBody(mode: Int): JSONObject = JSONObject().apply {
                put("model", modelName.trim().ifEmpty { ApiProfile.DEFAULT_OPENAI_MODEL })
                put("messages", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "system")
                        put("content", systemPrompt)
                    })
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", userContent)
                    })
                })
                when (mode) {
                    0 -> put("response_format", JSONObject(ClassificationEngine.buildOpenAiChatResponseFormat().toString()))
                    1 -> put("response_format", JSONObject().apply { put("type", "json_object") })
                }
            }
            
            var lastException: Exception? = null
            
            // Retry Loop
            val totalAttempts = maxRetries + 2
            for (attempt in 0..totalAttempts) {
                try {
                    if (attempt > 0) {
                        Log.d(TAG, "Retry attempt $attempt (formatMode=$formatMode) for batch...")
                        delay(1200L * attempt.coerceAtMost(3))
                    }

                    val requestBody = buildChatRequestBody(formatMode)
                    val request = Request.Builder()
                        .url(chatUrl)
                        .addHeader("Authorization", "Bearer $apiKey")
                        .addHeader("Content-Type", "application/json")
                        .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    
                    val responseBodyString = executeCancellableRequest(callClient, request, apiCallTimeoutMs, "OpenAI")
                    
                    val responseJson = JSONObject(responseBodyString)
                    if (!responseJson.has("choices") || responseJson.isNull("choices")) {
                        val error = responseJson.optJSONObject("error")?.optString("message") 
                            ?: responseJson.optString("error")
                            ?: "未知 API 错误 (无可用结果)"
                        throw Exception("API 请求错误: $error")
                    }

                    val choices = responseJson.getJSONArray("choices")
                    if (choices.length() == 0) {
                        Log.e(TAG, "API returned empty choices. Raw response: $responseBodyString")
                        // Check for safety filter (common in Azure/Google models)
                        if (responseJson.has("prompt_filter_results") || responseJson.has("safety_ratings")) {
                             throw Exception("API 返回内容被安全过滤器拦截 (Safety Filter)")
                        }
                        throw Exception("API 返回空结果 (详情请查看日志，可能是内容被拦截或模型不支持)")
                    }

                    val messageObj = choices.getJSONObject(0).getJSONObject("message")
                    val content = extractOpenAiMessageContent(messageObj)
                    
                    Log.d(TAG, "收到响应，解析中...")
                    
                    val validResults = ClassificationEngine.parseStructuredResponse(
                        content = content,
                        imageIds = validImageIds,
                        existingCategories = existingCategories,
                        subcategoryDepth = subcategoryDepth
                    )
                    
                    // Check if all results are errors (logic from Desktop)
                    if (validResults.all { it.error != null }) {
                         throw Exception("All items failed parsing: ${validResults.first().error}")
                    }

                    val resultMap = validResults.associateBy { it.id }
                    
                    return@withContext images.map { (id, _) ->
                        resultMap[id] ?: ClassificationResult(
                            id = id,
                            category = null,
                            subcategory = null,
                            tags = emptyList(),
                            description = null,
                            confidence = 0f,
                            nsfw = null,
                            error = "Processing failed or skipped"
                        )
                    }

                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    val errMsg = e.message.orEmpty()
                    if ((errMsg.contains("API Error 400") || errMsg.contains("API Error 422")) && formatMode < 2) {
                        Log.w(TAG, "response_format 档位 $formatMode 不被服务端支持，降级至 ${formatMode + 1}: $errMsg")
                        formatMode += 1
                        continue
                    }
                    Log.e(TAG, "批次尝试失败 ($attempt/$maxRetries): ${e.message}")
                    lastException = e
                    if (attempt >= maxRetries) {
                        return@withContext images.map { (id, _) ->
                            ClassificationResult(
                                id = id,
                                category = null,
                                subcategory = null,
                                tags = emptyList(),
                                description = null,
                                confidence = 0f,
                                nsfw = null,
                                error = "API 调用失败 (已重试${maxRetries}次): ${e.message}"
                            )
                        }
                    }
                }
            }
            
            // Should not reach here
            return@withContext images.map { (id, _) ->
                 ClassificationResult(
                    id = id,
                    category = null,
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = null,
                    error = "Batch failed: ${lastException?.message}"
                )
            }
            
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "分类异常", e)
            images.map { (id, _) ->
                ClassificationResult(
                    id = id,
                    category = null,
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = null,
                    error = e.message
                )
            }
        }
    }
    
    /**
     * 单张图片分类
     */
    suspend fun classifyImage(
        baseUrl: String,
        apiKey: String,
        modelName: String,
        imageBytes: ByteArray,
        customPrompt: String? = null,
        subcategoryDepth: Int = 1,
        language: String = "Chinese",
        existingCategories: List<String> = emptyList(),
        thumbSize: Int = 768,
        subcategoryHints: String = "作品名、角色名",
        tagHints: String = "角色名、画风、内容描述、系列名、是否R18",
        provider: String = "openai",
        timeoutSeconds: Int = TIMEOUT_SECONDS.toInt(),
        maxRetries: Int = MAX_RETRIES,
        aiBackground: String = "white"
    ): ClassificationResult {
        val id = java.util.UUID.randomUUID().toString()
        val results = classifyImagesBatch(
            baseUrl = baseUrl,
            apiKey = apiKey,
            modelName = modelName,
            images = listOf(id to imageBytes),
            customPrompt = customPrompt,
            subcategoryDepth = subcategoryDepth,
            language = language,
            existingCategories = existingCategories,
            thumbSize = thumbSize,
            subcategoryHints = subcategoryHints,
            tagHints = tagHints,
            provider = provider,
            timeoutSeconds = timeoutSeconds,
            maxRetries = maxRetries,
            aiBackground = aiBackground
        )
        return results.firstOrNull() ?: ClassificationResult(
            id = id,
            category = null,
            subcategory = null,
            tags = emptyList(),
            description = null,
            confidence = 0f,
            nsfw = null,
            error = "No result returned"
        )
    }
    
    /**
     * 构建系统提示词
     */
    private fun buildSystemPrompt(
        customPrompt: String?,
        subcategoryDepth: Int,
        language: String,
        existingCategories: List<String>,
        subcategoryHints: String,
        tagHints: String
    ): String {
        val childDepth = (subcategoryDepth - 1).coerceAtLeast(0)
        val defaultPrompt = """You are an expert image classifier.

For EACH image, provide a JSON object:

1. **category** - Main category in $language: 动漫、游戏、漫画、插画、摄影、壁纸、梗图、截图、文档、美食、自然、人物

2. **subcategory** - HIERARCHICAL subcategory path in $language, AT MOST $childDepth levels deep, separated by '/'.
   - DO NOT repeat category in subcategory!
   - Hints for each level: $subcategoryHints
   - Format: "Level1/Level2/Level3" (e.g., "原神/胡桃/同人图" for游戏, or "原创/少女/制服" for动漫)
   - If subcategoryDepth=$childDepth, you MUST NOT exceed $childDepth levels; use fewer levels when uncertain!
   - Example depth 1: "原神"
   - Example depth 2: "原神/胡桃"
   - Example depth 3: "原神/胡桃/同人图"
   
3. **tags** - 5-10 tags. IMPORTANT: Tags should be MULTILINGUAL (Mix Chinese/English/Japanese) for better searchability!
   - Include: $tagHints
   - Example: ["胡桃", "Hu Tao", "原神", "Genshin Impact", "Twin Tails"]

4. **description** - One sentence in $language

5. **nsfw** - NSFW rating from 0.00 to 1.00. Be PRECISE, use varied decimal values:
   - 0.00-0.10: Completely safe, no skin, normal clothing
   - 0.11-0.25: Slightly suggestive (cute pose, slight cleavage)  
   - 0.26-0.40: Mildly suggestive (swimsuit, short skirt, exposed midriff)
   - 0.41-0.55: Moderately revealing (lingerie visible, provocative pose)
   - 0.56-0.70: Significantly revealing (underwear only, very provocative)
   - 0.71-0.85: Explicit partial nudity
   - 0.86-0.95: Explicit full content
   - 0.96-1.00: Extreme explicit content

   IMPORTANT: Use the FULL range (0.00-1.00), not just round numbers!

CRITICAL RULES:
- ALL output (category, subcategory, tags, description) MUST be in $language
- subcategory should NOT duplicate category name
- subcategory MUST have AT MOST $childDepth levels separated by '/'
- If an image has [GIF_STORYBOARD=true], treat it as sequential frames of ONE GIF:
  - description MUST be a fluent single-sentence narrative of the animation
  - NEVER use words like "拼图/组图/截图集合/collage"
  - tags should include animation semantics (e.g., GIF, 动态, 动作/过程)

Output strict JSON object ONLY, no markdown or commentary:
{"items": [{"id": "MUST_MATCH_THE_PROVIDED_UUID", "category": "游戏", "subcategory": "${listOf("原神", "胡桃", "同人图").take(childDepth.coerceIn(0, 3)).joinToString("/")}", "tags": ["胡桃", "原神", "动漫风格"], "description": "一张胡桃的插图", "nsfw": 0.15, "confidence": 0.92}]}

IMPORTANT:
- Each image is followed by a text label: [Image N, id: UUID]
- You MUST return the EXACT UUID from that label in the "id" field.
- The ID format is: 8 hex chars + underscore + 3 digit index (e.g. "A7D3F2B1_001")
- DO NOT modify the ID. Copy it exactly as shown!"""
        
        var prompt = customPrompt ?: defaultPrompt
        
        // 替换占位符
        prompt = prompt.replace("{subcategory_depth}", childDepth.toString())
        prompt = prompt.replace("{language}", language)
        prompt += "\nRequired output constraint: category is ONE level; subcategory contains at most $childDepth child levels, using '/' only. Never repeat category in subcategory. This also applies to custom prompts."
        
        // 添加已有分类上下文
        if (existingCategories.isNotEmpty()) {
            val catsStr = existingCategories.takeLast(30).joinToString(", ") { "\"$it\"" }
            prompt += """

EXISTING FOLDER STRUCTURE (you MUST follow this naming pattern for consistency):
[$catsStr]

CRITICAL: Use the SAME naming style as above. If "原神" is already used, do NOT use "Genshin Impact". Follow the existing hierarchy pattern exactly."""
        }
        
        // Force ID instruction if not present (Crucial for result matching)
        if (!prompt.contains("MUST_MATCH_THE_PROVIDED")) {
             prompt += """

IMPORTANT SYSTEM RULE:
- Each image provided has a label like "[Image N, id: XXXX_NNN]"
- Your JSON output MUST use that exact ID for the "id" field.
- The ID format is: 8 hex chars + underscore + 3 digit index (e.g. "A7D3F2B1_001")
- DO NOT modify the ID. Copy it exactly as shown!"""
        }
        
        return prompt
    }
    
    /**
     * 压缩图片并统一转码为标准 JPEG（兼容 AVIF / HEIC / WebP / PNG 等全格式）
     */
    private fun compressImage(
        imageBytes: ByteArray,
        maxSize: Int,
        aiBackground: String = "white",
        minSide: Int = 0
    ): ByteArray? {
        try {
            val bitmap = ImageDecodeCompat.decodeBitmap(
                bytes = imageBytes,
                maxSide = maxSize.coerceAtLeast(minSide)
            )
            if (bitmap == null) {
                Log.e(TAG, "ImageDecodeCompat (BitmapFactory + HeifCoder + ImageDecoder) returned null (size=${imageBytes.size})")
                return null
            }
            
            // 如果还是太大，进一步缩放
            var scaledBitmap = if (maxOf(bitmap.width, bitmap.height) > maxSize) {
                val ratio = maxSize.toFloat() / maxOf(bitmap.width, bitmap.height)
                val newWidth = (bitmap.width * ratio).toInt().coerceAtLeast(1)
                val newHeight = (bitmap.height * ratio).toInt().coerceAtLeast(1)
                try {
                    Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true).also {
                        if (it != bitmap) bitmap.recycle()
                    }
                } catch (e: Exception) {
                    bitmap // Fallback to original bitmap if scaling fails
                }
            } else {
                bitmap
            }

            // TypeSafe Jev 要求双边均在 [280, 1568] 之间
            if (minSide > 0 && minOf(scaledBitmap.width, scaledBitmap.height) < minSide) {
                val upRatio = minSide.toFloat() / minOf(scaledBitmap.width, scaledBitmap.height).coerceAtLeast(1)
                val maxBound = maxSize.toFloat() / maxOf(scaledBitmap.width, scaledBitmap.height).coerceAtLeast(1)
                val ratio = minOf(upRatio, maxBound.coerceAtLeast(1f))
                val targetW = (scaledBitmap.width * ratio).toInt().coerceIn(minSide, maxSize)
                val targetH = (scaledBitmap.height * ratio).toInt().coerceIn(minSide, maxSize)
                scaledBitmap = try {
                    Bitmap.createScaledBitmap(scaledBitmap, targetW, targetH, true).also {
                        if (it != scaledBitmap) scaledBitmap.recycle()
                    }
                } catch (_: Exception) {
                    scaledBitmap
                }
            }
            
            // 透明图在送模前按配置背景色合成（用于幻影坦克等场景）
            val bgColor = if (aiBackground.equals("black", ignoreCase = true)) Color.BLACK else Color.WHITE
            val composedBitmap = Bitmap.createBitmap(
                scaledBitmap.width,
                scaledBitmap.height,
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(composedBitmap)
            canvas.drawColor(bgColor)
            canvas.drawBitmap(scaledBitmap, 0f, 0f, null)
            if (composedBitmap != scaledBitmap) {
                scaledBitmap.recycle()
            }

            // 压缩为 JPEG
            val outputStream = ByteArrayOutputStream()
            composedBitmap.compress(Bitmap.CompressFormat.JPEG, 85, outputStream)
            composedBitmap.recycle() // Recycle to free native memory
            
            return outputStream.toByteArray()
        } catch (e: Exception) {
            Log.e(TAG, "图片压缩失败", e)
            return null
        }
    }
    
    /**
     * 从服务端真实拉取可用模型列表（不使用任何硬编码预设列表兜底）
     */
    suspend fun fetchModels(
        baseUrl: String,
        apiKey: String,
        provider: String = "openai"
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val effectiveProvider = ApiProfile.resolveEffectiveProvider(provider, null, baseUrl)
        when (effectiveProvider) {
            ApiProfile.PROVIDER_GEMINI,
            ApiProfile.PROVIDER_GEMINI_DECISIONS -> return@withContext fetchModelsGemini(baseUrl, apiKey)
            ApiProfile.PROVIDER_ANTHROPIC -> return@withContext fetchModelsAnthropic(baseUrl, apiKey)
            ApiProfile.PROVIDER_TYPESAFE_JEV -> return@withContext fetchModelsJev(baseUrl, apiKey)
        }
        try {
            val normalizedBase = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_OPENAI_BASE_URL }
                .trimEnd('/')
                .removeSuffix("/chat/completions")
                .removeSuffix("/responses")
                .removeSuffix("/decisions")
                .removeSuffix("/systemone")
                .trimEnd('/')
            val url = if (normalizedBase.endsWith("/models")) normalizedBase else "$normalizedBase/models"
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $apiKey")
                .get()
                .build()
                
            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        Exception("获取模型失败 (${response.code}): ${responseBody.take(160).ifBlank { response.message }}")
                    )
                }
                val models = parseModelsResponseBody(responseBody)
                Result.success(models.sorted())
            }
        } catch (e: Exception) {
            Log.e(TAG, "Fetch models failed", e)
            Result.failure(e)
        }
    }

    private fun parseModelsResponseBody(bodyStr: String): List<String> {
        if (bodyStr.isBlank()) return emptyList()
        val models = mutableListOf<String>()
        val trimmed = bodyStr.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                val el = arr.opt(i)
                when (el) {
                    is String -> if (el.isNotBlank()) models.add(el.removePrefix("models/"))
                    is JSONObject -> {
                        val id = el.optString("id").ifBlank { el.optString("name") }.removePrefix("models/")
                        if (id.isNotBlank()) models.add(id)
                    }
                }
            }
            return models.distinct()
        }
        val json = JSONObject(trimmed)
        val listArr = json.optJSONArray("data") ?: json.optJSONArray("models") ?: return emptyList()
        for (i in 0 until listArr.length()) {
            val el = listArr.opt(i)
            when (el) {
                is String -> if (el.isNotBlank()) models.add(el.removePrefix("models/"))
                is JSONObject -> {
                    val id = el.optString("id").ifBlank { el.optString("name") }.removePrefix("models/")
                    if (id.isNotBlank()) models.add(id)
                }
            }
        }
        return models.distinct()
    }

    /**
     * 协议连接与模型自检（发一次极小文本探测请求，实时验证端点、鉴权与协议兼容性）
     */
    suspend fun testConnection(
        provider: String,
        baseUrl: String,
        apiKey: String,
        modelName: String,
        timeoutSeconds: Int = 25
    ): ProtocolProbeResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val effectiveProvider = ApiProfile.resolveEffectiveProvider(provider, modelName, baseUrl)
        val callClient = client.newBuilder()
            .connectTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .build()
        val timeoutMs = timeoutSeconds * 1000L

        if (apiKey.isBlank()) {
            return@withContext ProtocolProbeResult(
                success = false,
                effectiveProvider = effectiveProvider,
                endpointUrl = baseUrl,
                latencyMs = 0L,
                summary = "请先填写 API Key"
            )
        }

        fun buildProbeRequest(targetProvider: String): Pair<String, Request> {
            val targetUrl = when (targetProvider) {
                ApiProfile.PROVIDER_OPENAI_RESPONSES -> ClassificationEngine.resolveOpenAiResponsesUrl(baseUrl)
                ApiProfile.PROVIDER_OPENAI_DECISIONS -> ClassificationEngine.resolveOpenAiDecisionsUrl(baseUrl)
                ApiProfile.PROVIDER_GEMINI -> ClassificationEngine.resolveGeminiGenerateUrl(baseUrl, modelName)
                ApiProfile.PROVIDER_GEMINI_DECISIONS -> ClassificationEngine.resolveGeminiDecisionsUrl(baseUrl)
                ApiProfile.PROVIDER_ANTHROPIC -> ClassificationEngine.resolveAnthropicMessagesUrl(baseUrl)
                ApiProfile.PROVIDER_TYPESAFE_JEV -> ClassificationEngine.resolveJevUrl(baseUrl)
                else -> ClassificationEngine.resolveOpenAiChatUrl(baseUrl)
            }
            val req = when (targetProvider) {
                ApiProfile.PROVIDER_TYPESAFE_JEV -> {
                    val body = JSONObject().apply {
                        put("model", modelName.ifBlank { ApiProfile.DEFAULT_JEV_MODEL })
                        put("state", "A sunset photograph over the ocean.")
                        put("questions", JSONObject().apply {
                            put("is_scenery", JSONObject().apply {
                                put("type", "noul")
                                put("instructions", "Does this describe natural scenery?")
                                put("criteria", JSONObject().apply {
                                    put("true", "Describes nature or scenery.")
                                    put("false", "Does not describe scenery.")
                                })
                            })
                        })
                    }
                    Request.Builder()
                        .url(targetUrl)
                        .addHeader("Authorization", "Bearer $apiKey")
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
                ApiProfile.PROVIDER_GEMINI_DECISIONS -> {
                    val body = JSONObject().apply {
                        put("model", modelName.ifBlank { ApiProfile.DEFAULT_GEMINI_DECISIONS_MODEL })
                        put("input", "A sunset photograph over the ocean.")
                        put("questions", JSONObject().apply {
                            put("is_scenery", JSONObject().apply {
                                put("type", "noul")
                                put("instructions", "Does this describe natural scenery?")
                            })
                        })
                    }
                    Request.Builder()
                        .url(targetUrl)
                        .addHeader("x-goog-api-key", apiKey)
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
                ApiProfile.PROVIDER_OPENAI_DECISIONS -> {
                    val body = JSONObject().apply {
                        put("model", modelName.ifBlank { ApiProfile.DEFAULT_OPENAI_DECISIONS_MODEL })
                        put("input", "A sunset photograph over the ocean.")
                        put("questions", JSONArray().apply {
                            put(JSONObject().apply {
                                put("type", "predicate")
                                put("name", "is_scenery")
                                put("instructions", "Does this describe natural scenery?")
                            })
                        })
                    }
                    Request.Builder()
                        .url(targetUrl)
                        .addHeader("Authorization", "Bearer $apiKey")
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
                ApiProfile.PROVIDER_GEMINI -> {
                    val body = JSONObject().apply {
                        put("contents", JSONArray().apply {
                            put(JSONObject().apply {
                                put("parts", JSONArray().apply {
                                    put(JSONObject().apply { put("text", "Reply with OK.") })
                                })
                            })
                        })
                        put("generationConfig", JSONObject().apply { put("maxOutputTokens", 8) })
                    }
                    Request.Builder()
                        .url(targetUrl)
                        .addHeader("x-goog-api-key", apiKey)
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
                ApiProfile.PROVIDER_ANTHROPIC -> {
                    val body = JSONObject().apply {
                        put("model", modelName.ifBlank { ApiProfile.DEFAULT_ANTHROPIC_MODEL })
                        put("max_tokens", 16)
                        put("messages", JSONArray().apply {
                            put(JSONObject().apply {
                                put("role", "user")
                                put("content", "Reply with OK.")
                            })
                        })
                    }
                    Request.Builder()
                        .url(targetUrl)
                        .addHeader("x-api-key", apiKey)
                        .addHeader("anthropic-version", "2023-06-01")
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
                ApiProfile.PROVIDER_OPENAI_RESPONSES -> {
                    val body = JSONObject().apply {
                        put("model", modelName.ifBlank { ApiProfile.DEFAULT_OPENAI_RESPONSES_MODEL })
                        put("input", "Reply with OK.")
                        put("max_output_tokens", 16)
                    }
                    Request.Builder()
                        .url(targetUrl)
                        .addHeader("Authorization", "Bearer $apiKey")
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
                else -> {
                    val body = JSONObject().apply {
                        put("model", modelName.ifBlank { ApiProfile.DEFAULT_OPENAI_MODEL })
                        put("max_tokens", 8)
                        put("messages", JSONArray().apply {
                            put(JSONObject().apply {
                                put("role", "user")
                                put("content", "Reply with OK.")
                            })
                        })
                    }
                    Request.Builder()
                        .url(targetUrl)
                        .addHeader("Authorization", "Bearer $apiKey")
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
            }
            return targetUrl to req
        }

        val (primaryUrl, primaryReq) = buildProbeRequest(effectiveProvider)
        try {
            executeCancellableRequest(callClient, primaryReq, timeoutMs, ApiProfile.shortBadgeFor(effectiveProvider))
            val elapsed = System.currentTimeMillis() - startMs
            val routeNote = if (effectiveProvider != provider) "（已自动适配 ${ApiProfile.shortBadgeFor(effectiveProvider)}）" else ""
            ProtocolProbeResult(
                success = true,
                effectiveProvider = effectiveProvider,
                endpointUrl = primaryUrl,
                latencyMs = elapsed,
                summary = "连接正常 · ${elapsed}ms$routeNote"
            )
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            // 如果在网关上测试 Jev 时 /systemone 返回 404/405，自动尝试 /v1/decisions
            if (effectiveProvider == ApiProfile.PROVIDER_TYPESAFE_JEV &&
                (msg.contains("API Error 404") || msg.contains("API Error 405"))
            ) {
                val (fbUrl, fbReq) = buildProbeRequest(ApiProfile.PROVIDER_OPENAI_DECISIONS)
                try {
                    executeCancellableRequest(callClient, fbReq, timeoutMs, "OpenAI Decisions")
                    val elapsed = System.currentTimeMillis() - startMs
                    return@withContext ProtocolProbeResult(
                        success = true,
                        effectiveProvider = ApiProfile.PROVIDER_OPENAI_DECISIONS,
                        endpointUrl = fbUrl,
                        latencyMs = elapsed,
                        summary = "连接正常 · ${elapsed}ms（网关使用 /decisions）"
                    )
                } catch (_: Exception) {
                    // keep original error below
                }
            }
            // 如果在 OpenAI Decisions 协议下填了 gemini-decision* 且 /v1/decisions 返回 404，自动尝试 /v1beta/decisions
            if (effectiveProvider == ApiProfile.PROVIDER_OPENAI_DECISIONS &&
                modelName.lowercase().contains("gemini-decision") &&
                (msg.contains("API Error 404") || msg.contains("API Error 405"))
            ) {
                val (fbUrl, fbReq) = buildProbeRequest(ApiProfile.PROVIDER_GEMINI_DECISIONS)
                try {
                    executeCancellableRequest(callClient, fbReq, timeoutMs, "Gemini Decisions")
                    val elapsed = System.currentTimeMillis() - startMs
                    return@withContext ProtocolProbeResult(
                        success = true,
                        effectiveProvider = ApiProfile.PROVIDER_GEMINI_DECISIONS,
                        endpointUrl = fbUrl,
                        latencyMs = elapsed,
                        summary = "连接正常 · ${elapsed}ms（已适配 /v1beta/decisions）"
                    )
                } catch (_: Exception) {
                    // keep original error below
                }
            }
            val elapsed = System.currentTimeMillis() - startMs
            ProtocolProbeResult(
                success = false,
                effectiveProvider = effectiveProvider,
                endpointUrl = primaryUrl,
                latencyMs = elapsed,
                summary = "连接失败 (${elapsed}ms)",
                detail = msg.take(220)
            )
        }
    }

    private fun extractOpenAiMessageContent(messageObj: JSONObject): String {
        val contentVal = messageObj.opt("content")
        return when (contentVal) {
            is String -> contentVal
            is JSONArray -> buildString {
                for (i in 0 until contentVal.length()) {
                    val part = contentVal.optJSONObject(i) ?: continue
                    val type = part.optString("type")
                    if (type == "text" || type == "output_text" || part.has("text")) {
                        append(part.optString("text"))
                    }
                }
            }
            else -> messageObj.optString("content", "")
        }
    }

    /**
     * OpenAI Responses API (/v1/responses) 批量多模态结构化分类
     */
    private suspend fun classifyImagesBatchOpenAiResponses(
        baseUrl: String,
        apiKey: String,
        modelName: String,
        images: List<Pair<String, ByteArray>>,
        customPrompt: String?,
        subcategoryDepth: Int,
        language: String,
        existingCategories: List<String>,
        thumbSize: Int,
        subcategoryHints: String,
        tagHints: String,
        aiBackground: String = "white",
        gifImageIds: Set<String> = emptySet(),
        maxRetries: Int = MAX_RETRIES,
        callClient: OkHttpClient = client,
        apiCallTimeoutMs: Long = API_CALL_TIMEOUT_MS
    ): List<ClassificationResult> {
        val systemPrompt = buildSystemPrompt(
            customPrompt, subcategoryDepth, language, existingCategories, subcategoryHints, tagHints
        )
        val validImages = mutableListOf<Pair<String, String>>()
        images.forEach { (id, bytes) ->
            val compressed = compressImage(bytes, thumbSize, aiBackground)
            if (compressed != null) {
                validImages.add(id to Base64.encodeToString(compressed, Base64.NO_WRAP))
            }
        }
        if (validImages.isEmpty()) {
            return images.map { (id, _) ->
                ClassificationResult(
                    id = id,
                    category = null,
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = null,
                    error = "Image decode failed (unsupported format?)"
                )
            }
        }

        val contentArray = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "input_text")
                put("text", "Classify these ${validImages.size} images. Return JSON {\"items\": [...]} with ${validImages.size} objects.")
            })
            validImages.forEachIndexed { index, (id, base64) ->
                put(JSONObject().apply {
                    put("type", "input_image")
                    put("image_url", "data:image/jpeg;base64,$base64")
                })
                val shortId = "${id.take(8).uppercase()}_${String.format("%03d", index)}"
                put(JSONObject().apply {
                    put("type", "input_text")
                    put("text", "[Image ${index + 1}, id: $shortId]")
                })
                if (gifImageIds.contains(id)) {
                    put(JSONObject().apply {
                        put("type", "input_text")
                        put("text", "[GIF_STORYBOARD=true] This image is a time-ordered storyboard sampled from one GIF at 2fps. Describe as ONE continuous animated scene.")
                    })
                }
            }
        }

        val url = ClassificationEngine.resolveOpenAiResponsesUrl(baseUrl)
        var useSchema = true
        var lastError: Exception? = null
        for (attempt in 0..(maxRetries + 1)) {
            try {
                if (attempt > 0) delay(1500L * attempt.coerceAtMost(3))
                val requestJson = JSONObject().apply {
                    put("model", modelName.trim().ifEmpty { ApiProfile.DEFAULT_OPENAI_RESPONSES_MODEL })
                    put("instructions", systemPrompt)
                    put("input", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", contentArray)
                        })
                    })
                    if (useSchema) {
                        put("text", JSONObject().apply {
                            put("format", JSONObject(ClassificationEngine.buildOpenAiResponsesTextFormat().toString()))
                        })
                    }
                }
                val request = Request.Builder()
                    .url(url)
                    .addHeader("Authorization", "Bearer $apiKey")
                    .addHeader("Content-Type", "application/json")
                    .post(requestJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val bodyStr = executeCancellableRequest(callClient, request, apiCallTimeoutMs, "OpenAI Responses")
                val responseJson = JSONObject(bodyStr)
                val contentText = buildString {
                    val direct = responseJson.optString("output_text", "")
                    if (direct.isNotBlank()) {
                        append(direct)
                    } else {
                        val outputArr = responseJson.optJSONArray("output")
                        if (outputArr != null) {
                            for (i in 0 until outputArr.length()) {
                                val item = outputArr.optJSONObject(i) ?: continue
                                val parts = item.optJSONArray("content") ?: continue
                                for (j in 0 until parts.length()) {
                                    val p = parts.optJSONObject(j) ?: continue
                                    val t = p.optString("text", "")
                                    if (t.isNotBlank()) append(t)
                                }
                            }
                        }
                    }
                }
                if (contentText.isBlank()) throw Exception("OpenAI Responses 返回空文本")

                val results = ClassificationEngine.parseStructuredResponse(
                    content = contentText,
                    imageIds = validImages.map { it.first },
                    existingCategories = existingCategories,
                    subcategoryDepth = subcategoryDepth
                )
                if (results.all { it.error != null }) {
                    throw Exception("All items failed parsing: ${results.first().error}")
                }
                val resultMap = results.associateBy { it.id }
                return images.map { (id, _) ->
                    resultMap[id] ?: ClassificationResult(
                        id = id, category = null, subcategory = null, tags = emptyList(),
                        description = null, confidence = 0f, nsfw = null, error = "Processing failed or skipped"
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (useSchema && (msg.contains("API Error 400") || msg.contains("API Error 422"))) {
                    useSchema = false
                    continue
                }
                lastError = e
                if (attempt >= maxRetries) break
            }
        }
        return images.map { (id, _) ->
            ClassificationResult(
                id = id, category = null, subcategory = null, tags = emptyList(),
                description = null, confidence = 0f, nsfw = null,
                error = "OpenAI Responses Error: ${lastError?.message ?: "未知错误"}"
            )
        }
    }
    /**
     * Gemini 批量分类实现
     * Gemini 不需要 batch endpoint，但我们可以用并发或者一次性传入多张图(如果是多模态)
     * 但 Gemini API 的 generateContent 对多张图的支持不如 OpenAI 的 Batch 请求直观
     * 实际上 OpenAI 的 batch 这里也是假 batch (一个 request 传多张图，让 GPT 一次性返回数组)
     * Gemini Pro Vision 支持多图片输入。
     */
    private suspend fun classifyImagesBatchGemini(
        baseUrl: String,
        apiKey: String,
        modelName: String,
        images: List<Pair<String, ByteArray>>,
        customPrompt: String?,
        subcategoryDepth: Int,
        language: String,
        existingCategories: List<String>,
        thumbSize: Int,
        subcategoryHints: String,
        tagHints: String,
        aiBackground: String = "white",
        gifImageIds: Set<String> = emptySet(),
        maxRetries: Int = MAX_RETRIES,
        callClient: OkHttpClient = client,
        apiCallTimeoutMs: Long = API_CALL_TIMEOUT_MS
    ): List<ClassificationResult> {
        // 构建 System Prompt (Gemini 将其放在 contents 或 system_instruction 中)
        // Gemini 1.5 Pro 支持 system_instruction，为了兼容性我们放在 user prompt 前面
        val systemPrompt = buildSystemPrompt(
            customPrompt, subcategoryDepth, language, existingCategories, subcategoryHints, tagHints
        )
        
        val validImages = mutableListOf<Pair<String, String>>() // ID, Base64
        
        images.forEach { (id, bytes) ->
            val compressed = compressImage(bytes, thumbSize, aiBackground)
            if (compressed != null) {
                validImages.add(id to Base64.encodeToString(compressed, Base64.NO_WRAP))
            }
        }
        
        if (validImages.isEmpty()) {
            return images.map { (id, _) ->
                ClassificationResult(
                    id = id,
                    category = null,
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = null,
                    error = "Image decode failed (unsupported format?)"
                )
            }
        }
        
        val partsArray = JSONArray()
        
        // User Instruction
        partsArray.put(JSONObject().apply {
            put("text", "Classify these ${validImages.size} images. Return a JSON array with ${validImages.size} classification objects.")
        })
        
        validImages.forEachIndexed { index, (id, base64) ->
            // Image Data
            partsArray.put(JSONObject().apply {
                put("inline_data", JSONObject().apply {
                    put("mime_type", "image/jpeg")
                    put("data", base64)
                })
            })
            
            // Image Label
            val shortId = "${id.take(8).uppercase()}_${String.format("%03d", index)}"
            partsArray.put(JSONObject().apply {
                put("text", "[Image ${index + 1}, id: $shortId]")
            })

            if (gifImageIds.contains(id)) {
                partsArray.put(JSONObject().apply {
                    put(
                        "text",
                        "[GIF_STORYBOARD=true] This image is a time-ordered storyboard sampled from one GIF at 2fps. Describe as ONE continuous animated scene, not a collage/screenshot set."
                    )
                })
            }
        }
        
        val url = ClassificationEngine.resolveGeminiGenerateUrl(baseUrl, modelName)
        
        Log.d(TAG, "发送请求到 Gemini: $url")
        
        var useResponseSchema = true
        var lastError: Exception? = null
        for (attempt in 0..(maxRetries + 1)) {
            try {
                if (attempt > 0) delay(2000L * attempt)
                val requestJson = JSONObject().apply {
                    put("system_instruction", JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", systemPrompt) })
                        })
                    })
                    put("contents", JSONArray().apply {
                        put(JSONObject().apply {
                            put("parts", partsArray)
                        })
                    })
                    put("generationConfig", JSONObject().apply {
                        put("temperature", 0.2)
                        put("response_mime_type", "application/json")
                        if (useResponseSchema) {
                            put("response_schema", JSONObject(ClassificationEngine.buildGeminiResponseSchema().toString()))
                        }
                    })
                }
                val request = Request.Builder()
                    .url(url)
                    .addHeader("x-goog-api-key", apiKey)
                    .addHeader("Content-Type", "application/json")
                    .post(requestJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val bodyStr = executeCancellableRequest(callClient, request, apiCallTimeoutMs, "Gemini")
                val responseJson = JSONObject(bodyStr)
                val candidates = responseJson.optJSONArray("candidates")
                if (candidates == null || candidates.length() == 0) {
                    val feedback = responseJson.optJSONObject("promptFeedback")
                    if (feedback != null) {
                        throw Exception("Gemini 安全拦截: $feedback")
                    }
                    throw Exception("No candidates returned")
                }

                val contentParts = candidates.getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")

                val sb = StringBuilder()
                for (i in 0 until contentParts.length()) {
                    val part = contentParts.getJSONObject(i)
                    // 过滤 Gemini 2.5/3/4 思考块，避免污染结构化 JSON
                    if (part.optBoolean("thought", false)) continue
                    sb.append(part.optString("text"))
                }
                val contentText = sb.toString()
                Log.d(TAG, "Gemini 响应: ${contentText.take(100)}...")
                if (MnnVlmResponseParser.isDegenerateOrRefusalOutput(contentText)) {
                    throw Exception("Gemini 输出异常复读或未识别到图像内容，触发重试")
                }

                val results = ClassificationEngine.parseStructuredResponse(
                    content = contentText,
                    imageIds = validImages.map { it.first },
                    existingCategories = existingCategories,
                    subcategoryDepth = subcategoryDepth
                )
                if (results.all { it.error != null }) {
                    throw Exception("All items failed parsing: ${results.first().error}")
                }

                val resultMap = results.associateBy { it.id }
                return images.map { (id, _) ->
                    resultMap[id] ?: ClassificationResult(
                        id = id,
                        category = null,
                        subcategory = null,
                        tags = emptyList(),
                        description = null,
                        confidence = 0f,
                        nsfw = null,
                        error = "Processing failed or skipped"
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (useResponseSchema && (msg.contains("API Error 400") || msg.contains("API Error 422"))) {
                    Log.w(TAG, "Gemini response_schema 不兼容，降级为纯 JSON 模式: $msg")
                    useResponseSchema = false
                    continue
                }
                Log.e(TAG, "Gemini 尝试失败 ($attempt/$maxRetries): ${e.message}")
                lastError = e
                if (attempt >= maxRetries) break
            }
        }
        return images.map { (id, _) ->
            ClassificationResult(
                id = id,
                category = null,
                subcategory = null,
                tags = emptyList(),
                description = null,
                confidence = 0f,
                nsfw = null,
                error = "Gemini Error: ${lastError?.message ?: "未知错误"}"
            )
        }
    }

    /**
     * Anthropic Claude Messages (/v1/messages) 批量分类实现
     */
    private suspend fun classifyImagesBatchAnthropic(
        baseUrl: String,
        apiKey: String,
        modelName: String,
        images: List<Pair<String, ByteArray>>,
        customPrompt: String?,
        subcategoryDepth: Int,
        language: String,
        existingCategories: List<String>,
        thumbSize: Int,
        subcategoryHints: String,
        tagHints: String,
        aiBackground: String = "white",
        gifImageIds: Set<String> = emptySet(),
        maxRetries: Int = MAX_RETRIES,
        callClient: OkHttpClient = client,
        apiCallTimeoutMs: Long = API_CALL_TIMEOUT_MS
    ): List<ClassificationResult> {
        val systemPrompt = buildSystemPrompt(
            customPrompt, subcategoryDepth, language, existingCategories, subcategoryHints, tagHints
        )
        val validImages = mutableListOf<Pair<String, String>>()
        images.forEach { (id, bytes) ->
            val compressed = compressImage(bytes, thumbSize, aiBackground)
            if (compressed != null) {
                validImages.add(id to Base64.encodeToString(compressed, Base64.NO_WRAP))
            }
        }
        if (validImages.isEmpty()) {
            return images.map { (id, _) ->
                ClassificationResult(
                    id = id,
                    category = null,
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = null,
                    error = "Image decode failed (unsupported format?)"
                )
            }
        }

        val contentArray = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "text")
                put("text", "Classify these ${validImages.size} images. Return a JSON array with ${validImages.size} classification objects in order.")
            })
            validImages.forEachIndexed { index, (id, base64) ->
                put(JSONObject().apply {
                    put("type", "image")
                    put("source", JSONObject().apply {
                        put("type", "base64")
                        put("media_type", "image/jpeg")
                        put("data", base64)
                    })
                })
                val shortId = "${id.take(8).uppercase()}_${String.format("%03d", index)}"
                put(JSONObject().apply {
                    put("type", "text")
                    put("text", "[Image ${index + 1}, id: $shortId]")
                })
                if (gifImageIds.contains(id)) {
                    put(JSONObject().apply {
                        put("type", "text")
                        put(
                            "text",
                            "[GIF_STORYBOARD=true] This image is a time-ordered storyboard sampled from one GIF at 2fps. Describe as ONE continuous animated scene, not a collage/screenshot set."
                        )
                    })
                }
            }
        }

        val url = ClassificationEngine.resolveAnthropicMessagesUrl(baseUrl)
        var useForcedTool = true
        var lastError: Exception? = null
        for (attempt in 0..(maxRetries + 1)) {
            try {
                if (attempt > 0) delay(2000L * attempt)
                val requestJson = JSONObject().apply {
                    put("model", modelName.trim().ifEmpty { ApiProfile.DEFAULT_ANTHROPIC_MODEL })
                    put("max_tokens", 4096)
                    put("system", systemPrompt)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", contentArray)
                        })
                    })
                    if (useForcedTool) {
                        put("tools", JSONArray().apply {
                            put(JSONObject(ClassificationEngine.buildAnthropicToolDefinition().toString()))
                        })
                        put("tool_choice", JSONObject().apply {
                            put("type", "tool")
                            put("name", "submit_classifications")
                        })
                    }
                }
                val request = Request.Builder()
                    .url(url)
                    .addHeader("x-api-key", apiKey)
                    .addHeader("anthropic-version", "2023-06-01")
                    .addHeader("Content-Type", "application/json")
                    .post(requestJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val bodyStr = executeCancellableRequest(callClient, request, apiCallTimeoutMs, "Anthropic")
                val responseJson = JSONObject(bodyStr)
                val blocks = responseJson.optJSONArray("content")
                    ?: throw Exception("Anthropic 响应缺少 content 字段")
                val sb = StringBuilder()
                var toolPayload: String? = null
                for (i in 0 until blocks.length()) {
                    val block = blocks.getJSONObject(i)
                    when (block.optString("type")) {
                        "tool_use" -> {
                            val inputObj = block.optJSONObject("input")
                            if (inputObj != null) toolPayload = inputObj.toString()
                        }
                        "text" -> sb.append(block.optString("text"))
                    }
                }
                val rawJson = toolPayload ?: sb.toString()
                val results = ClassificationEngine.parseStructuredResponse(
                    content = rawJson,
                    imageIds = validImages.map { it.first },
                    existingCategories = existingCategories,
                    subcategoryDepth = subcategoryDepth
                )
                if (results.all { it.error != null }) {
                    throw Exception("All items failed parsing: ${results.first().error}")
                }
                val resultMap = results.associateBy { it.id }
                return images.map { (id, _) ->
                    resultMap[id] ?: ClassificationResult(
                        id = id,
                        category = null,
                        subcategory = null,
                        tags = emptyList(),
                        description = null,
                        confidence = 0f,
                        nsfw = null,
                        error = "Processing failed or skipped"
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (useForcedTool && (msg.contains("API Error 400") || msg.contains("API Error 422"))) {
                    Log.w(TAG, "Anthropic tool_choice 不兼容，降级为纯 JSON 文本模式: $msg")
                    useForcedTool = false
                    continue
                }
                Log.e(TAG, "Anthropic 尝试失败 ($attempt/$maxRetries): ${e.message}")
                lastError = e
                if (attempt >= maxRetries) break
            }
        }
        return images.map { (id, _) ->
            ClassificationResult(
                id = id,
                category = null,
                subcategory = null,
                tags = emptyList(),
                description = null,
                confidence = 0f,
                nsfw = null,
                error = "Anthropic Error: ${lastError?.message ?: "未知错误"}"
            )
        }
    }

    /**
     * 统一决策模型（TypeSafe Jev / Google Gemini Decisions / OpenAI Decisions）高并发单图分类。
     * 每张图在单次前向传递中并行评估主分类、16 项视觉特征标签与 6 档 NSFW 评分（0 输出 Token、无描述）。
     */
    suspend fun classifyImagesWithDecisionModel(
        provider: String,
        baseUrl: String,
        apiKey: String,
        modelName: String,
        images: List<Pair<String, ByteArray>>,
        existingCategories: List<String> = emptyList(),
        detailCategories: Set<String> = DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES,
        thumbSize: Int = 768,
        timeoutSeconds: Int = TIMEOUT_SECONDS.toInt(),
        maxRetries: Int = MAX_RETRIES,
        aiBackground: String = "white",
        gifImageIds: Set<String> = emptySet(),
        concurrency: Int = 3,
        includeDetailSignal: Boolean = false,
        allowOpenAiDecisionsFallback: Boolean = false,
        customDecisionTags: List<String> = emptyList()
    ): List<DecisionModelCodec.DecisionParsedOutcome> = withContext(Dispatchers.IO) {
        val callClient = client.newBuilder()
            .connectTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .build()
        val apiCallTimeoutMs = (timeoutSeconds * 1250L)
        val tagSpecs = DecisionModelCodec.buildTagSpecs(customDecisionTags)
        val categoryMapping = DecisionModelCodec.buildCategoryCriteria(existingCategories)
        val semaphore = Semaphore(concurrency.coerceIn(1, 32))

        coroutineScope {
            images.map { (id, bytes) ->
                async {
                    semaphore.withPermit {
                        classifySingleImageDecision(
                            decisionProvider = provider,
                            baseUrl = baseUrl,
                            apiKey = apiKey,
                            modelName = modelName,
                            imageId = id,
                            rawBytes = bytes,
                            categoryMapping = categoryMapping,
                            tagSpecs = tagSpecs,
                            existingCategories = existingCategories,
                            detailCategories = detailCategories,
                            thumbSize = thumbSize,
                            maxRetries = maxRetries,
                            aiBackground = aiBackground,
                            isGif = gifImageIds.contains(id),
                            includeDetailSignal = includeDetailSignal,
                            allowOpenAiDecisionsFallback = allowOpenAiDecisionsFallback,
                            callClient = callClient,
                            apiCallTimeoutMs = apiCallTimeoutMs
                        )
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun classifySingleImageDecision(
        decisionProvider: String,
        baseUrl: String,
        apiKey: String,
        modelName: String,
        imageId: String,
        rawBytes: ByteArray,
        categoryMapping: DecisionModelCodec.CategoryCriteriaMapping,
        tagSpecs: List<DecisionModelCodec.DecisionTagSpec>,
        existingCategories: List<String>,
        detailCategories: Set<String>,
        thumbSize: Int,
        maxRetries: Int,
        aiBackground: String,
        isGif: Boolean,
        includeDetailSignal: Boolean,
        allowOpenAiDecisionsFallback: Boolean,
        callClient: OkHttpClient,
        apiCallTimeoutMs: Long
    ): DecisionModelCodec.DecisionParsedOutcome {
        val isJev = decisionProvider == ApiProfile.PROVIDER_TYPESAFE_JEV
        val effectiveMaxSide = if (isJev || modelName.lowercase().contains("jev")) {
            thumbSize.coerceIn(280, 1568)
        } else {
            thumbSize.coerceAtLeast(256)
        }
        val compressed = compressImage(
            imageBytes = rawBytes,
            maxSize = effectiveMaxSide,
            aiBackground = aiBackground,
            minSide = if (isJev || modelName.lowercase().contains("jev")) 280 else 0
        ) ?: return DecisionModelCodec.DecisionParsedOutcome(
            result = ClassificationResult(
                id = imageId,
                category = null,
                subcategory = null,
                tags = emptyList(),
                description = null,
                confidence = 0f,
                nsfw = null,
                error = "Image decode failed (unsupported format?)"
            ),
            categoryConfidence = 0f,
            needsDetail = true,
            detailSignalScore = 1f
        )

        val categories = categoryMapping.keyToCategory.values.filter { it != "其他" }
        val base64 = Base64.encodeToString(compressed, Base64.NO_WRAP)
        var activeProvider = decisionProvider
        // TypeSafe Jev 优先用 JSON data_base64（兼容官服 + OpenRouter/BLACKBOX/LiteLLM 等全部网关），必要时回退 multipart
        var useJevMultipart = false
        var lastError: Exception? = null
        for (attempt in 0..(maxRetries + 2)) {
            try {
                if (attempt > 0) delay(1500L * attempt)
                val request = when (activeProvider) {
                    ApiProfile.PROVIDER_TYPESAFE_JEV -> {
                        val url = ClassificationEngine.resolveJevUrl(baseUrl)
                        if (!useJevMultipart) {
                            val payloadJson = DecisionModelCodec.buildJevRequest(
                                modelName = modelName.ifBlank { ApiProfile.DEFAULT_JEV_MODEL },
                                assetKey = "asset_img0",
                                categories = categories,
                                isGif = isGif,
                                includeDetailSignal = includeDetailSignal,
                                imageBase64 = base64,
                                imageFormat = "jpeg",
                                tagSpecs = tagSpecs
                            ).toString()
                            Request.Builder()
                                .url(url)
                                .addHeader("Authorization", "Bearer $apiKey")
                                .addHeader("TypeSafe-Danger-Zone-Images", "true")
                                .addHeader("Content-Type", "application/json")
                                .post(payloadJson.toRequestBody("application/json".toMediaType()))
                                .build()
                        } else {
                            val payloadJson = DecisionModelCodec.buildJevRequest(
                                modelName = modelName.ifBlank { ApiProfile.DEFAULT_JEV_MODEL },
                                assetKey = "asset_img0",
                                partName = "img0",
                                categories = categories,
                                isGif = isGif,
                                includeDetailSignal = includeDetailSignal,
                                imageBase64 = null,
                                tagSpecs = tagSpecs
                            ).toString()
                            val multipart = MultipartBody.Builder()
                                .setType(MultipartBody.FORM)
                                .addFormDataPart(
                                    "request",
                                    null,
                                    payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType())
                                )
                                .addFormDataPart(
                                    "img0",
                                    "image.jpg",
                                    compressed.toRequestBody("image/jpeg".toMediaType())
                                )
                                .build()
                            Request.Builder()
                                .url(url)
                                .addHeader("Authorization", "Bearer $apiKey")
                                .addHeader("TypeSafe-Danger-Zone-Images", "true")
                                .post(multipart)
                                .build()
                        }
                    }
                    ApiProfile.PROVIDER_OPENAI_DECISIONS -> {
                        val url = ClassificationEngine.resolveOpenAiDecisionsUrl(baseUrl)
                        val payloadJson = DecisionModelCodec.buildOpenAiDecisionsRequest(
                            modelName = modelName.ifBlank { ApiProfile.DEFAULT_OPENAI_DECISIONS_MODEL },
                            imageBase64 = base64,
                            mimeType = "image/jpeg",
                            categories = categories,
                            isGif = isGif,
                            includeDetailSignal = includeDetailSignal,
                            tagSpecs = tagSpecs
                        ).toString()
                        Request.Builder()
                            .url(url)
                            .addHeader("Authorization", "Bearer $apiKey")
                            .addHeader("Content-Type", "application/json")
                            .post(payloadJson.toRequestBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> {
                        val url = ClassificationEngine.resolveGeminiDecisionsUrl(baseUrl)
                        val payloadJson = DecisionModelCodec.buildGeminiDecisionsRequest(
                            modelName = modelName.ifBlank { ApiProfile.DEFAULT_GEMINI_DECISIONS_MODEL },
                            imageBase64 = base64,
                            mimeType = "image/jpeg",
                            categories = categories,
                            isGif = isGif,
                            resolution = null,
                            includeDetailSignal = includeDetailSignal,
                            tagSpecs = tagSpecs
                        ).toString()
                        Request.Builder()
                            .url(url)
                            .addHeader("x-goog-api-key", apiKey)
                            .addHeader("Content-Type", "application/json")
                            .post(payloadJson.toRequestBody("application/json".toMediaType()))
                            .build()
                    }
                }

                val bodyStr = executeCancellableRequest(
                    callClient,
                    request,
                    apiCallTimeoutMs,
                    ApiProfile.shortBadgeFor(activeProvider)
                )
                val parsed = DecisionModelCodec.parseDecisionResponse(
                    imageId = imageId,
                    responseBody = bodyStr,
                    keyToCategory = categoryMapping.keyToCategory,
                    detailCategories = detailCategories,
                    isGif = isGif,
                    tagSpecs = tagSpecs
                )
                return parsed.copy(
                    result = ClassificationEngine.normalizeResult(
                        result = parsed.result,
                        existingCategories = existingCategories,
                        subcategoryDepth = 1
                    )
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val msg = e.message.orEmpty()
                // Jev 网关兼容回退 1：若不支持 JSON data_base64，自动改用 multipart
                if (activeProvider == ApiProfile.PROVIDER_TYPESAFE_JEV &&
                    !useJevMultipart &&
                    (msg.contains("API Error 400") || msg.contains("API Error 415") || msg.contains("API Error 422")) &&
                    (msg.contains("multipart", ignoreCase = true) || msg.contains("part", ignoreCase = true) || msg.contains("data_base64", ignoreCase = true))
                ) {
                    Log.w(TAG, "TypeSafe Jev 端点要求 multipart 传图，自动切换 multipart 重试")
                    useJevMultipart = true
                    continue
                }
                // Jev 网关兼容回退 2：若 /systemone 返回 404/405（如 OpenAI Decisions 网关），自动切到 /v1/decisions
                if (activeProvider == ApiProfile.PROVIDER_TYPESAFE_JEV &&
                    (allowOpenAiDecisionsFallback || !baseUrl.contains("typesafe.ai", ignoreCase = true)) &&
                    (msg.contains("API Error 404") || msg.contains("API Error 405"))
                ) {
                    Log.w(TAG, "网关不支持 /systemone，自动回退至 OpenAI Decisions (/v1/decisions)")
                    activeProvider = ApiProfile.PROVIDER_OPENAI_DECISIONS
                    continue
                }
                // OpenAI Decisions 下填了 gemini-decision* 且 /v1/decisions 返回 404，自动切到 /v1beta/decisions
                if (activeProvider == ApiProfile.PROVIDER_OPENAI_DECISIONS &&
                    modelName.lowercase().contains("gemini-decision") &&
                    (msg.contains("API Error 404") || msg.contains("API Error 405"))
                ) {
                    Log.w(TAG, "端点不支持 /v1/decisions，自动回退至 Gemini Decisions (/v1beta/decisions)")
                    activeProvider = ApiProfile.PROVIDER_GEMINI_DECISIONS
                    continue
                }
                if (msg.contains("API Error 400") || msg.contains("API Error 401") || msg.contains("API Error 422")) {
                    break
                }
                if (attempt >= maxRetries) break
            }
        }
        return DecisionModelCodec.DecisionParsedOutcome(
            result = ClassificationResult(
                id = imageId,
                category = null,
                subcategory = null,
                tags = emptyList(),
                description = null,
                confidence = 0f,
                nsfw = null,
                error = "${ApiProfile.shortBadgeFor(activeProvider)} Error: ${lastError?.message}"
            ),
            categoryConfidence = 0f,
            needsDetail = true,
            detailSignalScore = 1f
        )
    }

    private suspend fun executeCancellableRequest(
        callClient: OkHttpClient,
        request: Request,
        timeoutMs: Long,
        providerLabel: String
    ): String = withTimeout(timeoutMs) {
        kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            val call = callClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWith(Result.failure(e))
                    }
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    response.use {
                        val body = response.body?.string()
                        if (!response.isSuccessful) {
                            if (continuation.isActive) {
                                continuation.resumeWith(
                                    Result.failure(Exception("$providerLabel API Error ${response.code}: ${body ?: "Unknown error"}"))
                                )
                            }
                            return
                        }
                        if (body == null) {
                            if (continuation.isActive) {
                                continuation.resumeWith(Result.failure(Exception("Empty response body")))
                            }
                            return
                        }
                        if (continuation.isActive) {
                            continuation.resumeWith(Result.success(body))
                        }
                    }
                }
            })
        }
    }
    
    private suspend fun fetchModelsGemini(baseUrl: String, apiKey: String): Result<List<String>> {
        try {
            val normalizedBase = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_GEMINI_BASE_URL }
                .trimEnd('/')
                .removeSuffix("/decisions")
                .removeSuffix("/chat/completions")
                .removeSuffix("/responses")
                .removeSuffix("/systemone")
                .trimEnd('/')
            val rootBase = normalizedBase
                .removeSuffix("/v1beta")
                .removeSuffix("/v1")
                .trimEnd('/')
            val primaryUrl = when {
                normalizedBase.endsWith("/models") -> normalizedBase
                normalizedBase.endsWith("/v1beta") -> "$normalizedBase/models"
                else -> "$rootBase/v1beta/models"
            }
            val request = Request.Builder()
                .url(primaryUrl)
                .addHeader("x-goog-api-key", apiKey)
                .get()
                .build()
                
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val models = parseModelsResponseBody(bodyStr)
                    return Result.success(models.sortedDescending())
                }
                // 部分反代（如 AIStudio2API）只在 /v1/models 提供模型列表，404 时自动尝试 /v1/models
                if (response.code == 404 && !primaryUrl.endsWith("/v1/models")) {
                    val fallbackReq = Request.Builder()
                        .url("$rootBase/v1/models")
                        .addHeader("Authorization", "Bearer $apiKey")
                        .addHeader("x-goog-api-key", apiKey)
                        .get()
                        .build()
                    client.newCall(fallbackReq).execute().use { fbResp ->
                        val fbBody = fbResp.body?.string().orEmpty()
                        if (fbResp.isSuccessful) {
                            return Result.success(parseModelsResponseBody(fbBody).sortedDescending())
                        }
                    }
                }
                    return Result.failure(
                        Exception("获取模型失败 (${response.code}): ${bodyStr.take(160).ifBlank { response.message }}")
                    )
            }
            
        } catch (e: Exception) {
            return Result.failure(e)
        }
    }

    private suspend fun fetchModelsAnthropic(baseUrl: String, apiKey: String): Result<List<String>> {
        return try {
            val normalizedBase = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_ANTHROPIC_BASE_URL }
                .trimEnd('/')
                .removeSuffix("/messages")
                .trimEnd('/')
            val url = when {
                normalizedBase.endsWith("/models") -> normalizedBase
                normalizedBase.endsWith("/v1") -> "$normalizedBase/models"
                else -> "$normalizedBase/v1/models"
            }
            val request = Request.Builder()
                .url(url)
                .addHeader("x-api-key", apiKey)
                .addHeader("anthropic-version", "2023-06-01")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(
                        Exception("获取模型失败 (${response.code}): ${bodyStr.take(160).ifBlank { response.message }}")
                    )
                }
                Result.success(parseModelsResponseBody(bodyStr).sortedDescending())
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun fetchModelsJev(baseUrl: String, apiKey: String): Result<List<String>> {
        return try {
            val normalizedBase = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_JEV_BASE_URL }
                .trimEnd('/')
                .removeSuffix("/systemone")
                .trimEnd('/')
            val url = when {
                normalizedBase.endsWith("/models") -> normalizedBase
                normalizedBase.endsWith("/v1") -> "$normalizedBase/models"
                else -> "$normalizedBase/v1/models"
            }
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $apiKey")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(
                        Exception("获取模型失败 (${response.code}): ${bodyStr.take(160).ifBlank { response.message }}")
                    )
                }
                Result.success(parseModelsResponseBody(bodyStr))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 使用决策模型（0 输出 Token、零幻觉）或生成式大模型对跨批次疑难路径执行语义归并。
     * 任何网络或协议异常都会安全降级返回空列表，不影响前置确定性规范化结果。
     */
    suspend fun normalizeTaxonomyWithAi(
        provider: String,
        baseUrl: String,
        apiKey: String,
        modelName: String,
        frequencies: List<TaxonomyNormalizer.PathFrequency>,
        maxDepth: Int = 3,
        timeoutSeconds: Int = 45
    ): AiTaxonomyJudgeResult = withContext(Dispatchers.IO) {
        if (frequencies.size < 2) {
            return@withContext AiTaxonomyJudgeResult(engineLabel = "路径不足 2 条，无需 AI 仲裁")
        }
        val effectiveProvider = ApiProfile.resolveEffectiveProvider(provider, modelName, baseUrl)
        if (ApiProfile.isLocalOfflineProvider(effectiveProvider)) {
            return@withContext AiTaxonomyJudgeResult(engineLabel = "仅确定性规则（当前为本地 ONNX）")
        }
        if (apiKey.isBlank()) {
            return@withContext AiTaxonomyJudgeResult(engineLabel = "仅确定性规则（未填写云端 API Key）")
        }

        val resolvedModel = modelName.ifBlank { ApiProfile.defaultModelFor(effectiveProvider) }
        val label = "${ApiProfile.shortBadgeFor(effectiveProvider)} · $resolvedModel"

        val callClient = client.newBuilder()
            .connectTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .build()
        val timeoutMs = timeoutSeconds * 1000L

        return@withContext try {
            if (ApiProfile.isDecisionProvider(effectiveProvider)) {
                val candidates = TaxonomyNormalizer.findAmbiguousCandidatesForAi(frequencies)
                if (candidates.isEmpty()) {
                    return@withContext AiTaxonomyJudgeResult(
                        engineLabel = "$label（未发现相似候选对）",
                        evaluatedCandidates = 0
                    )
                }
                // 按 12 题分批发送，避免部分 OAI Decisions / gemini-decision-1 网关对单次题数上限（16~32 题）报错或超时
                val batches = candidates.chunked(12)
                val aggregatedMerges = mutableListOf<TaxonomyNormalizer.MergeRule>()
                var useOpenAiStructuredInput = true
                for (batch in batches) {
                    val ctx = TaxonomyNormalizer.buildDecisionMergeContext(batch)
                    fun buildDecisionRequest(structuredOaiInput: Boolean): Request = when (effectiveProvider) {
                        ApiProfile.PROVIDER_GEMINI_DECISIONS -> {
                            val payload = TaxonomyNormalizer.buildGeminiDecisionMergeRequest(modelName, batch, ctx).toString()
                            Request.Builder()
                                .url(ClassificationEngine.resolveGeminiDecisionsUrl(baseUrl))
                                .addHeader("x-goog-api-key", apiKey)
                                .addHeader("Content-Type", "application/json")
                                .post(payload.toRequestBody("application/json".toMediaType()))
                                .build()
                        }
                        ApiProfile.PROVIDER_TYPESAFE_JEV -> {
                            val payload = TaxonomyNormalizer.buildJevDecisionMergeRequest(modelName, batch, ctx).toString()
                            Request.Builder()
                                .url(ClassificationEngine.resolveJevUrl(baseUrl))
                                .addHeader("Authorization", "Bearer $apiKey")
                                .addHeader("Content-Type", "application/json")
                                .post(payload.toRequestBody("application/json".toMediaType()))
                                .build()
                        }
                        else -> {
                            val payload = TaxonomyNormalizer.buildOpenAiDecisionMergeRequest(
                                modelName = modelName,
                                candidates = batch,
                                ctx = ctx,
                                structuredInput = structuredOaiInput
                            ).toString()
                            Request.Builder()
                                .url(ClassificationEngine.resolveOpenAiDecisionsUrl(baseUrl))
                                .addHeader("Authorization", "Bearer $apiKey")
                                .addHeader("Content-Type", "application/json")
                                .post(payload.toRequestBody("application/json".toMediaType()))
                                .build()
                        }
                    }

                    val bodyStr = try {
                        executeCancellableRequest(callClient, buildDecisionRequest(useOpenAiStructuredInput), timeoutMs, "TaxonomyDecision")
                    } catch (batchErr: Exception) {
                        val bMsg = batchErr.message.orEmpty()
                        // 若 OAI Decisions 网关不接受结构化 input 数组（返回 400/422），自动回退纯字符串 input 重试本批
                        if (effectiveProvider == ApiProfile.PROVIDER_OPENAI_DECISIONS &&
                            useOpenAiStructuredInput &&
                            (bMsg.contains("API Error 400") || bMsg.contains("API Error 422"))
                        ) {
                            useOpenAiStructuredInput = false
                            executeCancellableRequest(callClient, buildDecisionRequest(false), timeoutMs, "TaxonomyDecisionFallback")
                        } else {
                            throw batchErr
                        }
                    }
                    aggregatedMerges.addAll(
                        TaxonomyNormalizer.parseDecisionMergeResponse(bodyStr, ctx, minConfidence = 0.76f)
                    )
                }
                AiTaxonomyJudgeResult(
                    merges = TaxonomyNormalizer.flattenAcyclicMerges(aggregatedMerges),
                    engineLabel = label,
                    evaluatedCandidates = candidates.size
                )
            } else {
                val prompt = TaxonomyNormalizer.buildLlmMergePrompt(frequencies, maxDepth = maxDepth)
                val validSources = frequencies.map { it.fullPath }.toSet()
                val textResponse = when (effectiveProvider) {
                    ApiProfile.PROVIDER_GEMINI -> {
                        val body = JSONObject().apply {
                            put("contents", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("parts", JSONArray().apply {
                                        put(JSONObject().apply { put("text", prompt) })
                                    })
                                })
                            })
                            put("generationConfig", JSONObject().apply {
                                put("response_mime_type", "application/json")
                            })
                        }
                        val req = Request.Builder()
                            .url(ClassificationEngine.resolveGeminiGenerateUrl(baseUrl, modelName))
                            .addHeader("x-goog-api-key", apiKey)
                            .addHeader("Content-Type", "application/json")
                            .post(body.toString().toRequestBody("application/json".toMediaType()))
                            .build()
                        val resp = JSONObject(executeCancellableRequest(callClient, req, timeoutMs, "TaxonomyGemini"))
                        val parts = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                        buildString {
                            if (parts != null) {
                                for (i in 0 until parts.length()) {
                                    val p = parts.getJSONObject(i)
                                    if (!p.optBoolean("thought", false)) append(p.optString("text"))
                                }
                            }
                        }
                    }
                    ApiProfile.PROVIDER_ANTHROPIC -> {
                        val body = JSONObject().apply {
                            put("model", modelName.ifBlank { ApiProfile.DEFAULT_ANTHROPIC_MODEL })
                            put("max_tokens", 2048)
                            put("messages", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("role", "user")
                                    put("content", prompt)
                                })
                            })
                        }
                        val req = Request.Builder()
                            .url(ClassificationEngine.resolveAnthropicMessagesUrl(baseUrl))
                            .addHeader("x-api-key", apiKey)
                            .addHeader("anthropic-version", "2023-06-01")
                            .addHeader("Content-Type", "application/json")
                            .post(body.toString().toRequestBody("application/json".toMediaType()))
                            .build()
                        val resp = JSONObject(executeCancellableRequest(callClient, req, timeoutMs, "TaxonomyClaude"))
                        val blocks = resp.optJSONArray("content")
                        buildString {
                            if (blocks != null) {
                                for (i in 0 until blocks.length()) {
                                    val b = blocks.getJSONObject(i)
                                    if (b.optString("type") == "text") append(b.optString("text"))
                                }
                            }
                        }
                    }
                    ApiProfile.PROVIDER_OPENAI_RESPONSES -> {
                        val body = JSONObject().apply {
                            put("model", modelName.ifBlank { ApiProfile.DEFAULT_OPENAI_RESPONSES_MODEL })
                            put("input", prompt)
                            put("text", JSONObject().apply {
                                put("format", JSONObject().apply {
                                    put("type", "json_schema")
                                    put("name", "taxonomy_merges")
                                    put("strict", true)
                                    put("schema", JSONObject(TaxonomyNormalizer.buildLlmMergeSchema().toString()))
                                })
                            })
                        }
                        val req = Request.Builder()
                            .url(ClassificationEngine.resolveOpenAiResponsesUrl(baseUrl))
                            .addHeader("Authorization", "Bearer $apiKey")
                            .addHeader("Content-Type", "application/json")
                            .post(body.toString().toRequestBody("application/json".toMediaType()))
                            .build()
                        val resp = JSONObject(executeCancellableRequest(callClient, req, timeoutMs, "TaxonomyResponses"))
                        resp.optString("output_text", "")
                    }
                    else -> {
                        val body = JSONObject().apply {
                            put("model", modelName.ifBlank { ApiProfile.DEFAULT_OPENAI_MODEL })
                            put("messages", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("role", "system")
                                    put("content", "你是相册文件夹分类规范化助手，仅输出严格 JSON。")
                                })
                                put(JSONObject().apply {
                                    put("role", "user")
                                    put("content", prompt)
                                })
                            })
                        }
                        val req = Request.Builder()
                            .url(ClassificationEngine.resolveOpenAiChatUrl(baseUrl))
                            .addHeader("Authorization", "Bearer $apiKey")
                            .addHeader("Content-Type", "application/json")
                            .post(body.toString().toRequestBody("application/json".toMediaType()))
                            .build()
                        val resp = JSONObject(executeCancellableRequest(callClient, req, timeoutMs, "TaxonomyOpenAI"))
                        val msgObj = resp.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                        if (msgObj != null) extractOpenAiMessageContent(msgObj) else ""
                    }
                }
                val parsed = TaxonomyNormalizer.parseLlmMergeResponse(textResponse, validSources)
                AiTaxonomyJudgeResult(
                    merges = parsed,
                    engineLabel = label,
                    evaluatedCandidates = frequencies.size.coerceAtMost(160)
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "AI 分类规范化可选步骤跳过: ${e.message}")
            val msg = e.message.orEmpty()
            // 若在 TypeSafe Jev 或 OpenAI Decisions 下填了 gemini-decision* 且端点报 404/405，自动回退 /v1beta/decisions
            if ((effectiveProvider == ApiProfile.PROVIDER_TYPESAFE_JEV || effectiveProvider == ApiProfile.PROVIDER_OPENAI_DECISIONS) &&
                modelName.lowercase().contains("gemini-decision") &&
                (msg.contains("API Error 404") || msg.contains("API Error 405"))
            ) {
                return@withContext normalizeTaxonomyWithAi(
                    provider = ApiProfile.PROVIDER_GEMINI_DECISIONS,
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    modelName = modelName,
                    frequencies = frequencies,
                    maxDepth = maxDepth,
                    timeoutSeconds = timeoutSeconds
                )
            }
            AiTaxonomyJudgeResult(
                merges = emptyList(),
                engineLabel = label,
                evaluatedCandidates = 0,
                errorMessage = msg.take(200).ifBlank { "AI 调用异常" }
            )
        }
    }

    data class GeneratedTagVocabulary(
        val categories: List<String>,
        val tags: List<String>,
        val summary: String = ""
    )

    private fun stripMarkdownJsonFence(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("```")) {
            val firstNewline = trimmed.indexOf('\n')
            val endFence = trimmed.lastIndexOf("```")
            if (firstNewline > 0 && endFence > firstNewline) {
                return trimmed.substring(firstNewline + 1, endFence).trim()
            }
        }
        val startObj = trimmed.indexOf('{')
        val endObj = trimmed.lastIndexOf('}')
        if (startObj >= 0 && endObj > startObj) {
            return trimmed.substring(startObj, endObj + 1)
        }
        return trimmed
    }

    private suspend fun callGenerativeTextLlmForJson(
        provider: String,
        baseUrl: String,
        apiKey: String,
        modelName: String,
        systemPrompt: String,
        userPrompt: String,
        timeoutSeconds: Int = 45,
        tag: String = "TextLlmJson"
    ): String {
        val effectiveProvider = ApiProfile.resolveEffectiveProvider(provider, modelName, baseUrl)
        if (ApiProfile.isLocalOfflineProvider(effectiveProvider) || ApiProfile.isDecisionProvider(effectiveProvider)) {
            throw IllegalStateException("请先在「大模型配置」中配置生成式 LLM 的 API Key 与模型")
        }
        if (apiKey.isBlank()) {
            throw IllegalStateException("请先在「大模型配置」中填写 API Key")
        }
        val callClient = client.newBuilder()
            .connectTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .build()
        val timeoutMs = timeoutSeconds * 1000L

        return when (effectiveProvider) {
            ApiProfile.PROVIDER_GEMINI -> {
                val body = JSONObject().apply {
                    put("system_instruction", JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", systemPrompt) })
                        })
                    })
                    put("contents", JSONArray().apply {
                        put(JSONObject().apply {
                            put("parts", JSONArray().apply {
                                put(JSONObject().apply { put("text", userPrompt) })
                            })
                        })
                    })
                    put("generationConfig", JSONObject().apply {
                        put("response_mime_type", "application/json")
                    })
                }
                val req = Request.Builder()
                    .url(ClassificationEngine.resolveGeminiGenerateUrl(baseUrl, modelName))
                    .addHeader("x-goog-api-key", apiKey)
                    .addHeader("Content-Type", "application/json")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                val resp = JSONObject(executeCancellableRequest(callClient, req, timeoutMs, "${tag}Gemini"))
                val parts = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                buildString {
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val p = parts.getJSONObject(i)
                            if (!p.optBoolean("thought", false)) append(p.optString("text"))
                        }
                    }
                }
            }
            ApiProfile.PROVIDER_ANTHROPIC -> {
                val body = JSONObject().apply {
                    put("model", modelName.ifBlank { ApiProfile.DEFAULT_ANTHROPIC_MODEL })
                    put("max_tokens", 2048)
                    put("system", systemPrompt)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", userPrompt)
                        })
                    })
                }
                val req = Request.Builder()
                    .url(ClassificationEngine.resolveAnthropicMessagesUrl(baseUrl))
                    .addHeader("x-api-key", apiKey)
                    .addHeader("anthropic-version", "2023-06-01")
                    .addHeader("Content-Type", "application/json")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                val resp = JSONObject(executeCancellableRequest(callClient, req, timeoutMs, "${tag}Claude"))
                val blocks = resp.optJSONArray("content")
                buildString {
                    if (blocks != null) {
                        for (i in 0 until blocks.length()) {
                            val b = blocks.getJSONObject(i)
                            if (b.optString("type") == "text") append(b.optString("text"))
                        }
                    }
                }
            }
            ApiProfile.PROVIDER_OPENAI_RESPONSES -> {
                val body = JSONObject().apply {
                    put("model", modelName.ifBlank { ApiProfile.DEFAULT_OPENAI_RESPONSES_MODEL })
                    put("instructions", systemPrompt)
                    put("input", userPrompt)
                }
                val req = Request.Builder()
                    .url(ClassificationEngine.resolveOpenAiResponsesUrl(baseUrl))
                    .addHeader("Authorization", "Bearer $apiKey")
                    .addHeader("Content-Type", "application/json")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                val resp = JSONObject(executeCancellableRequest(callClient, req, timeoutMs, "${tag}Responses"))
                val direct = resp.optString("output_text", "")
                if (direct.isNotBlank()) {
                    direct
                } else {
                    buildString {
                        val out = resp.optJSONArray("output")
                        if (out != null) {
                            for (i in 0 until out.length()) {
                                val parts = out.optJSONObject(i)?.optJSONArray("content") ?: continue
                                for (j in 0 until parts.length()) {
                                    append(parts.optJSONObject(j)?.optString("text", "").orEmpty())
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                val body = JSONObject().apply {
                    put("model", modelName.ifBlank { ApiProfile.DEFAULT_OPENAI_MODEL })
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", userPrompt)
                        })
                    })
                }
                val req = Request.Builder()
                    .url(ClassificationEngine.resolveOpenAiChatUrl(baseUrl))
                    .addHeader("Authorization", "Bearer $apiKey")
                    .addHeader("Content-Type", "application/json")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                val resp = JSONObject(executeCancellableRequest(callClient, req, timeoutMs, "${tag}OpenAI"))
                val msgObj = resp.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                if (msgObj != null) extractOpenAiMessageContent(msgObj) else ""
            }
        }
    }

    /**
     * 使用生成式 LLM 按用户一句话需求，自动设计并规范化中文主分类与高辨识度标签词表（供大模型 / 决策模型 / ONNX 共享）。
     */
    suspend fun generateTagVocabularyWithLlm(
        provider: String,
        baseUrl: String,
        apiKey: String,
        modelName: String,
        requirement: String,
        currentCategories: List<String> = emptyList(),
        currentTags: List<String> = emptyList(),
        timeoutSeconds: Int = 45
    ): Result<GeneratedTagVocabulary> = withContext(Dispatchers.IO) {
        try {
            val sysPrompt = """
                你是相册视觉标签体系架构师。请根据用户的相册特点和整理目标，输出一套规范、简短、零重叠、适合中文搜索和视觉分类模型的词表。
                仅输出严格 JSON，格式如下：
                {
                  "categories": ["分类1", "分类2", ...],
                  "tags": ["标签1", "标签2", ...],
                  "summary": "一句话说明设计思路"
                }
                规则：
                1. categories：6~12 个简短中文主分类（2~6 个汉字，如：二次元、人像、风景、梗图、截图、食物、宠物、游戏、壁纸、设计素材），不要包含“其他”。
                2. tags：16~24 个简短、肉眼直观可判断的中文视觉标签（2~6 个汉字，如：单人、多人、黑丝、白毛、校园、古风、夜景、像素风、文字聊天、表情包、横屏壁纸、萌宠），适合同时给决策模型、大模型与 ONNX 标签体系复用。
                3. 避免英文、避免空泛词（如“好看”“图片”），去重。
            """.trimIndent()
            val userPrompt = buildString {
                appendLine("用户相册整理需求：${requirement.trim().ifBlank { "通用手机与二次元/日常混合相册整理，清晰易搜" }}")
                if (currentCategories.isNotEmpty()) {
                    appendLine("当前已有分类参考：${currentCategories.joinToString("、")}")
                }
                if (currentTags.isNotEmpty()) {
                    appendLine("当前已有标签参考：${currentTags.take(64).joinToString("、")}")
                }
                append("请直接返回 JSON。")
            }
            val raw = callGenerativeTextLlmForJson(
                provider = provider,
                baseUrl = baseUrl,
                apiKey = apiKey,
                modelName = modelName,
                systemPrompt = sysPrompt,
                userPrompt = userPrompt,
                timeoutSeconds = timeoutSeconds,
                tag = "VocabGen"
            )
            val json = JSONObject(stripMarkdownJsonFence(raw))
            val categories = mutableListOf<String>()
            val catArr = json.optJSONArray("categories")
            if (catArr != null) {
                for (i in 0 until catArr.length()) {
                    val v = catArr.optString(i).trim()
                    if (v.isNotBlank() && v != "其他" && !categories.contains(v)) categories.add(v)
                }
            }
            val tags = mutableListOf<String>()
            val tagArr = json.optJSONArray("tags")
            if (tagArr != null) {
                for (i in 0 until tagArr.length()) {
                    val v = tagArr.optString(i).trim()
                    if (v.isNotBlank() && !tags.contains(v)) tags.add(v)
                }
            }
            if (categories.isEmpty() && tags.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("模型未返回有效分类或标签，请重试"))
            }
            Result.success(
                GeneratedTagVocabulary(
                    categories = categories.take(12),
                    tags = tags.take(128),
                    summary = json.optString("summary", "").trim()
                )
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 使用生成式 LLM 将一批英文/Danbooru/ONNX 标签批量翻译并润色为自然简洁的中文相册标签。
     * 返回 Map<原始英文标签, 中文标签>；若是纯噪声元标签（如 absurdres / commentary_request / no humans 等）可映射为空串表示丢弃。
     */
    suspend fun translateTagsToChineseWithLlm(
        provider: String,
        baseUrl: String,
        apiKey: String,
        modelName: String,
        rawEnglishTags: List<String>,
        timeoutSeconds: Int = 50
    ): Result<Map<String, String>> = withContext(Dispatchers.IO) {
        if (rawEnglishTags.isEmpty()) return@withContext Result.success(emptyMap())
        try {
            val sysPrompt = """
                你是 Danbooru/ONNX 图像标签中文化专家。请将输入的英文图像标签逐一翻译并规范化为简洁自然的中文相册标签（2~6个字，例如 "long hair" -> "长发", "blue eyes" -> "蓝瞳", "genshin impact" -> "原神", "scenery" -> "风景"）。
                规则：
                1. 仅输出严格 JSON 对象，格式：{"translations": {"原英文标签": "中文标签"}}，键必须与输入完全一致。
                2. 对于纯元信息/无搜索价值的负向噪声标签（如 "no humans", "solo", "highres", "absurdres", "commentary request", "english text", "1girl", "multiple boys", "simple background" 等），请翻译成自然中文或对纯噪声（如 highres / absurdres / commentary / no humans）直接输出空字符串 "" 表示清理。
                3. 角色名与作品名请优先使用中文圈通用译名（如 "kochiya sanae" -> "东风谷早苗", "hatsune miku" -> "初音未来"）。
            """.trimIndent()
            val inputArr = JSONArray().apply { rawEnglishTags.forEach { put(it) } }
            val userPrompt = "请将以下 ${rawEnglishTags.size} 个英文标签翻译为规范中文标签 JSON：\n$inputArr"
            val raw = callGenerativeTextLlmForJson(
                provider = provider,
                baseUrl = baseUrl,
                apiKey = apiKey,
                modelName = modelName,
                systemPrompt = sysPrompt,
                userPrompt = userPrompt,
                timeoutSeconds = timeoutSeconds,
                tag = "TagTranslate"
            )
            val root = JSONObject(stripMarkdownJsonFence(raw))
            val obj = root.optJSONObject("translations") ?: root
            val result = linkedMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "").trim()
                if (k.isNotBlank()) {
                    result[k] = v
                }
            }
            Result.success(result)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

