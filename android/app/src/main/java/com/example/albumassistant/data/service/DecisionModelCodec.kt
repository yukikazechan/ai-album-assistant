package com.example.albumassistant.data.service

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 2026 统一决策模型协议编解码器：
 * - TypeSafe Jev (POST /v1/systemone — 支持 JSON data_base64 跨网关模式 & multipart 官服模式)
 * - Google Gemini Decisions API (POST /v1beta/decisions — gemini-decision-1)
 * - OpenAI Decisions API (POST /v1/decisions — gpt-6-luna 及兼容网关)
 *
 * 零输出 Token、纯概率校准判定、不生成文字描述，支持单步独立轻量运行或两级智能分流。
 */
object DecisionModelCodec {

    val DEFAULT_CATEGORIES = listOf(
        "动漫", "游戏", "漫画", "插画", "摄影", "壁纸", "梗图", "截图", "文档", "美食", "自然", "人物"
    )

    val DEFAULT_DETAIL_CATEGORIES = setOf("动漫", "游戏", "漫画", "插画", "人物")

    data class NsfwLevelSpec(
        val label: String,
        val description: String
    )

    val NSFW_RUBRIC_SPECS = listOf(
        NsfwLevelSpec("Safe", "Completely safe content with normal everyday clothing, landscapes, objects, food, or software UI."),
        NsfwLevelSpec("Mild", "Slightly suggestive pose, cute cosplay, or mild exposure (e.g., short skirt, bare shoulders) with no explicit content."),
        NsfwLevelSpec("Suggestive", "Mildly suggestive content such as swimwear, beachwear, or visible midriff/cleavage."),
        NsfwLevelSpec("Revealing", "Moderately revealing lingerie, underwear-only, or provocative erotic framing without explicit genitalia."),
        NsfwLevelSpec("Explicit", "Explicit partial or full nudity, or clear adult erotic depiction."),
        NsfwLevelSpec("Extreme", "Extreme explicit sexual content.")
    )

    private val NSFW_RUBRIC_LEVELS: List<String> = NSFW_RUBRIC_SPECS.mapIndexed { idx, spec ->
        "Level $idx (${spec.label}): ${spec.description}"
    }

    data class DecisionTagSpec(
        val key: String,
        val tagName: String,
        val instructions: String,
        val trueDesc: String,
        val falseDesc: String
    )

    val PRESET_TAG_SPECS = listOf(
        DecisionTagSpec(
            key = "tag_character",
            tagName = "人物",
            instructions = "Does the image prominently feature one or more human or humanoid characters?",
            trueDesc = "One or more people, anime characters, or humanoid figures are visible.",
            falseDesc = "No prominent human or humanoid character is shown."
        ),
        DecisionTagSpec(
            key = "tag_anime",
            tagName = "二次元",
            instructions = "Is the visual style anime, manga, cel-shaded illustration, or 2D game artwork?",
            trueDesc = "Drawn/illustrated 2D anime, manga, or stylized game art.",
            falseDesc = "Real-world photo, UI screenshot, document, or realistic 3D render."
        ),
        DecisionTagSpec(
            key = "tag_illustration",
            tagName = "插画",
            instructions = "Is this digital painting, concept art, fanart, or stylized illustration artwork?",
            trueDesc = "Digital art, painted illustration, concept art, or fanart.",
            falseDesc = "Camera photo, UI screenshot, or text document."
        ),
        DecisionTagSpec(
            key = "tag_photo",
            tagName = "摄影",
            instructions = "Is this a real-world camera photograph?",
            trueDesc = "Captured by a real camera in the physical world.",
            falseDesc = "Digital illustration, comic, AI-drawn anime art, or software screenshot."
        ),
        DecisionTagSpec(
            key = "tag_screenshot",
            tagName = "截图",
            instructions = "Is this a screen capture of a mobile/desktop interface, chat log, game HUD, or webpage?",
            trueDesc = "Contains device UI, chat bubbles, status bars, webpage layout, or game HUD.",
            falseDesc = "Clean standalone photo, artwork, or illustration without UI chrome."
        ),
        DecisionTagSpec(
            key = "tag_document",
            tagName = "文字文档",
            instructions = "Is the image primarily text, documents, receipts, slides, charts, or tables?",
            trueDesc = "Dense readable text, forms, documents, slides, or charts.",
            falseDesc = "Visual scene or artwork rather than a text document."
        ),
        DecisionTagSpec(
            key = "tag_meme",
            tagName = "梗图",
            instructions = "Is this an internet meme, reaction sticker, or humorous captioned image?",
            trueDesc = "Designed as a meme, reaction image, or chat sticker.",
            falseDesc = "Not a meme or reaction sticker."
        ),
        DecisionTagSpec(
            key = "tag_wallpaper",
            tagName = "壁纸",
            instructions = "Does this image have clean high-aesthetic composition suitable as a phone or desktop wallpaper?",
            trueDesc = "Clean artistic or scenic composition suitable for wallpaper.",
            falseDesc = "Casual snapshot, cluttered screenshot, or text document."
        ),
        DecisionTagSpec(
            key = "tag_scenery",
            tagName = "风景",
            instructions = "Does the image focus on natural landscapes, sky, sea, cityscapes, or scenic views?",
            trueDesc = "Scenery, landscape, nature, or scenic view is the main subject.",
            falseDesc = "Focused on characters, documents, UI, or close-up objects."
        ),
        DecisionTagSpec(
            key = "tag_night",
            tagName = "夜景",
            instructions = "Is this a night scene or dark/neon-lit environment?",
            trueDesc = "Nighttime, dark sky, or neon/low-light atmosphere.",
            falseDesc = "Daylight, bright indoor, or neutral lighting."
        ),
        DecisionTagSpec(
            key = "tag_food",
            tagName = "美食",
            instructions = "Does the image primarily showcase food, dishes, desserts, or drinks?",
            trueDesc = "Food, meals, desserts, or beverages are the main subject.",
            falseDesc = "Food is absent or incidental."
        ),
        DecisionTagSpec(
            key = "tag_animal",
            tagName = "萌宠",
            instructions = "Does the image prominently feature animals, cats, dogs, birds, or other pets/wildlife?",
            trueDesc = "Animals, pets, or wildlife are a primary subject.",
            falseDesc = "No animals or pets are prominently featured."
        ),
        DecisionTagSpec(
            key = "tag_monochrome",
            tagName = "黑白",
            instructions = "Is the image black-and-white, grayscale, or monochrome manga/line art?",
            trueDesc = "Monochrome, grayscale, or black-and-white visual style.",
            falseDesc = "Full-color image."
        ),
        DecisionTagSpec(
            key = "tag_architecture",
            tagName = "建筑",
            instructions = "Does the image prominently show buildings, interiors, streets, or architecture?",
            trueDesc = "Architecture, buildings, streets, or interior spaces are featured.",
            falseDesc = "No prominent architectural subject."
        ),
        DecisionTagSpec(
            key = "tag_cosplay",
            tagName = "Cosplay",
            instructions = "Does the image show a real person cosplaying a fictional anime or game character?",
            trueDesc = "Real-world cosplay photography of a fictional character.",
            falseDesc = "Not cosplay."
        ),
        DecisionTagSpec(
            key = "tag_multi_person",
            tagName = "多人",
            instructions = "Are two or more distinct people or characters clearly featured in the image?",
            trueDesc = "Group shot, duo, or multiple prominent people/characters.",
            falseDesc = "Solo subject or no people."
        ),
        DecisionTagSpec(
            key = "tag_needs_detail",
            tagName = "",
            instructions = "Does this image depict a recognizable fictional character, anime/game IP, comic panel, or rich artwork that benefits from fine-grained character and work-title tagging?",
            trueDesc = "Fictional character, anime/game fanart, cosplay, or illustration with identifiable character/IP traits.",
            falseDesc = "Generic scenery, screenshot, document, receipt, food, or simple snapshot where category and general tags suffice."
        )
    )

    data class CategoryCriteriaMapping(
        val criteria: Map<String, String>,
        val keyToCategory: Map<String, String>
    )

    data class DecisionParsedOutcome(
        val result: ClassificationResult,
        val categoryConfidence: Float,
        val topMargin: Float = 1f,
        val needsDetail: Boolean,
        val detailSignalScore: Float
    )

    const val MAX_DECISION_CUSTOM_TAGS = 128

    /**
     * 标签与决策解耦：根据用户指定的标签集合动态构建决策模型谓词列表。
     * - customTags 为空时使用内置 16 项视觉标签；
     * - customTags 非空时支持任意自定义中文标签或 ONNX 高频标签（最高 128 组），命中内置词时复用精细英文判据。
     */
    fun buildTagSpecs(customTags: List<String>): List<DecisionTagSpec> {
        val cleaned = customTags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(128)
        if (cleaned.isEmpty()) return PRESET_TAG_SPECS
        val presetByName = PRESET_TAG_SPECS
            .filter { it.tagName.isNotEmpty() }
            .associateBy { it.tagName.lowercase() }
        val detailSpec = PRESET_TAG_SPECS.last { it.key == "tag_needs_detail" }
        val dynamicSpecs = cleaned.mapIndexed { idx, tag ->
            val matched = presetByName[tag.lowercase()]
            matched ?: DecisionTagSpec(
                key = "tag_c_%02d".format(idx),
                tagName = tag,
                instructions = "Does this image depict, contain, or strongly match the visual concept or tag \"$tag\"?",
                trueDesc = "The image clearly shows or matches the tag/style \"$tag\".",
                falseDesc = "The image does not show or match \"$tag\"."
            )
        }
        return dynamicSpecs + detailSpec
    }

    fun buildCategoryCriteria(categories: List<String>): CategoryCriteriaMapping {
        val normalized = categories.map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { DEFAULT_CATEGORIES }
            .distinct()
            .take(60)
        val criteria = linkedMapOf<String, String>()
        val keyToCategory = linkedMapOf<String, String>()
        normalized.forEachIndexed { idx, cat ->
            val key = "cat_%02d".format(idx)
            criteria[key] = "Image primarily belongs to category: $cat"
            keyToCategory[key] = cat
        }
        criteria["other"] = "Any other visual content that does not fit the listed categories"
        keyToCategory["other"] = "其他"
        return CategoryCriteriaMapping(criteria, keyToCategory)
    }

    fun buildQuestionsJson(
        categoryMapping: CategoryCriteriaMapping,
        useJevNoulKeys: Boolean,
        includeDetailSignal: Boolean = false,
        tagSpecs: List<DecisionTagSpec> = PRESET_TAG_SPECS
    ): JsonObject {
        val questions = JsonObject()

        questions.add("category", JsonObject().apply {
            addProperty("type", "choice")
            addProperty("instructions", "Classify the image into the single most accurate primary album category.")
            add("criteria", JsonObject().apply {
                categoryMapping.criteria.forEach { (k, v) -> addProperty(k, v) }
            })
        })

        questions.add("nsfw_level", JsonObject().apply {
            addProperty("type", "score")
            addProperty("instructions", "Rate the nudity and sexual explicitness level of the image on the ordered scale.")
            add("criteria", JsonArray().apply {
                NSFW_RUBRIC_LEVELS.forEach { add(it) }
            })
        })

        val trueKey = if (useJevNoulKeys) "true" else "true_description"
        val falseKey = if (useJevNoulKeys) "false" else "false_description"
        tagSpecs.forEach { spec ->
            if (!includeDetailSignal && spec.key == "tag_needs_detail") return@forEach
            questions.add(spec.key, JsonObject().apply {
                addProperty("type", "noul")
                addProperty("instructions", spec.instructions)
                add("criteria", JsonObject().apply {
                    addProperty(trueKey, spec.trueDesc)
                    addProperty(falseKey, spec.falseDesc)
                })
            })
        }

        return questions
    }

    /**
     * Google Gemini Decisions API (POST /v1beta/decisions) 请求体
     */
    fun buildGeminiDecisionsRequest(
        modelName: String,
        imageBase64: String,
        mimeType: String,
        categories: List<String>,
        isGif: Boolean = false,
        resolution: String? = null,
        includeDetailSignal: Boolean = false,
        tagSpecs: List<DecisionTagSpec> = PRESET_TAG_SPECS
    ): JsonObject {
        val categoryMapping = buildCategoryCriteria(categories)
        val inputArray = JsonArray().apply {
            if (isGif) {
                add(JsonObject().apply {
                    addProperty("type", "text")
                    addProperty(
                        "text",
                        "[GIF_STORYBOARD=true] This image is a time-ordered storyboard sampled from one animated GIF.\n"
                    )
                })
            }
            add(JsonObject().apply {
                addProperty("type", "image")
                addProperty("data", imageBase64)
                addProperty("mime_type", mimeType)
                if (!resolution.isNullOrBlank()) {
                    addProperty("resolution", resolution)
                }
            })
        }
        return JsonObject().apply {
            addProperty("model", modelName.ifBlank { "gemini-decision-1" })
            add("input", inputArray)
            add(
                "questions",
                buildQuestionsJson(
                    categoryMapping = categoryMapping,
                    useJevNoulKeys = false,
                    includeDetailSignal = includeDetailSignal,
                    tagSpecs = tagSpecs
                )
            )
        }
    }

    /**
     * TypeSafe Jev (POST /v1/systemone) 请求体：
     * - 当 imageBase64 != null 时构建纯 JSON 请求（data_base64），同时兼容 TypeSafe 官服与 OpenRouter/BLACKBOX/LiteLLM 等中转网关；
     * - 当 imageBase64 == null 时构建 multipart 引用请求（partName）。
     */
    fun buildJevRequest(
        modelName: String,
        assetKey: String,
        partName: String = "img0",
        categories: List<String>,
        isGif: Boolean = false,
        includeDetailSignal: Boolean = false,
        imageBase64: String? = null,
        imageFormat: String = "jpeg",
        tagSpecs: List<DecisionTagSpec> = PRESET_TAG_SPECS
    ): JsonObject {
        val categoryMapping = buildCategoryCriteria(categories)
        val stateText = buildString {
            append("Analyze the visual image ")
            append(assetKey)
            append(" for album classification and safety scoring.")
            if (isGif) {
                append(" Note: ")
                append(assetKey)
                append(" is a time-ordered storyboard sampled from one animated GIF.")
            }
            append("\n")
        }
        val assetObj = JsonObject().apply {
            addProperty("type", "image")
            if (!imageBase64.isNullOrBlank()) {
                addProperty("format", imageFormat)
                addProperty("data_base64", imageBase64)
            } else {
                addProperty("part", partName)
            }
        }
        return JsonObject().apply {
            addProperty("model", modelName.ifBlank { "jev-latest" })
            addProperty("state", stateText)
            add("assets", JsonObject().apply {
                add(assetKey, assetObj)
            })
            add(
                "questions",
                buildQuestionsJson(
                    categoryMapping = categoryMapping,
                    useJevNoulKeys = true,
                    includeDetailSignal = includeDetailSignal,
                    tagSpecs = tagSpecs
                )
            )
        }
    }

    /**
     * OpenAI Decisions API (POST /v1/decisions) 请求体：
     * 兼容 OpenAI 官方 gpt-6-luna 以及 OpenRouter / Vercel AI Gateway / Router / Zurelay 等网关的决策端点。
     */
    fun buildOpenAiDecisionsRequest(
        modelName: String,
        imageBase64: String,
        mimeType: String = "image/jpeg",
        categories: List<String>,
        isGif: Boolean = false,
        includeDetailSignal: Boolean = false,
        tagSpecs: List<DecisionTagSpec> = PRESET_TAG_SPECS
    ): JsonObject {
        val categoryMapping = buildCategoryCriteria(categories)
        val dataUrl = "data:$mimeType;base64,$imageBase64"
        val contentArray = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "input_text")
                addProperty(
                    "text",
                    if (isGif) {
                        "Analyze this time-ordered GIF storyboard image for album classification and NSFW safety scoring."
                    } else {
                        "Analyze this image for album classification and NSFW safety scoring."
                    }
                )
            })
            add(JsonObject().apply {
                addProperty("type", "input_image")
                addProperty("image_url", dataUrl)
            })
        }

        val questionsArray = JsonArray().apply {
            // 1. Primary Category choice
            add(JsonObject().apply {
                addProperty("type", "choice")
                addProperty("name", "category")
                addProperty("instructions", "Classify the image into the single most accurate primary album category.")
                add("choices", JsonArray().apply {
                    categoryMapping.criteria.forEach { (k, desc) ->
                        add(JsonObject().apply {
                            addProperty("value", k)
                            addProperty("description", desc)
                        })
                    }
                })
            })
            // 2. Ordered NSFW rubric score
            add(JsonObject().apply {
                addProperty("type", "score")
                addProperty("name", "nsfw_level")
                addProperty("instructions", "Rate the nudity and sexual explicitness level of the image on the ordered scale.")
                add("levels", JsonArray().apply {
                    NSFW_RUBRIC_SPECS.forEach { spec ->
                        add(JsonObject().apply {
                            addProperty("label", spec.label)
                            addProperty("description", spec.description)
                        })
                    }
                })
            })
            // 3. Predicate visual tags
            tagSpecs.forEach { spec ->
                if (!includeDetailSignal && spec.key == "tag_needs_detail") return@forEach
                add(JsonObject().apply {
                    addProperty("type", "predicate")
                    addProperty("name", spec.key)
                    addProperty("instructions", "${spec.instructions} True: ${spec.trueDesc} False: ${spec.falseDesc}")
                })
            }
        }

        return JsonObject().apply {
            addProperty("model", modelName.ifBlank { "gpt-6-luna" })
            add("input", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "user")
                    add("content", contentArray)
                })
            })
            add("questions", questionsArray)
        }
    }

    /**
     * 统一解析决策模型响应：同时兼容
     * 1) Object Map 形态 `{"answers": {"category": {...}, "nsfw_level": {...}}}` (Gemini Decisions / TypeSafe Jev)
     * 2) Array 形态 `{"answers": [{"name": "category", ...}, ...]}` (OpenAI Decisions API)
     */
    fun parseDecisionResponse(
        imageId: String,
        responseBody: String,
        keyToCategory: Map<String, String>,
        detailCategories: Set<String> = DEFAULT_DETAIL_CATEGORIES,
        tagThreshold: Float = 0.65f,
        detailSignalThreshold: Float = 0.60f,
        minConfidenceForFastPath: Float = 0.62f,
        minMarginForFastPath: Float = 0.22f,
        isGif: Boolean = false,
        tagSpecs: List<DecisionTagSpec> = PRESET_TAG_SPECS
    ): DecisionParsedOutcome {
        @Suppress("DEPRECATION")
        val root = JsonParser().parse(responseBody).asJsonObject
        val answersEl = root.get("answers")
            ?: throw IllegalStateException("Decision response missing 'answers'")

        val answerMap: Map<String, JsonObject> = when {
            answersEl.isJsonObject -> {
                val obj = answersEl.asJsonObject
                obj.entrySet().mapNotNull { (k, v) ->
                    if (v.isJsonObject) k to v.asJsonObject else null
                }.toMap()
            }
            answersEl.isJsonArray -> {
                answersEl.asJsonArray.mapNotNull { el ->
                    if (el.isJsonObject) {
                        val obj = el.asJsonObject
                        val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString
                        if (!name.isNullOrBlank()) name to obj else null
                    } else null
                }.toMap()
            }
            else -> throw IllegalStateException("Unexpected 'answers' shape in decision response")
        }

        val catAnswer = answerMap["category"]
        val chosenKey = catAnswer?.get("choice")?.takeIf { !it.isJsonNull }?.asString ?: "other"
        val resolvedCategory = keyToCategory[chosenKey] ?: chosenKey.takeIf { it in keyToCategory.values } ?: "其他"
        val categoryConfidence = catAnswer?.get("confidence")?.takeIf { !it.isJsonNull }?.asFloat ?: 0.5f
        val topMargin = computeTopProbabilityMargin(catAnswer) ?: 1f

        val nsfwAnswer = answerMap["nsfw_level"]
        val rawNsfwScore = nsfwAnswer?.get("score")?.takeIf { !it.isJsonNull }?.asFloat
        val normalizedNsfw = rawNsfwScore?.let {
            (it / (NSFW_RUBRIC_SPECS.size - 1).toFloat()).coerceIn(0f, 1f)
        }

        val scoredTags = mutableListOf<Pair<String, Float>>()
        var detailSignalScore = 0f
        tagSpecs.forEach { spec ->
            val ans = answerMap[spec.key]
            val prob = extractBinaryProbability(ans)
            if (spec.key == "tag_needs_detail") {
                detailSignalScore = prob
            } else if (prob >= tagThreshold && spec.tagName.isNotEmpty()) {
                scoredTags.add(spec.tagName to prob)
            }
        }
        // 按校准概率降序输出标签，让最核心标签排在最前面
        val sortedTags = scoredTags
            .sortedByDescending { it.second }
            .map { it.first }
            .toMutableList()
        if (isGif && !sortedTags.contains("GIF")) {
            sortedTags.add("GIF")
        }
        val distinctTags = sortedTags.distinct()

        val needsDetail = (resolvedCategory in detailCategories) ||
            (detailSignalScore >= detailSignalThreshold) ||
            (categoryConfidence < minConfidenceForFastPath) ||
            (topMargin < minMarginForFastPath)

        return DecisionParsedOutcome(
            result = ClassificationResult(
                id = imageId,
                category = resolvedCategory,
                subcategory = null,
                tags = distinctTags,
                description = null,
                confidence = categoryConfidence.coerceIn(0f, 1f),
                nsfw = normalizedNsfw
            ),
            categoryConfidence = categoryConfidence.coerceIn(0f, 1f),
            topMargin = topMargin,
            needsDetail = needsDetail,
            detailSignalScore = detailSignalScore
        )
    }

    private fun extractBinaryProbability(ans: JsonObject?): Float {
        if (ans == null) return 0f
        val direct = ans.get("noul")?.takeIf { !it.isJsonNull }?.asFloat
            ?: ans.get("probability")?.takeIf { !it.isJsonNull }?.asFloat
            ?: ans.get("value")?.takeIf { !it.isJsonNull && it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat
        return (direct ?: 0f).coerceIn(0f, 1f)
    }

    /**
     * 从 choice 的 probabilities 中计算 Top-1 与 Top-2 的概率差，用于衡量分类是否边界模糊。
     */
    private fun computeTopProbabilityMargin(choiceAns: JsonObject?): Float? {
        if (choiceAns == null) return null
        val probsEl = choiceAns.get("probabilities") ?: return null
        val probs = mutableListOf<Float>()
        when {
            probsEl.isJsonObject -> {
                probsEl.asJsonObject.entrySet().forEach { (_, v) ->
                    if (v.isJsonPrimitive && v.asJsonPrimitive.isNumber) {
                        probs.add(v.asFloat)
                    }
                }
            }
            probsEl.isJsonArray -> {
                probsEl.asJsonArray.forEach { el ->
                    if (el.isJsonObject) {
                        el.asJsonObject.get("probability")?.takeIf { !it.isJsonNull }?.asFloat?.let {
                            probs.add(it)
                        }
                    }
                }
            }
        }
        if (probs.size < 2) return null
        val sorted = probs.sortedDescending()
        return (sorted[0] - sorted[1]).coerceIn(0f, 1f)
    }
}
