package com.example.albumassistant

import com.example.albumassistant.data.model.ApiProfile
import com.example.albumassistant.data.service.CloudGuardAction
import com.example.albumassistant.data.service.CloudGuardTriggerType
import com.example.albumassistant.data.service.DecisionModelCodec
import com.example.albumassistant.data.service.LocalCloudGuardConfig
import com.example.albumassistant.data.service.LocalCloudGuardService
import com.example.albumassistant.data.service.LocalOnnxClassifierService
import com.example.albumassistant.data.service.OnnxModelPackage
import com.example.albumassistant.data.service.OnnxTagRulesConfig
import com.example.albumassistant.data.service.Siglip2ZeroShotEngine
import com.example.albumassistant.ui.screens.gallery.TIMELINE_ZOOM_LADDER
import com.example.albumassistant.ui.screens.gallery.adjacentTimelineZoomTier
import com.example.albumassistant.ui.screens.gallery.computeContinuousZoomProgress
import com.example.albumassistant.ui.screens.gallery.computeDualLayerMorphTransform
import com.example.albumassistant.ui.screens.gallery.computeRubberBandZoomScale
import com.example.albumassistant.ui.screens.gallery.shouldCommitTimelineZoom
import com.example.albumassistant.ui.screens.gallery.timelineZoomFullStepFactor
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class V309FeaturesTest {

    // =========================================================================
    // 1. 本地 ONNX 重要文件 & 隐私防上云防火墙
    // =========================================================================

    @Test
    fun siglip2GuardConceptsAndEmbeddingScoringSuppressFalsePositives() {
        val concepts = Siglip2ZeroShotEngine.buildGuardConcepts(
            rules = OnnxTagRulesConfig(),
            customDocKeywords = listOf("营业执照", "体检报告")
        )
        assertTrue(concepts.any { it.id == "doc_id_card" && it.isImportantDocProbe })
        assertTrue(concepts.any { it.id == "doc_bank_card" && it.isImportantDocProbe })
        assertTrue(concepts.any { it.id == "doc_secret_code" && it.isImportantDocProbe })
        assertTrue(concepts.any { it.displayTag == "营业执照" && it.isImportantDocProbe })
        assertTrue(concepts.any { it.displayTag == "体检报告" && it.isImportantDocProbe })

        // 构造合成 4 维正交嵌入：dim0=证件，dim1=日常风景，dim2=安全锚点，dim3=显性NSFW
        val miniConcepts = listOf(
            Siglip2ZeroShotEngine.Siglip2Concept("doc_id_card", "身份证件", "id card", "文档", "重要证件", isImportantDocProbe = true),
            Siglip2ZeroShotEngine.Siglip2Concept("sc_landscape", "自然风景", "landscape", "风景", "自然"),
            Siglip2ZeroShotEngine.Siglip2Concept("nsfw_safe_anchor", "常规安全", "safe", "其他", null, nsfwWeight = 0f, isNsfwProbeOnly = true),
            Siglip2ZeroShotEngine.Siglip2Concept("nsfw_explicit", "成人限制", "explicit", "其他", null, nsfwWeight = 0.94f, isNsfwProbeOnly = true)
        )
        val vectors = floatArrayOf(
            1f, 0f, 0f, 0f, // doc_id_card
            0f, 1f, 0f, 0f, // sc_landscape
            0f, 0f, 1f, 0f, // nsfw_safe_anchor
            0f, 0f, 0f, 1f  // nsfw_explicit
        )
        val textCache = Siglip2ZeroShotEngine.CachedTextEmbeddings(
            fingerprint = "test_fp",
            concepts = miniConcepts,
            embedDim = 4,
            vectors = vectors
        )

        // (a) 命中证件：docScore 显著高于阈值，NSFW 保持极低
        val idHit = Siglip2ZeroShotEngine.scoreImportantDocFromEmbedding(
            rawImageEmbedding = floatArrayOf(0.95f, 0.10f, 0.30f, 0.0f),
            textCache = textCache,
            docThreshold = 0.24f,
            logitScaleExp = 10f,
            logitBias = -4f
        )
        assertTrue("Expected high docScore, got ${idHit.maxDocScore}", idHit.maxDocScore > 0.80f)
        assertTrue(idHit.matchedLabels.contains("身份证件"))
        assertTrue(idHit.nsfwScore < 0.25f)

        // (b) 日常风景占主导 + 文档只有微弱边缘分 -> 非文档竞争抑制误报
        // norm([0.28, 0.96, 0, 0]) -> dot(doc)=0.28 -> sigmoid(10*0.28 - 4)=sigmoid(-1.2)=0.231; dot(sc)=0.96 -> sigmoid(5.6)=0.996
        val suppressed = Siglip2ZeroShotEngine.scoreImportantDocFromEmbedding(
            rawImageEmbedding = floatArrayOf(0.28f, 0.96f, 0f, 0f),
            textCache = textCache,
            docThreshold = 0.22f,
            logitScaleExp = 10f,
            logitBias = -4f
        )
        assertTrue("False positive doc should be suppressed", suppressed.matchedLabels.isEmpty())
        assertTrue(suppressed.maxDocScore < 0.22f)

        // (c) 命中显性 NSFW 探针
        val nsfwHit = Siglip2ZeroShotEngine.scoreImportantDocFromEmbedding(
            rawImageEmbedding = floatArrayOf(0f, 0.05f, 0f, 0.99f),
            textCache = textCache,
            docThreshold = 0.24f,
            logitScaleExp = 10f,
            logitBias = -4f
        )
        assertTrue("Expected high nsfwScore, got ${nsfwHit.nsfwScore}", nsfwHit.nsfwScore >= 0.72f)
    }

    @Test
    fun localCloudGuardVerdictRoutingPathChecksAndDocModelSelection() {
        val cfg = LocalCloudGuardConfig(
            enabled = true,
            detectImportantDocs = true,
            detectPrivacyNsfw = true,
            importantDocAction = CloudGuardAction.MOVE_TO_ALBUM.key,
            privacyNsfwAction = CloudGuardAction.PRIVACY_VAULT.key,
            protectedAlbumPath = "/storage/emulated/0/Pictures/重要与隐私隔离",
            docSensitivity = 0.24f,
            nsfwThreshold = 0.65f,
            customDocKeywords = listOf("保密协议")
        ).sanitized()

        // 1) SigLIP 2 命中银行卡 -> 移入独立隔离相册
        val docVerdict = LocalCloudGuardService.evaluateGuardVerdict(
            config = cfg,
            fileName = "IMG_20261216_120000.jpg",
            docProbe = Siglip2ZeroShotEngine.ImportantDocProbeResult(
                maxDocScore = 0.68f,
                matchedLabels = listOf("银行卡"),
                nsfwScore = 0.03f,
                bestNonDocScore = 0.12f
            ),
            nsfwScore = 0.04f
        )
        assertTrue(docVerdict.shouldIntercept)
        assertEquals(CloudGuardTriggerType.IMPORTANT_DOC, docVerdict.triggerType)
        assertEquals(CloudGuardAction.MOVE_TO_ALBUM, docVerdict.action)

        // 2) 未装 SigLIP 2 时，文件名包含「身份证」或自定义关键词「保密协议」也必须兜底拦截
        val nameVerdict = LocalCloudGuardService.evaluateGuardVerdict(
            config = cfg,
            fileName = "2026_保密协议_扫描件.jpg",
            docProbe = null,
            nsfwScore = 0.02f
        )
        assertTrue(nameVerdict.shouldIntercept)
        assertEquals(CloudGuardTriggerType.IMPORTANT_DOC, nameVerdict.triggerType)
        assertEquals(CloudGuardAction.MOVE_TO_ALBUM, nameVerdict.action)

        // 3) 命中隐私 NSFW -> 移入隐私相册
        val nsfwVerdict = LocalCloudGuardService.evaluateGuardVerdict(
            config = cfg,
            fileName = "IMG_999.jpg",
            docProbe = null,
            nsfwScore = 0.86f
        )
        assertTrue(nsfwVerdict.shouldIntercept)
        assertEquals(CloudGuardTriggerType.PRIVACY_NSFW, nsfwVerdict.triggerType)
        assertEquals(CloudGuardAction.PRIVACY_VAULT, nsfwVerdict.action)

        // 4) 同时命中重要文件与隐私图 -> 升级为更严格的 PRIVACY_VAULT
        val bothVerdict = LocalCloudGuardService.evaluateGuardVerdict(
            config = cfg,
            fileName = "护照_scan.jpg",
            docProbe = null,
            nsfwScore = 0.78f
        )
        assertEquals(CloudGuardTriggerType.BOTH, bothVerdict.triggerType)
        assertEquals(CloudGuardAction.PRIVACY_VAULT, bothVerdict.action)

        // 5) 常规风景图放行
        val passVerdict = LocalCloudGuardService.evaluateGuardVerdict(
            config = cfg,
            fileName = "IMG_sunset.jpg",
            docProbe = Siglip2ZeroShotEngine.ImportantDocProbeResult(0.05f, emptyList(), 0.02f, 0.85f),
            nsfwScore = 0.03f
        )
        assertFalse(passVerdict.shouldIntercept)
        assertEquals(CloudGuardTriggerType.NONE, passVerdict.triggerType)

        // 6) 隔离目录路径判定 & 防覆盖重名解析
        assertTrue(
            LocalCloudGuardService.isPathInsideProtectedAlbum(
                "/storage/emulated/0/Pictures/重要与隐私隔离/重要文件/id.jpg",
                "/storage/emulated/0/Pictures/重要与隐私隔离"
            )
        )
        assertFalse(
            LocalCloudGuardService.isPathInsideProtectedAlbum(
                "/storage/emulated/0/Pictures/重要与隐私隔离2/id.jpg",
                "/storage/emulated/0/Pictures/重要与隐私隔离"
            )
        )
        val existing = setOf(File("/root/重要文件/doc.jpg").path)
        val target = LocalCloudGuardService.resolveProtectedTargetFile(
            protectedRoot = "/root",
            triggerType = CloudGuardTriggerType.IMPORTANT_DOC,
            sourceFileName = "doc.jpg",
            existsCheck = { it.path in existing }
        )
        assertEquals("doc_1.jpg", target.name)

        // 7) 重要文件 ONNX 模型优选顺序：优先 SigLIP 2，跳过纯 NSFW 二分类模型
        val nsfwPkg = OnnxModelPackage(
            id = "falconsai_nsfw_vit",
            name = "Falconsai NSFW",
            modelFileName = "nsfw.onnx",
            labelFileName = "nsfw.json",
            modelKind = LocalOnnxClassifierService.KIND_NSFW_FAST
        )
        val wdPkg = OnnxModelPackage(
            id = "wd14_eva02",
            name = "WD14",
            modelFileName = "wd.onnx",
            labelFileName = "wd.csv",
            modelKind = LocalOnnxClassifierService.KIND_TAGGER
        )
        val siglipPkg = OnnxModelPackage(
            id = LocalOnnxClassifierService.PRESET_ID_SIGLIP2_BASE_224,
            name = "SigLIP 2",
            modelFileName = "vision.onnx",
            labelFileName = "text.onnx",
            modelKind = LocalOnnxClassifierService.KIND_SIGLIP2
        )
        assertEquals(
            siglipPkg.id,
            LocalOnnxClassifierService.resolveBestDocGuardPackage(listOf(nsfwPkg, wdPkg, siglipPkg), null, wdPkg.id)?.id
        )
        assertNull(
            LocalOnnxClassifierService.resolveBestDocGuardPackage(listOf(nsfwPkg), nsfwPkg.id, nsfwPkg.id)
        )
    }

    // =========================================================================
    // 2. Gemini Decision 2 单次美学/废片信号 & 决策工坊 3 模式编解码
    // =========================================================================

    @Test
    fun decision2SinglePassAestheticAndCleanupAutoTags() {
        val req = DecisionModelCodec.buildGeminiDecisionsRequest(
            modelName = "",
            imageBase64 = "ZmFrZQ==",
            mimeType = "image/jpeg",
            categories = listOf("风景", "截图"),
            includeCurationSignals = true
        )
        assertEquals("gemini-decision-2", req.get("model").asString)
        val questions = req.getAsJsonObject("questions")
        assertTrue(questions.has("aesthetic_quality"))
        assertTrue(questions.has("cleanup_candidate"))

        val mapping = DecisionModelCodec.buildCategoryCriteria(listOf("风景", "截图"))
        val bestResp = """
            {
              "answers": {
                "category": {"type": "choice", "choice": "cat_00", "confidence": 0.96},
                "nsfw_level": {"type": "score", "score": 0.0, "confidence": 0.99},
                "aesthetic_quality": {"type": "score", "score": 3.6, "confidence": 0.92},
                "cleanup_candidate": {"type": "noul", "noul": 0.05, "confidence": 0.95},
                "tag_landscape": {"type": "noul", "noul": 0.94, "confidence": 0.94}
              }
            }
        """.trimIndent()
        val bestOut = DecisionModelCodec.parseDecisionResponse("p1", bestResp, mapping.keyToCategory)
        assertEquals(0.90f, bestOut.aestheticScore!!, 0.01f)
        assertEquals(0.05f, bestOut.cleanupScore, 0.01f)
        assertTrue(bestOut.result.tags.contains("精选大片"))
        assertFalse(bestOut.result.tags.contains("建议清理"))

        val clutterResp = """
            {
              "answers": {
                "category": {"type": "choice", "choice": "cat_01", "confidence": 0.91},
                "nsfw_level": {"type": "score", "score": 0.0, "confidence": 0.99},
                "aesthetic_quality": {"type": "score", "score": 0.8, "confidence": 0.88},
                "cleanup_candidate": {"type": "noul", "noul": 0.88, "confidence": 0.88}
              }
            }
        """.trimIndent()
        val clutterOut = DecisionModelCodec.parseDecisionResponse("p2", clutterResp, mapping.keyToCategory)
        assertTrue(clutterOut.result.tags.contains("建议清理"))
        assertFalse(clutterOut.result.tags.contains("精选大片"))
    }

    @Test
    fun decisionStudioAllThreeModesAcrossProviders() {
        // 1) CURATE_BEST on Gemini Decision 2
        val (curateReq, _) = DecisionModelCodec.buildStudioDecisionRequest(
            provider = ApiProfile.PROVIDER_GEMINI_DECISIONS,
            modelName = "",
            imageBase64 = "ZmFrZQ==",
            mode = DecisionModelCodec.StudioMode.CURATE_BEST
        )
        assertEquals("gemini-decision-2", curateReq.get("model").asString)
        assertTrue(curateReq.getAsJsonObject("questions").has("wallpaper_worthy"))

        val curateParsed = DecisionModelCodec.parseStudioDecisionResponse(
            imageId = "img_best",
            responseBody = """
                {
                  "answers": {
                    "aesthetic_quality": {"type": "score", "score": 3.8},
                    "sharp_focus": {"type": "noul", "noul": 0.90},
                    "great_lighting": {"type": "noul", "noul": 0.85},
                    "wallpaper_worthy": {"type": "noul", "noul": 0.82},
                    "memorable_highlight": {"type": "noul", "noul": 0.88}
                  }
                }
            """.trimIndent(),
            mode = DecisionModelCodec.StudioMode.CURATE_BEST
        )
        assertTrue(curateParsed.primaryScore >= 0.85f)
        assertTrue(curateParsed.matchedBadges.containsAll(listOf("精选大片", "绝美壁纸", "光影构图佳")))

        // 2) FIND_CLUTTER on OpenAI Decisions (Array answers format)
        val (clutterReq, _) = DecisionModelCodec.buildStudioDecisionRequest(
            provider = ApiProfile.PROVIDER_OPENAI_DECISIONS,
            modelName = "",
            imageBase64 = "ZmFrZQ==",
            mode = DecisionModelCodec.StudioMode.FIND_CLUTTER
        )
        assertEquals("gpt-6-luna", clutterReq.get("model").asString)
        assertTrue(clutterReq.getAsJsonArray("questions").size() >= 5)

        val clutterParsed = DecisionModelCodec.parseStudioDecisionResponse(
            imageId = "img_blur",
            responseBody = """
                {
                  "answers": [
                    {"type": "score", "name": "aesthetic_quality", "score": 0.4},
                    {"type": "predicate", "name": "clutter_blurry", "probability": 0.92},
                    {"type": "predicate", "name": "clutter_accidental", "probability": 0.15},
                    {"type": "predicate", "name": "clutter_temp_screenshot", "probability": 0.05},
                    {"type": "predicate", "name": "clutter_bad_exposure", "probability": 0.61}
                  ]
                }
            """.trimIndent(),
            mode = DecisionModelCodec.StudioMode.FIND_CLUTTER
        )
        assertTrue(clutterParsed.primaryScore >= 0.80f)
        assertTrue(clutterParsed.matchedBadges.containsAll(listOf("模糊虚焦", "曝光不佳")))

        // 3) CUSTOM_FILTER with rules + multi-way choice buckets on Jev
        val rules = listOf("夜晚霓虹灯光氛围", "适合发朋友圈封面")
        val buckets = listOf("绝美壁纸", "旅行记忆", "日常随手拍")
        val (customReq, bucketMap) = DecisionModelCodec.buildStudioDecisionRequest(
            provider = ApiProfile.PROVIDER_TYPESAFE_JEV,
            modelName = "",
            imageBase64 = "ZmFrZQ==",
            mode = DecisionModelCodec.StudioMode.CUSTOM_FILTER,
            customRules = rules,
            customBuckets = buckets
        )
        assertEquals("jev-latest", customReq.get("model").asString)
        assertEquals(3, bucketMap.size)
        val qObj = customReq.getAsJsonObject("questions")
        assertTrue(qObj.has("rule_00"))
        assertTrue(qObj.has("rule_01"))
        assertTrue(qObj.has("custom_bucket"))
        assertTrue(qObj.getAsJsonObject("rule_00").getAsJsonObject("criteria").has("true"))

        val customParsed = DecisionModelCodec.parseStudioDecisionResponse(
            imageId = "img_neon",
            responseBody = """
                {
                  "answers": {
                    "aesthetic_quality": {"type": "score", "score": 3.4},
                    "rule_00": {"type": "noul", "noul": 0.93},
                    "rule_01": {"type": "noul", "noul": 0.77},
                    "custom_bucket": {"type": "choice", "choice": "bucket_00", "confidence": 0.89}
                  }
                }
            """.trimIndent(),
            mode = DecisionModelCodec.StudioMode.CUSTOM_FILTER,
            customRules = rules,
            bucketKeyMap = bucketMap
        )
        assertEquals(0.85f, customParsed.primaryScore, 0.01f)
        assertEquals("绝美壁纸", customParsed.assignedBucket)
        assertEquals(0.89f, customParsed.bucketConfidence, 0.01f)
        assertEquals(2, customParsed.ruleScores.size)
    }

    // =========================================================================
    // 3. 时间轴双指连续缩放重构：零闪烁双层几何与阻尼数学不变量
    // =========================================================================

    @Test
    fun timelineZoomLadderAndContinuousProgressMath() {
        assertEquals(listOf(2, 3, 4, 5, 8, 16), TIMELINE_ZOOM_LADDER)
        assertNull(adjacentTimelineZoomTier(2, zoomingOut = false))
        assertEquals(3, adjacentTimelineZoomTier(2, zoomingOut = true))
        assertEquals(5, adjacentTimelineZoomTier(8, zoomingOut = false))
        assertEquals(16, adjacentTimelineZoomTier(8, zoomingOut = true))
        assertNull(adjacentTimelineZoomTier(16, zoomingOut = true))

        // 达到完整一步因子时进度精确为 1.0
        val outFactor = timelineZoomFullStepFactor(4, 5)
        assertEquals(1.0f, computeContinuousZoomProgress(outFactor, 4, 5), 0.001f)
        val inFactor = timelineZoomFullStepFactor(8, 5)
        assertEquals(1.0f, computeContinuousZoomProgress(inFactor, 8, 5), 0.001f)

        // 越界硅胶阻尼：单调且永不超出 [0.90, 1.12]
        assertEquals(1.0f, computeRubberBandZoomScale(1.0f), 0.001f)
        val stretch = computeRubberBandZoomScale(2.5f)
        val squeeze = computeRubberBandZoomScale(0.3f)
        assertTrue(stretch in 1.01f..1.12f)
        assertTrue(squeeze in 0.90f..0.99f)

        // 速度投射：快速甩动即使进度 0.25 也吸附切档，慢速半途则回弹
        assertTrue(shouldCommitTimelineZoom(progress = 0.25f, velocityPerSec = 3.0f))
        assertFalse(shouldCommitTimelineZoom(progress = 0.25f, velocityPerSec = 0.0f))
        assertTrue(shouldCommitTimelineZoom(progress = 0.45f, velocityPerSec = 0.0f))
    }

    @Test
    fun dualLayerMorphInvariantsGuaranteeZeroBlackBordersAndSeamlessPromotion() {
        val pairs = listOf(2 to 3, 3 to 4, 4 to 5, 5 to 8, 8 to 16, 16 to 8, 8 to 5, 5 to 4, 4 to 3, 3 to 2)
        for ((fromCols, toCols) in pairs) {
            val start = computeDualLayerMorphTransform(fromCols, toCols, 0f)
            assertEquals("t=0 baseScale must be 1 for $fromCols->$toCols", 1f, start.baseScale, 0.001f)
            assertEquals("t=0 baseAlpha must be 1 for $fromCols->$toCols", 1f, start.baseAlpha, 0.001f)

            val end = computeDualLayerMorphTransform(fromCols, toCols, 1f)
            assertEquals("t=1 targetScale must be 1 for $fromCols->$toCols", 1f, end.targetScale, 0.001f)
            assertEquals("t=1 targetAlpha must be 1 for $fromCols->$toCols", 1f, end.targetAlpha, 0.001f)

            // 在全进度 [0, 1] 内，底层永远保持 scale >= 1.0 且 alpha == 1.0，数学上杜绝黑边露底与半透明闪黑
            for (step in 0..20) {
                val p = step / 20f
                val m = computeDualLayerMorphTransform(fromCols, toCols, p)
                val bottomScale = if (m.targetOnTop) m.baseScale else m.targetScale
                val bottomAlpha = if (m.targetOnTop) m.baseAlpha else m.targetAlpha
                assertTrue(
                    "Bottom layer must stay >= 1.0x ($fromCols->$toCols @ $p got $bottomScale)",
                    bottomScale >= 0.999f
                )
                assertEquals(
                    "Bottom layer must stay fully opaque ($fromCols->$toCols @ $p)",
                    1f,
                    bottomAlpha,
                    0.001f
                )
            }
        }
    }
}
