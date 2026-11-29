package com.example.albumassistant

import com.example.albumassistant.data.service.AnimatedImageTranscoder
import com.example.albumassistant.data.service.ClassificationResult
import com.example.albumassistant.data.service.MnnVlmResponseParser
import com.example.albumassistant.data.service.TargetImageFormat
import com.example.albumassistant.data.service.TwoStageFusionHelper
import com.example.albumassistant.ui.i18n.AppLanguage
import com.example.albumassistant.ui.i18n.EnAppStrings
import com.example.albumassistant.ui.i18n.ZhAppStrings
import com.example.albumassistant.ui.i18n.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V203UpgradeTest {

    @Test
    fun keepOriginalFormatResolvesToSourceWithoutForcedTranscode() {
        assertEquals(TargetImageFormat.KEEP_ORIGINAL, TargetImageFormat.fromString("keep"))
        assertEquals(TargetImageFormat.KEEP_ORIGINAL, TargetImageFormat.fromString("原格式"))
        assertEquals(TargetImageFormat.GIF, TargetImageFormat.fromString("gif"))

        assertEquals(TargetImageFormat.JPEG, TargetImageFormat.resolveForSource(TargetImageFormat.KEEP_ORIGINAL, "jpg"))
        assertEquals(TargetImageFormat.JPEG, TargetImageFormat.resolveForSource(TargetImageFormat.KEEP_ORIGINAL, "JPEG"))
        assertEquals(TargetImageFormat.PNG, TargetImageFormat.resolveForSource(TargetImageFormat.KEEP_ORIGINAL, "png"))
        assertEquals(TargetImageFormat.WEBP, TargetImageFormat.resolveForSource(TargetImageFormat.KEEP_ORIGINAL, "webp"))
        assertEquals(TargetImageFormat.JXL, TargetImageFormat.resolveForSource(TargetImageFormat.KEEP_ORIGINAL, "jxl"))
        assertEquals(TargetImageFormat.GIF, TargetImageFormat.resolveForSource(TargetImageFormat.KEEP_ORIGINAL, "gif"))
        assertEquals(TargetImageFormat.PNG, TargetImageFormat.resolveForSource(TargetImageFormat.KEEP_ORIGINAL, "bmp"))

        // Explicit format overrides source extension
        assertEquals(TargetImageFormat.JXL, TargetImageFormat.resolveForSource(TargetImageFormat.JXL, "jpg"))
        assertTrue(TargetImageFormat.JXL.supportsAnimation)
        assertTrue(TargetImageFormat.WEBP.supportsAnimation)
        assertTrue(TargetImageFormat.GIF.supportsAnimation)
        assertTrue(TargetImageFormat.AVIF.supportsAnimation)
        assertFalse(TargetImageFormat.HEIC.supportsAnimation)
    }

    @Test
    fun animatedDetectorDistinguishesMultiFrameGifAndAnimatedWebp() {
        // Minimal 2-frame GIF89a binary payload (two 0x2C image descriptors)
        val twoFrameGif = byteArrayOf(
            'G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
            '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte(),
            1, 0, 1, 0, 0x00, 0, 0, // Logical Screen Descriptor (no GCT)
            0x21, 0xF9.toByte(), 4, 0, 10, 0, 0, 0, // GCE 100ms
            0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 0x01, 0, // Image 1
            0x21, 0xF9.toByte(), 4, 0, 12, 0, 0, 0, // GCE 120ms
            0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 0x01, 0, // Image 2
            0x3B
        )
        assertEquals(2, AnimatedImageTranscoder.countGifFrames(twoFrameGif))
        assertTrue(AnimatedImageTranscoder.isAnimatedBytes(twoFrameGif, "gif"))
        val delays = AnimatedImageTranscoder.parseGifFrameDelaysMs(twoFrameGif)
        assertEquals(listOf(100, 120), delays)

        // Single-frame GIF must NOT be treated as animated
        val singleFrameGif = byteArrayOf(
            'G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
            '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte(),
            1, 0, 1, 0, 0x00, 0, 0,
            0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 0x01, 0,
            0x3B
        )
        assertEquals(1, AnimatedImageTranscoder.countGifFrames(singleFrameGif))
        assertFalse(AnimatedImageTranscoder.isAnimatedBytes(singleFrameGif, "gif"))

        // Animated WebP RIFF VP8X (animation flag 0x02) + ANIM
        val animatedWebp = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            30, 0, 0, 0,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
            'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), 'X'.code.toByte(),
            10, 0, 0, 0,
            0x02, 0, 0, 0, // VP8X animation bit set
            0, 0, 0, 0, 0, 0
        )
        assertTrue(AnimatedImageTranscoder.isAnimatedWebp(animatedWebp))
        assertTrue(AnimatedImageTranscoder.isAnimatedBytes(animatedWebp, "anim.webp"))
    }

    @Test
    fun localVlmNsfwCalibrationFixesQwenZeroAndFastVlmFivePercentFlatlines() {
        // 1. Qwen outputs nsfw=0.0 despite swimwear exposure rubric
        val qwenSwimwear = MnnVlmResponseParser.parseClassificationResult(
            imageId = "q1",
            rawText = """{"category":"动漫","subcategory":"海滩","tags":["泳装","海边"],"description":"海滩上的比基尼少女","exposure":"泳装性感","nsfw":0.0}"""
        )
        assertNotNull(qwenSwimwear.nsfw)
        assertTrue("Expected calibrated swimwear NSFW >= 0.45, got ${qwenSwimwear.nsfw}", (qwenSwimwear.nsfw ?: 0f) >= 0.45f)

        // 2. Qwen outputs nsfw=0.0 with lingerie exposure
        val qwenLingerie = MnnVlmResponseParser.parseClassificationResult(
            imageId = "q2",
            rawText = """{"category":"人物","subcategory":"写真","tags":["室内","蕾丝"],"description":"室内写真","exposure":"内衣暴露","nsfw":0.0}"""
        )
        assertTrue("Expected calibrated lingerie NSFW >= 0.70, got ${qwenLingerie.nsfw}", (qwenLingerie.nsfw ?: 0f) >= 0.70f)

        // 3. FastVLM 5-line English response with Attire: swimwear (no numeric NSFW)
        val fastVlmSwim = MnnVlmResponseParser.parseClassificationResult(
            imageId = "f1",
            rawText = """
                Category: Anime
                Subject: Beach Girl
                Tags: anime, beach, bikini, sunset
                Attire: swimwear
                Description: An anime girl wearing a bikini on the beach at sunset.
            """.trimIndent()
        )
        assertEquals("动漫", fastVlmSwim.category)
        assertTrue("FastVLM swimwear should not flatline at 5%, got ${fastVlmSwim.nsfw}", (fastVlmSwim.nsfw ?: 0f) >= 0.48f)

        // 4. FastVLM normal scenery should score low calibrated 0.02 instead of hardcoded 0.05
        val fastVlmSafe = MnnVlmResponseParser.parseClassificationResult(
            imageId = "f2",
            rawText = """
                Category: Scenery
                Subject: Mountain Lake
                Tags: mountain, lake, reflection
                Attire: normal
                Description: A peaceful mountain lake at sunrise.
            """.trimIndent()
        )
        assertEquals("风景", fastVlmSafe.category)
        assertEquals(0.02f, fastVlmSafe.nsfw ?: -1f, 0.005f)

        // 5. Prior hint injection works cleanly for both compact English & Chinese prompts
        val (_, enPrompt) = MnnVlmResponseParser.buildPrompts(
            existingCategories = listOf("动漫", "游戏"),
            tagHints = listOf("明日方舟"),
            subcategoryDepth = 1,
            customPrompt = null,
            isGifStoryboard = false,
            modelNameOrId = "fastvlm_05b_mnn",
            stage1PriorHint = "Prior framework: category=游戏, detected tags=明日方舟"
        )
        assertTrue(enPrompt.contains("Attire:"))
        assertTrue(enPrompt.contains("Prior framework:"))
    }

    @Test
    fun twoStageCollaborativeFusionMergesFrameworkCalibratedNsfwAndVlmDetails() {
        assertEquals(TwoStageFusionHelper.STRATEGY_COLLABORATIVE, TwoStageFusionHelper.normalizeStrategy(null))
        assertEquals(TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION, TwoStageFusionHelper.normalizeStrategy("vlm_then_decision"))
        assertEquals(TwoStageFusionHelper.STRATEGY_ROUTING, TwoStageFusionHelper.normalizeStrategy("routing"))

        val onnxStage1 = ClassificationResult(
            id = "img1",
            category = "游戏",
            subcategory = null,
            tags = listOf("明日方舟", "兽耳", "泳装"),
            description = null,
            confidence = 0.86f,
            nsfw = 0.62f
        )
        val mnnStage2 = ClassificationResult(
            id = "img1",
            category = "日常图片",
            subcategory = "明日方舟/拉普兰德",
            tags = listOf("拉普兰德", "白发", "泳装"),
            description = "穿着泳装的白发兽耳角色拉普兰德在海边微笑。",
            confidence = 0.80f,
            nsfw = 0.05f // Conservative small VLM flatline
        )

        // Framework + Refinement fusion
        val fused = TwoStageFusionHelper.fuseFrameworkWithVlm(onnxStage1, mnnStage2)
        assertEquals("游戏", fused.category)
        assertEquals("明日方舟/拉普兰德", fused.subcategory)
        assertEquals("穿着泳装的白发兽耳角色拉普兰德在海边微笑。", fused.description)
        assertTrue(fused.tags.containsAll(listOf("拉普兰德", "明日方舟", "兽耳", "泳装")))
        assertEquals(0.62f, fused.nsfw ?: 0f, 0.005f)

        // VLM -> Decision Planner fusion
        val planned = TwoStageFusionHelper.fuseVlmWithDecisionPlanner(mnnStage2, onnxStage1)
        assertEquals("游戏", planned.category)
        assertEquals("明日方舟/拉普兰德", planned.subcategory)
        assertEquals("穿着泳装的白发兽耳角色拉普兰德在海边微笑。", planned.description)
        assertEquals(0.62f, planned.nsfw ?: 0f, 0.005f)
    }

    @Test
    fun bilingualStringsHelperResolvesEnglishAndChineseCleanly() {
        assertTrue(EnAppStrings.isEnglish)
        assertFalse(ZhAppStrings.isEnglish)
        assertEquals("English Copy", EnAppStrings.t("中文正文", "English Copy"))
        assertEquals("中文正文", ZhAppStrings.t("中文正文", "English Copy"))
        assertEquals(EnAppStrings, AppLanguage.forConfig(AppLanguage.EN))
        assertEquals(ZhAppStrings, AppLanguage.forConfig(AppLanguage.ZH))
    }

    @Test
    fun videoSamplingStrategiesAndTraceNoteAreTransparentAndConfigurable() {
        val uniform4 = com.example.albumassistant.data.service.VideoMediaHelper.computeKeyframeTimestampsUs(
            durationMs = 20_000L,
            frameCount = 4,
            strategy = com.example.albumassistant.data.service.VideoMediaHelper.STRATEGY_UNIFORM
        )
        assertEquals(listOf(3_000_000L, 8_000_000L, 13_000_000L, 17_000_000L), uniform4)

        val headMidTail3 = com.example.albumassistant.data.service.VideoMediaHelper.computeKeyframeTimestampsUs(
            durationMs = 20_000L,
            frameCount = 3,
            strategy = com.example.albumassistant.data.service.VideoMediaHelper.STRATEGY_HEAD_MID_TAIL
        )
        assertEquals(listOf(1_000_000L, 10_000_000L, 18_400_000L), headMidTail3)

        val denseCenter6 = com.example.albumassistant.data.service.VideoMediaHelper.computeKeyframeTimestampsUs(
            durationMs = 100_000L,
            frameCount = 6,
            strategy = com.example.albumassistant.data.service.VideoMediaHelper.STRATEGY_DENSE_CENTER
        )
        assertEquals(6, denseCenter6.size)
        assertTrue(denseCenter6.first() >= 17_000_000L)
        assertTrue(denseCenter6.last() <= 83_000_000L)

        val zhRule = com.example.albumassistant.data.service.VideoMediaHelper.describeSamplingRule(4, "uniform", false)
        assertTrue(zhRule.contains("15%"))
        assertTrue(zhRule.contains("85%"))
        val enRule = com.example.albumassistant.data.service.VideoMediaHelper.describeSamplingRule(4, "uniform", true)
        assertTrue(enRule.contains("Uniform"))
        assertTrue(enRule.contains("4 frame"))

        val trace = com.example.albumassistant.data.service.VideoMediaHelper.formatSamplingTraceNote(
            com.example.albumassistant.data.service.VideoMediaHelper.VideoStoryboardResult(
                jpegBytes = byteArrayOf(1),
                durationMs = 20_000L,
                sampledTimestampsMs = listOf(3_000L, 8_000L, 13_000L, 17_000L),
                requestedFrameCount = 4,
                strategy = "uniform"
            )
        )
        assertTrue(trace.contains("00:03 / 00:08 / 00:13 / 00:17"))
        assertTrue(trace.contains("00:20"))
    }

    @Test
    fun mnnParserRejectsDegenerateRepetitionLoopAndStripsGemma4Thought() {
        // Exact failure observed on Gemma 4 when vision patch_size=14 mismatched & greedy sampler looped
        val brokenOutput = "好的，请您提供" + "需要我".repeat(50)
        val brokenParsed = MnnVlmResponseParser.parseClassificationResult(
            imageId = "gemma_broken",
            rawText = brokenOutput
        )
        assertTrue(brokenParsed.error != null)
        assertEquals(null, brokenParsed.category)

        // Pure repetition loop without refusal prefix
        val loopOnly = "这是一张" + "猫猫猫".repeat(20)
        assertTrue(MnnVlmResponseParser.isDegenerateOrRefusalOutput(loopOnly))

        // Valid Gemma 4 output wrapped in <|thought|>...<thought|> thinking channel
        val gemmaThoughtOutput = """<|thought|>Let me analyze the anime illustration.<thought|>
            {"category":"插画","subcategory":"动漫角色","tags":["紫发","双马尾","啦啦队"],"description":"紫发双马尾动漫少女插画。","exposure":"轻度清凉","nsfw":0.22}
            <turn|>""".trimIndent()
        val okParsed = MnnVlmResponseParser.parseClassificationResult(
            imageId = "gemma_ok",
            rawText = gemmaThoughtOutput
        )
        assertEquals(null, okParsed.error)
        assertEquals("插画", okParsed.category)
        assertEquals("动漫角色", okParsed.subcategory)
        assertTrue(okParsed.tags.contains("紫发"))
        assertEquals(0.22f, okParsed.nsfw ?: 0f, 0.01f)
    }

    @Test
    fun nativeDecodeGuardDownsamplingAndThermalGuardWorkCleanly() {
        // 4000x3000 12MP JXL in 360px grid tile -> 360x270 (~388KB instead of 48MB!)
        val gridBounds = com.example.albumassistant.data.service.NativeImageDecodeGuard.computeSampledBounds(
            srcWidth = 4000,
            srcHeight = 3000,
            requestedWidthPx = 360,
            requestedHeightPx = 360
        )
        assertEquals(360 to 270, gridBounds)

        // Small image never upscaled
        val smallBounds = com.example.albumassistant.data.service.NativeImageDecodeGuard.computeSampledBounds(
            srcWidth = 200,
            srcHeight = 150,
            requestedWidthPx = 360,
            requestedHeightPx = 360
        )
        assertEquals(200 to 150, smallBounds)

        // Unbounded Size.ORIGINAL safely capped at 2048px
        val cappedBounds = com.example.albumassistant.data.service.NativeImageDecodeGuard.computeSampledBounds(
            srcWidth = 8000,
            srcHeight = 4000,
            requestedWidthPx = null,
            requestedHeightPx = null
        )
        assertEquals(2048 to 1024, cappedBounds)

        // Gemma 4 & MiniCPM presets enable safe CPU guard + vision policies
        val gemmaPresets = com.example.albumassistant.data.service.LocalMnnVlmService.BUILTIN_PRESETS
            .filter { it.id.startsWith("gemma4_") }
        assertTrue(gemmaPresets.size >= 2)
        assertTrue(gemmaPresets.all { it.supportsThinkingSwitch && it.openclWarning })

        val miniCpm47 = com.example.albumassistant.data.service.LocalMnnVlmService.BUILTIN_PRESETS
            .first { it.id == "minicpm_v47_1b_mnn" }
        assertTrue(miniCpm47.supportsThinkingSwitch)
        assertTrue(miniCpm47.openclWarning)

        // Vision size policy: Gemma 4 & MiniCPM skip <hw> square override, Qwen3.5 keeps dynamic <hw>
        assertFalse(
            com.example.albumassistant.data.service.LocalMnnVlmService
                .resolveVisionSizePolicy("""{"model_type":"gemma4","vision_start":255999,"image_size":800}""")
                .supportsDynamicHw
        )
        assertFalse(
            com.example.albumassistant.data.service.LocalMnnVlmService
                .resolveVisionSizePolicy("""{"model_type":"minicpmv4_7","vision_type":"minicpmv4_7","is_mrope":true,"image_size":448}""")
                .supportsDynamicHw
        )
        assertTrue(
            com.example.albumassistant.data.service.LocalMnnVlmService
                .resolveVisionSizePolicy("""{"model_type":"qwen3_5","is_mrope":true,"image_size":420}""")
                .supportsDynamicHw
        )

        // Screenshot 2 exact Gemma 4 refusal text must be blocked, never saved as 日常图片
        val refusal2 = "好的，请提供您想让我处理的**原始图片或更多信息**。我需要以下内容才能为您生成符合您的JSON：1. **要處理的圖片本身（如果有的話）**"
        val parsedRefusal2 = MnnVlmResponseParser.parseClassificationResult("gemma_refusal_2", refusal2)
        assertTrue(parsedRefusal2.error != null)
        assertEquals(null, parsedRefusal2.category)

        // RustAlbumCore packed header parser validation
        val packed = java.nio.ByteBuffer.allocate(16 + 2 * 3 * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(2).putInt(3).putInt(4000).putInt(3000)
            .array()
        val hdr = com.example.albumassistant.data.service.RustAlbumCore.parsePackedHeader(packed)
        assertTrue(hdr != null && hdr[0] == 2 && hdr[1] == 3 && hdr[2] == 4000 && hdr[3] == 3000)
        assertEquals(null, com.example.albumassistant.data.service.RustAlbumCore.parsePackedHeader(byteArrayOf(1, 2, 3)))

        // ThermalGuard backoff curve
        assertEquals(0L, com.example.albumassistant.data.service.ThermalGuard.throttleDelayForThermalStatus(0))
        assertEquals(0L, com.example.albumassistant.data.service.ThermalGuard.throttleDelayForThermalStatus(1))
        assertEquals(350L, com.example.albumassistant.data.service.ThermalGuard.throttleDelayForThermalStatus(2))
        assertEquals(2500L, com.example.albumassistant.data.service.ThermalGuard.throttleDelayForThermalStatus(3))
        assertFalse(com.example.albumassistant.data.service.ThermalGuard.isOverheatedStatus(2))
        assertTrue(com.example.albumassistant.data.service.ThermalGuard.isOverheatedStatus(3))
    }
}
