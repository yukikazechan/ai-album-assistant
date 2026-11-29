package com.example.albumassistant.data.service

/**
 * 两步协同分类策略与结果融合引擎（纯 Kotlin，可直接在 JVM 单元测试验证）：
 *
 * - [STRATEGY_COLLABORATIVE]（默认推荐 — 框架 + 细分）：
 *   Stage 1（本地 ONNX 或云端决策模型）先对全部图片建立稳定的一级分类框架、基础特征标签与校准 NSFW；
 *   Stage 2（本地 MNN VLM 或云端视觉大模型）携带 Stage 1 先验框架专注细分作品/角色/场景并生成自然描述；
 *   最终融合两边优势（稳定框架 + 精细子分类 + 校准 NSFW）。
 *
 * - [STRATEGY_VLM_THEN_DECISION]（视觉提细 → 决策规划）：
 *   Stage 1 由视觉大模型先看图提炼具体画面内容、作品角色与自然描述；
 *   Stage 2 由决策模型（或本地 ONNX 分类头）在统一词表框架下定大类、补标准标签与校准 NSFW。
 *
 * - [STRATEGY_ROUTING]（极速分流省流）：
 *   常规图由 Stage 1 一步直出，命中复杂细分类目时再进入 Stage 2 精标（同样携带先验并融合校准 NSFW）。
 */
object TwoStageFusionHelper {

    const val STRATEGY_COLLABORATIVE = "collaborative"
    const val STRATEGY_VLM_THEN_DECISION = "vlm_then_decision"
    const val STRATEGY_ROUTING = "routing"

    private val GENERIC_CATEGORIES = setOf(
        "", "未分类", "日常图片", "其他", "其它", "未知", "other", "unknown", "misc"
    )

    fun normalizeStrategy(raw: String?): String = when (raw?.trim()?.lowercase()) {
        STRATEGY_VLM_THEN_DECISION -> STRATEGY_VLM_THEN_DECISION
        STRATEGY_ROUTING -> STRATEGY_ROUTING
        else -> STRATEGY_COLLABORATIVE
    }

    /**
     * 为 Stage 2 视觉大模型构造极简高密度 Stage 1 框架先验提示（控制极短 Token，不拖慢端侧 MNN Prefill）
     */
    fun buildStage1PriorHintForVlm(
        stage1: ClassificationResult,
        compactEnglish: Boolean = false
    ): String {
        val cat = stage1.category?.trim().orEmpty()
        val topTags = stage1.tags
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("PT") }
            .distinct()
            .take(6)
        val nsfwPct = ((stage1.nsfw ?: 0f).coerceIn(0f, 1f) * 100f).toInt()
        if (cat.isBlank() && topTags.isEmpty()) return ""

        return if (compactEnglish) {
            buildString {
                append("Prior framework: ")
                if (cat.isNotBlank()) append("category=").append(cat)
                if (topTags.isNotEmpty()) {
                    if (cat.isNotBlank()) append(", ")
                    append("detected tags=").append(topTags.joinToString(", "))
                }
                append(". Keep this framework accurate and refine specific subject/character/scene.")
            }
        } else {
            buildString {
                append("前置模型框架参考：")
                if (cat.isNotBlank()) append("初定大类「").append(cat).append("」")
                if (topTags.isNotEmpty()) {
                    append("，识别特征「").append(topTags.joinToString("、")).append("」")
                }
                if (nsfwPct >= 20) {
                    append("，初评尺度约").append(nsfwPct).append("%")
                }
                append("。请在此框架下专注补全精细子分类（具体作品/角色/场景）、补充遗漏细节并写一句话中文描述。")
            }
        }
    }

    /**
     * 融合策略 A（框架 + 细分）：Stage 1（ONNX / 决策模型）定框架 + Stage 2（VLM）做细分
     */
    fun fuseFrameworkWithVlm(
        stage1: ClassificationResult,
        stage2: ClassificationResult
    ): ClassificationResult {
        if (stage2.error != null) return stage1
        if (stage1.error != null) return stage2

        val s1Cat = stage1.category?.trim().orEmpty()
        val s2Cat = stage2.category?.trim().orEmpty()
        val s1Specific = s1Cat.lowercase() !in GENERIC_CATEGORIES
        val s2Specific = s2Cat.lowercase() !in GENERIC_CATEGORIES

        // 主分类框架优先保留 Stage 1 稳定大类，除非 Stage 1 泛化或 Stage 2 置信度显著更高且非泛化
        val finalCategory = when {
            !s1Specific && s2Specific -> s2Cat
            s1Specific && !s2Specific -> s1Cat
            s1Specific && s2Specific -> {
                if (stage2.confidence >= 0.88f && stage1.confidence < 0.72f) s2Cat else s1Cat
            }
            else -> s2Cat.ifBlank { s1Cat }.ifBlank { "日常图片" }
        }

        // 精细子分类优先采纳 VLM 产出的作品/角色/具体主题，去重掉与主分类重名的段
        val rawSub = stage2.subcategory?.trim().takeIf { !it.isNullOrBlank() }
            ?: stage1.subcategory?.trim().takeIf { !it.isNullOrBlank() }
        val finalSub = rawSub?.takeUnless { it.equals(finalCategory, ignoreCase = true) }

        // 标签融合：保留 VLM 语义细化标签 + Stage 1 精准视觉标签
        val mergedTags = (stage2.tags + stage1.tags)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(12)

        val finalDesc = stage2.description?.trim()?.takeIf { it.isNotBlank() }
            ?: stage1.description?.trim()?.takeIf { it.isNotBlank() }

        val finalNsfw = fuseCalibratedNsfw(
            calibratedStageNsfw = stage1.nsfw,
            vlmNsfw = stage2.nsfw
        )

        return stage2.copy(
            category = finalCategory,
            subcategory = finalSub,
            tags = mergedTags.ifEmpty { listOf(finalCategory) },
            description = finalDesc,
            confidence = maxOf(stage1.confidence, stage2.confidence).coerceIn(0.1f, 1f),
            nsfw = finalNsfw,
            error = null
        )
    }

    /**
     * 融合策略 B（视觉提细 → 决策规划）：Stage 1（VLM）提具体内容 + Stage 2（决策/ONNX）做统一分类框架规划
     */
    fun fuseVlmWithDecisionPlanner(
        vlmResult: ClassificationResult,
        plannerResult: ClassificationResult
    ): ClassificationResult {
        if (plannerResult.error != null) return vlmResult
        if (vlmResult.error != null) return plannerResult

        val plannerCat = plannerResult.category?.trim().orEmpty()
        val vlmCat = vlmResult.category?.trim().orEmpty()
        val finalCategory = if (plannerCat.lowercase() !in GENERIC_CATEGORIES) {
            plannerCat
        } else {
            vlmCat.ifBlank { plannerCat }.ifBlank { "日常图片" }
        }

        val finalSub = vlmResult.subcategory?.trim()?.takeIf {
            it.isNotBlank() && !it.equals(finalCategory, ignoreCase = true)
        } ?: plannerResult.subcategory?.trim()?.takeIf {
            it.isNotBlank() && !it.equals(finalCategory, ignoreCase = true)
        }

        // 决策/词表规划标签置前确保全库检索一致性，随后拼入 VLM 具体细节标签
        val mergedTags = (plannerResult.tags + vlmResult.tags)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(12)

        val finalDesc = vlmResult.description?.trim()?.takeIf { it.isNotBlank() }
            ?: plannerResult.description?.trim()?.takeIf { it.isNotBlank() }

        val finalNsfw = fuseCalibratedNsfw(
            calibratedStageNsfw = plannerResult.nsfw,
            vlmNsfw = vlmResult.nsfw
        )

        return vlmResult.copy(
            category = finalCategory,
            subcategory = finalSub,
            tags = mergedTags.ifEmpty { listOf(finalCategory) },
            description = finalDesc,
            confidence = maxOf(plannerResult.confidence, vlmResult.confidence).coerceIn(0.1f, 1f),
            nsfw = finalNsfw,
            error = null
        )
    }

    /**
     * 校准 NSFW 融合：
     * 解决小参数对齐 VLM（如 Qwen 0.8B/4B 恒 0%、FastVLM 恒 5%）低估敏感尺度的问题——
     * 当 VLM 保守输出 <= 8% 而校准分类器（ONNX WD14/Camie 或决策模型）检出 >= 15% 时，信任校准分类器；
     * 当 VLM 明确检出高暴露特征而分类器漏检时，同样不压低结果。
     */
    fun fuseCalibratedNsfw(
        calibratedStageNsfw: Float?,
        vlmNsfw: Float?
    ): Float? {
        val c = calibratedStageNsfw?.coerceIn(0f, 1f)
        val v = vlmNsfw?.coerceIn(0f, 1f)
        if (c == null) return v
        if (v == null) return c
        return when {
            v <= 0.08f && c >= 0.15f -> c
            c <= 0.08f && v >= 0.25f -> v
            else -> maxOf(c, (c * 0.65f + v * 0.35f)).coerceIn(0f, 1f)
        }
    }
}
