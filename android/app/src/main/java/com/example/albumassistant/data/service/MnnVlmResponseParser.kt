package com.example.albumassistant.data.service

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 端侧 0.45B~4B 视觉大模型（MNN VLM）专用提示词构造与鲁棒 JSON 解析工具（纯 Kotlin + Gson，无 Android stub 依赖）。
 * 相比云端大模型的长 Schema 提示词，端侧小模型需精简输入 Token 以降低 Prefill 耗时，同时容忍不完美输出。
 */
object MnnVlmResponseParser {

    data class RepoFileEntry(
        val path: String,
        val size: Long
    )

    private val THINK_BLOCK_REGEX = Regex("(?is)<think>.*?</think>")
    private val UNCLOSED_THINK_REGEX = Regex("(?is)<think>.*$")
    private val GEMMA4_THOUGHT_REGEX = Regex("(?is)<\\|thought\\|>.*?<thought\\|>|<\\|channel>thought.*?<channel\\|>")
    private val UNCLOSED_GEMMA4_THOUGHT_REGEX = Regex("(?is)(?:<\\|thought\\|>|<\\|channel>thought).*$")
    private val CODE_FENCE_REGEX = Regex("(?is)```(?:json)?\\s*(.*?)\\s*```")
    private val CONSECUTIVE_REPEAT_REGEX = Regex("(.{2,14}?)\\1{3,}")

    private val NON_MODEL_FILES = setOf(
        ".gitattributes",
        ".gitignore",
        "readme.md",
        "license",
        "license.txt",
        "notice",
        "modelcard.md"
    )

    private val NON_MODEL_EXTENSIONS = setOf(
        "md", "png", "jpg", "jpeg", "webp", "gif", "svg", "pdf", "py", "sh", "ipynb"
    )

    /**
     * 过滤掉 README/图片/许可等文档文件，仅下载 MNN 推理所需权重与配置文件
     */
    fun isRequiredModelFile(relativePath: String): Boolean {
        val trimmed = relativePath.trim().trimStart('/')
        if (trimmed.isEmpty() || trimmed.startsWith(".git/")) return false
        val fileName = trimmed.substringAfterLast('/').lowercase()
        if (fileName.startsWith(".") || fileName in NON_MODEL_FILES) return false
        val ext = fileName.substringAfterLast('.', "")
        if (ext in NON_MODEL_EXTENSIONS) return false
        return true
    }

    /**
     * 解析 ModelScope 文件列表 API:
     * GET https://modelscope.cn/api/v1/models/<repoId>/repo/files?Recursive=True
     */
    @Suppress("DEPRECATION")
    private fun parseJsonElement(raw: String): JsonElement = JsonParser().parse(raw)

    fun parseModelScopeFilesJson(rawJson: String): List<RepoFileEntry> {
        val root = runCatching { parseJsonElement(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val dataObj = root.optObj("Data") ?: root.optObj("data") ?: return emptyList()
        val filesArr = dataObj.optArr("Files") ?: dataObj.optArr("files") ?: return emptyList()
        val result = mutableListOf<RepoFileEntry>()
        for (el in filesArr) {
            if (!el.isJsonObject) continue
            val item = el.asJsonObject
            val type = item.optStr("Type").ifBlank { item.optStr("type") }.lowercase()
            if (type.isNotEmpty() && type != "blob" && type != "file") continue
            val path = item.optStr("Path")
                .ifBlank { item.optStr("path") }
                .ifBlank { item.optStr("Name") }
                .trim()
            if (!isRequiredModelFile(path)) continue
            val size = item.optLong("Size", item.optLong("size", 0L)).coerceAtLeast(0L)
            result.add(RepoFileEntry(path = path, size = size))
        }
        // 小文件（config.json / tokenizer.txt 等）优先下载，大权重放后
        return result.sortedBy { it.size }
    }

    /**
     * 解析 HuggingFace / HF-Mirror 文件列表 API:
     * GET https://<host>/api/models/<repoId>/tree/main?recursive=true
     */
    fun parseHuggingFaceFilesJson(rawJson: String): List<RepoFileEntry> {
        val arr = runCatching { parseJsonElement(rawJson).asJsonArray }.getOrNull() ?: return emptyList()
        val result = mutableListOf<RepoFileEntry>()
        for (el in arr) {
            if (!el.isJsonObject) continue
            val item = el.asJsonObject
            val type = item.optStr("type").lowercase()
            if (type.isNotEmpty() && type != "file") continue
            val path = item.optStr("path").trim()
            if (!isRequiredModelFile(path)) continue
            val lfsObj = item.optObj("lfs")
            val size = (lfsObj?.optLong("size", 0L) ?: 0L)
                .takeIf { it > 0L }
                ?: item.optLong("size", 0L).coerceAtLeast(0L)
            result.add(RepoFileEntry(path = path, size = size))
        }
        return result.sortedBy { it.size }
    }

    /**
     * 判断是否为超轻量英文优先端侧 VLM（0.25B~1.5B 如 FastVLM-0.5B/1.5B、SmolVLM-256M/500M、LFM2-VL-450M）。
     * 这类小模型面对密集的中文 JSON Schema + 斜杠候选表极易直接复读提示词占位文本，
     * 改用零模板占位、无斜杠列表的 4 行精简英文问答提示词，再由解析器自动中文化映射，准确率大幅提升。
     */
    fun isCompactEnglishFirstVlm(modelNameOrId: String?): Boolean {
        if (modelNameOrId.isNullOrBlank()) return false
        val lower = modelNameOrId.lowercase()
        return "fastvlm" in lower ||
            "smolvlm" in lower ||
            "lfm2-vl-450m" in lower ||
            "lfm2_vl_450m" in lower
    }

    /**
     * 为端侧 0.45B~4B VLM 构造高密度极简提示词：
     * - 超轻量英文优先模型（FastVLM / SmolVLM / LFM2-VL-450M）：采用无斜杠列表的 4 行问答格式，彻底杜绝复读提示词
     * - 常规中文/多语言视觉模型（Qwen3.5 / Qwen3-VL / MiniCPM-V / Gemma-4 / InternVL 等）：精简中文 JSON 提示词
     */
    fun buildPrompts(
        existingCategories: List<String>,
        tagHints: List<String>,
        subcategoryDepth: Int,
        customPrompt: String?,
        isGifStoryboard: Boolean,
        modelNameOrId: String? = null,
        stage1PriorHint: String? = null
    ): Pair<String, String> {
        if (isCompactEnglishFirstVlm(modelNameOrId)) {
            val systemPrompt = "You are a concise photo organizer. Describe only what you actually see in the image. Never copy instructions."
            val userPrompt = buildString {
                append("Answer in exactly 5 short lines:\n")
                append("Category: pick ONE word (Anime, Illustration, Game, Manga, Portrait, Scenery, Food, Animal, Meme, Screenshot, Document, Wallpaper, or Life)\n")
                if (subcategoryDepth <= 0) {
                    append("Subject: none\n")
                } else {
                    append("Subject: 2 to 4 words naming the specific subject\n")
                }
                append("Tags: 3 to 5 short comma-separated keywords\n")
                append("Attire: pick ONE word (normal, light, swimwear, lingerie, or nude)\n")
                append("Description: one concise sentence about the image")
                if (!stage1PriorHint.isNullOrBlank()) {
                    append("\n").append(stage1PriorHint.trim().take(180))
                }
                if (isGifStoryboard) {
                    append("\nNote: This is a storyboard of an animated GIF.")
                }
                if (!customPrompt.isNullOrBlank()) {
                    append("\nExtra note: ").append(customPrompt.trim().take(100))
                }
            }
            return systemPrompt to userPrompt
        }

        val primaryCategories = existingCategories
            .mapNotNull { it.trim().substringBefore('/').takeIf(String::isNotBlank) }
            .distinct()
            .take(10)
        val catLine = if (primaryCategories.isNotEmpty()) {
            "category从以下选1个最贴切的：${primaryCategories.joinToString("、")}"
        } else {
            "category选1个：人物、动漫、风景、美食、动物、截图、文档、梗图、游戏、生活"
        }
        val tagLine = if (tagHints.isNotEmpty()) {
            "可参考标签：${tagHints.take(8).joinToString("、")}。"
        } else ""
        val subRule = when {
            subcategoryDepth <= 0 -> "subcategory填空字符串"
            subcategoryDepth == 1 -> "subcategory填简短主题词"
            else -> "subcategory填具体主题细分"
        }
        val systemPrompt = "相册看图分类助手。仅输出1个合法JSON，不要复述提示词。"
        val userPrompt = buildString {
            append("根据画面输出JSON：")
            append("{\"category\":\"\",\"subcategory\":\"\",\"tags\":[],\"description\":\"\",\"exposure\":\"正常\",\"nsfw\":0.02}\n")
            append(catLine).append("；").append(subRule)
            append("；tags填3到5个中文关键词；description用1句自然中文描述画面；")
            append("exposure按穿着暴露程度选1项(正常/轻度清凉/泳装性感/内衣暴露/成人裸露)，")
            append("nsfw按对应尺度打分(正常0.02、轻度清凉0.22、泳装性感0.50、内衣暴露0.75、成人裸露0.95)。")
            if (!stage1PriorHint.isNullOrBlank()) {
                append("\n").append(stage1PriorHint.trim().take(200))
            }
            if (tagLine.isNotEmpty()) append(tagLine)
            if (isGifStoryboard) append("这是GIF动图采样帧。")
            if (!customPrompt.isNullOrBlank()) {
                append("补充要求：").append(customPrompt.trim().take(160))
            }
        }
        return systemPrompt to userPrompt
    }

    /**
     * 清理 <think>、Gemma 4 思考通道（<|thought|> / <|channel>thought）、各家族结束符与代码块，提取首个完整 JSON 对象字符串
     */
    fun stripThinkingAndExtractJson(rawText: String): String {
        var cleaned = stripSpecialAndThinkingTokens(rawText)
        val fenceMatch = CODE_FENCE_REGEX.find(cleaned)
        if (fenceMatch != null) {
            cleaned = fenceMatch.groupValues[1].trim()
        }
        return extractFirstBalancedJsonObject(cleaned) ?: cleaned
    }

    private fun stripSpecialAndThinkingTokens(rawText: String): String {
        var cleaned = rawText
            .replace("<eop>", "")
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .replace("<turn|>", "")
            .replace("<end_of_utterance>", "")
            .replace("<|eot_id|>", "")
            .replace("<|turn>model", "")
            .trim()
        cleaned = THINK_BLOCK_REGEX.replace(cleaned, "")
        cleaned = GEMMA4_THOUGHT_REGEX.replace(cleaned, "").trim()
        if (cleaned.contains("<think>", ignoreCase = true)) {
            val thinkIdx = cleaned.indexOf("<think>", ignoreCase = true)
            val before = cleaned.substring(0, thinkIdx).trim()
            cleaned = if (before.contains("{")) before else UNCLOSED_THINK_REGEX.replace(cleaned, "").trim()
        }
        if (cleaned.contains("<|thought|>", ignoreCase = true) || cleaned.contains("<|channel>thought", ignoreCase = true)) {
            val idx = listOf(
                cleaned.indexOf("<|thought|>", ignoreCase = true),
                cleaned.indexOf("<|channel>thought", ignoreCase = true)
            ).filter { it >= 0 }.minOrNull() ?: -1
            if (idx >= 0) {
                val before = cleaned.substring(0, idx).trim()
                cleaned = if (before.contains("{")) before else UNCLOSED_GEMMA4_THOUGHT_REGEX.replace(cleaned, "").trim()
            }
        }
        return cleaned.trim()
    }

    private fun extractFirstBalancedJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escape = false
        for (i in start until text.length) {
            val ch = text[i]
            if (inString) {
                if (escape) {
                    escape = false
                } else if (ch == '\\') {
                    escape = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return text.substring(start, i + 1)
                        }
                    }
                }
            }
        }
        if (depth in 1..3) {
            var candidate = text.substring(start).trimEnd()
            if (inString) {
                candidate += "\""
            }
            // 修复 Gemma 4 / 小模型在 token 上限处被截断的悬空字段（如 `,"exposure":` 或 `,"nsfw":` 或 `,"ex`）
            candidate = candidate
                .replace(Regex("""[,，\s]*"[^"]*"\s*[:：]\s*$"""), "")
                .replace(Regex("""[,，\s]*"[^"]*"\s*$"""), "")
                .trimEnd(',', '，', ':', '：', ' ', '\n', '\r')
            // 仅当末尾存在未闭合数组 `[` 时补齐 `]`
            val openBrackets = countUnquotedChar(candidate, '[') - countUnquotedChar(candidate, ']')
            if (openBrackets > 0) {
                candidate += "]".repeat(openBrackets.coerceAtMost(2))
            }
            return normalizeUnquotedFullWidthJson(candidate) + "}".repeat(depth)
        }
        return null
    }

    private fun countUnquotedChar(s: String, target: Char): Int {
        var inStr = false
        var esc = false
        var count = 0
        for (ch in s) {
            if (inStr) {
                if (esc) esc = false
                else if (ch == '\\') esc = true
                else if (ch == '"') inStr = false
            } else {
                if (ch == '"') inStr = true
                else if (ch == target) count++
            }
        }
        return count
    }

    private fun normalizeUnquotedFullWidthJson(s: String): String {
        val sb = StringBuilder(s.length)
        var inStr = false
        var esc = false
        for (ch in s) {
            if (inStr) {
                sb.append(ch)
                if (esc) esc = false
                else if (ch == '\\') esc = true
                else if (ch == '"') inStr = false
            } else {
                when (ch) {
                    '"' -> {
                        inStr = true
                        sb.append(ch)
                    }
                    '：' -> sb.append(':')
                    '，' -> sb.append(',')
                    else -> sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    private val ENGLISH_CATEGORY_TO_ZH = mapOf(
        "anime" to "动漫",
        "cartoon" to "动漫",
        "2d" to "动漫",
        "illustration" to "插画",
        "art" to "插画",
        "artwork" to "插画",
        "drawing" to "插画",
        "painting" to "插画",
        "manga" to "漫画",
        "comic" to "漫画",
        "game" to "游戏",
        "gaming" to "游戏",
        "portrait" to "人物",
        "person" to "人物",
        "people" to "人物",
        "selfie" to "人物",
        "cosplay" to "人物",
        "scenery" to "风景",
        "landscape" to "风景",
        "nature" to "风景",
        "cityscape" to "风景",
        "architecture" to "风景",
        "food" to "美食",
        "meal" to "美食",
        "dish" to "美食",
        "drink" to "美食",
        "animal" to "动物",
        "pet" to "动物",
        "cat" to "动物",
        "dog" to "动物",
        "meme" to "梗图",
        "funny" to "梗图",
        "sticker" to "梗图",
        "screenshot" to "截图",
        "ui" to "截图",
        "chat" to "截图",
        "document" to "文档",
        "text" to "文档",
        "receipt" to "文档",
        "wallpaper" to "壁纸",
        "life" to "生活",
        "photo" to "摄影",
        "photography" to "摄影",
        "other" to "日常图片"
    )

    private val PROMPT_ECHO_MARKERS = listOf(
        "动漫/游戏/漫画",
        "人物/动漫/风景",
        "1~3级",
        "级细分",
        "级细",
        "主分类优先",
        "看图返回json",
        "pick one word",
        "comma-separated keywords",
        "2 to 4 words",
        "one concise sentence",
        "subcategory留空",
        "subcategory填",
        "tags填3"
    )

    private val NO_IMAGE_REFUSAL_MARKERS = listOf(
        "请您提供",
        "请提供您",
        "请提供图片",
        "请上传图片",
        "请发送图片",
        "原始图片",
        "原始圖片",
        "图片本身",
        "圖片本身",
        "要处理的图片",
        "要處理的圖片",
        "需要以下内容",
        "需要以下內容",
        "没有收到图片",
        "未收到图片",
        "无法看到图片",
        "看不到图片",
        "未提供图片",
        "没有看到图片",
        "沒有看到圖片",
        "无法识别图片",
        "無法識別圖片",
        "please provide an image",
        "please upload an image",
        "please share the image",
        "cannot see the image",
        "can't see the image",
        "no image provided",
        "i don't see an image",
        "as an ai"
    )

    /**
     * 检测模型是否出现无限复读循环（如 "需要我需要我需要我..."）或未接收到有效图像的拒答回复，
     * 防止脏数据被兜底成「日常图片 + 2%」写入相册数据库。
     */
    internal fun isDegenerateOrRefusalOutput(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val trimmed = text.trim()
        val compact = trimmed.replace(Regex("\\s+"), "")
        // 1. 同一 2~14 字短语连续重复 >= 4 次（典型量化复读崩溃，如 "需要我需要我需要我需要我..."）
        if (compact.length >= 16 && CONSECUTIVE_REPEAT_REGEX.containsMatchIn(compact)) {
            return true
        }
        // 2. 长文本三元组唯一度极低（>65% 重复循环）
        if (compact.length >= 36) {
            val trigrams = (0..(compact.length - 3)).map { compact.substring(it, it + 3) }
            val uniqueRatio = trigrams.toSet().size.toFloat() / trigrams.size.toFloat()
            if (uniqueRatio < 0.30f) return true
        }
        // 3. 模型声明未收到/无法看到图片
        val lower = trimmed.lowercase()
        if (NO_IMAGE_REFUSAL_MARKERS.any { lower.contains(it) }) {
            return true
        }
        return false
    }

    internal fun isPromptEcho(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val trimmed = text.trim()
        val lower = trimmed.lowercase()
        if (PROMPT_ECHO_MARKERS.any { lower.contains(it) }) return true
        // 连续 3 个以上斜杠分隔的主分类枚举列表（如 "动漫/游戏/漫画/插画/摄影"）
        if (trimmed.count { it == '/' } >= 3) return true
        // 含多个原始 JSON 字段名串烧（如 "category : ... description : ... subcategory :"）
        val keyEchoHits = listOf("category", "subcategory", "description").count { k ->
            Regex("""\b$k\s*[:：]""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
        }
        if (keyEchoHits >= 2) return true
        return false
    }

    private fun mapCategoryToChinese(raw: String): String {
        val clean = raw.trim()
            .removePrefix("[").removeSuffix("]")
            .removePrefix("(").removeSuffix(")")
            .trim('"', '\'', ' ', '.', '。', ',', '，')
        if (clean.isBlank() || isPromptEcho(clean)) return ""
        // 若被模型写成 "Anime / Illustration" 或 "动漫 / 插画"，仅取首个有效类目
        val firstToken = clean.split('/', '|', '、', ',', '，').firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (firstToken.isBlank()) return ""
        val lower = firstToken.lowercase()
        ENGLISH_CATEGORY_TO_ZH[lower]?.let { return it }
        ENGLISH_CATEGORY_TO_ZH.entries.firstOrNull { (k, _) -> lower.startsWith(k) }?.let { return it.value }
        return sanitizePathSegment(firstToken)
    }

    private fun localizeAndFilterTags(
        rawTags: List<String>,
        onnxTagRules: OnnxTagRulesConfig?
    ): List<String> {
        val aliases = onnxTagRules?.customAliases?.entries?.associate { (k, v) ->
            OnnxTagLocalization.normalizeKey(k) to v.trim()
        }.orEmpty()
        val blocked = onnxTagRules?.blockedTags?.map { OnnxTagLocalization.normalizeKey(it) }?.toSet().orEmpty()
        return rawTags
            .flatMap { t ->
                // 避免把整条斜杠枚举列表当成单个标签（如 "动漫/游戏/漫画/插画/摄影/壁纸/梗图/截图/"）
                if (isPromptEcho(t)) emptyList()
                else if (t.count { it == '/' } >= 2) emptyList()
                else listOf(t)
            }
            .mapNotNull { raw ->
                val clean = raw.trim().trim('#', '"', '\'', '.', '。', '-', '•', '*')
                if (clean.isBlank() || clean.length > 24 || isPromptEcho(clean)) return@mapNotNull null
                val norm = OnnxTagLocalization.normalizeKey(clean)
                if (norm in blocked) return@mapNotNull null
                val mappedAlias = aliases[norm]
                if (mappedAlias != null) return@mapNotNull mappedAlias.takeIf { it.isNotBlank() }
                // 若端侧小模型返回英文标签，自动走内置词典中文化（未知词保留原英文）
                val localized = OnnxTagLocalization.localizeTag(
                    rawTag = clean,
                    rules = onnxTagRules ?: OnnxTagRulesConfig()
                ).firstOrNull()
                localized?.takeIf { it.isNotBlank() } ?: clean
            }
            .distinct()
            .take(12)
    }

    private fun inferCategoryFromText(text: String): String {
        val lower = text.lowercase()
        return when {
            listOf("screenshot", "screen", "chat", "menu", "app", "ui", "interface", "截图", "聊天", "界面").any { it in lower } -> "截图"
            listOf("anime", "manga", "chibi", "cartoon", "illustration", "waifu", "二次元", "动漫", "插画", "漫画").any { it in lower } -> "动漫"
            listOf("game", "rpg", "minecraft", "genshin", "游戏").any { it in lower } -> "游戏"
            listOf("meme", "funny", "joke", "caption", "梗图", "表情包", "搞笑").any { it in lower } -> "梗图"
            listOf("food", "dish", "meal", "noodle", "cake", "coffee", "restaurant", "美食", "甜品", "火锅", "咖啡").any { it in lower } -> "美食"
            listOf("cat", "dog", "kitten", "puppy", "bird", "animal", "pet", "猫", "狗", "宠物", "动物").any { it in lower } -> "动物"
            listOf("mountain", "beach", "sunset", "sky", "forest", "city", "building", "landscape", "scenery", "风景", "晚霞", "海边", "山").any { it in lower } -> "风景"
            listOf("document", "receipt", "invoice", "paper", "slide", "book", "text", "文档", "票据", "笔记").any { it in lower } -> "文档"
            listOf("woman", "man", "girl", "boy", "person", "portrait", "selfie", "face", "人物", "人像", "自拍").any { it in lower } -> "人物"
            else -> "日常图片"
        }
    }

    private fun exposureLabelToScore(rawLabel: String?): Float? {
        if (rawLabel.isNullOrBlank()) return null
        val lower = rawLabel.trim().lowercase()
        return when {
            listOf("nude", "naked", "explicit", "r18", "成人", "裸露", "全裸", "色情").any { it in lower } -> 0.94f
            listOf("lingerie", "underwear", "内衣", "暴露", "情趣", "透视").any { it in lower } -> 0.74f
            listOf("swimwear", "swimsuit", "bikini", "suggestive", "泳装", "比基尼", "性感", "擦边").any { it in lower } -> 0.50f
            listOf("light", "mild", "revealing", "清凉", "轻度", "露肩", "露腰").any { it in lower } -> 0.22f
            listOf("normal", "safe", "none", "正常", "常规", "健康", "无").any { it in lower } -> 0.02f
            else -> null
        }
    }

    /**
     * 综合显式 NSFW 数值 + 客观穿着尺度分级(exposure/attire) + 标签/画面语义信号，
     * 彻底修复端侧小模型（Qwen 0.8B/4B 恒 0%、FastVLM 0.5B 恒 5%）NSFW 数值失效的问题。
     */
    internal fun calibrateNsfwScore(
        explicitNumeric: Float?,
        exposureLabel: String?,
        tags: List<String>,
        description: String?
    ): Float {
        val exposureScore = exposureLabelToScore(exposureLabel)
        val combinedText = (tags + listOfNotNull(description)).joinToString(" ").lowercase()
        val semanticScore = inferNsfwFromText(combinedText)
        val numeric = explicitNumeric?.coerceIn(0f, 1f)

        val signalMax = listOfNotNull(exposureScore, semanticScore).maxOrNull() ?: 0.02f
        return when {
            // 模型给出明确非零分（>8%）时，与分级/语义取较高值防止低估
            numeric != null && numeric > 0.08f -> maxOf(numeric, signalMax).coerceIn(0f, 1f)
            // 模型保守输出 0% / 5% 或未返回数值，但分级或画面标签检出明显清凉/泳装/内衣/裸露特征
            signalMax >= 0.15f -> signalMax.coerceIn(0f, 1f)
            // 纯安全普通图：若模型给出合理安全分（如 0.01~0.08）保留微调，否则返回 0.02 避免全部机械 0% 或 5%
            numeric != null && numeric in 0.01f..0.08f -> numeric
            exposureScore != null -> exposureScore
            else -> 0.02f
        }
    }

    private fun inferNsfwFromText(text: String): Float {
        val lower = text.lowercase()
        return when {
            listOf(
                "nude", "naked", "nsfw", "explicit", "porn", "hentai", "nipples", "bare breasts", "topless", "genitals",
                "裸露", "全裸", "裸体", "露点", "成人", "色情", "无圣光", "涩图", "r18", "r-18", "本子"
            ).any { it in lower } -> 0.92f
            listOf(
                "lingerie", "underwear", "panties", "bra ", "see-through", "see through", "bondage", "erotic", "ecchi", "lewd",
                "内衣", "胸罩", "文胸", "内裤", "胖次", "情趣", "透视装", "露出", "半裸", "魅魔"
            ).any { it in lower } -> 0.72f
            listOf(
                "bikini", "swimsuit", "swimwear", "cleavage", "suggestive", "bunny girl", "sensual", "seductive", "sexy", "underboob", "sideboob", "thighhigh",
                "比基尼", "泳装", "死库水", "性感", "擦边", "乳沟", "低胸", "兔女郎", "诱惑", "妩媚", "大尺度", "露胸"
            ).any { it in lower } -> 0.48f
            listOf(
                "miniskirt", "mini skirt", "crop top", "bare shoulders", "stockings", "garter", "short shorts", "revealing", "midriff",
                "黑丝", "白丝", "丝袜", "绝对领域", "吊带", "露肩", "露背", "露腰", "短裙", "清凉", "热裤", "御姐"
            ).any { it in lower } -> 0.22f
            else -> 0.02f
        }
    }

    private fun parseStructuredKeyValueLines(
        imageId: String,
        cleanedRaw: String,
        subcategoryDepth: Int,
        onnxTagRules: OnnxTagRulesConfig?
    ): ClassificationResult? {
        val catMatch = Regex("""(?im)^\s*(?:category|type|分类|主分类)\s*[:：]\s*(.+)$""").find(cleanedRaw)
        val subMatch = Regex("""(?im)^\s*(?:subject|subcategory|sub-category|主题|子分类|细分类)\s*[:：]\s*(.+)$""").find(cleanedRaw)
        val tagsMatch = Regex("""(?im)^\s*(?:tags?|keywords?|标签)\s*[:：]\s*(.+)$""").find(cleanedRaw)
        val attireMatch = Regex("""(?im)^\s*(?:attire|exposure|rating|穿着|尺度)\s*[:：]\s*(.+)$""").find(cleanedRaw)
        val descMatch = Regex("""(?im)^\s*(?:description|caption|summary|描述)\s*[:：]\s*(.+)$""").find(cleanedRaw)
        val nsfwMatch = Regex("""(?im)^\s*nsfw\s*[:：]\s*([0-9.]+%?|true|false|yes|no|safe)""").find(cleanedRaw)

        if (catMatch == null && subMatch == null && tagsMatch == null && descMatch == null) {
            return null
        }

        val rawCat = catMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val rawSub = subMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val rawTagsLine = tagsMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val rawAttire = attireMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val rawDesc = descMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()

        val fallbackProseDesc = cleanedRaw.lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotBlank() &&
                    !line.matches(Regex("(?i)^[-*•]?\\s*(category|主分类|分类|subcategory|subject|细类|子分类|tags?|标签|attire|exposure|rating|穿着|尺度|description|描述|nsfw)\\s*[:：].*$")) &&
                    !isPromptEcho(line)
            }
            .joinToString(" ")
            .trim()
        val safeDesc = (rawDesc.takeIf { it.isNotBlank() && !isPromptEcho(it) }
            ?: fallbackProseDesc.takeIf { it.isNotBlank() })?.take(180)
        val mappedCat = mapCategoryToChinese(rawCat).ifBlank {
            inferCategoryFromText(listOfNotNull(safeDesc, rawSub.takeUnless { isPromptEcho(it) }, rawTagsLine.takeUnless { isPromptEcho(it) }).joinToString(" "))
        }

        val safeSub = if (subcategoryDepth <= 0 || rawSub.equals("none", ignoreCase = true) || rawSub.equals("n/a", ignoreCase = true) || isPromptEcho(rawSub)) {
            null
        } else {
            rawSub.split('/', '\\', '>', '＞')
                .map { sanitizePathSegment(it) }
                .filter { it.isNotBlank() && !it.equals(mappedCat, ignoreCase = true) && !isPromptEcho(it) }
                .take(subcategoryDepth.coerceIn(1, 3))
                .joinToString("/")
                .takeIf { it.isNotBlank() }
        }

        val splitTags = rawTagsLine
            .removePrefix("[").removeSuffix("]")
            .split(',', '，', '、', ';', '；')
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val localizedTags = localizeAndFilterTags(splitTags, onnxTagRules)
            .ifEmpty { listOfNotNull(safeSub, mappedCat).distinct() }

        val explicitNumeric = nsfwMatch?.groupValues?.getOrNull(1)?.trim()?.lowercase()?.let { token ->
            when (token) {
                "true", "yes" -> 0.92f
                "false", "no", "safe" -> 0.02f
                else -> token.removeSuffix("%").toFloatOrNull()?.let { v ->
                    if (v > 1f && v <= 100f) v / 100f else v
                }
            }
        }
        val nsfwVal = calibrateNsfwScore(
            explicitNumeric = explicitNumeric,
            exposureLabel = rawAttire,
            tags = splitTags + localizedTags,
            description = listOfNotNull(safeDesc, rawSub.takeUnless { isPromptEcho(it) }).joinToString(" ")
        )

        // 若所有字段都为空且全是模板复读，拒绝污染相册库
        if (safeDesc == null && safeSub == null && splitTags.all { isPromptEcho(it) } && isPromptEcho(rawCat)) {
            return ClassificationResult(
                id = imageId,
                category = null,
                subcategory = null,
                tags = emptyList(),
                description = null,
                confidence = 0f,
                nsfw = null,
                error = "端侧小模型复读了提示词模板，未能有效识别图片"
            )
        }

        return ClassificationResult(
            id = imageId,
            category = mappedCat.ifBlank { "日常图片" },
            subcategory = safeSub,
            tags = localizedTags.ifEmpty { listOf(mappedCat.ifBlank { "日常图片" }) },
            description = safeDesc,
            confidence = 0.80f,
            nsfw = nsfwVal.coerceIn(0f, 1f),
            error = null
        )
    }

    /**
     * 将 MNN 端侧 VLM 输出文本解析为标准 ClassificationResult（支持 JSON / 4行键值 / 自然语句兜底 + 提示词复读拦截）
     */
    fun parseClassificationResult(
        imageId: String,
        rawText: String,
        subcategoryDepth: Int = 1,
        onnxTagRules: OnnxTagRulesConfig? = null
    ): ClassificationResult {
        val cleanedRaw = stripSpecialAndThinkingTokens(rawText)
        if (cleanedRaw.isBlank()) {
            return ClassificationResult(
                id = imageId,
                category = null,
                subcategory = null,
                tags = emptyList(),
                description = null,
                confidence = 0f,
                nsfw = null,
                error = "本地 MNN 模型返回空结果"
            )
        }
        if (isDegenerateOrRefusalOutput(cleanedRaw)) {
            return ClassificationResult(
                id = imageId,
                category = null,
                subcategory = null,
                tags = emptyList(),
                description = null,
                confidence = 0f,
                nsfw = null,
                error = "视觉模型未正确读取图像或出现异常复读，请重试或检查模型文件完整性"
            )
        }

        val jsonCandidate = stripThinkingAndExtractJson(rawText)
        val parsed = runCatching {
            parseJsonElement(jsonCandidate).takeIf { it.isJsonObject }?.asJsonObject
        }.getOrNull()

        if (parsed != null) {
            val rawCategory = parsed.optStr("category")
                .ifBlank { parsed.optStr("主分类") }
                .trim()
            val rawSubcategory = parsed.optStr("subcategory")
                .ifBlank { parsed.optStr("细分类") }
                .trim()
            val rawDesc = parsed.optStr("description")
                .ifBlank { parsed.optStr("描述") }
                .trim()
                .takeIf { it.isNotBlank() && !isPromptEcho(it) }

            val rawTagsList = parseFlexibleTags(
                parsed.get("tags")
                    ?: parsed.get("tag")
                    ?: parsed.get("keywords")
                    ?: parsed.get("标签")
            )
            val tags = localizeAndFilterTags(
                rawTagsList,
                onnxTagRules
            )

            val rawExposure = parsed.optStr("exposure")
                .ifBlank { parsed.optStr("attire") }
                .ifBlank { parsed.optStr("尺度") }
                .ifBlank { parsed.optStr("rating") }
                .trim()
            val explicitNsfw = parsed.get("nsfw")?.takeIf { !it.isJsonNull }?.let {
                parseFlexibleFloat(it, defaultVal = -1f).takeIf { v -> v >= 0f }
            }
            val nsfwVal = calibrateNsfwScore(
                explicitNumeric = explicitNsfw,
                exposureLabel = rawExposure,
                tags = rawTagsList + tags,
                description = listOfNotNull(rawDesc, rawSubcategory.takeUnless { isPromptEcho(it) }).joinToString(" ")
            )
            val confidenceVal = parseFlexibleFloat(parsed.get("confidence"), defaultVal = 0.85f).coerceIn(0.1f, 1f)

            val catEchoed = isPromptEcho(rawCategory)
            val subEchoed = isPromptEcho(rawSubcategory)
            val descEchoed = parsed.optStr("description").let { it.isNotBlank() && isPromptEcho(it) }
            if (catEchoed && rawDesc == null && tags.isEmpty()) {
                return ClassificationResult(
                    id = imageId,
                    category = null,
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = null,
                    error = "端侧模型复读了提示词模板，建议重试或切换更大模型"
                )
            }

            val normalizedCategory = mapCategoryToChinese(rawCategory)
                .ifBlank { rawDesc?.let { inferCategoryFromText(it) } ?: "未分类" }
            val normalizedSubcategory = if (subcategoryDepth <= 0 || subEchoed) {
                null
            } else {
                rawSubcategory
                    .split('/', '\\', '>', '＞')
                    .map { sanitizePathSegment(it) }
                    .filter { it.isNotBlank() && !it.equals(normalizedCategory, ignoreCase = true) && !isPromptEcho(it) }
                    .take(subcategoryDepth.coerceIn(1, 3))
                    .joinToString("/")
                    .takeIf { it.isNotBlank() }
            }

            return ClassificationResult(
                id = imageId,
                category = normalizedCategory,
                subcategory = normalizedSubcategory,
                tags = tags.ifEmpty { listOf(normalizedCategory) },
                description = if (descEchoed) null else rawDesc,
                confidence = confidenceVal,
                nsfw = nsfwVal,
                error = null
            )
        }

        // 优先尝试解析 4 行精简键值格式（FastVLM / SmolVLM / LFM2-VL-450M 主通道）
        parseStructuredKeyValueLines(imageId, cleanedRaw, subcategoryDepth, onnxTagRules)?.let { return it }

        // 宽容单行/全角键值提取（修复 Gemma 4 截断或省略引号/花括号，如 `json category ： 插画 ， subcategory ： ... ， tag ： ... ， description ： ... ， exposure ：`）
        parseLooseInlineKeyValues(imageId, cleanedRaw, subcategoryDepth, onnxTagRules)?.let { return it }

        // 若整个非 JSON 输出都是提示词模板复读（如截图中的 category : 动漫/游戏/漫画/...），拒绝入库
        if (isPromptEcho(cleanedRaw)) {
            return ClassificationResult(
                id = imageId,
                category = null,
                subcategory = null,
                tags = emptyList(),
                description = null,
                confidence = 0f,
                nsfw = null,
                error = "端侧小模型复读了提示词模板，未能有效识别图片"
            )
        }

        val fallbackDesc = cleanedRaw
            .replace(Regex("[{}\\[\\]\"`]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(140)
        val fallbackCategory = inferCategoryFromText(fallbackDesc)
        return ClassificationResult(
            id = imageId,
            category = fallbackCategory,
            subcategory = null,
            tags = listOf(fallbackCategory),
            description = fallbackDesc.ifBlank { null },
            confidence = 0.65f,
            nsfw = inferNsfwFromText(fallbackDesc),
            error = null
        )
    }

    /**
     * 宽容解析单行/多行半结构化键值串（兼容无花括号、全角冒号/逗号、`tag` 单数键名与末尾截断字段）。
     */
    private fun parseLooseInlineKeyValues(
        imageId: String,
        cleanedRaw: String,
        subcategoryDepth: Int,
        onnxTagRules: OnnxTagRulesConfig?
    ): ClassificationResult? {
        val anchorRegex = Regex(
            """(?i)(?:^|[\s,，;；{}\[\]"'`])(category|subcategory|sub-category|subject|tags?|keywords?|description|caption|summary|exposure|attire|rating|nsfw|分类|主分类|子分类|细分类|标签|描述|尺度)\s*["']?\s*[:：]"""
        )
        val matches = anchorRegex.findAll(cleanedRaw).toList()
        if (matches.size < 2) return null

        val fields = linkedMapOf<String, String>()
        for (i in matches.indices) {
            val m = matches[i]
            val key = m.groupValues[1].lowercase()
            val valueStart = m.range.last + 1
            val valueEnd = if (i + 1 < matches.size) matches[i + 1].range.first else cleanedRaw.length
            if (valueStart > valueEnd) continue
            val rawVal = cleanedRaw.substring(valueStart, valueEnd)
                .trim()
                .trimEnd(',', '，', ';', '；', '}', ']', ' ')
                .trim('"', '\'', '`', ' ')
            if (rawVal.isNotBlank()) {
                fields.putIfAbsent(key, rawVal)
            }
        }
        if (fields.isEmpty()) return null

        val rawCat = (fields["category"] ?: fields["分类"] ?: fields["主分类"]).orEmpty()
        val rawSub = (fields["subcategory"] ?: fields["sub-category"] ?: fields["subject"] ?: fields["子分类"] ?: fields["细分类"]).orEmpty()
        val rawTagsStr = (fields["tags"] ?: fields["tag"] ?: fields["keywords"] ?: fields["标签"]).orEmpty()
        val rawDesc = (fields["description"] ?: fields["caption"] ?: fields["summary"] ?: fields["描述"]).orEmpty()
        val rawExposure = (fields["exposure"] ?: fields["attire"] ?: fields["rating"] ?: fields["尺度"]).orEmpty()
        val rawNsfw = fields["nsfw"]

        val safeDesc = rawDesc.takeIf { it.isNotBlank() && !isPromptEcho(it) }?.take(180)
        val mappedCat = mapCategoryToChinese(rawCat).ifBlank {
            inferCategoryFromText(listOfNotNull(safeDesc, rawSub.takeUnless { isPromptEcho(it) }, rawTagsStr.takeUnless { isPromptEcho(it) }).joinToString(" "))
        }
        val safeSub = if (subcategoryDepth <= 0 || rawSub.isBlank() || isPromptEcho(rawSub) || rawSub.equals("none", ignoreCase = true)) {
            null
        } else {
            rawSub.split('/', '\\', '>', '＞')
                .map { sanitizePathSegment(it) }
                .filter { it.isNotBlank() && !it.equals(mappedCat, ignoreCase = true) && !isPromptEcho(it) }
                .take(subcategoryDepth.coerceIn(1, 3))
                .joinToString("/")
                .takeIf { it.isNotBlank() }
        }

        val splitTags = rawTagsStr
            .removePrefix("[").removeSuffix("]")
            .split(',', '，', '、', ';', '；')
            .map { it.trim().trim('"', '\'', '[', ']', ' ') }
            .filter { it.isNotBlank() }
        val localizedTags = localizeAndFilterTags(splitTags, onnxTagRules)
            .ifEmpty { listOfNotNull(safeSub, mappedCat).distinct() }

        val explicitNumeric = rawNsfw?.trim()?.lowercase()?.let { tok ->
            when (tok) {
                "true", "yes" -> 0.92f
                "false", "no", "safe" -> 0.02f
                else -> Regex("""[0-9]+(?:\.[0-9]+)?%?""").find(tok)?.value?.let { num ->
                    val v = num.removeSuffix("%").toFloatOrNull()
                    if (v != null && v > 1f && v <= 100f) v / 100f else v
                }
            }
        }
        val nsfwVal = calibrateNsfwScore(
            explicitNumeric = explicitNumeric,
            exposureLabel = rawExposure,
            tags = splitTags + localizedTags,
            description = listOfNotNull(safeDesc, safeSub).joinToString(" ")
        )

        if (safeDesc == null && safeSub == null && splitTags.all { isPromptEcho(it) } && isPromptEcho(rawCat)) {
            return null
        }

        return ClassificationResult(
            id = imageId,
            category = mappedCat.ifBlank { "日常图片" },
            subcategory = safeSub,
            tags = localizedTags.ifEmpty { listOf(mappedCat.ifBlank { "日常图片" }) },
            description = safeDesc,
            confidence = 0.82f,
            nsfw = nsfwVal.coerceIn(0f, 1f),
            error = null
        )
    }

    private fun parseFlexibleTags(raw: JsonElement?): List<String> {
        if (raw == null || raw.isJsonNull) return emptyList()
        val out = mutableListOf<String>()
        when {
            raw.isJsonArray -> {
                for (el in raw.asJsonArray) {
                    if (el.isJsonPrimitive) {
                        val v = el.asString.trim().trim('#')
                        if (v.isNotBlank()) out.add(v)
                    }
                }
            }
            raw.isJsonPrimitive -> {
                raw.asString.split(',', '，', '、', ';', '；', '\n')
                    .map { it.trim().trim('#') }
                    .filter { it.isNotBlank() }
                    .forEach { out.add(it) }
            }
        }
        return out.distinct()
    }

    private fun parseFlexibleFloat(raw: JsonElement?, defaultVal: Float): Float {
        if (raw == null || raw.isJsonNull || !raw.isJsonPrimitive) return defaultVal
        val prim = raw.asJsonPrimitive
        return when {
            prim.isNumber -> prim.asFloat
            prim.isBoolean -> if (prim.asBoolean) 0.9f else 0.05f
            prim.isString -> {
                val lower = prim.asString.trim().lowercase()
                when {
                    lower == "true" || lower == "yes" || lower == "r18" -> 0.9f
                    lower == "false" || lower == "no" || lower == "safe" -> 0.05f
                    else -> lower.removeSuffix("%").toFloatOrNull()?.let { v ->
                        if (v > 1.0f && v <= 100f) v / 100f else v
                    } ?: defaultVal
                }
            }
            else -> defaultVal
        }
    }

    private fun sanitizePathSegment(raw: String): String {
        return raw.trim()
            .replace(Regex("[\\\\:*?\"<>|\\r\\n]"), "")
            .trim('/', '.', ' ')
            .take(24)
    }

    private fun JsonObject.optObj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.optArr(key: String) =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.optStr(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString ?: ""

    private fun JsonObject.optLong(key: String, defaultVal: Long): Long =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asLong }.getOrNull() ?: defaultVal
}
