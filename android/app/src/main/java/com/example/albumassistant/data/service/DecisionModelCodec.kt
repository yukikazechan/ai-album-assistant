package com.example.albumassistant.data.service

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 2026 统一决策模型协议编解码器：
 * - Google Gemini Decisions API (POST /v1beta/decisions — gemini-decision-2 / gemini-decision-1，0 输出 Token、120~170ms、单次前向支持最高 1000 组并行问题)
 * - TypeSafe Jev (POST /v1/systemone — 支持 JSON data_base64 跨网关模式 & multipart 官服模式)
 * - OpenAI Decisions API (POST /v1/decisions — gpt-6-luna 及兼容网关)
 *
 * 除基础分类/标签/6 档 NSFW 外，还完整发挥决策模型原生 `choice` / `score` / `noul` 能力：
 * - 单次前向零额外输出成本叠加「美学画质评分 (aesthetic_quality)」与「废片清理信号 (cleanup_candidate)」
 * - 决策工坊专用协议：智能选大片/挑壁纸 (`CURATE_BEST`)、智能找废片 (`FIND_CLUTTER`)、自定义自然语言零训练极速筛图 (`CUSTOM_FILTER`)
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

    val AESTHETIC_RUBRIC_SPECS = listOf(
        NsfwLevelSpec("Poor", "Severely blurry, accidental pocket shot, unreadable dark frame, or unusable clutter."),
        NsfwLevelSpec("Casual", "Ordinary casual snapshot, plain UI screenshot, or unremarkable everyday photo."),
        NsfwLevelSpec("Good", "Clear, properly exposed photo or decent artwork with clean subject."),
        NsfwLevelSpec("Great", "High visual appeal, crisp focus, pleasing lighting, framing, or strong artistic quality."),
        NsfwLevelSpec("Masterpiece", "Outstanding hero-worthy shot or gorgeous artwork suitable as a showcase highlight or wallpaper.")
    )

    private val AESTHETIC_RUBRIC_LEVELS: List<String> = AESTHETIC_RUBRIC_SPECS.mapIndexed { idx, spec ->
        "Level $idx (${spec.label}): ${spec.description}"
    }

    enum class StudioMode(val key: String) {
        CURATE_BEST("curate_best"),
        FIND_CLUTTER("find_clutter"),
        CUSTOM_FILTER("custom_filter")
    }

    data class StudioParsedOutcome(
        val imageId: String,
        val primaryScore: Float, // 0..1 排序主分（选大片=综合出片分；找废片=废片清理概率；自定义筛图=规则匹配度）
        val aestheticScore: Float,
        val matchedBadges: List<String>,
        val assignedBucket: String? = null,
        val bucketConfidence: Float = 0f,
        val ruleScores: Map<String, Float> = emptyMap(),
        val error: String? = null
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
        val detailSignalScore: Float,
        val aestheticScore: Float? = null,
        val cleanupScore: Float = 0f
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
        tagSpecs: List<DecisionTagSpec> = PRESET_TAG_SPECS,
        includeCurationSignals: Boolean = true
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
        if (includeCurationSignals) {
            questions.add("aesthetic_quality", JsonObject().apply {
                addProperty("type", "score")
                addProperty("instructions", "Rate the overall visual sharpness, composition, lighting, and aesthetic value of this album image.")
                add("criteria", JsonArray().apply {
                    AESTHETIC_RUBRIC_LEVELS.forEach { add(it) }
                })
            })
            questions.add("cleanup_candidate", JsonObject().apply {
                addProperty("type", "noul")
                addProperty("instructions", "Is this a low-value clutter image (severe motion blur, accidental shot, expired QR/verification code, or temporary throwaway screenshot) suitable to suggest for cleanup?")
                add("criteria", JsonObject().apply {
                    addProperty(trueKey, "Low-value clutter, blurry failed shot, accidental capture, or throwaway temporary screenshot.")
                    addProperty(falseKey, "Meaningful photo, artwork, useful reference document, or collectible image worth keeping.")
                })
            })
        }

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
     * Google Gemini Decisions API (POST /v1beta/decisions) 请求体（默认 gemini-decision-2）
     */
    fun buildGeminiDecisionsRequest(
        modelName: String,
        imageBase64: String,
        mimeType: String,
        categories: List<String>,
        isGif: Boolean = false,
        resolution: String? = null,
        includeDetailSignal: Boolean = false,
        tagSpecs: List<DecisionTagSpec> = PRESET_TAG_SPECS,
        includeCurationSignals: Boolean = true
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
            addProperty("model", modelName.ifBlank { "gemini-decision-2" })
            add("input", inputArray)
            add(
                "questions",
                buildQuestionsJson(
                    categoryMapping = categoryMapping,
                    useJevNoulKeys = false,
                    includeDetailSignal = includeDetailSignal,
                    tagSpecs = tagSpecs,
                    includeCurationSignals = includeCurationSignals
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

        val aestheticAnswer = answerMap["aesthetic_quality"]
        val rawAestheticScore = aestheticAnswer?.get("score")?.takeIf { !it.isJsonNull }?.asFloat
        val normalizedAesthetic = rawAestheticScore?.let {
            (it / (AESTHETIC_RUBRIC_SPECS.size - 1).toFloat()).coerceIn(0f, 1f)
        }
        val cleanupScore = extractBinaryProbability(answerMap["cleanup_candidate"])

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
        if (normalizedAesthetic != null && normalizedAesthetic >= 0.80f && !sortedTags.contains("精选大片")) {
            sortedTags.add("精选大片")
        }
        if (cleanupScore >= 0.72f && !sortedTags.contains("建议清理")) {
            sortedTags.add("建议清理")
        }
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
            detailSignalScore = detailSignalScore,
            aestheticScore = normalizedAesthetic,
            cleanupScore = cleanupScore
        )
    }

    /**
     * 决策工坊专用请求构建器（充分释放 Gemini Decision 2 / Jev / OpenAI Decisions 零输出 Token 并行评分与多路分桶能力）：
     * - [StudioMode.CURATE_BEST]：5 维出片评估（美学画质 + 清晰度 + 光影构图 + 壁纸适配 + 精彩瞬间）
     * - [StudioMode.FIND_CLUTTER]：5 维废片检测（模糊抖动 + 误拍黑屏 + 临时截图/验证码 + 曝光失衡 + 画质低分）
     * - [StudioMode.CUSTOM_FILTER]：用户自定义 1~8 条自然语言筛选规则（noul）+ 可选多路自定义分桶（choice）
     */
    fun buildStudioDecisionRequest(
        provider: String,
        modelName: String,
        imageBase64: String,
        mimeType: String = "image/jpeg",
        mode: StudioMode,
        customRules: List<String> = emptyList(),
        customBuckets: List<String> = emptyList()
    ): Pair<JsonObject, Map<String, String>> {
        val cleanRules = customRules.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8)
        val cleanBuckets = customBuckets.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(12)
        val bucketKeyMap = linkedMapOf<String, String>()
        val isOpenAi = provider == com.example.albumassistant.data.model.ApiProfile.PROVIDER_OPENAI_DECISIONS
        val isJev = provider == com.example.albumassistant.data.model.ApiProfile.PROVIDER_TYPESAFE_JEV
        val trueKey = if (isJev) "true" else "true_description"
        val falseKey = if (isJev) "false" else "false_description"

        val questionsObj = JsonObject()
        val questionsArr = JsonArray()

        fun addScoreQuestion(name: String, instructions: String, levels: List<NsfwLevelSpec>) {
            if (isOpenAi) {
                questionsArr.add(JsonObject().apply {
                    addProperty("type", "score")
                    addProperty("name", name)
                    addProperty("instructions", instructions)
                    add("levels", JsonArray().apply {
                        levels.forEach { spec ->
                            add(JsonObject().apply {
                                addProperty("label", spec.label)
                                addProperty("description", spec.description)
                            })
                        }
                    })
                })
            } else {
                questionsObj.add(name, JsonObject().apply {
                    addProperty("type", "score")
                    addProperty("instructions", instructions)
                    add("criteria", JsonArray().apply {
                        levels.forEachIndexed { idx, spec ->
                            add("Level $idx (${spec.label}): ${spec.description}")
                        }
                    })
                })
            }
        }

        fun addNoulQuestion(name: String, instructions: String, trueDesc: String, falseDesc: String) {
            if (isOpenAi) {
                questionsArr.add(JsonObject().apply {
                    addProperty("type", "predicate")
                    addProperty("name", name)
                    addProperty("instructions", "$instructions True: $trueDesc False: $falseDesc")
                })
            } else {
                questionsObj.add(name, JsonObject().apply {
                    addProperty("type", "noul")
                    addProperty("instructions", instructions)
                    add("criteria", JsonObject().apply {
                        addProperty(trueKey, trueDesc)
                        addProperty(falseKey, falseDesc)
                    })
                })
            }
        }

        fun addChoiceQuestion(name: String, instructions: String, options: Map<String, String>) {
            if (isOpenAi) {
                questionsArr.add(JsonObject().apply {
                    addProperty("type", "choice")
                    addProperty("name", name)
                    addProperty("instructions", instructions)
                    add("choices", JsonArray().apply {
                        options.forEach { (k, desc) ->
                            add(JsonObject().apply {
                                addProperty("value", k)
                                addProperty("description", desc)
                            })
                        }
                    })
                })
            } else {
                questionsObj.add(name, JsonObject().apply {
                    addProperty("type", "choice")
                    addProperty("instructions", instructions)
                    add("criteria", JsonObject().apply {
                        options.forEach { (k, desc) -> addProperty(k, desc) }
                    })
                })
            }
        }

        when (mode) {
            StudioMode.CURATE_BEST -> {
                addScoreQuestion(
                    "aesthetic_quality",
                    "Rate the overall artistic beauty, composition, and visual appeal of this image.",
                    AESTHETIC_RUBRIC_SPECS
                )
                addNoulQuestion(
                    "sharp_focus",
                    "Is the main subject in crisp, sharp focus with clean image detail?",
                    "Sharp focus, crisp details, minimal motion blur or compression artifacts.",
                    "Blurry, out of focus, heavy motion blur, or very low resolution."
                )
                addNoulQuestion(
                    "great_lighting",
                    "Does the image feature attractive lighting, pleasing colors, and balanced framing?",
                    "Pleasing lighting, rich color harmony, and well-balanced composition.",
                    "Flat, dull, harsh, or poorly framed."
                )
                addNoulQuestion(
                    "wallpaper_worthy",
                    "Is this clean and visually striking enough to use as a phone or desktop wallpaper?",
                    "Clean aesthetic framing without distracting UI clutter, great as wallpaper.",
                    "Casual snapshot, text screenshot, or unsuitable for wallpaper."
                )
                addNoulQuestion(
                    "memorable_highlight",
                    "Does this image look like a standout highlight shot worth favoriting or sharing?",
                    "Memorable, expressive, or standout highlight worth keeping as a favorite.",
                    "Routine, plain, or redundant shot."
                )
            }

            StudioMode.FIND_CLUTTER -> {
                addScoreQuestion(
                    "aesthetic_quality",
                    "Rate the overall visual quality and usefulness of this image.",
                    AESTHETIC_RUBRIC_SPECS
                )
                addNoulQuestion(
                    "clutter_blurry",
                    "Is this image severely blurry, shaky, or out of focus?",
                    "Noticeably blurry, motion-shaken, or failed focus.",
                    "Reasonably sharp and readable."
                )
                addNoulQuestion(
                    "clutter_accidental",
                    "Does this look like an accidental camera shot (pocket, floor, ceiling, finger covering lens, nearly blank frame)?",
                    "Accidental capture or unusable empty/obstructed frame.",
                    "Intentional photograph, artwork, or screenshot."
                )
                addNoulQuestion(
                    "clutter_temp_screenshot",
                    "Is this a short-lived temporary screenshot (verification code, delivery tracking, expired QR code, transient settings/popup)?",
                    "Temporary utility screenshot or expired code with little long-term value.",
                    "Valuable memory, artwork, or important document to keep."
                )
                addNoulQuestion(
                    "clutter_bad_exposure",
                    "Is the photo severely overexposed, pitch-dark, or visually ruined by glare/obstruction?",
                    "Severely dark, washed out, or ruined lighting.",
                    "Acceptable or intentional lighting."
                )
            }

            StudioMode.CUSTOM_FILTER -> {
                addScoreQuestion(
                    "aesthetic_quality",
                    "Rate the overall visual quality of this image.",
                    AESTHETIC_RUBRIC_SPECS
                )
                val effectiveRules = cleanRules.ifEmpty { listOf("画面清晰美观、值得收藏的精选图片") }
                effectiveRules.forEachIndexed { idx, rule ->
                    addNoulQuestion(
                        name = "rule_%02d".format(idx),
                        instructions = "Does this image clearly satisfy the user criterion: \"$rule\"?",
                        trueDesc = "The image clearly matches or fulfills: $rule",
                        falseDesc = "The image does not match: $rule"
                    )
                }
                if (cleanBuckets.size >= 2) {
                    val criteria = linkedMapOf<String, String>()
                    cleanBuckets.forEachIndexed { idx, b ->
                        val key = "bucket_%02d".format(idx)
                        criteria[key] = "Best belongs to user bucket: $b"
                        bucketKeyMap[key] = b
                    }
                    addChoiceQuestion(
                        name = "custom_bucket",
                        instructions = "Assign this image to the single best matching user-defined bucket.",
                        options = criteria
                    )
                }
            }
        }

        val payload = when {
            isOpenAi -> JsonObject().apply {
                addProperty("model", modelName.ifBlank { com.example.albumassistant.data.model.ApiProfile.DEFAULT_OPENAI_DECISIONS_MODEL })
                add("input", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("role", "user")
                        add("content", JsonArray().apply {
                            add(JsonObject().apply {
                                addProperty("type", "input_text")
                                addProperty("text", "Evaluate this gallery image strictly against each decision question.")
                            })
                            add(JsonObject().apply {
                                addProperty("type", "input_image")
                                addProperty("image_url", "data:$mimeType;base64,$imageBase64")
                            })
                        })
                    })
                })
                add("questions", questionsArr)
            }
            isJev -> JsonObject().apply {
                addProperty("model", modelName.ifBlank { com.example.albumassistant.data.model.ApiProfile.DEFAULT_JEV_MODEL })
                addProperty("state", "Evaluate gallery image asset_img0 against each decision question.\n")
                add("assets", JsonObject().apply {
                    add("asset_img0", JsonObject().apply {
                        addProperty("type", "image")
                        addProperty("format", "jpeg")
                        addProperty("data_base64", imageBase64)
                    })
                })
                add("questions", questionsObj)
            }
            else -> JsonObject().apply {
                addProperty("model", modelName.ifBlank { com.example.albumassistant.data.model.ApiProfile.DEFAULT_GEMINI_DECISIONS_MODEL })
                add("input", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("type", "image")
                        addProperty("data", imageBase64)
                        addProperty("mime_type", mimeType)
                    })
                })
                add("questions", questionsObj)
            }
        }
        return payload to bucketKeyMap
    }

    fun parseStudioDecisionResponse(
        imageId: String,
        responseBody: String,
        mode: StudioMode,
        customRules: List<String> = emptyList(),
        bucketKeyMap: Map<String, String> = emptyMap()
    ): StudioParsedOutcome {
        @Suppress("DEPRECATION")
        val root = JsonParser().parse(responseBody).asJsonObject
        val answersEl = root.get("answers")
            ?: throw IllegalStateException("Decision response missing 'answers'")
        val answerMap: Map<String, JsonObject> = when {
            answersEl.isJsonObject -> answersEl.asJsonObject.entrySet().mapNotNull { (k, v) ->
                if (v.isJsonObject) k to v.asJsonObject else null
            }.toMap()
            answersEl.isJsonArray -> answersEl.asJsonArray.mapNotNull { el ->
                if (el.isJsonObject) {
                    val obj = el.asJsonObject
                    val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString
                    if (!name.isNullOrBlank()) name to obj else null
                } else null
            }.toMap()
            else -> emptyMap()
        }

        val rawAesthetic = answerMap["aesthetic_quality"]?.get("score")?.takeIf { !it.isJsonNull }?.asFloat ?: 2f
        val aesthetic = (rawAesthetic / (AESTHETIC_RUBRIC_SPECS.size - 1).toFloat()).coerceIn(0f, 1f)
        val badges = mutableListOf<String>()

        return when (mode) {
            StudioMode.CURATE_BEST -> {
                val sharp = extractBinaryProbability(answerMap["sharp_focus"])
                val light = extractBinaryProbability(answerMap["great_lighting"])
                val wall = extractBinaryProbability(answerMap["wallpaper_worthy"])
                val highlight = extractBinaryProbability(answerMap["memorable_highlight"])
                val score = (aesthetic * 0.42f + sharp * 0.16f + light * 0.16f + wall * 0.12f + highlight * 0.14f).coerceIn(0f, 1f)
                if (aesthetic >= 0.78f) badges.add("精选大片")
                if (wall >= 0.65f) badges.add("绝美壁纸")
                if (light >= 0.68f) badges.add("光影构图佳")
                if (sharp >= 0.72f) badges.add("画质锐利")
                if (highlight >= 0.68f) badges.add("值得收藏")
                StudioParsedOutcome(
                    imageId = imageId,
                    primaryScore = score,
                    aestheticScore = aesthetic,
                    matchedBadges = badges.distinct()
                )
            }

            StudioMode.FIND_CLUTTER -> {
                val blurry = extractBinaryProbability(answerMap["clutter_blurry"])
                val accidental = extractBinaryProbability(answerMap["clutter_accidental"])
                val tempShot = extractBinaryProbability(answerMap["clutter_temp_screenshot"])
                val badExp = extractBinaryProbability(answerMap["clutter_bad_exposure"])
                val maxClutterSignal = maxOf(blurry, accidental, tempShot, badExp)
                val lowQualityPenalty = (1f - aesthetic).coerceIn(0f, 1f)
                val clutterScore = (maxClutterSignal * 0.72f + lowQualityPenalty * 0.28f).coerceIn(0f, 1f)
                if (blurry >= 0.58f) badges.add("模糊虚焦")
                if (accidental >= 0.58f) badges.add("误拍废片")
                if (tempShot >= 0.58f) badges.add("临时截图")
                if (badExp >= 0.58f) badges.add("曝光不佳")
                if (badges.isEmpty() && lowQualityPenalty >= 0.65f) badges.add("画质偏低")
                StudioParsedOutcome(
                    imageId = imageId,
                    primaryScore = clutterScore,
                    aestheticScore = aesthetic,
                    matchedBadges = badges.distinct()
                )
            }

            StudioMode.CUSTOM_FILTER -> {
                val effectiveRules = customRules.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8)
                    .ifEmpty { listOf("画面清晰美观、值得收藏的精选图片") }
                val ruleScores = linkedMapOf<String, Float>()
                var sum = 0f
                effectiveRules.forEachIndexed { idx, rule ->
                    val prob = extractBinaryProbability(answerMap["rule_%02d".format(idx)])
                    ruleScores[rule] = prob
                    sum += prob
                    if (prob >= 0.55f) {
                        badges.add(rule.take(12))
                    }
                }
                val matchAvg = if (effectiveRules.isNotEmpty()) (sum / effectiveRules.size).coerceIn(0f, 1f) else 0f
                val bucketAns = answerMap["custom_bucket"]
                val chosenKey = bucketAns?.get("choice")?.takeIf { !it.isJsonNull }?.asString
                val assignedBucket = chosenKey?.let { bucketKeyMap[it] ?: it }
                val bucketConf = bucketAns?.get("confidence")?.takeIf { !it.isJsonNull }?.asFloat ?: 0f
                StudioParsedOutcome(
                    imageId = imageId,
                    primaryScore = matchAvg,
                    aestheticScore = aesthetic,
                    matchedBadges = badges.distinct(),
                    assignedBucket = assignedBucket,
                    bucketConfidence = bucketConf.coerceIn(0f, 1f),
                    ruleScores = ruleScores
                )
            }
        }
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
