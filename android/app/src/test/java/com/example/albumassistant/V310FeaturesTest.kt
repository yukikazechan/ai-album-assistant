package com.example.albumassistant

import com.example.albumassistant.data.service.CloudGuardEdgePolicy
import com.example.albumassistant.data.service.CloudGuardTriggerType
import com.example.albumassistant.data.service.GuardAuditEvidence
import com.example.albumassistant.data.service.LocalCloudGuardConfig
import com.example.albumassistant.data.service.LocalCloudGuardService
import com.example.albumassistant.data.service.LocalCloudGuardService.EngineKind
import com.example.albumassistant.data.service.LocalMnnVlmService
import com.example.albumassistant.data.service.LocalOnnxClassifierService
import com.example.albumassistant.data.service.MnnVlmPackage
import com.example.albumassistant.data.service.OnnxModelPackage
import com.example.albumassistant.data.service.Siglip2ZeroShotEngine
import com.example.albumassistant.data.service.VaultBucket
import com.example.albumassistant.data.service.VaultEntry
import com.example.albumassistant.ui.screens.gallery.computeImmersiveForeheadTargetLiftPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.1.0 核心能力单元测试：
 * 1. 首页沉浸模式 120Hz 零重排额头补齐与退出还原数学模型；
 * 2. SigLIP 2 6 子类精准开关（账单小票默认关闭）+ 非文档场景双门控差值防日常图误判；
 * 3. 手动双路选引擎（ONNX / MNN / 仅规则 / 关闭）与专职 NSFW 引擎防串扰隔离；
 * 4. 规则指纹确定性缓存签名与变更失效逻辑；
 * 5. MNN 端侧视觉大模型二次复核 JSON 容错解析；
 * 6. 隐私相册内部三桶分 Tab 归类与可解释判定依据摘要。
 */
class V310FeaturesTest {

    @Test
    fun immersiveForeheadLiftFillsTopAtRestAndRestoresSmoothly() {
        val topReserve = 420f
        val breathing = 24f
        val expectedMax = 396f

        // 1) 在顶部进入沉浸：平滑上抬 topReserve - breathing 填满大额头
        assertEquals(
            expectedMax,
            computeImmersiveForeheadTargetLiftPx(
                isImmersiveHidden = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                topReservePx = topReserve,
                edgeBreathingPx = breathing
            ),
            0.01f
        )

        // 2) 在第一屏稍微下滚 100px 后进入沉浸：只补齐剩余空白 296px，绝不过冲
        assertEquals(
            296f,
            computeImmersiveForeheadTargetLiftPx(
                isImmersiveHidden = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 100,
                topReservePx = topReserve,
                edgeBreathingPx = breathing
            ),
            0.01f
        )

        // 3) 已滚动超出第一项（照片已自然顶到状态栏上方）：不重复上抬
        assertEquals(
            0f,
            computeImmersiveForeheadTargetLiftPx(
                isImmersiveHidden = true,
                firstVisibleItemIndex = 3,
                firstVisibleItemScrollOffset = 40,
                topReservePx = topReserve,
                edgeBreathingPx = breathing
            ),
            0.01f
        )

        // 4) 退出沉浸：严格归零还原顶栏留白
        assertEquals(
            0f,
            computeImmersiveForeheadTargetLiftPx(
                isImmersiveHidden = false,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                topReservePx = topReserve,
                edgeBreathingPx = breathing
            ),
            0.01f
        )
    }

    @Test
    fun siglip2SubCategoryFilterAndDualGateContrastSuppressDailyFalsePositives() {
        // 4 维正交嵌入：dim0=账单小票(finance_bill)，dim1=身份证(id_card)，dim2=手机聊天截图(non-doc)，dim3=安全锚点
        val concepts = listOf(
            Siglip2ZeroShotEngine.Siglip2Concept(
                id = "doc_finance_bill",
                displayTag = "账单小票",
                promptText = "receipt bill",
                primaryCategory = "文档",
                subcategory = "财务",
                isImportantDocProbe = true,
                docCategoryKey = Siglip2ZeroShotEngine.DOC_CAT_FINANCE_BILL
            ),
            Siglip2ZeroShotEngine.Siglip2Concept(
                id = "doc_id_card",
                displayTag = "身份证件",
                promptText = "id card",
                primaryCategory = "文档",
                subcategory = "证件",
                isImportantDocProbe = true,
                docCategoryKey = Siglip2ZeroShotEngine.DOC_CAT_ID_CARD
            ),
            Siglip2ZeroShotEngine.Siglip2Concept(
                id = "sc_app_ui",
                displayTag = "手机截图",
                promptText = "mobile app screenshot",
                primaryCategory = "截图",
                subcategory = "界面"
            ),
            Siglip2ZeroShotEngine.Siglip2Concept(
                id = "nsfw_safe_anchor",
                displayTag = "安全锚点",
                promptText = "safe",
                primaryCategory = "其他",
                subcategory = null,
                nsfwWeight = 0f,
                isNsfwProbeOnly = true
            )
        )
        val vectors = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        val textCache = Siglip2ZeroShotEngine.CachedTextEmbeddings(concepts, 4, vectors, "v310_fp")

        // (a) 默认关闭账单小票：外卖小票/购物截图不会误触发重要文件
        val defaultRes = Siglip2ZeroShotEngine.scoreImportantDocFromEmbedding(
            rawImageEmbedding = floatArrayOf(0.95f, 0.05f, 0.20f, 0.10f),
            textCache = textCache,
            docThreshold = 0.28f,
            enabledDocCategories = Siglip2ZeroShotEngine.DEFAULT_ENABLED_DOC_CATEGORIES,
            minNonDocMargin = -0.06f,
            logitScaleExp = 10f,
            logitBias = -4f
        )
        assertTrue("Default categories must exclude finance_bill", defaultRes.matchedLabels.isEmpty())
        assertTrue(defaultRes.maxDocScore < 0.28f)

        // (b) 用户主动勾选账单小票后即可精准检出
        val optInRes = Siglip2ZeroShotEngine.scoreImportantDocFromEmbedding(
            rawImageEmbedding = floatArrayOf(0.95f, 0.05f, 0.20f, 0.10f),
            textCache = textCache,
            docThreshold = 0.28f,
            enabledDocCategories = Siglip2ZeroShotEngine.DEFAULT_ENABLED_DOC_CATEGORIES + Siglip2ZeroShotEngine.DOC_CAT_FINANCE_BILL,
            minNonDocMargin = -0.06f,
            logitScaleExp = 10f,
            logitBias = -4f
        )
        assertTrue(optInRes.matchedLabels.contains("账单小票"))
        assertTrue(optInRes.docLabelScores.containsKey("账单小票"))

        // (c) 日常手机截图同时带一点证件边缘分（0.28 <= doc < 0.52 且 doc < nonDoc - 0.06）-> 双门控差值压制并记录对照场景
        // norm([0, 0.36, 0.93, 0]) -> doc≈0.361 -> sig(-0.39)=0.404, nonDoc≈0.933 -> sig(5.33)=0.995 -> margin = -0.591 < -0.06
        val screenshotSuppressed = Siglip2ZeroShotEngine.scoreImportantDocFromEmbedding(
            rawImageEmbedding = floatArrayOf(0f, 0.36f, 0.93f, 0f),
            textCache = textCache,
            docThreshold = 0.28f,
            enabledDocCategories = Siglip2ZeroShotEngine.DEFAULT_ENABLED_DOC_CATEGORIES,
            minNonDocMargin = -0.06f,
            logitScaleExp = 10f,
            logitBias = -4f
        )
        assertTrue("Everyday screenshot should be suppressed by non-doc contrast", screenshotSuppressed.marginSuppressed)
        assertTrue(screenshotSuppressed.matchedLabels.isEmpty())
        assertEquals("手机截图", screenshotSuppressed.bestNonDocLabel)
    }

    @Test
    fun manualDualEngineResolutionAndDedicatedNsfwIsolation() {
        val siglip = OnnxModelPackage(
            id = LocalOnnxClassifierService.PRESET_ID_SIGLIP2_BASE_224,
            name = "SigLIP 2",
            modelFileName = "vision.onnx",
            labelFileName = "text.onnx",
            modelKind = LocalOnnxClassifierService.KIND_SIGLIP2
        )
        val nsfwFast = OnnxModelPackage(
            id = LocalOnnxClassifierService.PRESET_ID_NSFW_FAST,
            name = "Falconsai NSFW",
            modelFileName = "nsfw.onnx",
            labelFileName = "nsfw.json",
            modelKind = LocalOnnxClassifierService.KIND_NSFW_FAST
        )
        val qwenMnn = MnnVlmPackage(
            id = "mnn_qwen35_08b",
            name = "Qwen3.5-VL 0.8B",
            sizeBytes = 680_000_000L
        )
        val onnxList = listOf(siglip, nsfwFast)
        val mnnList = listOf(qwenMnn)

        // 手动指定 MNN 视觉大模型做重要文件主引擎
        val docMnn = LocalCloudGuardService.resolveSelectedDocEngine(
            spec = "${LocalCloudGuardConfig.PREFIX_MNN}${qwenMnn.id}",
            onnxPackages = onnxList,
            mnnPackages = mnnList,
            activeAppOnnxId = null
        )
        assertEquals(EngineKind.MNN, docMnn.kind)
        assertEquals(qwenMnn.id, docMnn.mnnPkg?.id)

        // 手动关闭隐私敏感检测
        val nsfwOff = LocalCloudGuardService.resolveSelectedNsfwEngine(
            spec = LocalCloudGuardConfig.ENGINE_DISABLED,
            onnxPackages = onnxList,
            mnnPackages = mnnList,
            activeAppOnnxId = null
        )
        assertEquals(EngineKind.DISABLED, nsfwOff.kind)

        // 手动切为仅规则模式
        val docRules = LocalCloudGuardService.resolveSelectedDocEngine(
            spec = LocalCloudGuardConfig.ENGINE_RULES_ONLY,
            onnxPackages = onnxList,
            mnnPackages = mnnList,
            activeAppOnnxId = null
        )
        assertEquals(EngineKind.RULES_ONLY, docRules.kind)

        // 修复 NSFW 串扰：专职 Falconsai 判安全(0.06)，即使 SigLIP 2 粗略 NSFW 给到 0.88 也绝不覆写误判！
        val cfg = LocalCloudGuardConfig(
            enabled = true,
            detectImportantDocs = true,
            detectPrivacyNsfw = true,
            nsfwThreshold = 0.65f
        ).sanitized()
        val isolated = LocalCloudGuardService.evaluateGuardVerdict(
            config = cfg,
            fileName = "IMG_beach_daily.jpg",
            docProbe = Siglip2ZeroShotEngine.ImportantDocProbeResult(
                maxDocScore = 0.04f,
                matchedLabels = emptyList(),
                nsfwScore = 0.88f,
                bestNonDocScore = 0.91f,
                bestNonDocLabel = "海边风景"
            ),
            nsfwScore = 0.06f,
            hasDedicatedNsfwEngine = true,
            docEngineName = "SigLIP 2",
            nsfwEngineName = "Falconsai NSFW"
        )
        assertFalse("Dedicated NSFW engine must not be overridden by coarse SigLIP2 score", isolated.shouldIntercept)
        assertEquals(0.06f, isolated.nsfwScore, 0.001f)
        assertEquals("Falconsai NSFW", isolated.evidence.nsfwEngine)
    }

    @Test
    fun ruleSignatureTracksConfigChangesDeterministically() {
        val base = LocalCloudGuardConfig(enabled = true, docSensitivity = 0.28f, nsfwThreshold = 0.65f).sanitized()
        val sigA = base.computeRuleSignature("onnx:siglip2", "onnx:nsfw_fast")
        val sigASame = base.copy().computeRuleSignature("onnx:siglip2", "onnx:nsfw_fast")
        val sigThresholdChanged = base.copy(docSensitivity = 0.34f).sanitized()
            .computeRuleSignature("onnx:siglip2", "onnx:nsfw_fast")
        val sigEngineChanged = base.computeRuleSignature("mnn:qwen", "onnx:nsfw_fast")
        val sigEdgePolicyChanged = base.copy(edgePolicy = CloudGuardEdgePolicy.MNN_SECOND_CHECK.key).sanitized()
            .computeRuleSignature("onnx:siglip2", "onnx:nsfw_fast")

        assertEquals(sigA, sigASame)
        assertNotEquals(sigA, sigThresholdChanged)
        assertNotEquals(sigA, sigEngineChanged)
        assertNotEquals(sigA, sigEdgePolicyChanged)
    }

    @Test
    fun mnnGuardVerificationResponseParserHandlesThinkAndMarkdown() {
        val raw = """
            <think>让我先观察画面，这是一张中国居民身份证正面照片，没有成人隐私内容。</think>
            ```json
            {"is_important_doc": true, "doc_type": "身份证", "is_privacy_nsfw": false, "reason": "画面清晰展示真实身份证件"}
            ```
        """.trimIndent()
        val parsed = LocalMnnVlmService.parseMnnGuardVerificationResponse(raw, modelName = "Qwen3.5-VL 0.8B")
        assertNull(parsed.error)
        assertTrue(parsed.isImportantDoc)
        assertEquals("身份证", parsed.docType)
        assertFalse(parsed.isPrivacyNsfw)
        assertTrue(parsed.reason.contains("身份证件"))

        val shortRaw = """{"is_doc": false, "doc_type": "无", "is_nsfw": true, "reason": "私密图片"}"""
        val shortParsed = LocalMnnVlmService.parseMnnGuardVerificationResponse(shortRaw, modelName = "Qwen3.5-VL 0.8B")
        assertNull(shortParsed.error)
        assertFalse(shortParsed.isImportantDoc)
        assertEquals("", shortParsed.docType)
        assertTrue(shortParsed.isPrivacyNsfw)

        // 异常文本安全降级，返回 error 而不抛异常
        val bad = LocalMnnVlmService.parseMnnGuardVerificationResponse("无法解析的内容", modelName = "TestMNN")
        assertNotNull(bad.error)
        assertFalse(bad.isImportantDoc)
        assertFalse(bad.isPrivacyNsfw)
    }

    @Test
    fun vaultEntryEffectiveBucketAndGuardEvidenceSummary() {
        val evidence = GuardAuditEvidence(
            docEngine = "SigLIP 2",
            nsfwEngine = "Falconsai NSFW",
            triggerType = CloudGuardTriggerType.IMPORTANT_DOC.key,
            triggerChannel = "ONNX零样本",
            docScore = 0.74f,
            docThreshold = 0.28f,
            nsfwScore = 0.03f,
            nsfwThreshold = 0.65f,
            bestNonDocLabel = "手机截图",
            bestNonDocScore = 0.19f,
            matchedLabels = listOf("银行卡"),
            mnnVerificationSummary = "确认为实体银行卡照片"
        )
        val summary = evidence.conciseSummary()
        assertTrue(summary.contains("SigLIP 2"))
        assertTrue(summary.contains("74%"))
        assertTrue(summary.contains("银行卡"))
        assertTrue(summary.contains("MNN复核"))

        val explicitDoc = VaultEntry(
            id = "e1",
            originalPath = "/a/1.jpg",
            vaultFileName = "v1.jpg",
            displayName = "1.jpg",
            nsfwScore = 0.02f,
            quarantinedAtMs = 1L,
            vaultBucket = VaultBucket.IMPORTANT_DOC.key
        )
        assertEquals(VaultBucket.IMPORTANT_DOC, explicitDoc.effectiveBucket)

        // 历史版本未带 vaultBucket 字段：自动按分类/标签推断为重要文件或手动隐藏或隐私图片
        val legacyDoc = VaultEntry(
            id = "e2",
            originalPath = "/a/2.jpg",
            vaultFileName = "v2.jpg",
            displayName = "2.jpg",
            nsfwScore = 0.01f,
            quarantinedAtMs = 2L,
            savedCategory = "重要文件",
            vaultBucket = null
        )
        assertEquals(VaultBucket.IMPORTANT_DOC, legacyDoc.effectiveBucket)

        val legacyNsfw = VaultEntry(
            id = "e3",
            originalPath = "/a/3.jpg",
            vaultFileName = "v3.jpg",
            displayName = "3.jpg",
            nsfwScore = 0.85f,
            quarantinedAtMs = 3L,
            vaultBucket = null
        )
        assertEquals(VaultBucket.PRIVACY_NSFW, legacyNsfw.effectiveBucket)

        val legacyManual = VaultEntry(
            id = "e4",
            originalPath = "/a/4.jpg",
            vaultFileName = "v4.jpg",
            displayName = "4.jpg",
            nsfwScore = 0.05f,
            quarantinedAtMs = 4L,
            vaultBucket = null
        )
        assertEquals(VaultBucket.MANUAL, legacyManual.effectiveBucket)
    }
}
