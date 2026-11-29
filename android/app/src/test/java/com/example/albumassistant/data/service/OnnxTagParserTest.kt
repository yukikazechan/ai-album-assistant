package com.example.albumassistant.data.service

import org.junit.Assert.*
import org.junit.Test

class OnnxTagParserTest {

    @Test
    fun parsesWd14CsvAndComputesCategorySubcategoryAndNsfw() {
        val csv = """
            tag_id,name,category,count
            0,general,9,100000
            1,sensitive,9,50000
            2,questionable,9,10000
            3,explicit,9,5000
            4,1girl,0,90000
            5,solo,0,80000
            6,hu_tao_(genshin_impact),4,20000
            7,genshin_impact,3,60000
        """.trimIndent()

        val labels = OnnxTagParser.parseLabelFile("selected_tags.csv", csv)
        assertEquals(8, labels.size)
        assertEquals(OnnxTagParser.CAT_RATING, labels[0].category)
        assertEquals(OnnxTagParser.CAT_CHARACTER, labels[6].category)
        assertEquals(OnnxTagParser.CAT_COPYRIGHT, labels[7].category)

        val scores = floatArrayOf(0.88f, 0.10f, 0.01f, 0.01f, 0.96f, 0.92f, 0.91f, 0.94f)
        val pred = OnnxTagParser.postProcessScores("img_onnx_1", scores, labels)

        assertNull(pred.result.error)
        assertEquals("游戏", pred.result.category)
        assertEquals("原神/胡桃", pred.result.subcategory)
        assertNull(pred.result.description)
        assertTrue(pred.result.nsfw!! < 0.12f)
        assertTrue(pred.result.tags.contains("原神"))
        assertTrue(pred.result.tags.contains("胡桃"))
        // 默认开启水标签过滤：1girl 与 solo 不污染相册标签
        assertFalse(pred.result.tags.contains("1girl"))
        assertFalse(pred.result.tags.contains("solo"))
        assertFalse(pred.needsCloudRefinement)
    }

    @Test
    fun parsesCamieJsonAndHandlesRawLogitsAndLocalizationModes() {
        val json = """
            {
              "idx_to_tag": {
                "0": "general",
                "1": "explicit",
                "2": "scenery",
                "3": "no_humans"
              },
              "tag_to_category": {
                "general": "rating",
                "explicit": "rating",
                "scenery": "general",
                "no_humans": "general"
              }
            }
        """.trimIndent()

        val labels = OnnxTagParser.parseLabelFile("metadata.json", json)
        assertEquals(4, labels.size)

        // Raw logits (outside 0..1) -> should automatically apply sigmoid
        val logits = floatArrayOf(3.0f, -4.0f, 2.5f, 2.0f)

        // 1. 默认中文优先模式
        val zhPred = OnnxTagParser.postProcessScores("img_camie_1", logits, labels)
        assertEquals("自然", zhPred.result.category)
        assertTrue(zhPred.result.nsfw!! < 0.10f)
        assertTrue(zhPred.result.tags.contains("风景"))
        assertFalse(zhPred.needsCloudRefinement)

        // 2. 保留英文原味模式
        val enPred = OnnxTagParser.postProcessScores(
            imageId = "img_camie_en",
            rawScores = logits,
            labels = labels,
            rules = OnnxTagRulesConfig.PRESET_RAW_DANBOORU
        )
        assertTrue(enPred.result.tags.contains("scenery"))

        // 3. 中英双语模式
        val biPred = OnnxTagParser.postProcessScores(
            imageId = "img_camie_bi",
            rawScores = logits,
            labels = labels,
            rules = OnnxTagRulesConfig(languageMode = OnnxTagRulesConfig.LANG_BILINGUAL)
        )
        assertTrue(biPred.result.tags.contains("风景"))
        assertTrue(biPred.result.tags.contains("scenery"))
    }

    @Test
    fun appliesCustomAliasesBlockedTagsAndCategoryRoutes() {
        val rules = OnnxTagRulesConfig(
            languageMode = OnnxTagRulesConfig.LANG_ZH,
            filterNoiseTags = true,
            customAliases = mapOf("black thighhighs" to "暗夜黑丝"),
            blockedTags = listOf("微笑", "dress"),
            categoryRoutes = listOf(
                OnnxCategoryRoute(
                    triggerTag = "暗夜黑丝",
                    targetCategory = "插画",
                    targetSubcategory = "丝袜精选"
                )
            )
        )
        val preview = OnnxTagLocalization.previewSample(rules)
        assertEquals("插画", preview.category)
        assertEquals("丝袜精选", preview.subcategory)
        assertTrue(preview.tags.contains("暗夜黑丝"))
        assertTrue(preview.tags.contains("金发"))
        assertFalse(preview.tags.contains("1girl"))
        assertFalse(preview.tags.contains("微笑"))
        assertFalse(preview.tags.contains("连衣裙"))
    }

    @Test
    fun filtersNoHumansNoiseAndResolvesSharedDecisionTagSources() {
        val defaultRules = OnnxTagRulesConfig()
        assertTrue(OnnxTagLocalization.isNoiseTag("no humans", defaultRules))
        assertTrue(OnnxTagLocalization.isNoiseTag("no_humans", defaultRules))
        assertTrue(defaultRules.effectiveDecisionTags().isEmpty())

        val onnxForDecision = defaultRules.copy(decisionTagSource = OnnxTagRulesConfig.DECISION_TAGS_ONNX_COMMON)
        assertEquals(24, onnxForDecision.effectiveDecisionTags().size)
        assertTrue(onnxForDecision.effectiveDecisionTags().contains("黑丝"))

        val customPool = defaultRules.copy(
            sharedCategories = listOf("二次元", "人像", "壁纸"),
            sharedTagPool = listOf("黑丝", "猫耳", "樱花"),
            decisionTagSource = OnnxTagRulesConfig.DECISION_TAGS_CUSTOM
        )
        assertEquals(listOf("二次元", "人像", "壁纸"), customPool.effectiveCategories())
        assertEquals(listOf("黑丝", "猫耳", "樱花"), customPool.effectiveDecisionTags())
    }

    @Test
    fun reversibleTagLanguageTransformSupportsZhBilingualAndLosslessRestore() {
        val originTags = listOf("long hair", "black thighhighs", "no humans", "PT模式:PNG")
        val enToZh = mapOf(
            "long hair" to "长发",
            "black thighhighs" to "黑丝"
        )
        val reverseMap = mapOf("长发" to "long hair", "黑丝" to "black thighhighs")
        val noiseKeys = OnnxTagLocalization.NOISE_DANBOORU_TAGS

        // 1. 转中文（过滤 no humans，保留内部 PT 元数据）
        val zhRes = TaskManagerService.transformTagsForLanguageMode(
            currentTags = originTags,
            originBackupTags = originTags,
            targetMode = TaskManagerService.TAG_TRANSFORM_ZH,
            enToZhMap = enToZh,
            noiseKeys = noiseKeys,
            filterNoiseTags = true,
            reverseZhToEnMap = reverseMap
        )
        assertEquals(listOf("长发", "黑丝", "PT模式:PNG"), zhRes.newTags)
        assertEquals(2, zhRes.translatedCount)
        assertEquals(1, zhRes.cleanedNoiseCount)

        // 2. 从中文自由切到中英双语（基于原标签快照，不丢英文）
        val biRes = TaskManagerService.transformTagsForLanguageMode(
            currentTags = zhRes.newTags,
            originBackupTags = originTags,
            targetMode = TaskManagerService.TAG_TRANSFORM_BILINGUAL,
            enToZhMap = enToZh,
            noiseKeys = noiseKeys,
            filterNoiseTags = true,
            reverseZhToEnMap = reverseMap
        )
        assertEquals(listOf("长发", "long hair", "黑丝", "black thighhighs", "PT模式:PNG"), biRes.newTags)

        // 3. 100% 无损还原为原始英文标签
        val restored = TaskManagerService.transformTagsForLanguageMode(
            currentTags = biRes.newTags,
            originBackupTags = originTags,
            targetMode = TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN,
            enToZhMap = enToZh,
            noiseKeys = noiseKeys,
            filterNoiseTags = true,
            reverseZhToEnMap = reverseMap
        )
        assertEquals(originTags, restored.newTags)
        assertTrue(restored.restoredFromBackup)
    }

    @Test
    fun buildSearchIndexHandlesTenThousandTagsQuicklyAndAccurately() {
        val labels = ArrayList<OnnxTagParser.OnnxTagEntry>(10865).apply {
            add(OnnxTagParser.OnnxTagEntry(0, "general", OnnxTagParser.CAT_RATING))
            add(OnnxTagParser.OnnxTagEntry(1, "black_thighhighs", OnnxTagParser.CAT_GENERAL))
            add(OnnxTagParser.OnnxTagEntry(2, "1girl", OnnxTagParser.CAT_GENERAL))
            add(OnnxTagParser.OnnxTagEntry(3, "genshin_impact", OnnxTagParser.CAT_COPYRIGHT))
            for (i in 4..10864) {
                add(OnnxTagParser.OnnxTagEntry(i, "synthetic_tag_$i", OnnxTagParser.CAT_GENERAL))
            }
        }
        val rules = OnnxTagRulesConfig(customAliases = mapOf("synthetic_tag_999" to "自定义测试词"))
        val indexed = OnnxTagLocalization.buildSearchIndex(labels, rules)

        // Rating 维度自动跳过
        assertEquals(10864, indexed.size)
        val first = indexed.first { it.entry.index == 1 }
        assertEquals("黑丝", first.zh)
        assertEquals("black thighhighs", first.readable)
        assertTrue(first.hasZhTranslation)
        assertFalse(first.isNoise)

        val noise = indexed.first { it.entry.index == 2 }
        assertTrue(noise.isNoise)

        val custom = indexed.first { it.entry.index == 999 }
        assertEquals("自定义测试词", custom.zh)
        assertTrue(custom.hasZhTranslation)

        val onnxSummary = rules.summaryForRunMode(
            aiRunMode = com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX,
            activeOnnxTagCount = 10861
        )
        assertTrue(onnxSummary.contains("10861"))

        val decSummary = rules.copy(
            decisionTagSource = OnnxTagRulesConfig.DECISION_TAGS_CUSTOM,
            sharedTagPool = listOf("黑丝", "原神")
        ).summaryForRunMode(com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_DECISION)
        assertTrue(decSummary.contains("我的自定义 (2/24)"))

        val camieRules = rules.copy(decisionTagSource = OnnxTagRulesConfig.DECISION_TAGS_CAMIE_COMMON)
        assertEquals(24, camieRules.effectiveDecisionTags().size)
        assertTrue(camieRules.effectiveDecisionTags().contains("厚涂插画"))
        assertTrue(
            camieRules.summaryForRunMode(com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_DECISION)
                .contains("Camie")
        )
    }
}
