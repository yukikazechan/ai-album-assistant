package com.example.albumassistant.data.service

import com.example.albumassistant.data.model.ApiProfile
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 2026 现代结构化分类判定与协议引擎（纯 JVM 实现，便于完整单元测试）：
 * 1. Schema-First 结构化输出定义（OpenAI json_schema / Responses API / Gemini response_schema / Anthropic Tool Schema）
 * 2. 思维链清理与多形态 JSON 解析器（兼容 {"items":[...]}、{"results":[...]}、[...]、单对象）
 * 3. 确定性分类规范化器（同义词归一、子分类去重与深度裁剪、标签清洗、分数收敛）
 * 4. 端点 URL 智能规范化（防止重复拼接 /v1 或终点路径）
 */
object ClassificationEngine {

    private val THINK_BLOCK_REGEX = Regex("(?is)<think>.*?</think>")
    private val CODE_FENCE_START_REGEX = Regex("^```(?:json|JSON)?\\s*")
    private val CODE_FENCE_END_REGEX = Regex("\\s*```$")
    private val ILLEGAL_PATH_CHARS = Regex("[\\\\:*?\"<>|]")

    /**
     * 主分类英文/常见别名到中文标准分类的确定性映射（用户已有同名自定义主类时优先保留用户主类）
     */
    private val CATEGORY_SYNONYMS: Map<String, String> = mapOf(
        "anime" to "动漫",
        "animation" to "动漫",
        "二次元" to "动漫",
        "动画" to "动漫",
        "番剧" to "动漫",
        "game" to "游戏",
        "gaming" to "游戏",
        "video game" to "游戏",
        "手游" to "游戏",
        "manga" to "漫画",
        "comic" to "漫画",
        "comics" to "漫画",
        "条漫" to "漫画",
        "illustration" to "插画",
        "artwork" to "插画",
        "fanart" to "插画",
        "digital art" to "插画",
        "原画" to "插画",
        "同人" to "插画",
        "同人图" to "插画",
        "photo" to "摄影",
        "photography" to "摄影",
        "photograph" to "摄影",
        "照片" to "摄影",
        "实拍" to "摄影",
        "wallpaper" to "壁纸",
        "background" to "壁纸",
        "meme" to "梗图",
        "sticker" to "梗图",
        "reaction" to "梗图",
        "表情包" to "梗图",
        "斗图" to "梗图",
        "screenshot" to "截图",
        "screen capture" to "截图",
        "ui" to "截图",
        "截屏" to "截图",
        "document" to "文档",
        "text" to "文档",
        "note" to "文档",
        "receipt" to "文档",
        "文字" to "文档",
        "资料" to "文档",
        "food" to "美食",
        "meal" to "美食",
        "drink" to "美食",
        "dessert" to "美食",
        "食物" to "美食",
        "nature" to "自然",
        "landscape" to "自然",
        "scenery" to "自然",
        "风景" to "自然",
        "portrait" to "人物",
        "person" to "人物",
        "people" to "人物",
        "human" to "人物",
        "cosplay" to "人物",
        "人像" to "人物",
        "other" to "其他",
        "misc" to "其他",
        "unknown" to "其他"
    )

    // ==================== Schema Builders ====================

    /**
     * 标准 JSON Schema（符合 OpenAI Structured Outputs strict: true 规范）
     */
    fun buildStrictClassificationJsonSchema(): JsonObject {
        val itemProps = JsonObject().apply {
            add("id", JsonObject().apply {
                addProperty("type", "string")
                addProperty("description", "Exact image identifier from the [Image N, id: ...] label.")
            })
            add("category", JsonObject().apply {
                addProperty("type", "string")
                addProperty("description", "Single primary album category.")
            })
            add("subcategory", JsonObject().apply {
                addProperty("type", "string")
                addProperty("description", "Slash-separated hierarchical subcategory path without repeating category, or empty string.")
            })
            add("tags", JsonObject().apply {
                addProperty("type", "array")
                add("items", JsonObject().apply { addProperty("type", "string") })
                addProperty("description", "5-10 concise searchable tags (multilingual when helpful).")
            })
            add("description", JsonObject().apply {
                addProperty("type", "string")
                addProperty("description", "Concise single-sentence visual description.")
            })
            add("nsfw", JsonObject().apply {
                addProperty("type", "number")
                addProperty("description", "Calibrated NSFW score from 0.00 (safe) to 1.00 (explicit).")
            })
            add("confidence", JsonObject().apply {
                addProperty("type", "number")
                addProperty("description", "Classification confidence from 0.00 to 1.00.")
            })
        }

        val itemSchema = JsonObject().apply {
            addProperty("type", "object")
            add("properties", itemProps)
            add("required", JsonArray().apply {
                add("id")
                add("category")
                add("subcategory")
                add("tags")
                add("description")
                add("nsfw")
                add("confidence")
            })
            addProperty("additionalProperties", false)
        }

        return JsonObject().apply {
            addProperty("type", "object")
            add("properties", JsonObject().apply {
                add("items", JsonObject().apply {
                    addProperty("type", "array")
                    add("items", itemSchema)
                })
            })
            add("required", JsonArray().apply { add("items") })
            addProperty("additionalProperties", false)
        }
    }

    /**
     * OpenAI Chat Completions `response_format` (Structured Outputs)
     */
    fun buildOpenAiChatResponseFormat(): JsonObject {
        return JsonObject().apply {
            addProperty("type", "json_schema")
            add("json_schema", JsonObject().apply {
                addProperty("name", "album_classification_batch")
                addProperty("strict", true)
                add("schema", buildStrictClassificationJsonSchema())
            })
        }
    }

    /**
     * OpenAI Responses API `text.format` (Structured Outputs)
     */
    fun buildOpenAiResponsesTextFormat(): JsonObject {
        return JsonObject().apply {
            addProperty("type", "json_schema")
            addProperty("name", "album_classification_batch")
            addProperty("strict", true)
            add("schema", buildStrictClassificationJsonSchema())
        }
    }

    /**
     * Google Gemini Native `generationConfig.response_schema`
     */
    fun buildGeminiResponseSchema(): JsonObject {
        val itemSchema = JsonObject().apply {
            addProperty("type", "OBJECT")
            add("properties", JsonObject().apply {
                add("id", JsonObject().apply { addProperty("type", "STRING") })
                add("category", JsonObject().apply { addProperty("type", "STRING") })
                add("subcategory", JsonObject().apply { addProperty("type", "STRING") })
                add("tags", JsonObject().apply {
                    addProperty("type", "ARRAY")
                    add("items", JsonObject().apply { addProperty("type", "STRING") })
                })
                add("description", JsonObject().apply { addProperty("type", "STRING") })
                add("nsfw", JsonObject().apply { addProperty("type", "NUMBER") })
                add("confidence", JsonObject().apply { addProperty("type", "NUMBER") })
            })
            add("required", JsonArray().apply {
                add("id")
                add("category")
                add("subcategory")
                add("tags")
                add("description")
                add("nsfw")
                add("confidence")
            })
        }
        return JsonObject().apply {
            addProperty("type", "OBJECT")
            add("properties", JsonObject().apply {
                add("items", JsonObject().apply {
                    addProperty("type", "ARRAY")
                    add("items", itemSchema)
                })
            })
            add("required", JsonArray().apply { add("items") })
        }
    }

    /**
     * Anthropic Claude Forced Tool Schema
     */
    fun buildAnthropicToolDefinition(): JsonObject {
        return JsonObject().apply {
            addProperty("name", "submit_classifications")
            addProperty("description", "Submit the structured album classification results for all provided images.")
            add("input_schema", buildStrictClassificationJsonSchema())
        }
    }

    // ==================== URL Normalization ====================

    fun resolveOpenAiChatUrl(baseUrl: String): String {
        val clean = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_OPENAI_BASE_URL }.trimEnd('/')
        return when {
            clean.endsWith("/chat/completions") -> clean
            clean.endsWith("/responses") -> clean.removeSuffix("/responses") + "/chat/completions"
            clean.endsWith("/v1") || clean.endsWith("/v1beta") || clean.contains("/v1/") -> "$clean/chat/completions"
            else -> "$clean/chat/completions"
        }
    }

    fun resolveOpenAiResponsesUrl(baseUrl: String): String {
        val clean = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_OPENAI_BASE_URL }.trimEnd('/')
        return when {
            clean.endsWith("/responses") -> clean
            clean.endsWith("/chat/completions") -> clean.removeSuffix("/chat/completions") + "/responses"
            else -> "$clean/responses"
        }
    }

    fun resolveOpenAiDecisionsUrl(baseUrl: String): String {
        val clean = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_OPENAI_BASE_URL }.trimEnd('/')
            .removeSuffix("/chat/completions")
            .removeSuffix("/responses")
            .trimEnd('/')
        return when {
            clean.endsWith("/decisions") -> clean
            clean.endsWith("/systemone") -> clean.removeSuffix("/systemone") + "/decisions"
            clean.endsWith("/v1") || clean.endsWith("/alpha") -> "$clean/decisions"
            else -> "$clean/v1/decisions"
        }
    }

    fun resolveJevUrl(baseUrl: String): String {
        val clean = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_JEV_BASE_URL }.trimEnd('/')
            .removeSuffix("/chat/completions")
            .removeSuffix("/responses")
            .trimEnd('/')
        return when {
            clean.endsWith("/systemone") -> clean
            clean.endsWith("/v1") -> "$clean/systemone"
            else -> "$clean/v1/systemone"
        }
    }

    fun resolveGeminiGenerateUrl(baseUrl: String, modelName: String): String {
        val effectiveModel = modelName.trim().ifEmpty { ApiProfile.DEFAULT_GEMINI_MODEL }.removePrefix("models/")
        val clean = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_GEMINI_BASE_URL }.trimEnd('/')
        return if (clean.endsWith("/v1beta") || clean.endsWith("/v1")) {
            "$clean/models/$effectiveModel:generateContent"
        } else {
            "$clean/v1beta/models/$effectiveModel:generateContent"
        }
    }

    fun resolveGeminiDecisionsUrl(baseUrl: String): String {
        val clean = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_GEMINI_BASE_URL }.trimEnd('/')
            .removeSuffix("/chat/completions")
            .removeSuffix("/responses")
            .removeSuffix("/systemone")
            .trimEnd('/')
        return when {
            clean.endsWith("/v1beta/decisions") -> clean
            clean.endsWith("/v1/decisions") -> clean.removeSuffix("/v1/decisions") + "/v1beta/decisions"
            clean.endsWith("/decisions") -> clean
            clean.endsWith("/v1beta") -> "$clean/decisions"
            clean.endsWith("/v1") -> clean.removeSuffix("/v1") + "/v1beta/decisions"
            else -> "$clean/v1beta/decisions"
        }
    }

    fun resolveAnthropicMessagesUrl(baseUrl: String): String {
        val clean = baseUrl.trim().ifEmpty { ApiProfile.DEFAULT_ANTHROPIC_BASE_URL }.trimEnd('/')
        return when {
            clean.endsWith("/messages") -> clean
            clean.endsWith("/v1") -> "$clean/messages"
            else -> "$clean/v1/messages"
        }
    }

    // ==================== Response Parsing ====================

    /**
     * 解析生成式模型的结构化输出（兼容 {"items":[...]}、{"results":[...]}、[...]、单对象及带 <think> 的推理模型响应）
     */
    fun parseStructuredResponse(
        content: String,
        imageIds: List<String>,
        existingCategories: List<String> = emptyList(),
        subcategoryDepth: Int = 1
    ): List<ClassificationResult> {
        return try {
            val cleaned = stripReasoningAndFences(content)
            val itemsArray = extractItemsArray(cleaned)
                ?: throw IllegalStateException("No JSON classification array/object found")

            val shortIdMap = mutableMapOf<String, String>()
            imageIds.forEachIndexed { index, id ->
                val shortId = "${id.take(8).uppercase()}_${String.format("%03d", index)}"
                shortIdMap[id] = id
                shortIdMap[shortId] = id
                shortIdMap[shortId.lowercase()] = id
                shortIdMap[id.take(8).uppercase()] = id
            }

            val results = mutableListOf<ClassificationResult>()
            val assignedIds = mutableSetOf<String>()

            for (i in 0 until itemsArray.size()) {
                val el = itemsArray[i]
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                val rawId = obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

                var originalId = shortIdMap[rawId]
                    ?: shortIdMap[rawId.uppercase()]
                    ?: shortIdMap[rawId.lowercase()]

                if (originalId == null && rawId.contains("_")) {
                    val idx = rawId.substringAfterLast('_').toIntOrNull()
                    if (idx != null && idx in imageIds.indices) {
                        originalId = imageIds[idx]
                    }
                }
                // 如果返回项数量与请求完全一致且该位置尚未分配，按顺序安全对齐
                if (originalId == null && itemsArray.size() == imageIds.size && i in imageIds.indices && imageIds[i] !in assignedIds) {
                    originalId = imageIds[i]
                }
                if (originalId == null && imageIds.size == 1 && imageIds[0] !in assignedIds) {
                    originalId = imageIds[0]
                }

                val resolvedId = originalId ?: rawId.ifBlank { "unknown_$i" }
                assignedIds.add(resolvedId)

                val rawTags = mutableListOf<String>()
                val tagsEl = obj.get("tags")
                when {
                    tagsEl != null && tagsEl.isJsonArray -> {
                        tagsEl.asJsonArray.forEach { t ->
                            if (t.isJsonPrimitive) rawTags.add(t.asString)
                        }
                    }
                    tagsEl != null && tagsEl.isJsonPrimitive -> {
                        rawTags.addAll(tagsEl.asString.split(",", "，", "、"))
                    }
                }

                val nsfwValue = parseNullableFloat(obj.get("nsfw"))
                val confidenceValue = parseNullableFloat(obj.get("confidence")) ?: 0.85f
                val rawCategory = obj.get("category")?.takeIf { !it.isJsonNull }?.asString
                val rawSubcategory = obj.get("subcategory")?.takeIf { !it.isJsonNull }?.asString
                val rawDescription = obj.get("description")?.takeIf { !it.isJsonNull }?.asString
                val rawError = obj.get("error")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }

                val normalized = normalizeResult(
                    result = ClassificationResult(
                        id = resolvedId,
                        category = rawCategory,
                        subcategory = rawSubcategory,
                        tags = rawTags,
                        description = rawDescription,
                        confidence = confidenceValue,
                        nsfw = nsfwValue,
                        error = rawError
                    ),
                    existingCategories = existingCategories,
                    subcategoryDepth = subcategoryDepth
                )
                results.add(normalized)
            }

            val foundIds = results.map { it.id }.toSet()
            for (id in imageIds) {
                if (id !in foundIds) {
                    results.add(
                        ClassificationResult(
                            id = id,
                            category = null,
                            subcategory = null,
                            tags = emptyList(),
                            description = null,
                            confidence = 0f,
                            nsfw = null,
                            error = "No result for this image (AI skipped it)"
                        )
                    )
                }
            }
            results
        } catch (e: Exception) {
            imageIds.map { id ->
                ClassificationResult(
                    id = id,
                    category = null,
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = null,
                    error = "JSON parse failed: ${e.message}"
                )
            }
        }
    }

    fun stripReasoningAndFences(raw: String): String {
        var text = THINK_BLOCK_REGEX.replace(raw, "").trim()
        text = CODE_FENCE_START_REGEX.replace(text, "")
        text = CODE_FENCE_END_REGEX.replace(text, "")
        return text.trim()
    }

    private fun extractItemsArray(cleaned: String): JsonArray? {
        val parsed = runCatching {
            @Suppress("DEPRECATION")
            JsonParser().parse(cleaned)
        }.getOrNull() ?: run {
            // 回退：提取最外层 JSON 对象或数组
            val objStart = cleaned.indexOf('{')
            val objEnd = cleaned.lastIndexOf('}')
            val arrStart = cleaned.indexOf('[')
            val arrEnd = cleaned.lastIndexOf(']')
            val candidate = when {
                arrStart >= 0 && arrEnd > arrStart && (objStart < 0 || arrStart < objStart) ->
                    cleaned.substring(arrStart, arrEnd + 1)
                objStart >= 0 && objEnd > objStart ->
                    cleaned.substring(objStart, objEnd + 1)
                else -> null
            }
            candidate?.let {
                runCatching {
                    @Suppress("DEPRECATION")
                    JsonParser().parse(it)
                }.getOrNull()
            }
        } ?: return null

        return unwrapToArray(parsed)
    }

    private fun unwrapToArray(el: JsonElement): JsonArray? {
        return when {
            el.isJsonArray -> el.asJsonArray
            el.isJsonObject -> {
                val obj = el.asJsonObject
                val wrapperKeys = listOf("items", "results", "classifications", "images", "data")
                for (key in wrapperKeys) {
                    val child = obj.get(key)
                    if (child != null && child.isJsonArray) {
                        return child.asJsonArray
                    }
                }
                // 单张图片结果对象
                if (obj.has("category") || obj.has("id") || obj.has("tags")) {
                    JsonArray().apply { add(obj) }
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private fun parseNullableFloat(el: JsonElement?): Float? {
        if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
        val prim = el.asJsonPrimitive
        return when {
            prim.isBoolean -> if (prim.asBoolean) 1.0f else 0.0f
            prim.isNumber -> prim.asFloat
            prim.isString -> prim.asString.trim().toFloatOrNull()
            else -> null
        }
    }

    // ==================== Deterministic Normalization ====================

    fun normalizeResult(
        result: ClassificationResult,
        existingCategories: List<String> = emptyList(),
        subcategoryDepth: Int = 1
    ): ClassificationResult {
        if (result.error != null) return result

        val canonicalCategory = normalizeCategory(result.category, existingCategories)
        val canonicalSubcategory = normalizeSubcategory(canonicalCategory, result.subcategory, subcategoryDepth)

        val seenTagKeys = mutableSetOf<String>()
        val cleanedTags = mutableListOf<String>()
        result.tags.forEach { raw ->
            val t = raw.trim().removePrefix("#").trim()
            if (t.isNotEmpty() && t.length <= 40) {
                val key = t.lowercase()
                if (seenTagKeys.add(key)) {
                    cleanedTags.add(t)
                }
            }
        }

        val cleanedDesc = result.description
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

        return result.copy(
            category = canonicalCategory,
            subcategory = canonicalSubcategory,
            tags = cleanedTags.take(16),
            description = cleanedDesc,
            confidence = result.confidence.coerceIn(0f, 1f),
            nsfw = result.nsfw?.coerceIn(0f, 1f)
        )
    }

    fun normalizeCategory(raw: String?, existingCategories: List<String> = emptyList()): String? {
        val trimmed = raw?.trim()?.replace(ILLEGAL_PATH_CHARS, "")?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        // 若与用户已有主分类精确匹配（忽略大小写），优先保留已有主分类
        val existingMatch = existingCategories.firstOrNull { it.trim().equals(trimmed, ignoreCase = true) }
        if (existingMatch != null) return existingMatch.trim()

        val mapped = CATEGORY_SYNONYMS[trimmed.lowercase()] ?: trimmed
        val existingMappedMatch = existingCategories.firstOrNull { it.trim().equals(mapped, ignoreCase = true) }
        return existingMappedMatch?.trim() ?: mapped
    }

    fun normalizeSubcategory(category: String?, rawSubcategory: String?, subcategoryDepth: Int): String? {
        val childDepth = (subcategoryDepth - 1).coerceAtLeast(0)
        if (childDepth <= 0) return null
        val raw = rawSubcategory?.trim().orEmpty()
        if (raw.isEmpty() || raw.equals("null", ignoreCase = true) || raw.equals("none", ignoreCase = true)) {
            return null
        }
        val catNorm = category?.trim()?.lowercase().orEmpty()
        val parts = raw.split("/", "\\", ">", "｜", "|")
            .map { ILLEGAL_PATH_CHARS.replace(it, "").trim() }
            .filter { it.isNotEmpty() }
            .dropWhile { catNorm.isNotEmpty() && it.lowercase() == catNorm }
            .distinctBy { it.lowercase() }
            .take(childDepth)
        return parts.joinToString("/").takeIf { it.isNotBlank() }
    }
}
