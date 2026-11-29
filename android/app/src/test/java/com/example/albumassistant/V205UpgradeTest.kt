package com.example.albumassistant

import com.example.albumassistant.data.service.AnimatedAvifIsobmff
import com.example.albumassistant.data.service.AnimatedImageTranscoder
import com.example.albumassistant.data.service.ImageDecodeCompat
import com.example.albumassistant.data.service.ImageEditSpec
import com.example.albumassistant.data.service.ImageTransformService
import com.example.albumassistant.data.service.MediaKindBadge
import com.example.albumassistant.data.service.MediaRegionDecoder
import com.example.albumassistant.data.service.MediaResolutionInfo
import com.example.albumassistant.data.service.SupportedImageFormats
import com.example.albumassistant.data.service.TargetImageFormat
import com.example.albumassistant.data.service.TileStreamDensity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class V205UpgradeTest {

    @Test
    fun avifSupportsAnimationAndRespectsUserResolutionWithoutForcedLimit() {
        assertTrue(TargetImageFormat.AVIF.supportsAnimation)
        assertTrue(TargetImageFormat.JXL.supportsAnimation)
        assertTrue(TargetImageFormat.WEBP.supportsAnimation)
        assertTrue(TargetImageFormat.GIF.supportsAnimation)

        // 不人为阻拦 200MP 无损 AVIF 或 HEIC，交由后台任务全分辨率执行
        assertNull(
            ImageTransformService.validateTranscodePixelBudget(
                targetFormat = TargetImageFormat.AVIF,
                lossless = true,
                srcWidth = 16320,
                srcHeight = 12288,
                maxSide = 0
            )
        )
        assertNull(
            ImageTransformService.validateTranscodePixelBudget(
                targetFormat = TargetImageFormat.HEIC,
                lossless = true,
                srcWidth = 16320,
                srcHeight = 12288,
                maxSide = 0
            )
        )

        // 用户选「原尺寸」(maxSide == 0) 时绝不强制缩小 AVIF / PNG / 任何格式
        assertEquals(
            0,
            ImageTransformService.computeSafePreDecodeLimit(
                targetFormat = TargetImageFormat.AVIF,
                edit = ImageEditSpec(maxSide = 0),
                srcWidth = 16320,
                srcHeight = 12288,
                batchFastMode = false
            )
        )
        // 用户主动指定精确最大长边（如 3000px）时精准生效
        assertEquals(
            3000,
            ImageTransformService.computeSafePreDecodeLimit(
                targetFormat = TargetImageFormat.AVIF,
                edit = ImageEditSpec(maxSide = 3000),
                srcWidth = 16320,
                srcHeight = 12288,
                batchFastMode = false
            )
        )
        // 自由框选裁剪状态识别
        val freeCrop = ImageEditSpec(cropLeft = 0.1f, cropTop = 0.15f, cropRight = 0.85f, cropBottom = 0.9f)
        assertTrue(freeCrop.hasCustomCrop)
        assertTrue(freeCrop.hasVisualEdit)
        assertFalse(ImageEditSpec().hasCustomCrop)
    }

    @Test
    fun heifGridAvifMuxAndProgressiveCenterOutwardTilePlanning() {
        val av1C = byteArrayOf(0x81.toByte(), 0x04, 0x0C, 0x00)
        // 构造 200MP (16320×12288) 8×6 = 48 块 2048×2048 HEIF Grid AVIF
        val cols = 8
        val rows = 6
        val tileObus = List(cols * rows) { idx ->
            byteArrayOf(0x12, 0x00, idx.toByte(), (idx * 3).toByte(), 0x55, 0xAA.toByte())
        }
        val gridAvif = AnimatedAvifIsobmff.muxHeifGridAvif(
            outputWidth = 16320,
            outputHeight = 12288,
            gridRows = rows,
            gridCols = cols,
            tileWidth = 2048,
            tileHeight = 2048,
            av1C = av1C,
            tileObus = tileObus
        )
        assertTrue(ImageDecodeCompat.isAvifOrHeif(gridAvif))
        assertFalse(AnimatedAvifIsobmff.isAnimatedAvif(gridAvif))

        val probed = AnimatedAvifIsobmff.probeHeifGridInfo(gridAvif)
        assertNotNull(probed)
        assertEquals(16320, probed!!.outputWidth)
        assertEquals(12288, probed.outputHeight)
        assertEquals(rows, probed.gridRows)
        assertEquals(cols, probed.gridCols)
        assertEquals(2048, probed.tileWidth)
        assertEquals(2048, probed.tileHeight)
        assertEquals(48, probed.tileCount)

        // 验证真实分块流式解码规划按「中心优先 → 向四周辐射」排序
        val info = com.example.albumassistant.data.service.MediaResolutionInfo(
            width = 16320,
            height = 12288,
            format = "avif",
            tiled = true,
            gridCols = cols,
            gridRows = rows,
            tileWidth = 2048,
            tileHeight = 2048
        )
        val plan = com.example.albumassistant.data.service.MediaRegionDecoder.planProgressiveBaseTiles(info)
        assertEquals(48, plan.size)
        // 第 0 块必须落在图像正中心区域，最后 1 块落在四角边缘
        val firstCenterX = (plan.first().crop.left + plan.first().crop.width * 0.5) / 16320.0
        val firstCenterY = (plan.first().crop.top + plan.first().crop.height * 0.5) / 12288.0
        assertTrue("First tile must be near image center", kotlin.math.abs(firstCenterX - 0.5) < 0.15)
        assertTrue("First tile must be near image center", kotlin.math.abs(firstCenterY - 0.5) < 0.15)

        val lastCenterX = (plan.last().crop.left + plan.last().crop.width * 0.5) / 16320.0
        val lastCenterY = (plan.last().crop.top + plan.last().crop.height * 0.5) / 12288.0
        val lastDist = kotlin.math.hypot(lastCenterX - 0.5, lastCenterY - 0.5)
        assertTrue("Last tile must be at outer corner", lastDist > 0.45)

        // 验证 JXL 200MP 真实分块按 256px 对齐且中心优先
        val jxlInfo = com.example.albumassistant.data.service.MediaResolutionInfo(
            width = 16320,
            height = 12288,
            format = "jxl",
            tiled = true,
            tileWidth = 256,
            tileHeight = 256
        )
        val jxlPlan = com.example.albumassistant.data.service.MediaRegionDecoder.planProgressiveBaseTiles(jxlInfo)
        assertEquals(20, jxlPlan.size)
        assertTrue(jxlPlan.all { it.crop.left % 256 == 0 && it.crop.top % 256 == 0 })

        // 验证 1:1 放大视口中心优先子块拆分
        val roiSubs = com.example.albumassistant.data.service.MediaRegionDecoder.planProgressiveRoiSubTiles(
            crop = com.example.albumassistant.ui.components.JxlTileCropRegion(2048, 2048, 4096, 4096),
            info = jxlInfo
        )
        assertTrue("Large ROI should split into >=4 center-first sub-tiles", roiSubs.size >= 4)
    }

    @Test
    fun animatedAvifIsobmffRoundTripMuxAndDemux() {
        val av1C = byteArrayOf(0x81.toByte(), 0x04, 0x0C, 0x00)
        val frame0Obu = byteArrayOf(0x12, 0x00, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E)
        val singleAvif = AnimatedAvifIsobmff.wrapSingleFrameAvif(
            width = 640,
            height = 360,
            av1C = av1C,
            obuBytes = frame0Obu
        )
        assertTrue(ImageDecodeCompat.isAvifOrHeif(singleAvif))
        assertFalse(AnimatedAvifIsobmff.isAnimatedAvif(singleAvif))

        val extractedSingle = AnimatedAvifIsobmff.extractPrimaryAv1Frame(singleAvif)
        assertNotNull(extractedSingle)
        assertEquals(640, extractedSingle!!.width)
        assertEquals(360, extractedSingle.height)
        assertArrayEquals(av1C, extractedSingle.av1C)
        assertArrayEquals(frame0Obu, extractedSingle.obuPayload)

        val durations = listOf(80, 80, 120, 160, 160)
        val inputSamples = durations.mapIndexed { idx, dur ->
            val payload = ByteArray(10 + idx * 3) { b -> ((idx + 1) * 17 + b).toByte() }
            AnimatedAvifIsobmff.AvifTrackSample(obuBytes = payload, durationMs = dur, isSync = true)
        }
        val animatedAvif = AnimatedAvifIsobmff.muxAnimatedAvif(
            width = 640,
            height = 360,
            av1C = av1C,
            frames = inputSamples
        )

        assertTrue(ImageDecodeCompat.isAvifOrHeif(animatedAvif))
        assertTrue(AnimatedAvifIsobmff.hasAnimatedBrandInFtyp(animatedAvif))
        assertTrue(AnimatedAvifIsobmff.isAnimatedAvif(animatedAvif))

        // 静态缩略图解码器仍可从 meta/pitm 准确读出第 0 帧封面！
        val cover = AnimatedAvifIsobmff.extractPrimaryAv1Frame(animatedAvif)
        assertNotNull(cover)
        assertEquals(640, cover!!.width)
        assertEquals(360, cover.height)
        assertArrayEquals(inputSamples.first().obuBytes, cover.obuPayload)

        // 完整解封装 5 帧，字节与毫秒时长 100% 精准一致
        val demuxed = AnimatedAvifIsobmff.demuxAnimatedAvif(animatedAvif, maxFrames = 64)
        assertNotNull(demuxed)
        assertEquals(640, demuxed!!.width)
        assertEquals(360, demuxed.height)
        assertArrayEquals(av1C, demuxed.av1C)
        assertTrue(demuxed.allIntra)
        assertEquals(5, demuxed.samples.size)
        for (i in inputSamples.indices) {
            assertEquals(inputSamples[i].durationMs, demuxed.samples[i].durationMs)
            assertArrayEquals(inputSamples[i].obuBytes, demuxed.samples[i].obuBytes)
            assertTrue(demuxed.samples[i].isSync)
        }

        // 文件零内存读头探测准确区分动态 AVIF 与静态 AVIF
        val animFile = File.createTempFile("v205_anim_", ".avif")
        val staticFile = File.createTempFile("v205_static_", ".avif")
        try {
            animFile.writeBytes(animatedAvif)
            staticFile.writeBytes(singleAvif)
            assertTrue(AnimatedAvifIsobmff.isAnimatedAvifFile(animFile))
            assertFalse(AnimatedAvifIsobmff.isAnimatedAvifFile(staticFile))
            assertEquals(MediaKindBadge.ANIMATED_AVIF, SupportedImageFormats.detectMediaKindFast(animFile.absolutePath))
            assertEquals(MediaKindBadge.STATIC, SupportedImageFormats.detectMediaKindFast(staticFile.absolutePath))
        } finally {
            animFile.delete()
            staticFile.delete()
        }
    }

    @Test
    fun jxlBitHeaderDetectsStaticAndAnimatedZeroDecode() {
        // 构造合法 ISO/IEC 18181-1 JXL 裸码流头：
        // small=1(1b), ysize_div8_m1=7(5b), ratio=1(3b => 1:1) => 共 9 bits
        // 静态: all_default=1(1b) => bit9 = 1
        val staticBits = packLsbBits(
            1 to 1, // small=1
            7 to 5, // 64px
            1 to 3, // ratio=1:1
            1 to 1  // all_default=1
        )
        val staticJxl = byteArrayOf(0xFF.toByte(), 0x0A) + staticBits
        assertEquals(false, AnimatedImageTranscoder.isAnimatedJxlHeader(staticJxl))

        // 动态: all_default=0(1b), extra_fields=1(1b), orient=0(3b), intrinsic=0(1b), preview=0(1b), have_animation=1(1b)
        val animBits = packLsbBits(
            1 to 1, // small=1
            7 to 5,
            1 to 3,
            0 to 1, // all_default=0
            1 to 1, // extra_fields=1
            0 to 3, // orientation_minus_1=0
            0 to 1, // have_intrinsic_size=0
            0 to 1, // have_preview=0
            1 to 1  // have_animation=1
        )
        val animJxl = byteArrayOf(0xFF.toByte(), 0x0A) + animBits
        assertEquals(true, AnimatedImageTranscoder.isAnimatedJxlHeader(animJxl))

        // ISOBMFF JXL 容器封装 (JXL signature box + jxlc box)
        val container = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 12, 'J'.code.toByte(), 'X'.code.toByte(), 'L'.code.toByte(), ' '.code.toByte(), 0x0D, 0x0A, 0x87.toByte(), 0x0A))
            val jxlcLen = 8 + animJxl.size
            write(byteArrayOf(0, 0, 0, jxlcLen.toByte(), 'j'.code.toByte(), 'x'.code.toByte(), 'l'.code.toByte(), 'c'.code.toByte()))
            write(animJxl)
        }.toByteArray()
        assertEquals(true, AnimatedImageTranscoder.isAnimatedJxlHeader(container))

        val animJxlFile = File.createTempFile("v205_anim_", ".jxl")
        val staticJxlFile = File.createTempFile("v205_static_", ".jxl")
        try {
            animJxlFile.writeBytes(container)
            staticJxlFile.writeBytes(staticJxl)
            assertEquals(MediaKindBadge.ANIMATED_JXL, SupportedImageFormats.detectMediaKindFast(animJxlFile.absolutePath))
            assertEquals(MediaKindBadge.STATIC, SupportedImageFormats.detectMediaKindFast(staticJxlFile.absolutePath))
        } finally {
            animJxlFile.delete()
            staticJxlFile.delete()
        }
    }

    @Test
    fun mediaKindBadgeIdentifiesVideoGifWebpAndLabels() {
        assertEquals(MediaKindBadge.VIDEO, SupportedImageFormats.detectMediaKindFast("/sdcard/DCIM/clip.mp4"))
        assertEquals(MediaKindBadge.ANIMATED_GIF, SupportedImageFormats.detectMediaKindFast("alist://drive/meme.gif"))
        assertEquals("视频", MediaKindBadge.VIDEO.badgeLabel(isEnglish = false))
        assertEquals("动图·JXL", MediaKindBadge.ANIMATED_JXL.badgeLabel(isEnglish = false))
        assertEquals("动图·AVIF", MediaKindBadge.ANIMATED_AVIF.badgeLabel(isEnglish = false))
        assertEquals("动图·WebP", MediaKindBadge.ANIMATED_WEBP.badgeLabel(isEnglish = false))
        assertEquals("GIF", MediaKindBadge.ANIMATED_GIF.badgeLabel(isEnglish = false))

        // 构造带 VP8X(ANIM bit) 的动态 WebP 头部测试
        val animWebpHead = ByteArray(32).apply {
            System.arraycopy("RIFF".toByteArray(), 0, this, 0, 4)
            this[4] = 24
            System.arraycopy("WEBP".toByteArray(), 0, this, 8, 4)
            System.arraycopy("VP8X".toByteArray(), 0, this, 12, 4)
            this[16] = 10
            this[20] = 0x12 // ANIM (0x02) + ALPHA (0x10)
        }
        val webpFile = File.createTempFile("v205_anim_", ".webp")
        try {
            webpFile.writeBytes(animWebpHead)
            assertEquals(MediaKindBadge.ANIMATED_WEBP, SupportedImageFormats.detectMediaKindFast(webpFile.absolutePath))
        } finally {
            webpFile.delete()
        }
    }

    @Test
    fun tileStreamDensityPresetsAndUnlockedVideoSamplingPlan() {
        // 2 亿像素 JPG 支持 12 -> 80 -> 140 超细真实分块；JXL 1x 恒走原生 LF 秒开不退化
        val jpg200mp = MediaResolutionInfo(width = 12288, height = 16320, format = "jpg", tiled = false)
        assertEquals(12, MediaRegionDecoder.planProgressiveBaseTiles(jpg200mp, TileStreamDensity.FAST).size)
        assertEquals(80, MediaRegionDecoder.planProgressiveBaseTiles(jpg200mp, TileStreamDensity.BALANCED).size)
        assertEquals(140, MediaRegionDecoder.planProgressiveBaseTiles(jpg200mp, TileStreamDensity.FINE).size)
        assertEquals(TileStreamDensity.FINE, TileStreamDensity.fromKey("fine"))

        val jxl200mp = MediaResolutionInfo(width = 12288, height = 16320, format = "jxl", tiled = true)
        assertFalse(MediaRegionDecoder.supportsProgressiveBaseTiling("/fake/200mp.jxl", jxl200mp))

        // 屏幕物理 dp 恒定水波粒度：无论图块在屏幕上是大块(202px)还是小块(108px)，切出的物理 dp 单格大小保持一致
        val (bigC, bigR) = MediaRegionDecoder.computeConstantDpTileSubdivision(202f, 203f, 3.0f, TileStreamDensity.FINE)
        val (smallC, smallR) = MediaRegionDecoder.computeConstantDpTileSubdivision(108f, 108f, 3.0f, TileStreamDensity.FINE)
        assertTrue("202px tile in FINE(9dp) should subdivide finer than 108px tile ($bigC vs $smallC)", bigC > smallC)
        val bigCellDp = (202f / bigC) / 3.0f
        val smallCellDp = (108f / smallC) / 3.0f
        assertTrue("Physical cell dp should match closely (~9dp): big=$bigCellDp small=$smallCellDp", kotlin.math.abs(bigCellDp - smallCellDp) < 2.5f)
        val (fastC, _) = MediaRegionDecoder.computeConstantDpTileSubdivision(202f, 203f, 3.0f, TileStreamDensity.FAST)
        assertTrue("FINE should produce finer cells than FAST ($bigC > $fastC)", bigC > fastC)

        // ViewerBaseBitmapCache 键按文件长度与修改时间自动失效
        val k1 = com.example.albumassistant.data.service.ViewerBaseBitmapCache.buildKey("/a.avif", 1000L, 111L, 2240)
        val k2 = com.example.albumassistant.data.service.ViewerBaseBitmapCache.buildKey("/a.avif", 2000L, 111L, 2240)
        assertTrue(k1 != k2)

        // AList /api/fs/get header JSON 解析测试
        val parsedHeaders = com.example.albumassistant.data.service.AlistService.parseAlistHeaderMap(
            """{"Referer":"https://www.aliyundrive.com/","User-Agent":"CustomUA"}"""
        )
        assertEquals("https://www.aliyundrive.com/", parsedHeaders["Referer"])
        assertEquals("CustomUA", parsedHeaders["User-Agent"])

        // 视频转动图：解除 15fps 与 12s / 54帧硬限制，支持 60fps + 完整视频 + 原帧率模式
        val full60Plan = AnimatedImageTranscoder.computeVideoFramePlan(
            videoDurationMs = 45_000L,
            sourceFps = 60,
            options = AnimatedImageTranscoder.VideoToAnimatedOptions(fps = 60, maxDurationSec = 0, maxSide = 0)
        )
        assertEquals(60, full60Plan.effectiveFps)
        assertEquals(45_000L, full60Plan.effectiveClipMs)
        assertEquals(17, full60Plan.stepMs)
        assertTrue(full60Plan.frameCount >= 2600)

        // fps=0 跟随源视频真实帧率（如 30fps），maxDurationSec=25 精准截取 25 秒
        val srcFpsPlan = AnimatedImageTranscoder.computeVideoFramePlan(
            videoDurationMs = 60_000L,
            sourceFps = 30,
            options = AnimatedImageTranscoder.VideoToAnimatedOptions(fps = 0, maxDurationSec = 25, maxSide = 1080)
        )
        assertEquals(30, srcFpsPlan.effectiveFps)
        assertEquals(25_000L, srcFpsPlan.effectiveClipMs)
        assertTrue(srcFpsPlan.frameCount >= 750)
    }

    private fun packLsbBits(vararg pairs: Pair<Int, Int>): ByteArray {
        val totalBits = pairs.sumOf { it.second }
        val out = ByteArray((totalBits + 7) / 8 + 2)
        var bitPos = 0
        for ((value, count) in pairs) {
            for (i in 0 until count) {
                val bit = (value ushr i) and 1
                if (bit == 1) {
                    val byteIdx = bitPos ushr 3
                    val bitIdx = bitPos and 7
                    out[byteIdx] = (out[byteIdx].toInt() or (1 shl bitIdx)).toByte()
                }
                bitPos++
            }
        }
        return out
    }
}
