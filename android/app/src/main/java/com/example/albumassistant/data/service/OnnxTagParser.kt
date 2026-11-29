package com.example.albumassistant.data.service

import com.google.gson.JsonParser
import kotlin.math.exp

/**
 * 纯 JVM 开源 ONNX 图像标签模型（WD14 / Camie Tagger v2 / PixAI Tagger v1.0 / 通用分类器）
 * 标签表解析器与输出张量后处理器。
 */
object OnnxTagParser {

    const val CAT_GENERAL = 0
    const val CAT_ARTIST = 1
    const val CAT_COPYRIGHT = 3
    const val CAT_CHARACTER = 4
    const val CAT_META = 5
    const val CAT_RATING = 9

    data class OnnxTagEntry(
        val index: Int,
        val name: String,
        val category: Int = CAT_GENERAL
    )

    data class OnnxParsedPrediction(
        val result: ClassificationResult,
        val needsCloudRefinement: Boolean,
        val topScore: Float,
        val detectedCharacters: List<String> = emptyList(),
        val detectedCopyrights: List<String> = emptyList()
    )

    /**
     * 自动识别并解析外部 ONNX 模型附带的标签表：
     * - WD14 / SmilingWolf / PixAI: `selected_tags.csv` (`tag_id,name,category,count`)
     * - Camie v2 / PixAI: `metadata.json` / `tags.json`
     * - 通用分类器: `labels.txt`（每行一个标签）
     */
    fun parseLabelFile(fileName: String, content: String): List<OnnxTagEntry> {
        val lower = fileName.lowercase()
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return emptyList()

        return when {
            lower.endsWith(".json") || trimmed.startsWith("{") || trimmed.startsWith("[") ->
                parseJsonLabels(trimmed)
            lower.endsWith(".csv") || trimmed.lineSequence().firstOrNull()?.contains(",") == true ->
                parseCsvLabels(trimmed)
            else -> parseLineLabels(trimmed)
        }
    }

    private fun parseCsvLabels(content: String): List<OnnxTagEntry> {
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return emptyList()

        val firstCols = splitCsvLine(lines.first()).map { it.lowercase().trim() }
        val hasHeader = firstCols.any { it == "name" || it == "tag_id" || it == "category" || it == "tag" }
        val nameCol = if (hasHeader) {
            firstCols.indexOfFirst { it == "name" || it == "tag" || it == "label" }.takeIf { it >= 0 } ?: 1
        } else {
            if (firstCols.size >= 2) 1 else 0
        }
        val catCol = if (hasHeader) {
            firstCols.indexOfFirst { it == "category" || it == "cat" || it == "type" }
        } else {
            if (firstCols.size >= 3) 2 else -1
        }

        val startIdx = if (hasHeader) 1 else 0
        val entries = mutableListOf<OnnxTagEntry>()
        var sequentialIdx = 0
        for (i in startIdx until lines.size) {
            val cols = splitCsvLine(lines[i])
            if (cols.isEmpty() || nameCol >= cols.size) continue
            val rawName = cols[nameCol].trim()
            if (rawName.isEmpty()) continue
            val cat = if (catCol in cols.indices) {
                parseCategoryCode(cols[catCol].trim())
            } else {
                inferCategoryFromTagName(rawName)
            }
            entries.add(OnnxTagEntry(index = sequentialIdx++, name = rawName, category = cat))
        }
        return entries
    }

    private fun parseJsonLabels(content: String): List<OnnxTagEntry> {
        @Suppress("DEPRECATION")
        val root = runCatching { JsonParser().parse(content) }.getOrNull() ?: return emptyList()
        if (root.isJsonArray) {
            val entries = mutableListOf<OnnxTagEntry>()
            root.asJsonArray.forEachIndexed { idx, el ->
                when {
                    el.isJsonPrimitive -> {
                        val name = el.asString.trim()
                        if (name.isNotEmpty()) {
                            entries.add(OnnxTagEntry(idx, name, inferCategoryFromTagName(name)))
                        }
                    }
                    el.isJsonObject -> {
                        val obj = el.asJsonObject
                        val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString
                            ?: obj.get("tag")?.takeIf { !it.isJsonNull }?.asString
                            ?: ""
                        if (name.isNotBlank()) {
                            val catStr = obj.get("category")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            entries.add(OnnxTagEntry(idx, name.trim(), parseCategoryCode(catStr)))
                        }
                    }
                }
            }
            return entries
        }

        if (root.isJsonObject) {
            val obj = root.asJsonObject
            // Camie v2 格式：{"idx_to_tag": {"0": "1girl", ...}, "tag_to_category": {"1girl": "general", ...}}
            val idxToTag = obj.getAsJsonObject("idx_to_tag")
                ?: obj.getAsJsonObject("dataset_info")?.getAsJsonObject("tag_mapping")?.getAsJsonObject("idx_to_tag")
            val tagToCat = obj.getAsJsonObject("tag_to_category")
                ?: obj.getAsJsonObject("dataset_info")?.getAsJsonObject("tag_mapping")?.getAsJsonObject("tag_to_category")
            if (idxToTag != null) {
                return idxToTag.entrySet()
                    .mapNotNull { (k, v) ->
                        val idx = k.toIntOrNull() ?: return@mapNotNull null
                        val name = v.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                        if (name.isEmpty()) return@mapNotNull null
                        val catRaw = tagToCat?.get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        val cat = if (catRaw.isNotEmpty()) parseCategoryCode(catRaw) else inferCategoryFromTagName(name)
                        OnnxTagEntry(idx, name, cat)
                    }
                    .sortedBy { it.index }
            }

            // {"tags": [...]} 或 {"labels": [...]}
            val listKey = listOf("tags", "labels", "classes").firstOrNull { obj.has(it) && obj.get(it).isJsonArray }
            if (listKey != null) {
                return parseJsonLabels(obj.get(listKey).toString())
            }

            // 纯 {"0": "cat", "1": "dog"} 映射
            val numericEntries = obj.entrySet().mapNotNull { (k, v) ->
                val idx = k.toIntOrNull() ?: return@mapNotNull null
                val name = v.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                OnnxTagEntry(idx, name, inferCategoryFromTagName(name))
            }.sortedBy { it.index }
            if (numericEntries.isNotEmpty()) return numericEntries
        }
        return emptyList()
    }

    private fun parseLineLabels(content: String): List<OnnxTagEntry> {
        return content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapIndexed { idx, line ->
                OnnxTagEntry(idx, line, inferCategoryFromTagName(line))
            }
            .toList()
    }

    private fun parseCategoryCode(raw: String): Int {
        raw.toIntOrNull()?.let { return it }
        return when (raw.lowercase()) {
            "rating", "nsfw" -> CAT_RATING
            "character", "char" -> CAT_CHARACTER
            "copyright", "series", "ip" -> CAT_COPYRIGHT
            "artist" -> CAT_ARTIST
            "meta" -> CAT_META
            else -> CAT_GENERAL
        }
    }

    private fun inferCategoryFromTagName(name: String): Int {
        return when (name.lowercase()) {
            "general", "sensitive", "questionable", "explicit",
            "rating:general", "rating:sensitive", "rating:questionable", "rating:explicit" -> CAT_RATING
            else -> CAT_GENERAL
        }
    }

    private fun splitCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    /**
     * 将 ONNX 推理输出的 FloatArray 转换为标准相册分类结果（主分类、子分类、中文化/规范化标签、NSFW、是否需云端精标）。
     */
    fun postProcessScores(
        imageId: String,
        rawScores: FloatArray,
        labels: List<OnnxTagEntry>,
        generalThreshold: Float? = null,
        characterThreshold: Float? = null,
        detailCategories: Set<String> = DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES,
        isGif: Boolean = false,
        rules: OnnxTagRulesConfig = OnnxTagRulesConfig()
    ): OnnxParsedPrediction {
        val effGeneralThreshold = generalThreshold ?: rules.safeGeneralThreshold
        val effCharacterThreshold = characterThreshold ?: rules.safeCharacterThreshold
        if (rawScores.isEmpty()) {
            return OnnxParsedPrediction(
                result = ClassificationResult(
                    id = imageId,
                    category = null,
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = null,
                    error = "ONNX 模型返回空输出"
                ),
                needsCloudRefinement = true,
                topScore = 0f
            )
        }

        // 自动判断输出是 logits 还是已 sigmoid 的概率
        val needsSigmoid = rawScores.any { it < -0.01f || it > 1.01f }
        fun probOf(idx: Int): Float {
            if (idx !in rawScores.indices) return 0f
            val v = rawScores[idx]
            return if (needsSigmoid) {
                (1.0 / (1.0 + exp(-v.toDouble().coerceIn(-40.0, 40.0)))).toFloat()
            } else {
                v.coerceIn(0f, 1f)
            }
        }

        if (labels.isEmpty()) {
            // 没有附带标签表时，仍输出 Top-1 索引与置信度，方便用户排查
            var bestIdx = 0
            var bestProb = -1f
            for (i in rawScores.indices) {
                val p = probOf(i)
                if (p > bestProb) {
                    bestProb = p
                    bestIdx = i
                }
            }
            return OnnxParsedPrediction(
                result = ClassificationResult(
                    id = imageId,
                    category = "其他",
                    subcategory = null,
                    tags = listOf("class_$bestIdx"),
                    description = null,
                    confidence = bestProb.coerceIn(0f, 1f),
                    nsfw = null
                ),
                needsCloudRefinement = true,
                topScore = bestProb.coerceIn(0f, 1f)
            )
        }

        val ratingProbs = mutableMapOf<String, Float>()
        val generalHits = mutableListOf<Pair<String, Float>>()
        val characterHits = mutableListOf<Pair<String, Float>>()
        val copyrightHits = mutableListOf<Pair<String, Float>>()

        labels.forEach { entry ->
            if (entry.index !in rawScores.indices) return@forEach
            val p = probOf(entry.index)
            when (entry.category) {
                CAT_RATING -> {
                    val key = entry.name.lowercase().removePrefix("rating:")
                    ratingProbs[key] = p
                }
                CAT_CHARACTER -> {
                    if (p >= effCharacterThreshold) {
                        characterHits.add(formatReadableTag(entry.name) to p)
                    }
                }
                CAT_COPYRIGHT -> {
                    if (p >= effCharacterThreshold) {
                        copyrightHits.add(formatReadableTag(entry.name) to p)
                    }
                }
                CAT_GENERAL -> {
                    if (p >= effGeneralThreshold) {
                        generalHits.add(formatReadableTag(entry.name) to p)
                    }
                }
            }
        }

        val sortedGeneral = generalHits.sortedByDescending { it.second }
        val sortedChars = characterHits.sortedByDescending { it.second }
        val sortedCopyrights = copyrightHits.sortedByDescending { it.second }

        // 1. 计算校准 NSFW 分数
        val nsfwScore = computeNsfwFromRatings(ratingProbs, sortedGeneral)

        // 2. 推断主分类
        val (primaryCategory, categoryConfidence) = inferPrimaryCategory(
            generalTags = sortedGeneral,
            characters = sortedChars,
            copyrights = sortedCopyrights
        )

        // 3. 推断规范化子分类（作品名 / 角色名，自动映射常用中文译名）
        val topCopyright = sortedCopyrights.firstOrNull()?.first?.let { TaxonomyNormalizer.canonicalizeSegment(it) }
        val topCharacter = sortedChars.firstOrNull()?.first?.let {
            // 去掉 Danbooru 角色后缀如 "hu tao (genshin impact)" -> "hu tao"
            val baseName = it.substringBefore(" (").trim()
            TaxonomyNormalizer.canonicalizeSegment(baseName)
        }
        // 如果角色名括号内带了作品名，但模型没有独立输出 copyright，顺手提取作品名
        val extractedWorkFromChar = if (topCopyright == null) {
            sortedChars.firstOrNull()?.first
                ?.substringAfter(" (", "")
                ?.substringBefore(")", "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { TaxonomyNormalizer.canonicalizeSegment(it) }
        } else null

        val effectiveWork = topCopyright ?: extractedWorkFromChar
        var primaryCat = primaryCategory
        var subcategory = listOfNotNull(effectiveWork, topCharacter)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(primaryCat, ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .joinToString("/")
            .takeIf { it.isNotBlank() }

        // 4. 组合中文化/规范化标签（自动过滤水标签 + 内置词典与用户自定义映射 + 屏蔽词）
        val rawAllHitNames = buildList {
            sortedCopyrights.forEach { add(it.first) }
            sortedChars.forEach { add(it.first.substringBefore(" (").trim()) }
            sortedGeneral.forEach { add(it.first) }
        }
        val mergedTags = buildList {
            effectiveWork?.let { addAll(OnnxTagLocalization.localizeTag(it, rules)) }
            topCharacter?.let { addAll(OnnxTagLocalization.localizeTag(it, rules)) }
            sortedChars.take(3).forEach { (name, _) ->
                val base = name.substringBefore(" (").trim()
                addAll(OnnxTagLocalization.localizeTag(base, rules))
            }
            sortedGeneral.forEach { (name, _) ->
                if (!OnnxTagLocalization.isNoiseTag(name, rules)) {
                    addAll(OnnxTagLocalization.localizeTag(name, rules))
                }
            }
            if (isGif) add("GIF")
        }.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .take(rules.safeMaxTags)

        // 5. 应用用户自定义「按标签自动归类」规则
        val matchedRoute = OnnxTagLocalization.matchCategoryRoute(rawAllHitNames, mergedTags, rules)
        if (matchedRoute != null) {
            primaryCat = matchedRoute.targetCategory.trim()
            val routeSub = matchedRoute.targetSubcategory?.trim()?.takeIf { it.isNotEmpty() }
            if (routeSub != null) {
                subcategory = routeSub
            }
        }

        val topScore = maxOf(
            categoryConfidence,
            sortedChars.firstOrNull()?.second ?: 0f,
            sortedGeneral.firstOrNull()?.second ?: 0f
        ).coerceIn(0f, 1f)

        val needsCloudRefinement = (topScore < 0.55f) ||
            (primaryCat in detailCategories && subcategory.isNullOrBlank())

        return OnnxParsedPrediction(
            result = ClassificationResult(
                id = imageId,
                category = primaryCat,
                subcategory = subcategory,
                tags = mergedTags,
                description = null,
                confidence = topScore,
                nsfw = nsfwScore
            ),
            needsCloudRefinement = needsCloudRefinement,
            topScore = topScore,
            detectedCharacters = sortedChars.map { it.first },
            detectedCopyrights = sortedCopyrights.map { it.first }
        )
    }

    private fun formatReadableTag(raw: String): String {
        return raw.trim().replace('_', ' ')
    }

    private fun computeNsfwFromRatings(
        ratingProbs: Map<String, Float>,
        generalHits: List<Pair<String, Float>>
    ): Float? {
        if (ratingProbs.isNotEmpty()) {
            val g = ratingProbs["general"] ?: ratingProbs["safe"] ?: 0f
            val s = ratingProbs["sensitive"] ?: 0f
            val q = ratingProbs["questionable"] ?: 0f
            val e = ratingProbs["explicit"] ?: ratingProbs["nsfw"] ?: 0f
            val sum = g + s + q + e
            if (sum > 0.001f) {
                val weighted = (g * 0.03f + s * 0.35f + q * 0.72f + e * 0.96f) / sum
                return weighted.coerceIn(0f, 1f)
            }
        }
        val tagMap = generalHits.associate { it.first.lowercase() to it.second }
        val explicitSignal = listOf("nude", "nipples", "pussy", "penis", "sex", "uncensored")
            .mapNotNull { tagMap[it] }.maxOrNull()
        if (explicitSignal != null) return (0.75f + explicitSignal * 0.25f).coerceIn(0f, 1f)
        val suggestiveSignal = listOf("bikini", "swimsuit", "lingerie", "underwear", "cleavage")
            .mapNotNull { tagMap[it] }.maxOrNull()
        if (suggestiveSignal != null) return (0.25f + suggestiveSignal * 0.35f).coerceIn(0f, 1f)
        return if (generalHits.isNotEmpty()) 0.05f else null
    }

    private fun inferPrimaryCategory(
        generalTags: List<Pair<String, Float>>,
        characters: List<Pair<String, Float>>,
        copyrights: List<Pair<String, Float>>
    ): Pair<String, Float> {
        val tagMap = generalTags.associate { it.first.lowercase() to it.second }
        fun hit(vararg keys: String): Float = keys.mapNotNull { tagMap[it] }.maxOrNull() ?: 0f

        val mangaScore = hit("comic", "manga", "4koma", "speech bubble", "greyscale", "monochrome", "lineart")
        val photoScore = hit("photo (medium)", "photorealistic", "realistic", "cosplay", "real life")
        val foodScore = hit("food", "drink", "dessert", "cake", "ramen", "coffee", "tea")
        val sceneryScore = hit("scenery", "landscape", "sky", "mountain", "ocean", "cityscape", "no humans")
        val uiScore = hit("screenshot", "text", "interface", "chat", "webpage", "chart")
        val gameWorkHit = copyrights.any { (name, _) -> TaxonomyNormalizer.isKnownGameWork(name) } ||
            characters.any { (name, _) -> TaxonomyNormalizer.isKnownGameWork(name) }

        return when {
            uiScore >= 0.65f && characters.isEmpty() -> "截图" to uiScore
            foodScore >= 0.65f && hit("1girl", "1boy", "solo") < 0.45f -> "美食" to foodScore
            photoScore >= 0.60f && hit("cosplay") >= 0.50f -> "人物" to photoScore
            photoScore >= 0.65f && characters.isEmpty() -> "摄影" to photoScore
            mangaScore >= 0.60f && hit("comic", "manga", "4koma", "speech bubble") >= 0.50f -> "漫画" to mangaScore
            gameWorkHit -> "游戏" to maxOf(copyrights.firstOrNull()?.second ?: 0.8f, characters.firstOrNull()?.second ?: 0.8f)
            sceneryScore >= 0.60f && hit("no humans") >= 0.55f -> "自然" to sceneryScore
            characters.isNotEmpty() || copyrights.isNotEmpty() -> "动漫" to maxOf(
                characters.firstOrNull()?.second ?: 0f,
                copyrights.firstOrNull()?.second ?: 0f,
                0.75f
            )
            hit("1girl", "1boy", "2girls", "multiple girls", "anime coloring", "cel shading") >= 0.45f ->
                "插画" to hit("1girl", "1boy", "2girls", "multiple girls", "anime coloring", "cel shading")
            generalTags.isNotEmpty() -> "插画" to generalTags.first().second
            else -> "其他" to 0.3f
        }
    }
}
