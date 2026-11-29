package com.example.albumassistant.data.service

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 跨批次分类规范化引擎（解决 1000+ 图片分批处理时的路径漂移，如「游戏/原神/胡桃」与「游戏/二次元/胡桃」分裂）。
 *
 * 三层规范化架构（纯 JVM 实现，全量单元测试覆盖）：
 * - Layer 1: 确定性结构归并（双语别名归一 + 泛化中间层清理 + 缺失中间层补齐 + 跨主类同尾部多数派归一）
 * - Layer 2: 决策模型校准归并（Gemini Decisions / TypeSafe Jev / OpenAI Decisions，0 输出 Token，仅从真实目录中选或保留原样，零幻觉）
 * - Layer 3: 生成式大模型 Schema 归并（OpenAI / Gemini / Claude 强结构化输出，带传递闭包收敛与防环校验）
 */
object TaxonomyNormalizer {

    data class PathFrequency(
        val category: String,
        val subcategory: String?,
        val count: Int
    ) {
        val fullPath: String
            get() = if (subcategory.isNullOrBlank()) category.trim() else "${category.trim()}/${subcategory.trim()}"
    }

    data class MergeRule(
        val fromPath: String,
        val toPath: String,
        val reason: String,
        val confidence: Float = 1.0f
    )

    data class NormalizationPlan(
        val pathMapping: Map<String, Pair<String, String?>>,
        val merges: List<MergeRule>
    )

    data class AmbiguousCandidate(
        val sourcePath: String,
        val sourceCount: Int,
        val candidateTargets: List<String>
    )

    /**
     * 常见泛化/占位中间目录名（例如「游戏/二次元/胡桃」里的「二次元」，或「动漫/同人/芙宁娜」里的「同人」）
     */
    private val GENERIC_MIDDLE_SEGMENTS: Set<String> = setOf(
        "二次元", "动漫", "游戏", "插画", "漫画", "同人", "同人图", "角色", "人物",
        "美图", "壁纸", "图片", "图集", "合集", "精选", "其他", "杂图", "未分类", "原创",
        "少女", "美少女", "女性", "男性", "女孩", "男孩",
        "anime", "game", "games", "character", "characters", "illustration", "fanart",
        "art", "artwork", "misc", "other", "general", "girl", "girls", "boy", "boys"
    )

    private val NOISE_LEAF_SUFFIXES: List<String> = listOf(
        "同人图", "同人画", "同人", "壁纸", "美图", "立绘", "插画", "写真", "合集", "图集", "表情包", "cosplay", "fanart"
    )

    /**
     * 常见作品与高频角色的双语标准译名归一表
     */
    private val BILINGUAL_SEGMENT_ALIASES: Map<String, String> = mapOf(
        // 热门游戏作品
        "genshin impact" to "原神",
        "genshin" to "原神",
        "honkai: star rail" to "崩坏星穹铁道",
        "honkai star rail" to "崩坏星穹铁道",
        "star rail" to "崩坏星穹铁道",
        "hsr" to "崩坏星穹铁道",
        "崩坏：星穹铁道" to "崩坏星穹铁道",
        "星穹铁道" to "崩坏星穹铁道",
        "honkai impact 3rd" to "崩坏3",
        "honkai impact" to "崩坏3",
        "blue archive" to "蔚蓝档案",
        "ba" to "蔚蓝档案",
        "碧蓝档案" to "蔚蓝档案",
        "azur lane" to "碧蓝航线",
        "arknights" to "明日方舟",
        "zenless zone zero" to "绝区零",
        "zzz" to "绝区零",
        "wuthering waves" to "鸣潮",
        "wuwa" to "鸣潮",
        "fate/grand order" to "FGO",
        "fate grand order" to "FGO",
        "fgo" to "FGO",
        "touhou" to "东方Project",
        "touhou project" to "东方Project",
        "东方" to "东方Project",
        "nikke" to "胜利女神NIKKE",
        "goddess of victory: nikke" to "胜利女神NIKKE",
        "girls' frontline" to "少女前线",
        "girls frontline" to "少女前线",
        "uma musume" to "赛马娘",
        "umamusume" to "赛马娘",
        "project sekai" to "世界计划",
        "vocaloid" to "VOCALOID",
        "hololive" to "Hololive",
        "vtuber" to "VTuber",
        "virtual youtuber" to "VTuber",
        // 高频角色双语归一
        "hu tao" to "胡桃",
        "hutao" to "胡桃",
        "raiden shogun" to "雷电将军",
        "furina" to "芙宁娜",
        "nahida" to "纳西妲",
        "ganyu" to "甘雨",
        "keqing" to "刻晴",
        "yae miko" to "八重神子",
        "kamisato ayaka" to "神里绫华",
        "firefly" to "流萤",
        "kafka" to "卡芙卡",
        "silver wolf" to "银狼",
        "march 7th" to "三月七",
        "acheron" to "黄泉",
        "hatsune miku" to "初音未来",
        "rem" to "雷姆",
        "asuka" to "明日香",
        "frieren" to "芙莉莲"
    )

    private val KNOWN_GAME_WORK_KEYWORDS: Set<String> = setOf(
        "genshin", "原神", "honkai", "崩坏", "星穹铁道", "blue archive", "蔚蓝档案", "碧蓝档案",
        "azur lane", "碧蓝航线", "arknights", "明日方舟", "zenless", "绝区零", "wuthering", "鸣潮",
        "fate/grand order", "fgo", "nikke", "girls' frontline", "少女前线", "uma musume", "赛马娘",
        "touhou", "东方", "pokemon", "宝可梦", "league of legends", "英雄联盟", "final fantasy", "最终幻想",
        "zelda", "塞尔达", "elden ring", "minecraft", "valorant", "overwatch"
    )

    fun isKnownGameWork(name: String): Boolean {
        val lower = name.lowercase()
        return KNOWN_GAME_WORK_KEYWORDS.any { lower.contains(it) }
    }

    fun canonicalizeSegment(raw: String): String {
        val cleaned = raw.trim()
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty()) return ""
        return BILINGUAL_SEGMENT_ALIASES[cleaned.lowercase()] ?: cleaned
    }

    fun splitFullPath(fullPath: String): Pair<String, String?> {
        val parts = fullPath.split("/", "\\")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return "其他" to null
        val cat = parts.first()
        val sub = parts.drop(1).joinToString("/").takeIf { it.isNotBlank() }
        return cat to sub
    }

    // ==================== Layer 1: Deterministic Structural Canonicalizer ====================

    /**
     * 确定性跨批次路径归并：
     * 1. 双语别名 + 主分类同义词归一（游戏/Genshin Impact/Hu Tao -> 游戏/原神/胡桃）
     * 2. 泛化中间层归并（游戏/二次元/胡桃 -> 游戏/原神/胡桃）
     * 3. 缺失中间层补齐（游戏/胡桃 -> 游戏/原神/胡桃，当「胡桃」唯一归属「原神」时）
     * 4. 同子路径跨主类多数派归并（动漫/原神/胡桃 [2] -> 游戏/原神/胡桃 [15]）
     * 5. 大小写/空白差异归并到高频拼写
     */
    fun buildDeterministicPlan(
        frequencies: List<PathFrequency>,
        maxDepth: Int = 3
    ): NormalizationPlan {
        if (frequencies.isEmpty()) return NormalizationPlan(emptyMap(), emptyList())

        val existingPrimaries = frequencies.map { it.category.trim() }.filter { it.isNotEmpty() }.distinct()
        val rawToStep1 = linkedMapOf<String, String>()
        val step1Counts = linkedMapOf<String, Int>()
        val lowerToBestSpelling = mutableMapOf<String, Pair<String, Int>>()

        // Step 1: 单路径内规范化（主分类同义词 + 双语分段别名 + 去重主类前缀）
        frequencies.forEach { freq ->
            val origFull = freq.fullPath
            val normCat = ClassificationEngine.normalizeCategory(freq.category, existingPrimaries)
                ?: freq.category.trim().ifEmpty { "其他" }
            val subParts = freq.subcategory.orEmpty()
                .split("/", "\\", ">", "|", "｜")
                .map { canonicalizeSegment(it) }
                .filter { it.isNotEmpty() }
                .dropWhile { it.equals(normCat, ignoreCase = true) }
                .distinctBy { it.lowercase() }
                .take((maxDepth - 1).coerceAtLeast(0))
            val step1Path = if (subParts.isEmpty()) normCat else "$normCat/${subParts.joinToString("/")}"
            rawToStep1[origFull] = step1Path
            step1Counts[step1Path] = (step1Counts[step1Path] ?: 0) + freq.count

            val lowerKey = step1Path.lowercase()
            val prev = lowerToBestSpelling[lowerKey]
            if (prev == null || freq.count > prev.second) {
                lowerToBestSpelling[lowerKey] = step1Path to freq.count
            }
        }

        // 统一大小写拼写到高频版本
        val canonicalCounts = linkedMapOf<String, Int>()
        step1Counts.forEach { (p, cnt) ->
            val best = lowerToBestSpelling[p.lowercase()]?.first ?: p
            canonicalCounts[best] = (canonicalCounts[best] ?: 0) + cnt
        }
        rawToStep1.keys.toList().forEach { orig ->
            val s1 = rawToStep1[orig]!!
            rawToStep1[orig] = lowerToBestSpelling[s1.lowercase()]?.first ?: s1
        }

        // 按频次从高到低排序的所有候选路径
        val rankedPaths = canonicalCounts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key.count { ch -> ch == '/' } })
            .map { it.key }

        // 构建按尾段（leaf）索引：仅收录非泛化尾段
        val specificByLeaf = mutableMapOf<String, MutableList<Pair<String, Int>>>()
        val bySubTail = mutableMapOf<String, MutableList<Pair<String, Int>>>()

        rankedPaths.forEach { path ->
            val cnt = canonicalCounts[path] ?: 1
            val segs = path.split('/')
            if (segs.size >= 3) {
                val middle = segs.subList(1, segs.size - 1)
                val leaf = segs.last().lowercase()
                val middleIsSpecific = middle.none { it.lowercase() in GENERIC_MIDDLE_SEGMENTS }
                if (middleIsSpecific && leaf !in GENERIC_MIDDLE_SEGMENTS) {
                    specificByLeaf.getOrPut(leaf) { mutableListOf() }.add(path to cnt)
                }
            }
            if (segs.size >= 2) {
                val subTail = segs.drop(1).joinToString("/").lowercase()
                if (subTail.split('/').none { it in GENERIC_MIDDLE_SEGMENTS }) {
                    bySubTail.getOrPut(subTail) { mutableListOf() }.add(path to cnt)
                }
            }
        }

        val step2Redirect = mutableMapOf<String, Pair<String, String>>() // from -> (to, reason)

        for (path in rankedPaths) {
            val segs = path.split('/')
            val cnt = canonicalCounts[path] ?: 1
            if (segs.size < 2) continue
            val cat = segs.first()
            val leaf = segs.last().lowercase()

            // 规则 0: 尾部噪声后缀归并（例：游戏/原神/胡桃同人图 -> 游戏/原神/胡桃）
            val strippedLeaf = stripNoiseSuffix(segs.last())
            if (strippedLeaf != null) {
                val strippedPath = (segs.dropLast(1) + strippedLeaf).joinToString("/")
                val matchedClean = rankedPaths.firstOrNull { it.equals(strippedPath, ignoreCase = true) && it != path }
                if (matchedClean != null) {
                    step2Redirect[path] = matchedClean to "尾部冗余后缀归并"
                    continue
                }
            }

            // 规则 A: 泛化中间层漂移（例：游戏/二次元/胡桃 -> 游戏/原神/胡桃）
            if (segs.size >= 3 && leaf !in GENERIC_MIDDLE_SEGMENTS) {
                val middle = segs.subList(1, segs.size - 1)
                val hasGenericMiddle = middle.any { it.lowercase() in GENERIC_MIDDLE_SEGMENTS }
                if (hasGenericMiddle) {
                    val candidates = specificByLeaf[leaf].orEmpty()
                    val sameCatBest = candidates.firstOrNull { it.first.startsWith("$cat/") && it.first != path }
                    val uniqueAnyCatBest = if (candidates.size == 1 && candidates.first().first != path) candidates.first() else null
                    val target = sameCatBest ?: uniqueAnyCatBest
                    if (target != null) {
                        step2Redirect[path] = target.first to "泛化中间层归并"
                        continue
                    }
                }
            }

            // 规则 B: 缺失中间层补齐（例：游戏/胡桃 -> 游戏/原神/胡桃，仅当同主类下该角色唯一对应一个作品时）
            if (segs.size == 2 && leaf !in GENERIC_MIDDLE_SEGMENTS) {
                val sameCatSpecific = specificByLeaf[leaf].orEmpty().filter { it.first.startsWith("$cat/") }
                if (sameCatSpecific.size == 1) {
                    val target = sameCatSpecific.first()
                    if (target.first != path) {
                        step2Redirect[path] = target.first to "补齐作品层级"
                        continue
                    }
                }
            }

            // 规则 C: 跨主类但子路径完全一致的多数派归并（例：动漫/原神/胡桃 [2] -> 游戏/原神/胡桃 [12]）
            val subTail = segs.drop(1).joinToString("/").lowercase()
            val tailGroup = bySubTail[subTail].orEmpty()
            if (tailGroup.size >= 2) {
                val dominant = tailGroup.first()
                if (dominant.first != path && dominant.second >= cnt * 2) {
                    step2Redirect[path] = dominant.first to "跨主类同子路径归一"
                }
            }
        }

        // 组合 Step1 + Step2 并做传递闭包压缩
        val finalMapping = linkedMapOf<String, Pair<String, String?>>()
        val merges = mutableListOf<MergeRule>()

        frequencies.forEach { freq ->
            val orig = freq.fullPath
            val s1 = rawToStep1[orig] ?: orig
            var target = s1
            var reason = if (s1 != orig) "规范化/双语别名归一" else ""
            val visited = mutableSetOf(target)
            while (step2Redirect.containsKey(target)) {
                val (next, nextReason) = step2Redirect[target]!!
                if (!visited.add(next)) break
                target = next
                reason = nextReason
            }
            val (toCat, toSub) = splitFullPath(target)
            finalMapping[orig] = toCat to toSub
            if (target != orig) {
                merges.add(MergeRule(fromPath = orig, toPath = target, reason = reason.ifEmpty { "结构规范化" }))
            }
        }

        return NormalizationPlan(finalMapping, merges)
    }

    // ==================== Layer 2: Ambiguous Candidate Discovery for Decision / LLM ====================

    /**
     * 在确定性归并后，筛出仍可能存在语义重复的低频/长尾路径及其最相关的候选规范目录，
     * 供决策模型（单次 0 输出 Token）或生成式大模型做最终仲裁。
     */
    fun findAmbiguousCandidatesForAi(
        frequencies: List<PathFrequency>,
        maxSources: Int = 80,
        maxTargetsPerSource: Int = 8
    ): List<AmbiguousCandidate> {
        if (frequencies.size < 2) return emptyList()
        val sorted = frequencies
            .sortedWith(compareByDescending<PathFrequency> { it.count }.thenByDescending { it.fullPath.count { ch -> ch == '/' } })
        if (sorted.size < 2) return emptyList()

        val candidates = mutableListOf<AmbiguousCandidate>()
        for (idx in sorted.indices.reversed()) {
            val item = sorted[idx]
            val itemSegs = item.fullPath.split('/').map { it.lowercase() }
            val scoredTargets = sorted
                .filterIndexed { targetIdx, target ->
                    target.fullPath != item.fullPath &&
                        (target.count > item.count || (target.count == item.count && targetIdx < idx))
                }
                .mapNotNull { target ->
                    val targetSegs = target.fullPath.split('/').map { it.lowercase() }
                    val score = computePathAffinityScore(itemSegs, targetSegs)
                    if (score >= 0.65f) target.fullPath to (score + (target.count.coerceAtMost(20) * 0.02f)) else null
                }
                .sortedByDescending { it.second }
                .take(maxTargetsPerSource)
                .map { it.first }

            if (scoredTargets.isNotEmpty()) {
                candidates.add(
                    AmbiguousCandidate(
                        sourcePath = item.fullPath,
                        sourceCount = item.count,
                        candidateTargets = scoredTargets
                    )
                )
            }
            if (candidates.size >= maxSources) break
        }
        return candidates
    }

    private fun stripNoiseSuffix(segment: String): String? {
        val trimmed = segment.trim()
        val lower = trimmed.lowercase()
        for (suffix in NOISE_LEAF_SUFFIXES) {
            if (lower.endsWith(suffix) && trimmed.length > suffix.length + 1) {
                return trimmed.substring(0, trimmed.length - suffix.length).trim('-', '_', ' ')
                    .takeIf { it.length >= 2 }
            }
        }
        return null
    }

    private fun computePathAffinityScore(a: List<String>, b: List<String>): Float {
        var score = 0f
        if (a.firstOrNull() == b.firstOrNull()) score += 0.4f
        val aTail = a.drop(1).toSet()
        val bTail = b.drop(1).toSet()
        val overlap = aTail.intersect(bTail).filter { it !in GENERIC_MIDDLE_SEGMENTS }
        if (overlap.isNotEmpty()) score += 1.5f * overlap.size

        // 字符级子串包含（例：「胡桃」vs「胡桃同人」）
        val aLeaf = a.lastOrNull().orEmpty()
        val bLeaf = b.lastOrNull().orEmpty()
        if (aLeaf.length >= 2 && bLeaf.length >= 2) {
            if (aLeaf.contains(bLeaf) || bLeaf.contains(aLeaf)) {
                score += 1.2f
            } else {
                val dice = bigramDice(aLeaf, bLeaf)
                if (dice >= 0.45f) {
                    score += dice * 1.4f
                }
            }
        }
        // 同主类下若任一路径含泛化中间段（如「二次元」「原创」「少女」），提升与同主类具体路径的匹配度
        if (a.firstOrNull() == b.firstOrNull() && a.size >= 3 && b.size >= 3) {
            val aHasGen = a.subList(1, a.size - 1).any { it in GENERIC_MIDDLE_SEGMENTS }
            val bHasGen = b.subList(1, b.size - 1).any { it in GENERIC_MIDDLE_SEGMENTS }
            if (aHasGen != bHasGen) {
                val leafDice = bigramDice(aLeaf, bLeaf)
                if (leafDice >= 0.35f) score += 0.8f
            }
        }
        return score
    }

    private fun bigramDice(a: String, b: String): Float {
        if (a.length < 2 || b.length < 2) return 0f
        val aGrams = (0 until a.length - 1).map { a.substring(it, it + 2) }.toSet()
        val bGrams = (0 until b.length - 1).map { b.substring(it, it + 2) }.toSet()
        if (aGrams.isEmpty() || bGrams.isEmpty()) return 0f
        val inter = aGrams.intersect(bGrams).size
        return (2f * inter) / (aGrams.size + bGrams.size).toFloat()
    }

    // ==================== Layer 2A: Decision Model Merge Request & Parser ====================

    data class DecisionMergeContext(
        val questionToSource: Map<String, String>,
        val questionChoiceToTarget: Map<String, Map<String, String>>
    )

    fun buildDecisionMergeContext(candidates: List<AmbiguousCandidate>): DecisionMergeContext {
        val qToSource = linkedMapOf<String, String>()
        val qChoiceMap = linkedMapOf<String, Map<String, String>>()
        candidates.forEachIndexed { idx, cand ->
            val qKey = "merge_%02d".format(idx)
            qToSource[qKey] = cand.sourcePath
            val cMap = linkedMapOf<String, String>()
            cand.candidateTargets.forEachIndexed { tIdx, targetPath ->
                cMap["opt_$tIdx"] = targetPath
            }
            cMap["keep_as_is"] = cand.sourcePath
            qChoiceMap[qKey] = cMap
        }
        return DecisionMergeContext(qToSource, qChoiceMap)
    }

    fun buildGeminiDecisionMergeRequest(
        modelName: String,
        candidates: List<AmbiguousCandidate>,
        ctx: DecisionMergeContext
    ): JsonObject {
        val stateText = buildString {
            appendLine("You are normalizing album folder taxonomy paths across batches.")
            appendLine("Merge a source folder into an existing canonical folder ONLY when they represent the exact same work/character/concept with drifted wording or a generic middle folder (e.g. '游戏/二次元/胡桃' -> '游戏/原神/胡桃').")
            appendLine("If the source folder is genuinely a different character, different IP, or distinct topic, choose keep_as_is.")
        }
        val questions = JsonObject()
        candidates.forEachIndexed { idx, cand ->
            val qKey = "merge_%02d".format(idx)
            val choiceMap = ctx.questionChoiceToTarget[qKey].orEmpty()
            questions.add(qKey, JsonObject().apply {
                addProperty("type", "choice")
                addProperty(
                    "instructions",
                    "Source folder '${cand.sourcePath}' (${cand.sourceCount} images): should it merge into one of these canonical folders, or stay separate?"
                )
                add("criteria", JsonObject().apply {
                    choiceMap.forEach { (optKey, targetPath) ->
                        if (optKey == "keep_as_is") {
                            addProperty(optKey, "Keep '${cand.sourcePath}' as its own distinct folder; none of the other options is the exact same subject.")
                        } else {
                            addProperty(optKey, "Merge into canonical folder '$targetPath' (same subject/IP/character).")
                        }
                    }
                })
            })
        }
        return JsonObject().apply {
            addProperty("model", modelName.ifBlank { "gemini-decision-1" })
            addProperty("input", stateText)
            add("questions", questions)
        }
    }

    fun buildJevDecisionMergeRequest(
        modelName: String,
        candidates: List<AmbiguousCandidate>,
        ctx: DecisionMergeContext
    ): JsonObject {
        val geminiLike = buildGeminiDecisionMergeRequest(modelName.ifBlank { "jev-latest" }, candidates, ctx)
        val stateText = geminiLike.get("input").asString
        return JsonObject().apply {
            addProperty("model", modelName.ifBlank { "jev-latest" })
            addProperty("state", stateText)
            add("questions", geminiLike.getAsJsonObject("questions"))
        }
    }

    fun buildOpenAiDecisionMergeRequest(
        modelName: String,
        candidates: List<AmbiguousCandidate>,
        ctx: DecisionMergeContext,
        structuredInput: Boolean = true
    ): JsonObject {
        val stateText = buildString {
            appendLine("You are normalizing album folder taxonomy paths across batches.")
            appendLine("Merge a source folder into an existing canonical folder ONLY when they represent the exact same work/character/concept with drifted wording or a generic middle folder.")
            appendLine("If the source folder is genuinely a different character, different IP, or distinct topic, choose keep_as_is.")
        }
        val questionsArr = JsonArray()
        candidates.forEachIndexed { idx, cand ->
            val qKey = "merge_%02d".format(idx)
            val choiceMap = ctx.questionChoiceToTarget[qKey].orEmpty()
            questionsArr.add(JsonObject().apply {
                addProperty("type", "choice")
                addProperty("name", qKey)
                addProperty(
                    "instructions",
                    "Source folder '${cand.sourcePath}' (${cand.sourceCount} images): merge into a canonical folder or keep_as_is?"
                )
                add("choices", JsonArray().apply {
                    choiceMap.forEach { (optKey, targetPath) ->
                        add(JsonObject().apply {
                            addProperty("value", optKey)
                            addProperty(
                                "description",
                                if (optKey == "keep_as_is") "Keep '${cand.sourcePath}' separate."
                                else "Merge into '$targetPath'."
                            )
                        })
                    }
                })
            })
        }
        return JsonObject().apply {
            addProperty("model", modelName.ifBlank { "gpt-6-luna" })
            if (structuredInput) {
                // 与 DecisionModelCodec.buildOpenAiDecisionsRequest 保持完全一致的结构化消息数组格式，兼容 OAI Decisions 网关的 gemini-decision-1 / gpt-6-luna
                add("input", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("role", "user")
                        add("content", JsonArray().apply {
                            add(JsonObject().apply {
                                addProperty("type", "input_text")
                                addProperty("text", stateText)
                            })
                        })
                    })
                })
            } else {
                addProperty("input", stateText)
            }
            add("questions", questionsArr)
        }
    }

    fun parseDecisionMergeResponse(
        responseBody: String,
        ctx: DecisionMergeContext,
        minConfidence: Float = 0.78f
    ): List<MergeRule> {
        @Suppress("DEPRECATION")
        val root = JsonParser().parse(responseBody).asJsonObject
        val answersEl = root.get("answers") ?: root.get("results") ?: return emptyList()
        val answerMap: Map<String, JsonObject> = when {
            answersEl.isJsonObject -> answersEl.asJsonObject.entrySet()
                .mapNotNull { (k, v) -> if (v.isJsonObject) k to v.asJsonObject else null }
                .toMap()
            answersEl.isJsonArray -> answersEl.asJsonArray
                .mapNotNull { el ->
                    if (el.isJsonObject) {
                        val obj = el.asJsonObject
                        val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString
                            ?: obj.get("question")?.takeIf { !it.isJsonNull }?.asString
                            ?: obj.get("id")?.takeIf { !it.isJsonNull }?.asString
                        if (!name.isNullOrBlank()) name to obj else null
                    } else null
                }
                .toMap()
            else -> emptyMap()
        }

        val rawMerges = mutableListOf<MergeRule>()
        ctx.questionToSource.forEach { (qKey, sourcePath) ->
            val ans = answerMap[qKey] ?: return@forEach
            val (chosen, conf) = extractDecisionChoiceAndConfidence(ans) ?: return@forEach
            if (chosen != "keep_as_is" && conf >= minConfidence) {
                val targetPath = ctx.questionChoiceToTarget[qKey]?.get(chosen)
                    ?: ctx.questionChoiceToTarget[qKey]?.values?.firstOrNull { it.equals(chosen, ignoreCase = true) }
                if (!targetPath.isNullOrBlank() && targetPath != sourcePath) {
                    rawMerges.add(
                        MergeRule(
                            fromPath = sourcePath,
                            toPath = targetPath,
                            reason = "决策模型校准归并",
                            confidence = conf
                        )
                    )
                }
            }
        }
        return flattenAcyclicMerges(rawMerges)
    }

    private fun extractDecisionChoiceAndConfidence(ans: JsonObject): Pair<String, Float>? {
        val explicitChoice = ans.get("choice")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
            ?: ans.get("value")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
            ?: ans.get("answer")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString

        val explicitConf = ans.get("confidence")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asFloat
            ?: ans.get("probability")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asFloat
            ?: ans.get("score")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asFloat

        // 从 probabilities Map 或 Array 提取最高概率选项与对应概率，兼容所有 OAI/Gemini Decisions 网关变体
        var bestProbKey: String? = null
        var bestProbVal = -1f
        var explicitChoiceProb: Float? = null
        val probsEl = ans.get("probabilities")
        when {
            probsEl != null && probsEl.isJsonObject -> {
                probsEl.asJsonObject.entrySet().forEach { (k, v) ->
                    if (v.isJsonPrimitive && v.asJsonPrimitive.isNumber) {
                        val p = v.asFloat
                        if (explicitChoice != null && k == explicitChoice) explicitChoiceProb = p
                        if (p > bestProbVal) {
                            bestProbVal = p
                            bestProbKey = k
                        }
                    }
                }
            }
            probsEl != null && probsEl.isJsonArray -> {
                probsEl.asJsonArray.forEach { el ->
                    if (el.isJsonObject) {
                        val obj = el.asJsonObject
                        val key = obj.get("value")?.takeIf { !it.isJsonNull }?.asString
                            ?: obj.get("choice")?.takeIf { !it.isJsonNull }?.asString
                            ?: obj.get("label")?.takeIf { !it.isJsonNull }?.asString
                        val p = obj.get("probability")?.takeIf { !it.isJsonNull }?.asFloat
                            ?: obj.get("confidence")?.takeIf { !it.isJsonNull }?.asFloat
                        if (key != null && p != null) {
                            if (explicitChoice != null && key == explicitChoice) explicitChoiceProb = p
                            if (p > bestProbVal) {
                                bestProbVal = p
                                bestProbKey = key
                            }
                        }
                    }
                }
            }
        }

        val finalChoice = explicitChoice ?: bestProbKey ?: return null
        val finalConf = explicitConf
            ?: explicitChoiceProb
            ?: if (bestProbVal >= 0f) bestProbVal else 0.85f
        return finalChoice to finalConf.coerceIn(0f, 1f)
    }

    // ==================== Layer 3: Generative LLM Strict Schema Merge ====================

    fun buildLlmMergeSchema(): JsonObject {
        val mergeItem = JsonObject().apply {
            addProperty("type", "object")
            add("properties", JsonObject().apply {
                add("from", JsonObject().apply { addProperty("type", "string") })
                add("to", JsonObject().apply { addProperty("type", "string") })
                add("reason", JsonObject().apply { addProperty("type", "string") })
            })
            add("required", JsonArray().apply {
                add("from")
                add("to")
                add("reason")
            })
            addProperty("additionalProperties", false)
        }
        return JsonObject().apply {
            addProperty("type", "object")
            add("properties", JsonObject().apply {
                add("merges", JsonObject().apply {
                    addProperty("type", "array")
                    add("items", mergeItem)
                })
            })
            add("required", JsonArray().apply { add("merges") })
            addProperty("additionalProperties", false)
        }
    }

    fun buildLlmMergePrompt(frequencies: List<PathFrequency>, maxDepth: Int = 3): String {
        val sorted = frequencies.sortedByDescending { it.count }.take(160)
        val lines = sorted.joinToString("\n") { "- ${it.fullPath} (${it.count}张)" }
        return """
你是相册文件夹分类规范化助手。以下是多批次图片分类后产生的全部目录及图片数量：
$lines

请仅找出**明确重复、别名分裂、或中间层漂移**的目录对并输出合并建议：
1. 例：「游戏/二次元/胡桃」与「游戏/原神/胡桃」→ 合并到更准确且高频的「游戏/原神/胡桃」。
2. 例：「游戏/Genshin Impact/Hu Tao」与「游戏/原神/胡桃」→ 合并到「游戏/原神/胡桃」。
3. 例：「动漫/VTuber」与「动漫/vtuber」→ 合并到高频写法。
4. 目标路径层级不要超过 $maxDepth 层；不同角色或不同作品绝对不要强行合并。
5. 如果没有需要合并的目录，返回 {"merges": []}。

仅返回严格 JSON：{"merges": [{"from": "旧路径", "to": "规范路径", "reason": "简短原因"}]}
""".trimIndent()
    }

    fun parseLlmMergeResponse(
        content: String,
        validSourcePaths: Set<String>
    ): List<MergeRule> {
        val cleaned = ClassificationEngine.stripReasoningAndFences(content)
        @Suppress("DEPRECATION")
        val parsed = runCatching { JsonParser().parse(cleaned) }.getOrNull() ?: return emptyList()
        if (!parsed.isJsonObject) return emptyList()
        val arr = parsed.asJsonObject.getAsJsonArray("merges") ?: return emptyList()
        val merges = mutableListOf<MergeRule>()
        arr.forEach { el ->
            if (!el.isJsonObject) return@forEach
            val obj = el.asJsonObject
            val from = obj.get("from")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val to = obj.get("to")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val reason = obj.get("reason")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (from.isNotEmpty() && to.isNotEmpty() && from != to && from in validSourcePaths) {
                merges.add(MergeRule(from, to, reason.ifBlank { "大模型语义归并" }, 0.9f))
            }
        }
        return flattenAcyclicMerges(merges)
    }

    /**
     * 传递闭包收敛 + 防环校验（若 A->B 且 B->C，则收敛为 A->C；若成环则丢弃成环边）
     */
    fun flattenAcyclicMerges(rules: List<MergeRule>): List<MergeRule> {
        val directMap = linkedMapOf<String, MergeRule>()
        rules.forEach { r ->
            if (r.fromPath != r.toPath && !directMap.containsKey(r.fromPath)) {
                directMap[r.fromPath] = r
            }
        }
        val out = mutableListOf<MergeRule>()
        directMap.forEach { (from, rule) ->
            var curr = rule.toPath
            val visited = mutableSetOf(from)
            var cycle = false
            while (directMap.containsKey(curr)) {
                if (!visited.add(curr)) {
                    cycle = true
                    break
                }
                curr = directMap[curr]!!.toPath
            }
            if (!cycle && curr != from) {
                out.add(rule.copy(toPath = curr))
            }
        }
        return out
    }

    // ==================== In-flight Live Taxonomy Registry ====================

    /**
     * 任务执行期间的线程安全实时分类词表：
     * 随着第 1 批、第 2 批...完成，实时记录高频「主类/子类」路径并回注给后续批次，
     * 显著降低 1000+ 张图片跨批次漂移概率。
     */
    class LiveTaxonomyRegistry(initialPaths: List<PathFrequency> = emptyList()) {
        private val pathCounts = ConcurrentHashMap<String, AtomicInteger>()

        init {
            initialPaths.forEach { freq ->
                val fp = freq.fullPath
                if (fp.isNotBlank()) {
                    pathCounts.computeIfAbsent(fp) { AtomicInteger(0) }.addAndGet(freq.count.coerceAtLeast(1))
                }
            }
        }

        fun record(category: String?, subcategory: String?) {
            val cat = category?.trim().orEmpty()
            if (cat.isEmpty()) return
            val sub = subcategory?.trim().orEmpty()
            val fp = if (sub.isEmpty()) cat else "$cat/$sub"
            pathCounts.computeIfAbsent(fp) { AtomicInteger(0) }.incrementAndGet()
        }

        fun snapshotTopPaths(limit: Int = 40): List<String> {
            return pathCounts.entries
                .sortedByDescending { it.value.get() }
                .take(limit)
                .map { it.key }
        }

        fun snapshotPrimaryCategories(limit: Int = 24): List<String> {
            val primaryCounts = mutableMapOf<String, Int>()
            pathCounts.forEach { (fp, cnt) ->
                val primary = fp.substringBefore('/').trim()
                if (primary.isNotEmpty()) {
                    primaryCounts[primary] = (primaryCounts[primary] ?: 0) + cnt.get()
                }
            }
            return primaryCounts.entries
                .sortedByDescending { it.value }
                .take(limit)
                .map { it.key }
        }
    }
}
