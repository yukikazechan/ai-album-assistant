package com.example.albumassistant.data.service

import com.example.albumassistant.data.model.ApiProfile
import org.junit.Assert.*
import org.junit.Test

class DecisionModelCodecTest {

    @Test
    fun categoryCriteriaUsesValidAsciiKeysAndOtherEscapeHatch() {
        val mapping = DecisionModelCodec.buildCategoryCriteria(listOf("原神角色", "动漫"))
        val keyRegex = Regex("^[A-Za-z0-9_-]{1,64}$")
        assertTrue(mapping.criteria.keys.all { keyRegex.matches(it) })
        assertTrue(mapping.criteria.containsKey("other"))
        assertFalse(mapping.criteria.containsKey("none_of_the_above"))
        assertEquals("原神角色", mapping.keyToCategory["cat_00"])
        assertEquals("其他", mapping.keyToCategory["other"])
    }

    @Test
    fun geminiDecisionsRequestFollowsV1BetaSchema() {
        val req = DecisionModelCodec.buildGeminiDecisionsRequest(
            modelName = "",
            imageBase64 = "ZmFrZUJhc2U2NA==",
            mimeType = "image/jpeg",
            categories = listOf("动漫", "截图"),
            isGif = true
        )
        assertEquals("gemini-decision-2", req.get("model").asString)
        val input = req.getAsJsonArray("input")
        assertEquals(2, input.size())
        assertEquals("text", input[0].asJsonObject.get("type").asString)
        assertEquals("image", input[1].asJsonObject.get("type").asString)
        assertEquals("image/jpeg", input[1].asJsonObject.get("mime_type").asString)
        assertFalse(input[1].asJsonObject.has("resolution"))

        val questions = req.getAsJsonObject("questions")
        val noulCriteria = questions.getAsJsonObject("tag_anime").getAsJsonObject("criteria")
        assertTrue(noulCriteria.has("true_description"))
        assertTrue(noulCriteria.has("false_description"))
        assertFalse(questions.has("tag_needs_detail"))

        val twoStageReq = DecisionModelCodec.buildGeminiDecisionsRequest(
            modelName = "",
            imageBase64 = "ZmFrZUJhc2U2NA==",
            mimeType = "image/jpeg",
            categories = listOf("动漫", "截图"),
            includeDetailSignal = true
        )
        assertTrue(twoStageReq.getAsJsonObject("questions").has("tag_needs_detail"))
    }

    @Test
    fun jevRequestUsesAssetsAndTrueFalseKeys() {
        val req = DecisionModelCodec.buildJevRequest(
            modelName = "",
            assetKey = "asset_img0",
            partName = "img0",
            categories = listOf("动漫", "截图"),
            isGif = false,
            imageBase64 = "ZmFrZUpwZWc=",
            imageFormat = "jpeg"
        )
        assertEquals("jev-latest", req.get("model").asString)
        assertTrue(req.get("state").asString.contains("asset_img0"))
        val assets = req.getAsJsonObject("assets")
        assertEquals("jpeg", assets.getAsJsonObject("asset_img0").get("format").asString)
        assertEquals("ZmFrZUpwZWc=", assets.getAsJsonObject("asset_img0").get("data_base64").asString)

        val noulCriteria = req.getAsJsonObject("questions")
            .getAsJsonObject("tag_anime")
            .getAsJsonObject("criteria")
        assertTrue(noulCriteria.has("true"))
        assertTrue(noulCriteria.has("false"))
        assertFalse(req.getAsJsonObject("questions").has("tag_needs_detail"))

        val multipartReq = DecisionModelCodec.buildJevRequest(
            modelName = "jev-1.14.0",
            assetKey = "asset_img0",
            partName = "img0",
            categories = listOf("动漫"),
            imageBase64 = null
        )
        assertEquals("img0", multipartReq.getAsJsonObject("assets").getAsJsonObject("asset_img0").get("part").asString)
    }

    @Test
    fun openAiDecisionsRequestAndArrayResponseParseCleanly() {
        val req = DecisionModelCodec.buildOpenAiDecisionsRequest(
            modelName = "",
            imageBase64 = "ZmFrZUpwZWc=",
            categories = listOf("动漫", "截图"),
            includeDetailSignal = false
        )
        assertEquals("gpt-6-luna", req.get("model").asString)
        val questions = req.getAsJsonArray("questions")
        assertTrue(questions.size() >= 15)
        assertEquals("choice", questions[0].asJsonObject.get("type").asString)
        assertEquals("score", questions[1].asJsonObject.get("type").asString)

        val mapping = DecisionModelCodec.buildCategoryCriteria(listOf("动漫", "截图"))
        val openAiResp = """
            {
              "answers": [
                {
                  "type": "choice",
                  "name": "category",
                  "choice": "cat_01",
                  "confidence": 0.91,
                  "probabilities": [
                    {"value": "cat_01", "probability": 0.91},
                    {"value": "cat_00", "probability": 0.05}
                  ]
                },
                {"type": "score", "name": "nsfw_level", "score": 0.5, "confidence": 0.9},
                {"type": "predicate", "name": "tag_screenshot", "probability": 0.95},
                {"type": "predicate", "name": "tag_document", "probability": 0.78}
              ]
            }
        """.trimIndent()

        val outcome = DecisionModelCodec.parseDecisionResponse(
            imageId = "oai1",
            responseBody = openAiResp,
            keyToCategory = mapping.keyToCategory
        )
        assertEquals("截图", outcome.result.category)
        assertNull(outcome.result.description)
        assertEquals(0.10f, outcome.result.nsfw!!, 0.001f)
        assertEquals(listOf("截图", "文字文档"), outcome.result.tags)
        assertFalse(outcome.needsDetail)
        assertEquals(0.86f, outcome.topMargin, 0.01f)
    }

    @Test
    fun parseDecisionResponseSettlesSimpleCategoriesAndEscalatesDetailCategories() {
        val mapping = DecisionModelCodec.buildCategoryCriteria(listOf("动漫", "截图"))
        val screenshotResp = """
            {
              "answers": {
                "category": {"type": "choice", "choice": "cat_01", "confidence": 0.94},
                "nsfw_level": {"type": "score", "score": 0.15, "confidence": 0.92},
                "tag_screenshot": {"type": "noul", "noul": 0.91, "confidence": 0.91},
                "tag_document": {"type": "noul", "noul": 0.72, "confidence": 0.72},
                "tag_needs_detail": {"type": "noul", "noul": 0.12, "confidence": 0.88}
              }
            }
        """.trimIndent()

        val fastOutcome = DecisionModelCodec.parseDecisionResponse(
            imageId = "img1",
            responseBody = screenshotResp,
            keyToCategory = mapping.keyToCategory
        )
        assertEquals("截图", fastOutcome.result.category)
        assertNull(fastOutcome.result.description)
        assertEquals(0.03f, fastOutcome.result.nsfw!!, 0.001f)
        assertTrue(fastOutcome.result.tags.containsAll(listOf("截图", "文字文档")))
        assertFalse(fastOutcome.needsDetail)

        val animeResp = """
            {
              "answers": {
                "category": {"type": "choice", "choice": "cat_00", "confidence": 0.88},
                "nsfw_level": {"type": "score", "score": 2.5, "confidence": 0.75},
                "tag_anime": {"type": "noul", "noul": 0.96, "confidence": 0.96},
                "tag_character": {"type": "noul", "noul": 0.93, "confidence": 0.93},
                "tag_needs_detail": {"type": "noul", "noul": 0.89, "confidence": 0.89}
              }
            }
        """.trimIndent()

        val escalateOutcome = DecisionModelCodec.parseDecisionResponse(
            imageId = "img2",
            responseBody = animeResp,
            keyToCategory = mapping.keyToCategory,
            isGif = true
        )
        assertEquals("动漫", escalateOutcome.result.category)
        assertNull(escalateOutcome.result.description)
        assertEquals(0.50f, escalateOutcome.result.nsfw!!, 0.001f)
        assertTrue(escalateOutcome.result.tags.containsAll(listOf("二次元", "人物", "GIF")))
        assertTrue(escalateOutcome.needsDetail)
    }

    @Test
    fun apiProfileMetadataAndAuthErrorHelpersBehaveAsExpected() {
        assertTrue(ApiProfile.isDecisionProvider(ApiProfile.PROVIDER_GEMINI_DECISIONS))
        assertTrue(ApiProfile.isDecisionProvider(ApiProfile.PROVIDER_TYPESAFE_JEV))
        assertTrue(ApiProfile.isDecisionProvider(ApiProfile.PROVIDER_OPENAI_DECISIONS))
        assertFalse(ApiProfile.isDecisionProvider(ApiProfile.PROVIDER_ANTHROPIC))
        assertEquals("gemini-decision-2", ApiProfile.defaultModelFor(ApiProfile.PROVIDER_GEMINI_DECISIONS))
        assertTrue(ApiProfile.GEMINI_DECISIONS_PRESET_MODELS.containsAll(listOf("gemini-decision-2", "gemini-decision-1")))
        assertEquals("jev-latest", ApiProfile.defaultModelFor(ApiProfile.PROVIDER_TYPESAFE_JEV))
        assertEquals("gpt-6-luna", ApiProfile.defaultModelFor(ApiProfile.PROVIDER_OPENAI_DECISIONS))
        assertEquals("claude-sonnet-4-5", ApiProfile.defaultModelFor(ApiProfile.PROVIDER_ANTHROPIC))

        // 在 OpenAI 协议下配置 Jev / Decisions 模型时应自动识别并纠偏
        assertEquals(
            ApiProfile.PROVIDER_TYPESAFE_JEV,
            ApiProfile.resolveEffectiveProvider(ApiProfile.PROVIDER_OPENAI, "jev-latest", "https://api.typesafe.ai/v1")
        )
        assertEquals(
            ApiProfile.PROVIDER_TYPESAFE_JEV,
            ApiProfile.resolveEffectiveProvider(ApiProfile.PROVIDER_OPENAI, "typesafe/jev-1.14.0", "https://openrouter.ai/api/v1")
        )
        assertEquals(
            ApiProfile.PROVIDER_OPENAI_DECISIONS,
            ApiProfile.resolveEffectiveProvider(ApiProfile.PROVIDER_OPENAI, "openai/gpt-6-luna-decisions", "https://openrouter.ai/api/v1")
        )
        assertEquals(
            ApiProfile.PROVIDER_GEMINI_DECISIONS,
            ApiProfile.resolveEffectiveProvider(ApiProfile.PROVIDER_GEMINI, "gemini-decision-2", "https://generativelanguage.googleapis.com")
        )
        assertEquals(
            ApiProfile.PROVIDER_GEMINI_DECISIONS,
            ApiProfile.resolveEffectiveProvider(ApiProfile.PROVIDER_GEMINI, "gemini-decision-1", "https://generativelanguage.googleapis.com")
        )
        // 自定义反代地址 + OpenAI 协议下填写 gemini-decision-1 也必须自动识别为 Gemini Decisions (/v1beta/decisions)
        assertEquals(
            ApiProfile.PROVIDER_GEMINI_DECISIONS,
            ApiProfile.resolveEffectiveProvider(ApiProfile.PROVIDER_OPENAI, "gemini-decision-1", "http://203.0.113.10:2048/v1")
        )
        assertEquals(
            ApiProfile.PROVIDER_OPENAI,
            ApiProfile.resolveEffectiveProvider(ApiProfile.PROVIDER_OPENAI, "gpt-4o", "https://api.openai.com/v1")
        )
        assertTrue(AlistService.isAuthError("AList API Error: token is invalidated"))
        assertTrue(AlistService.isAuthError("HTTP 401 Unauthorized"))
        assertFalse(AlistService.isAuthError("network timeout"))
    }

    @Test
    fun customAndOnnxSharedTagsRoundTripThroughDecisionModels() {
        val customSpecs = DecisionModelCodec.buildTagSpecs(listOf("黑丝", "二次元", "猫耳", "夜景"))
        assertEquals(4, customSpecs.count { it.tagName.isNotEmpty() })
        assertEquals("tag_needs_detail", customSpecs.last().key)
        // 命中预设中文标签时复用高质量内置 rubric，其余生成安全 ASCII key
        assertEquals("tag_anime", customSpecs.first { it.tagName == "二次元" }.key)
        assertTrue(customSpecs.all { Regex("^[A-Za-z0-9_-]{1,64}$").matches(it.key) })

        val req = DecisionModelCodec.buildGeminiDecisionsRequest(
            modelName = "",
            imageBase64 = "ZmFrZUJhc2U2NA==",
            mimeType = "image/jpeg",
            categories = listOf("插画", "风景"),
            tagSpecs = customSpecs
        )
        val questions = req.getAsJsonObject("questions")
        val blackTightsKey = customSpecs.first { it.tagName == "黑丝" }.key
        val catEarsKey = customSpecs.first { it.tagName == "猫耳" }.key
        assertTrue(questions.has(blackTightsKey))
        assertTrue(questions.has(catEarsKey))

        val mapping = DecisionModelCodec.buildCategoryCriteria(listOf("插画", "风景"))
        val respJson = """
            {
              "answers": {
                "category": {"type": "choice", "choice": "cat_00", "confidence": 0.92},
                "nsfw_level": {"type": "score", "score": 0.4, "confidence": 0.9},
                "$blackTightsKey": {"type": "noul", "noul": 0.89, "confidence": 0.89},
                "$catEarsKey": {"type": "noul", "noul": 0.77, "confidence": 0.77}
              }
            }
        """.trimIndent()
        val parsed = DecisionModelCodec.parseDecisionResponse(
            imageId = "dec_custom_1",
            responseBody = respJson,
            keyToCategory = mapping.keyToCategory,
            tagSpecs = customSpecs
        )
        assertEquals("插画", parsed.result.category)
        assertTrue(parsed.result.tags.containsAll(listOf("黑丝", "猫耳")))

        val onnxSpecs = DecisionModelCodec.buildTagSpecs(OnnxTagRulesConfig.ONNX_COMMON_DECISION_TAGS)
        assertEquals(24, onnxSpecs.count { it.tagName.isNotEmpty() })
    }
}
