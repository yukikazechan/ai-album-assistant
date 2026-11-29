package com.example.albumassistant.data.service

import org.junit.Assert.*
import org.junit.Test

class TaxonomyNormalizerTest {

    @Test
    fun deterministicPlanMergesGenericMiddleLayerAndBilingualDrift() {
        val frequencies = listOf(
            TaxonomyNormalizer.PathFrequency("游戏", "原神/胡桃", 18),
            TaxonomyNormalizer.PathFrequency("游戏", "二次元/胡桃", 4),
            TaxonomyNormalizer.PathFrequency("游戏", "Genshin Impact/Hu Tao", 3),
            TaxonomyNormalizer.PathFrequency("游戏", "原神/胡桃同人图", 2),
            TaxonomyNormalizer.PathFrequency("游戏", "胡桃", 2),
            TaxonomyNormalizer.PathFrequency("动漫", "原神/胡桃", 2),
            TaxonomyNormalizer.PathFrequency("游戏", "崩坏星穹铁道/流萤", 9),
            TaxonomyNormalizer.PathFrequency("游戏", "Honkai: Star Rail/Firefly", 2)
        )

        val plan = TaxonomyNormalizer.buildDeterministicPlan(frequencies, maxDepth = 3)

        // 核心痛点验证：游戏/二次元/胡桃 -> 游戏/原神/胡桃
        assertEquals("游戏" to "原神/胡桃", plan.pathMapping["游戏/二次元/胡桃"])
        // 双语别名归一：游戏/Genshin Impact/Hu Tao -> 游戏/原神/胡桃
        assertEquals("游戏" to "原神/胡桃", plan.pathMapping["游戏/Genshin Impact/Hu Tao"])
        // 尾部噪声后缀归并：游戏/原神/胡桃同人图 -> 游戏/原神/胡桃
        assertEquals("游戏" to "原神/胡桃", plan.pathMapping["游戏/原神/胡桃同人图"])
        // 缺失中间层补齐：游戏/胡桃 -> 游戏/原神/胡桃
        assertEquals("游戏" to "原神/胡桃", plan.pathMapping["游戏/胡桃"])
        // 跨主类同尾部多数派归一：动漫/原神/胡桃 (2) -> 游戏/原神/胡桃 (18)
        assertEquals("游戏" to "原神/胡桃", plan.pathMapping["动漫/原神/胡桃"])
        // 崩铁双语归一
        assertEquals("游戏" to "崩坏星穹铁道/流萤", plan.pathMapping["游戏/Honkai: Star Rail/Firefly"])
        // 不同角色绝不误合并
        assertEquals("游戏" to "崩坏星穹铁道/流萤", plan.pathMapping["游戏/崩坏星穹铁道/流萤"])
    }

    @Test
    fun decisionModelMergeRequestAndParserRespectConfidenceThreshold() {
        val freqs = listOf(
            TaxonomyNormalizer.PathFrequency("游戏", "原神/胡桃", 20),
            TaxonomyNormalizer.PathFrequency("游戏", "米哈游/胡桃同人", 2),
            TaxonomyNormalizer.PathFrequency("游戏", "明日方舟/阿米娅", 12)
        )
        val candidates = TaxonomyNormalizer.findAmbiguousCandidatesForAi(freqs)
        assertTrue(candidates.any { it.sourcePath == "游戏/米哈游/胡桃同人" })

        val ctx = TaxonomyNormalizer.buildDecisionMergeContext(candidates)
        val req = TaxonomyNormalizer.buildGeminiDecisionMergeRequest("gemini-decision-1", candidates, ctx)
        assertEquals("gemini-decision-1", req.get("model").asString)

        val targetQ = ctx.questionToSource.entries.first { it.value == "游戏/米哈游/胡桃同人" }.key
        val targetOpt = ctx.questionChoiceToTarget[targetQ]!!.entries.first { it.value == "游戏/原神/胡桃" }.key

        val highConfResp = """
            {
              "answers": {
                "$targetQ": {"type": "choice", "choice": "$targetOpt", "confidence": 0.91}
              }
            }
        """.trimIndent()
        val merges = TaxonomyNormalizer.parseDecisionMergeResponse(highConfResp, ctx, minConfidence = 0.78f)
        assertEquals(1, merges.size)
        assertEquals("游戏/米哈游/胡桃同人", merges.first().fromPath)
        assertEquals("游戏/原神/胡桃", merges.first().toPath)

        val lowConfResp = """
            {
              "answers": {
                "$targetQ": {"type": "choice", "choice": "$targetOpt", "confidence": 0.55}
              }
            }
        """.trimIndent()
        val skipped = TaxonomyNormalizer.parseDecisionMergeResponse(lowConfResp, ctx, minConfidence = 0.78f)
        assertTrue(skipped.isEmpty())
    }

    @Test
    fun liveTaxonomyRegistryUpdatesAndRanksCanonicalPaths() {
        val reg = TaxonomyNormalizer.LiveTaxonomyRegistry(
            listOf(TaxonomyNormalizer.PathFrequency("游戏", "原神/胡桃", 5))
        )
        reg.record("游戏", "原神/胡桃")
        reg.record("游戏", "崩坏星穹铁道/流萤")
        val top = reg.snapshotTopPaths(10)
        assertEquals("游戏/原神/胡桃", top.first())
        assertTrue(top.contains("游戏/崩坏星穹铁道/流萤"))
    }
}
