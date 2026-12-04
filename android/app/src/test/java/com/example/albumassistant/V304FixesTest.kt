package com.example.albumassistant

import com.example.albumassistant.data.service.ImageTransformService
import com.example.albumassistant.data.service.LocalAlbumSyncFolder
import com.example.albumassistant.data.service.NativeImageDecodeGuard
import com.example.albumassistant.data.service.PrivacyVaultService
import com.example.albumassistant.data.service.RustAlbumCore
import com.example.albumassistant.data.service.SyncFolderCheckState
import com.example.albumassistant.data.service.SyncFolderTreeHelper
import com.example.albumassistant.data.service.TargetImageFormat
import com.example.albumassistant.ui.components.Mp4RawTrackParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class V304FixesTest {

    @Test
    fun videoEstimate_originalSizeMatchesExplicitSameSide() {
        val origEst = ImageTransformService.estimateConvertedSize(
            beforeBytes = 601_849L,
            sourceExt = "mp4",
            targetFormat = TargetImageFormat.JXL,
            quality = 78,
            lossless = false,
            sourceWidth = 1080,
            sourceHeight = 1080,
            outputWidth = 1080,
            outputHeight = 1080,
            isVideoSource = true,
            videoDurationMs = 1880L,
            videoFps = 25,
            videoMaxSide = 0,
            videoMaxSec = 0,
            enableAdaptiveVfr = true
        )
        val explicit1080Est = ImageTransformService.estimateConvertedSize(
            beforeBytes = 601_849L,
            sourceExt = "mp4",
            targetFormat = TargetImageFormat.JXL,
            quality = 78,
            lossless = false,
            sourceWidth = 1080,
            sourceHeight = 1080,
            outputWidth = 1080,
            outputHeight = 1080,
            isVideoSource = true,
            videoDurationMs = 1880L,
            videoFps = 25,
            videoMaxSide = 1080,
            videoMaxSec = 0,
            enableAdaptiveVfr = true
        )
        assertEquals(origEst.estimatedBytes, explicit1080Est.estimatedBytes)
        assertTrue(
            "1080x1080 animated JXL estimate (${origEst.estimatedBytes}) should be near ~800 KB, not ~125 KB or ~1.4 MB",
            origEst.estimatedBytes in 550_000L..1_050_000L
        )
    }

    @Test
    fun staticPngToAvifEstimate_highResIsCalibrated() {
        val est = ImageTransformService.estimateConvertedSize(
            beforeBytes = 5_725_000L, // ~5.46 MB 4044x5911 PNG -> actual ~688.7 KB AVIF
            sourceExt = "png",
            targetFormat = TargetImageFormat.AVIF,
            quality = 72,
            lossless = false,
            sourceWidth = 4044,
            sourceHeight = 5911,
            outputWidth = 4044,
            outputHeight = 5911
        )
        assertTrue(
            "High-res PNG->AVIF estimate (${est.estimatedBytes}) should be close to ~688 KB range",
            est.estimatedBytes in 500_000L..1_050_000L
        )
    }

    @Test
    fun formatBytesShort_usesDecimalMegabytesInsteadOfTruncatedInteger() {
        val formatted = ImageTransformService.formatBytesShort(1_490_000L) // ~1.42 MB
        assertTrue("Expected decimal MB formatting, got: $formatted", formatted.contains("."))
        assertTrue("Expected MB suffix, got: $formatted", formatted.endsWith("MB"))
        assertEquals("1.42 MB", formatted)
    }

    @Test
    fun parseJxlAnimationHeader_validatesBoundsAndExtractsFrameMetadata() {
        val w = 4
        val h = 4
        val count = 2
        val perFrame = 4 + w * h * 4
        val buf = ByteBuffer.allocate(16 + count * perFrame).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(count)
        buf.putInt(w)
        buf.putInt(h)
        buf.putInt(count)
        repeat(count) {
            buf.putInt(40)
            buf.put(ByteArray(w * h * 4))
        }
        val hdr = RustAlbumCore.parseJxlAnimationHeader(buf.array())
        assertNotNull(hdr)
        assertEquals(2, hdr!![0])
        assertEquals(4, hdr[1])
        assertEquals(4, hdr[2])

        // Truncated payload must return null
        val truncated = buf.array().copyOf(20)
        assertNull(RustAlbumCore.parseJxlAnimationHeader(truncated))
    }

    @Test
    fun effectiveMediaExtension_stripsVaultSuffixCleanly() {
        assertEquals("jxl", NativeImageDecodeGuard.effectiveMediaExtension("/data/user/0/app/files/privacy_vault/items/abc.jxl.vault"))
        assertEquals("mp4", NativeImageDecodeGuard.effectiveMediaExtension("clip.MP4.vault"))
        assertEquals("avif", NativeImageDecodeGuard.effectiveMediaExtension("pic.avif"))
    }

    @Test
    fun mp4RawTrackParser_parsesAvc1MoovAndConvertsAnnexB() {
        val sample = byteArrayOf(0x00, 0x00, 0x00, 0x03, 0x65, 0x11, 0x22)
        val converted = Mp4RawTrackParser.convertLengthPrefixedToAnnexB(sample.copyOf(), 4)
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x11, 0x22), converted)

        fun box(type: String, payload: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            val bb = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
            bb.putInt(8 + payload.size)
            out.write(bb.array())
            out.write(type.toByteArray(Charsets.US_ASCII))
            out.write(payload)
            return out.toByteArray()
        }
        fun join(vararg parts: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            parts.forEach { out.write(it) }
            return out.toByteArray()
        }

        val sps = byteArrayOf(0x67, 0x4D, 0x40, 0x20)
        val pps = byteArrayOf(0x68, 0xEB.toByte(), 0xE5.toByte())
        val avcC = ByteArrayOutputStream().apply {
            write(byteArrayOf(1, 0x4D, 0x40, 0x20, 0xFF.toByte(), 0xE1.toByte()))
            write(byteArrayOf(0, sps.size.toByte())); write(sps)
            write(1); write(byteArrayOf(0, pps.size.toByte())); write(pps)
        }.toByteArray()
        val avc1Body = ByteArrayOutputStream().apply {
            write(ByteArray(24))
            write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putShort(1080).putShort(1080).array())
            write(ByteArray(50))
            write(box("avcC", avcC))
        }.toByteArray()
        val stsd = box("stsd", join(ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(1).array(), box("avc1", avc1Body)))
        val stts = box("stts", ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(1).putInt(2).putInt(8).array())
        val stsc = box("stsc", ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(1).putInt(1).putInt(2).putInt(1).array())
        val stsz = box("stsz", ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(0).putInt(2).putInt(100).putInt(80).array())
        val stco = box("stco", ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(1).putInt(1024).array())
        val stbl = box("stbl", join(stsd, stts, stsc, stsz, stco))
        val minf = box("minf", stbl)
        val hdlr = box("hdlr", ByteArray(12).apply { "vide".toByteArray().copyInto(this, 8) })
        val mdhd = box("mdhd", ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(0).putInt(0).putInt(100).putInt(16).array())
        val mdia = box("mdia", join(mdhd, hdlr, minf))
        val trak = box("trak", mdia)
        val moov = box("moov", trak)

        val parsed = Mp4RawTrackParser.parseVideoTrackFromMoovBytes(moov)
        assertNotNull(parsed)
        assertEquals("video/avc", parsed!!.mime)
        assertEquals(1080, parsed.width)
        assertEquals(1080, parsed.height)
        assertEquals(2, parsed.samples.size)
        assertEquals(1024L, parsed.samples[0].fileOffset)
        assertEquals(1124L, parsed.samples[1].fileOffset)
        assertEquals(80_000L, parsed.samples[1].ptsUs)
    }

    @Test
    fun syncFolderTree_aggregatesHierarchyWithoutFlatteningDeepSubfolders() {
        val root = "/storage/emulated/0"
        val folders = listOf(
            LocalAlbumSyncFolder("$root/Pictures/Screenshots", "Pictures/Screenshots", 270, 275_300_000L),
            LocalAlbumSyncFolder("$root/DCIM/Camera", "DCIM/Camera", 137, 1_090_000_000L),
            LocalAlbumSyncFolder("$root/Pictures/WeiXin", "Pictures/WeiXin", 96, 76_510_000L),
            LocalAlbumSyncFolder("$root/Pictures/QQ/梗图/表情包/二次元", "Pictures/QQ/梗图/表情包/二次元", 7, 9_550_000L),
            LocalAlbumSyncFolder("$root/Movies/QQ", "Movies/QQ", 4, 2_000_000L)
        )

        val rootChildren = SyncFolderTreeHelper.buildDirectoryChildren(
            currentDir = root,
            storageRoot = root,
            discoveredMediaFolders = folders,
            extraImmediateSubDirs = listOf("Download", ".thumbnails", "Android")
        )
        assertEquals(listOf("Pictures", "DCIM", "Movies", "Download"), rootChildren.map { it.name })

        val picturesNode = rootChildren.first { it.name == "Pictures" }
        assertEquals(270 + 96 + 7, picturesNode.recursiveItemCount)
        assertEquals(275_300_000L + 76_510_000L + 9_550_000L, picturesNode.recursiveBytes)
        assertEquals(3, picturesNode.childDirCount) // Screenshots, WeiXin, QQ

        val picChildren = SyncFolderTreeHelper.buildDirectoryChildren(
            currentDir = "$root/Pictures",
            storageRoot = root,
            discoveredMediaFolders = folders
        )
        assertEquals(listOf("Screenshots", "WeiXin", "QQ"), picChildren.map { it.name })
        val qqNode = picChildren.first { it.name == "QQ" }
        assertEquals(7, qqNode.recursiveItemCount)
        assertEquals(1, qqNode.childDirCount)
    }

    @Test
    fun syncFolderTree_parentSelectionCollapsesChildrenAndChildUncheckSplitsParent() {
        val root = "/storage/emulated/0"
        val folders = listOf(
            LocalAlbumSyncFolder("$root/Pictures/Screenshots", "Pictures/Screenshots", 270, 275_300_000L),
            LocalAlbumSyncFolder("$root/Pictures/WeiXin", "Pictures/WeiXin", 96, 76_510_000L),
            LocalAlbumSyncFolder("$root/Pictures/QQ/梗图", "Pictures/QQ/梗图", 7, 9_550_000L),
            LocalAlbumSyncFolder("$root/DCIM/Camera", "DCIM/Camera", 137, 1_090_000_000L)
        )
        val siblingProvider: (String) -> List<String> = { parent ->
            SyncFolderTreeHelper.buildDirectoryChildren(parent, root, folders).map { it.path }
        }

        // Start with deep child selected -> Pictures should report INDETERMINATE
        var selected = listOf("$root/Pictures/QQ/梗图")
        assertEquals(SyncFolderCheckState.INDETERMINATE, SyncFolderTreeHelper.selectionStateOf("$root/Pictures", selected))
        assertEquals(SyncFolderCheckState.ON, SyncFolderTreeHelper.selectionStateOf("$root/Pictures/QQ/梗图", selected))
        assertEquals(SyncFolderCheckState.OFF, SyncFolderTreeHelper.selectionStateOf("$root/DCIM", selected))

        // Selecting Pictures collapses deep descendant under Pictures
        selected = SyncFolderTreeHelper.toggleDirectorySelection("$root/Pictures", selected, siblingProvider)
        assertEquals(listOf("$root/Pictures"), selected)
        assertEquals(SyncFolderCheckState.ON, SyncFolderTreeHelper.selectionStateOf("$root/Pictures/QQ/梗图", selected))

        // Unchecking Pictures/Screenshots splits Pictures into remaining siblings (WeiXin, QQ)
        selected = SyncFolderTreeHelper.toggleDirectorySelection("$root/Pictures/Screenshots", selected, siblingProvider)
        assertEquals(setOf("$root/Pictures/WeiXin", "$root/Pictures/QQ"), selected.toSet())
        assertEquals(SyncFolderCheckState.OFF, SyncFolderTreeHelper.selectionStateOf("$root/Pictures/Screenshots", selected))
        assertEquals(SyncFolderCheckState.INDETERMINATE, SyncFolderTreeHelper.selectionStateOf("$root/Pictures", selected))

        // Summarizing media never double-counts
        val (count, bytes) = SyncFolderTreeHelper.summarizeSelectedMedia(
            selectedDirs = listOf("$root/Pictures", "$root/Pictures/WeiXin"),
            discoveredMediaFolders = folders
        )
        assertEquals(270 + 96 + 7, count)
        assertEquals(275_300_000L + 76_510_000L + 9_550_000L, bytes)
    }

    @Test
    fun staticHighBitrateJpgToAvifEstimate_tracksOutputPixelsNotInputBloat() {
        // Real case from user report: 152693202_p0.jpg (4044x5911, 5.46 MB) -> AVIF Q72 exported 688.7 KB
        val est = ImageTransformService.estimateConvertedSize(
            beforeBytes = 5_725_000L,
            sourceExt = "jpg",
            targetFormat = TargetImageFormat.AVIF,
            quality = 72,
            lossless = false,
            sourceWidth = 4044,
            sourceHeight = 5911,
            outputWidth = 4044,
            outputHeight = 5911,
            isVideoSource = false
        )
        assertTrue(
            "Expected high-bitrate 24MP JPG -> AVIF Q72 around 450KB..1.05MB, got ${est.estimatedBytes}",
            est.estimatedBytes in (450L * 1024L)..(1050L * 1024L)
        )
    }

    @Test
    fun restoredVaultExempt_matchesPathAliasesAndContentMd5AfterMove() {
        val canonical = "/storage/emulated/0/Pictures/FalsePositive.jpg"
        val sdcardAlias = "/sdcard/Pictures/FalsePositive.jpg"
        val primaryAlias = "/storage/self/primary/pictures/FalsePositive.jpg/"
        assertEquals(
            PrivacyVaultService.normalizeMatchPath(canonical),
            PrivacyVaultService.normalizeMatchPath(sdcardAlias)
        )
        assertEquals(
            PrivacyVaultService.normalizeMatchPath(canonical),
            PrivacyVaultService.normalizeMatchPath(primaryAlias)
        )

        val records = listOf(
            PrivacyVaultService.Companion.RestoredExemptRecord(
                path = canonical,
                size = 512_000L,
                md5 = "a1b2c3d4e5f60708090a0b0c0d0e0f10",
                restoredAtMs = 1_700_000_000_000L
            )
        )

        // 1. Canonical path and /sdcard/ alias hit exemption without needing MD5
        assertTrue(
            PrivacyVaultService.isPathOrContentExempt(
                path = sdcardAlias,
                fileSize = 512_000L,
                fileMd5Provider = { error("Should not compute MD5 on path match") },
                records = records
            )
        )

        // 2. Relocated / renamed file with same size + MD5 still stays permanently exempt
        assertTrue(
            PrivacyVaultService.isPathOrContentExempt(
                path = "/storage/emulated/0/Pictures/AIAlbumRestored/FalsePositive_1.jpg",
                fileSize = 512_000L,
                fileMd5Provider = { "A1B2C3D4E5F60708090A0B0C0D0E0F10" },
                records = records
            )
        )

        // 3. Unrelated file with different size does not trigger exemption or MD5 hashing
        assertFalse(
            PrivacyVaultService.isPathOrContentExempt(
                path = "/storage/emulated/0/Pictures/BrandNewNsfw.jpg",
                fileSize = 123_456L,
                fileMd5Provider = { error("Should not compute MD5 on mismatched size") },
                records = records
            )
        )

        // 4. Auto screen skips both alias path and content-matched relocated file even outside self-mutation window
        assertTrue(
            PrivacyVaultService.shouldSkipAutoScreen(
                path = sdcardAlias,
                size = 512_000L,
                modifiedMs = 999L,
                vaultOriginalPaths = emptySet(),
                restoredExemptPaths = setOf(PrivacyVaultService.normalizeMatchPath(canonical)),
                screenedFingerprints = emptySet(),
                selfMutatingUntilMs = null,
                nowMs = 2_000_000_000_000L,
                restoredExemptRecords = records
            )
        )
        assertTrue(
            PrivacyVaultService.shouldSkipAutoScreen(
                path = "/storage/emulated/0/Download/renamed_copy.jpg",
                size = 512_000L,
                modifiedMs = 999L,
                vaultOriginalPaths = emptySet(),
                restoredExemptPaths = emptySet(),
                screenedFingerprints = emptySet(),
                selfMutatingUntilMs = null,
                nowMs = 2_000_000_000_000L,
                restoredExemptRecords = records,
                fileMd5Provider = { "a1b2c3d4e5f60708090a0b0c0d0e0f10" }
            )
        )
    }

    @Test
    fun staticAvifQualityMappingAndEstimate_beatsWebpAtDefaultPresets() {
        assertEquals(57, ImageTransformService.resolveStaticAvifQuality(72, lossless = false))
        assertEquals(61, ImageTransformService.resolveStaticAvifQuality(80, lossless = false))
        assertEquals(96, ImageTransformService.resolveStaticAvifQuality(100, lossless = false))
        assertEquals(100, ImageTransformService.resolveStaticAvifQuality(72, lossless = true))

        val avifEst = ImageTransformService.estimateConvertedSize(
            beforeBytes = 3_500_000L,
            sourceExt = "jpg",
            targetFormat = TargetImageFormat.AVIF,
            quality = 72,
            lossless = false,
            sourceWidth = 3000,
            sourceHeight = 4000,
            outputWidth = 3000,
            outputHeight = 4000,
            isVideoSource = false
        )
        val webpEst = ImageTransformService.estimateConvertedSize(
            beforeBytes = 3_500_000L,
            sourceExt = "jpg",
            targetFormat = TargetImageFormat.WEBP,
            quality = 80,
            lossless = false,
            sourceWidth = 3000,
            sourceHeight = 4000,
            outputWidth = 3000,
            outputHeight = 4000,
            isVideoSource = false
        )
        assertTrue(
            "Expected AVIF Q72 (${avifEst.estimatedBytes}) < WebP Q80 (${webpEst.estimatedBytes})",
            avifEst.estimatedBytes < webpEst.estimatedBytes
        )
    }

    @Test
    fun rustJxlRgbaPremultiplyAndUnpremultiply_preservesTransparentTone() {
        // Straight RGBA: semi-transparent white (255, 255, 255, 128), zero-alpha (200, 100, 50, 0), opaque (12, 34, 56, 255)
        val rgba = byteArrayOf(
            0x7F, 0x00, 0x00, 0x00, // dummy 4-byte header offset
            255.toByte(), 255.toByte(), 255.toByte(), 128.toByte(),
            200.toByte(), 100.toByte(), 50.toByte(), 0,
            12, 34, 56, 255.toByte()
        )
        RustAlbumCore.premultiplyStraightRgbaInPlace(rgba, offset = 4, byteLength = 12)
        // Pixel 0: (255 * 128 + 127) / 255 = 128 -> avoids white-bg overexposure & black-bg blowout
        assertEquals(128, rgba[4].toInt() and 0xFF)
        assertEquals(128, rgba[5].toInt() and 0xFF)
        assertEquals(128, rgba[6].toInt() and 0xFF)
        assertEquals(128, rgba[7].toInt() and 0xFF)
        // Pixel 1: A=0 -> RGB cleared to 0
        assertEquals(0, rgba[8].toInt() and 0xFF)
        assertEquals(0, rgba[9].toInt() and 0xFF)
        assertEquals(0, rgba[10].toInt() and 0xFF)
        assertEquals(0, rgba[11].toInt() and 0xFF)
        // Pixel 2: A=255 -> unchanged
        assertEquals(12, rgba[12].toInt() and 0xFF)
        assertEquals(34, rgba[13].toInt() and 0xFF)
        assertEquals(56, rgba[14].toInt() and 0xFF)
        assertEquals(255, rgba[15].toInt() and 0xFF)

        // Round-trip back to straight RGBA for libjxl anim encoder (alpha_premultiplied=0)
        RustAlbumCore.unpremultiplyRgbaInPlace(rgba, offset = 4, byteLength = 12)
        assertEquals(255, rgba[4].toInt() and 0xFF)
        assertEquals(255, rgba[5].toInt() and 0xFF)
        assertEquals(255, rgba[6].toInt() and 0xFF)
        assertEquals(128, rgba[7].toInt() and 0xFF)
    }

    @Test
    fun avifAlphaExactPixelScan_detectsSingleEdgeTransparentPixel() {
        val opaque = IntArray(4096) { 0xFF336699.toInt() }
        assertFalse(ImageTransformService.hasAnyTransparentPixelExact(opaque))

        // 单个非网格点透明像素 (Alpha=0 或 128) 也必须检出
        val withEdgeAlpha = opaque.copyOf()
        withEdgeAlpha[137] = 0x00000000
        assertTrue(ImageTransformService.hasAnyTransparentPixelExact(withEdgeAlpha))

        val withSemiAlpha = opaque.copyOf()
        withSemiAlpha[4095] = 0x80FFFFFF.toInt()
        assertTrue(ImageTransformService.hasAnyTransparentPixelExact(withSemiAlpha))
    }

    @Test
    fun avifBaseProgressiveTiling_disabledSoWaterRippleIsUsedInsteadOfBigBlocks() {
        val avif4kTiled = com.example.albumassistant.data.service.MediaResolutionInfo(
            width = 4044,
            height = 5911,
            format = "avif",
            tiled = true,
            gridCols = 8,
            gridRows = 12
        )
        assertFalse(
            com.example.albumassistant.data.service.MediaRegionDecoder.supportsProgressiveBaseTiling(
                "/fake/4044x5911.avif",
                avif4kTiled
            )
        )
    }

    @Test
    fun searchPosterIncludeAlist_defaultsToFalseAcrossConfigAndUiStates() {
        assertFalse(com.example.albumassistant.ui.screens.settings.AppConfig().posterIncludeAlist)
        assertFalse(com.example.albumassistant.ui.screens.settings.SettingsUiState().posterIncludeAlist)
        assertFalse(com.example.albumassistant.ui.screens.search.SearchUiState().posterIncludeAlist)
    }

    @Test
    fun phantomTankDetector_rejectsOpaqueStickerAndMonochromeTransparentImages() {
        val w = 64
        val h = 64
        fun argb(a: Int, r: Int, g: Int, b: Int): Int =
            ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

        // 1. 普通实心贴纸抠图：内部完全不透明、外部完全透明、边缘 1px 半透明抗锯齿
        val sticker = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            when {
                x in 16..47 && y in 16..47 -> argb(255, (x * 4) % 255, (y * 5) % 255, 180)
                x in 15..48 && y in 15..48 -> argb(128, 120, 140, 160)
                else -> argb(0, 0, 0, 0)
            }
        }
        assertFalse(
            "Ordinary cutout PNG sticker must NOT be flagged as Mirage Tank",
            com.example.albumassistant.data.service.PhantomTankDetector.analyzePhantomTankPixels(sticker, w, h).isPhantomTank
        )

        // 2. 均匀半透明单图 (alpha=128)
        val translucentSingle = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val v = (((x * 13) xor (y * 7)) and 0xFF)
            argb(128, v, (v * 3) % 255, 255 - v)
        }
        assertFalse(
            "Single semi-transparent image must NOT be flagged (high +corr/+gradCos)",
            com.example.albumassistant.data.service.PhantomTankDetector.analyzePhantomTankPixels(translucentSingle, w, h).isPhantomTank
        )

        // 3. 黑色阴影 / 白色光晕 / 纯灰变透明轮廓 (|lumCorr| == 1 / |gradCos| == 1)
        val blackShadow = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            argb(30 + ((x * 5 + y * 3) % 180), 0, 0, 0)
        }
        assertFalse(
            "Black drop shadow must NOT be flagged",
            com.example.albumassistant.data.service.PhantomTankDetector.analyzePhantomTankPixels(blackShadow, w, h).isPhantomTank
        )

        val monoGray = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            argb(40 + (((x * 9) xor (y * 11)) % 180), 128, 128, 128)
        }
        assertFalse(
            "Monochrome gray with varying alpha must NOT be flagged (|corr|==1)",
            com.example.albumassistant.data.service.PhantomTankDetector.analyzePhantomTankPixels(monoGray, w, h).isPhantomTank
        )
    }

    @Test
    fun phantomTankDetector_detectsAlphaBlendedAndCheckerboardMirageTanks() {
        val w = 64
        val h = 64
        fun argb(a: Int, r: Int, g: Int, b: Int): Int =
            ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

        // 1. 经典连续混合幻影坦克：W 为水平条纹亮图 (160..248)，B 为垂直高频棋盘文字暗图 (10..95)
        val alphaTank = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val lumW = if ((y / 4) % 2 == 0) 244.0 else 162.0
            val lumB = if ((x / 4) % 2 == 0) 92.0 else 14.0
            val a = (255.0 - (lumW - lumB)).coerceIn(1.0, 254.0)
            val c = ((lumB * 255.0) / a).toInt().coerceIn(0, 255)
            argb(a.toInt().coerceIn(1, 254), c, c, c)
        }
        val alphaMetrics = com.example.albumassistant.data.service.PhantomTankDetector.analyzePhantomTankPixels(alphaTank, w, h)
        assertTrue("Continuous alpha Mirage Tank should be detected: $alphaMetrics", alphaMetrics.isPhantomTank)
        assertTrue(alphaMetrics.confidence >= 0.50f)

        // 2. 棋盘格像素交替型幻影坦克：偶像素存表图 (rgb=0, alpha=255-W)，奇像素存里图 (rgb=255, alpha=B)
        val checkerTank = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (((x + y) and 1) == 0) {
                val wVal = if ((y / 4) % 2 == 0) 235 else 130
                argb(255 - wVal, 0, 0, 0)
            } else {
                val bVal = if ((x / 4) % 2 == 0) 140 else 25
                argb(bVal, 255, 255, 255)
            }
        }
        val checkerMetrics = com.example.albumassistant.data.service.PhantomTankDetector.analyzePhantomTankPixels(checkerTank, w, h)
        assertTrue("Checkerboard Mirage Tank should be detected: $checkerMetrics", checkerMetrics.isPhantomTank)
    }

    @Test
    fun timelineMonthIndex_includesMultiYearEntriesBeyondFirstPage() {
        val epochs = mutableListOf<Long>()
        val cal = java.util.Calendar.getInstance()
        cal.set(2026, java.util.Calendar.NOVEMBER, 10, 12, 0, 0)
        repeat(300) { epochs.add(cal.timeInMillis) }
        cal.set(2025, java.util.Calendar.AUGUST, 5, 12, 0, 0)
        repeat(15) { epochs.add(cal.timeInMillis) }
        cal.set(2024, java.util.Calendar.JANUARY, 2, 12, 0, 0)
        repeat(5) { epochs.add(cal.timeInMillis) }
        epochs.add(0L)

        val index = com.example.albumassistant.domain.model.buildTimelineMonthIndexFromEpochMs(epochs, isEnglish = false)
        assertEquals(4, index.size)
        assertEquals("2026-11", index[0].key)
        assertEquals(300, index[0].count)
        assertEquals("2025-08", index[1].key)
        assertEquals(15, index[1].count)
        assertEquals("2024-01", index[2].key)
        assertEquals(5, index[2].count)
        assertEquals("0000-00", index[3].key)
        assertEquals(1, index[3].count)
        assertEquals(321, index.sumOf { it.count })
    }

    @Test
    fun recoveryDirectory_andOneDriveSyncBadgesBehaveAccurately() {
        assertTrue(PrivacyVaultService.isInternalRecoveryDirName("AIAlbumRecovered"))
        assertTrue(PrivacyVaultService.isInternalRecoveryDirName("aialbumrestored"))
        assertFalse(PrivacyVaultService.isInternalRecoveryDirName("Screenshots"))

        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.isInternalRecoveryPath("/storage/emulated/0/Pictures/AIAlbumRecovered/x.png"))
        assertFalse(com.example.albumassistant.data.service.AlistAutoSyncService.isInternalRecoveryPath("/storage/emulated/0/Pictures/Screenshots/x.png"))

        val cfg = com.example.albumassistant.data.service.AlistSyncConfig(enabled = true)
        val localSynced = "/storage/emulated/0/Pictures/a.jpg"
        val localPending = "/storage/emulated/0/Pictures/b.jpg"
        val localCurrent = "/storage/emulated/0/Pictures/c.jpg"
        val state = com.example.albumassistant.data.service.AlistSyncRuntimeState(
            isSyncing = true,
            currentLocalPath = localCurrent,
            syncedLocalPaths = setOf(PrivacyVaultService.normalizeMatchPath(localSynced)),
            pendingLocalPaths = setOf(PrivacyVaultService.normalizeMatchPath(localPending)),
            syncedRemotePaths = setOf("/backup/a.jpg"),
            syncedDirPaths = setOf(PrivacyVaultService.normalizeMatchPath("/storage/emulated/0/DCIM/Camera")),
            pendingDirPaths = setOf(PrivacyVaultService.normalizeMatchPath("/storage/emulated/0/Pictures"))
        )

        assertEquals(
            com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCING,
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFileSyncBadge(localCurrent, true, cfg, state)
        )
        assertEquals(
            com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCED,
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFileSyncBadge(localSynced, true, cfg, state)
        )
        assertEquals(
            com.example.albumassistant.data.service.CloudSyncBadgeState.PENDING_UPLOAD,
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFileSyncBadge(localPending, true, cfg, state)
        )
        assertEquals(
            com.example.albumassistant.data.service.CloudSyncBadgeState.CLOUD_ONLY,
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFileSyncBadge("alist:///backup/remote_only.png", true, cfg, state)
        )
        assertEquals(
            com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCED,
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFileSyncBadge("alist:///backup/a.jpg", true, cfg, state)
        )
        assertEquals(
            com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCED,
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFolderSyncBadge("/storage/emulated/0/DCIM/Camera", true, cfg, state)
        )

        // 空闲状态不持续显示“待同步”角标，但已同步/仅云端仍清晰可见
        val idleState = state.copy(isSyncing = false, currentLocalPath = "")
        assertEquals(
            com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFileSyncBadge(localPending, true, cfg, idleState)
        )
        assertEquals(
            com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFolderSyncBadge("/storage/emulated/0/Pictures", true, cfg, idleState)
        )
        assertEquals(
            com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCED,
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFileSyncBadge(localSynced, true, cfg, idleState)
        )
    }

    @Test
    fun formatBadgeAndRoiTileSnap_produceCleanCompactOutputs() {
        assertEquals("AVIF", com.example.albumassistant.ui.components.resolveCompactFormatLabel("photo.avif", "/sdcard/photo.avif", ""))
        assertEquals("JXL", com.example.albumassistant.ui.components.resolveCompactFormatLabel("anim.jxl", "/sdcard/anim.jxl", ""))
        assertEquals("PNG", com.example.albumassistant.ui.components.resolveCompactFormatLabel("sticker.PNG", "/sdcard/sticker.PNG", ""))
        assertEquals("JPG", com.example.albumassistant.ui.components.resolveCompactFormatLabel("cam.jpeg", "/sdcard/cam.jpeg", ""))
        assertEquals("MP4", com.example.albumassistant.ui.components.resolveCompactFormatLabel("clip.mp4", "/sdcard/clip.mp4", ""))

        val tileA = com.example.albumassistant.ui.screens.viewer.snapRoiTileBounds(10.3f, 20.4f, 100.2f, 50.1f)
        val tileB = com.example.albumassistant.ui.screens.viewer.snapRoiTileBounds(110.5f, 20.4f, 100.0f, 50.1f)
        // Adjacent tiles share exact integer edge with zero overlap
        assertEquals(10f, tileA[0])
        assertEquals(111f, tileA[2])
        assertEquals(111f, tileB[0])

        val avifTint = com.example.albumassistant.ui.components.resolveFormatBadgeAccentTint("AVIF")
        val jxlTint = com.example.albumassistant.ui.components.resolveFormatBadgeAccentTint("JXL")
        val webpTint = com.example.albumassistant.ui.components.resolveFormatBadgeAccentTint("WEBP")
        assertTrue(avifTint != androidx.compose.ui.graphics.Color.White)
        assertTrue(jxlTint != avifTint)
        assertTrue(webpTint != avifTint)
    }

    @Test
    fun alistSyncedLocalPathBridge_resolvesExistingLocalCopyAndRejectsMissing() {
        val tempDir = java.nio.file.Files.createTempDirectory("alist_local_bridge_test").toFile()
        try {
            val localFile = java.io.File(tempDir, "IMG_20261204.jpg").apply {
                writeBytes(ByteArray(2048) { (it % 127).toByte() })
            }
            val missingFile = java.io.File(tempDir, "DELETED.jpg")

            val ledger = linkedMapOf(
                localFile.absolutePath.lowercase() to com.example.albumassistant.data.service.AlistSyncedFileRecord(
                    localPath = localFile.absolutePath,
                    remotePath = "/CloudDrive/相册备份/MyPhone/DCIM/Camera/IMG_20261204.jpg",
                    sizeBytes = localFile.length(),
                    modifiedMs = localFile.lastModified(),
                    syncedAtMs = System.currentTimeMillis()
                ),
                missingFile.absolutePath.lowercase() to com.example.albumassistant.data.service.AlistSyncedFileRecord(
                    localPath = missingFile.absolutePath,
                    remotePath = "/CloudDrive/相册备份/MyPhone/DCIM/Camera/DELETED.jpg",
                    sizeBytes = 1024L,
                    modifiedMs = 1L,
                    syncedAtMs = System.currentTimeMillis()
                )
            )

            com.example.albumassistant.data.service.AlistAutoSyncService.updateSyncedRemoteToLocalIndex(ledger)

            assertEquals(
                localFile.absolutePath,
                com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(
                    "alist:///CloudDrive/相册备份/MyPhone/DCIM/Camera/IMG_20261204.jpg"
                )
            )
            assertEquals(
                localFile.absolutePath,
                com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(
                    "/CloudDrive/相册备份/MyPhone/DCIM/Camera/IMG_20261204.jpg"
                )
            )
            assertEquals(
                null,
                com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(
                    "alist:///CloudDrive/相册备份/MyPhone/DCIM/Camera/DELETED.jpg"
                )
            )
            assertEquals(
                null,
                com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(
                    "alist:///CloudDrive/相册备份/MyPhone/DCIM/Camera/CLOUD_ONLY.jpg"
                )
            )
        } finally {
            com.example.albumassistant.data.service.AlistAutoSyncService.updateSyncedRemoteToLocalIndex(emptyMap())
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun alistFailureBackoffAndFlexiblePolicies_isolateFailedLargeFilesAndSortSmallFirst() {
        val now = 1_700_000_000_000L
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.isPermanentUploadFailure("HTTP 413：单文件体积超过服务端上限"))
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.isTransientTransportFailure("stream was reset: CANCEL"))
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.isTransientTransportFailure("connection closed"))

        // 413 永久隔离：无论自动或常规手动同步都跳过，避免拖累后续新照片
        val rec413 = com.example.albumassistant.data.service.AlistSyncFailureRecord(
            localPath = "/sdcard/Movies/huge.mp4",
            sizeBytes = 700L * 1024L * 1024L,
            modifiedMs = 10_000L,
            attempts = 1,
            lastFailedAtMs = now - 60_000L,
            lastError = "HTTP 413",
            permanentSkip = true
        )
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.shouldSkipFailedFile(rec413, 700L * 1024L * 1024L, 10_000L, manual = false, nowMs = now))
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.shouldSkipFailedFile(rec413, 700L * 1024L * 1024L, 10_000L, manual = true, nowMs = now))

        // 大文件（>= 32MB）遇到 stream reset 失败 1 次后即进入冷却隔离，防止新拍照片每次都带起 700MB 重传
        val recBigReset = com.example.albumassistant.data.service.AlistSyncFailureRecord(
            localPath = "/sdcard/Movies/big.mp4",
            sizeBytes = 200L * 1024L * 1024L,
            modifiedMs = 20_000L,
            attempts = 1,
            lastFailedAtMs = now - 5 * 60_000L,
            lastError = "stream was reset: CANCEL",
            permanentSkip = false
        )
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.shouldSkipFailedFile(recBigReset, 200L * 1024L * 1024L, 20_000L, manual = false, nowMs = now))
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.shouldSkipFailedFile(recBigReset, 200L * 1024L * 1024L, 20_000L, manual = true, nowMs = now))
        // 文件被重新修改/压缩后体积变化，自动恢复可同步
        assertFalse(com.example.albumassistant.data.service.AlistAutoSyncService.shouldSkipFailedFile(recBigReset, 15L * 1024L * 1024L, 20_000L, manual = false, nowMs = now))

        // 小照片失败 1 次允许下次自动重试；连续失败 2 次才隔离
        val recSmallOnce = com.example.albumassistant.data.service.AlistSyncFailureRecord(
            localPath = "/sdcard/DCIM/a.jpg",
            sizeBytes = 2L * 1024L * 1024L,
            modifiedMs = 30_000L,
            attempts = 1,
            lastFailedAtMs = now - 60_000L
        )
        assertFalse(com.example.albumassistant.data.service.AlistAutoSyncService.shouldSkipFailedFile(recSmallOnce, 2L * 1024L * 1024L, 30_000L, manual = false, nowMs = now))
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.shouldSkipFailedFile(recSmallOnce.copy(attempts = 2), 2L * 1024L * 1024L, 30_000L, manual = false, nowMs = now))

        // 体积上限与指定目录拉回过滤
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.matchesMaxSizeMb(50L * 1024L * 1024L, 0))
        assertTrue(com.example.albumassistant.data.service.AlistAutoSyncService.matchesMaxSizeMb(50L * 1024L * 1024L, 50))
        assertFalse(com.example.albumassistant.data.service.AlistAutoSyncService.matchesMaxSizeMb(51L * 1024L * 1024L, 50))
        assertTrue(
            com.example.albumassistant.data.service.AlistAutoSyncService.matchesSelectedPullFolders(
                "/storage/emulated/0/DCIM/Camera/a.jpg",
                listOf("/storage/emulated/0/DCIM/Camera"),
                onlySelected = true
            )
        )
        assertFalse(
            com.example.albumassistant.data.service.AlistAutoSyncService.matchesSelectedPullFolders(
                "/storage/emulated/0/Movies/big.mp4",
                listOf("/storage/emulated/0/DCIM/Camera"),
                onlySelected = true
            )
        )

        // 待同步队列小文件优先排序
        val tmp = java.nio.file.Files.createTempDirectory("sort_small_first").toFile()
        try {
            val big = java.io.File(tmp, "big.mp4").apply { writeBytes(ByteArray(40_000)) }
            val small = java.io.File(tmp, "small.jpg").apply { writeBytes(ByteArray(1_000)) }
            val mid = java.io.File(tmp, "mid.png").apply { writeBytes(ByteArray(10_000)) }
            val sorted = com.example.albumassistant.data.service.AlistAutoSyncService.sortPendingFilesSmallestFirst(listOf(big, mid, small))
            assertEquals(listOf("small.jpg", "mid.png", "big.mp4"), sorted.map { it.name })
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun alistRuntimeState_singleLargeVideoReportsSmoothByteAndServerProgress() {
        val uploadingHalf = com.example.albumassistant.data.service.AlistSyncRuntimeState(
            isSyncing = true,
            syncDirection = "upload",
            completedInRun = 0,
            totalInRun = 1,
            currentFileSentBytes = 350L * 1024L * 1024L,
            currentFileTotalBytes = 700L * 1024L * 1024L,
            currentFileStage = "uploading"
        )
        assertEquals(50, uploadingHalf.currentFilePercent())
        // 700MB 大文件上传 50% -> 整体进度应平滑处于 ~42.5% 而非 0%
        assertTrue("Expected > 0.40f, got ${uploadingHalf.overallRunFraction()}", uploadingHalf.overallRunFraction() in 0.40f..0.45f)

        val serverTransfer = uploadingHalf.copy(
            currentFileSentBytes = 700L * 1024L * 1024L,
            currentFileStage = "server_transfer",
            currentServerProgress = 60f
        )
        assertEquals(60, serverTransfer.currentFilePercent())
        assertTrue("Expected ~0.94f, got ${serverTransfer.overallRunFraction()}", serverTransfer.overallRunFraction() in 0.92f..0.96f)

        val downloadingHalf = com.example.albumassistant.data.service.AlistSyncRuntimeState(
            isSyncing = true,
            syncDirection = "download",
            completedInRun = 0,
            totalInRun = 1,
            currentFileSentBytes = 250L * 1024L * 1024L,
            currentFileTotalBytes = 500L * 1024L * 1024L,
            currentFileStage = "downloading"
        )
        assertEquals(50, downloadingHalf.currentFilePercent())
        assertTrue("Expected ~0.50f, got ${downloadingHalf.overallRunFraction()}", downloadingHalf.overallRunFraction() in 0.49f..0.51f)
    }

    @Test
    fun animatedImageSizeEstimate_preservesMultiFrameScaleInsteadOfSingleStaticFrame() {
        // 10 MB 720x720 动态 GIF -> AVIF / JXL / WebP 应为 MB 级多帧体积，绝不能被压成 25KB 单张静态首帧
        val gifBytes = 10L * 1024L * 1024L
        val gifToAvif = ImageTransformService.estimateConvertedSize(
            beforeBytes = gifBytes,
            sourceExt = "gif",
            targetFormat = TargetImageFormat.AVIF,
            quality = 72,
            sourceWidth = 720,
            sourceHeight = 720,
            outputWidth = 720,
            outputHeight = 720,
            isAnimatedImage = true
        )
        val gifToJxl = ImageTransformService.estimateConvertedSize(
            beforeBytes = gifBytes,
            sourceExt = "gif",
            targetFormat = TargetImageFormat.JXL,
            quality = 78,
            sourceWidth = 720,
            sourceHeight = 720,
            outputWidth = 720,
            outputHeight = 720,
            isAnimatedImage = true
        )
        assertTrue("10MB GIF->AVIF should estimate multi-frame (>1MB), got ${gifToAvif.estimatedBytes}", gifToAvif.estimatedBytes in 1_200_000L..3_500_000L)
        assertTrue("10MB GIF->JXL should estimate multi-frame (>1.5MB), got ${gifToJxl.estimatedBytes}", gifToJxl.estimatedBytes in 1_800_000L..4_500_000L)
        assertTrue("JXL animated estimate should exceed AVIF at default Q", gifToJxl.estimatedBytes > gifToAvif.estimatedBytes)

        // 4 MB 720x720 动态 WebP -> AVIF 应约为 2.4 MB，而非单帧 ~20 KB
        val animWebpBytes = 4L * 1024L * 1024L
        val webpAnimToAvif = ImageTransformService.estimateConvertedSize(
            beforeBytes = animWebpBytes,
            sourceExt = "webp",
            targetFormat = TargetImageFormat.AVIF,
            quality = 72,
            sourceWidth = 720,
            sourceHeight = 720,
            outputWidth = 720,
            outputHeight = 720,
            isAnimatedImage = true
        )
        assertTrue("4MB animated WebP->AVIF should stay multi-frame (~2.4MB), got ${webpAnimToAvif.estimatedBytes}", webpAnimToAvif.estimatedBytes in 1_800_000L..3_200_000L)

        // 3 MB 720x720 动态 AVIF -> JXL 应为多帧体积 (>2.5MB)，绝不能掉到单帧几十 KB
        val animAvifBytes = 3L * 1024L * 1024L
        val avifAnimToJxl = ImageTransformService.estimateConvertedSize(
            beforeBytes = animAvifBytes,
            sourceExt = "avif",
            targetFormat = TargetImageFormat.JXL,
            quality = 78,
            sourceWidth = 720,
            sourceHeight = 720,
            outputWidth = 720,
            outputHeight = 720,
            isAnimatedImage = true
        )
        assertTrue("3MB animated AVIF->JXL should stay multi-frame (>2.5MB), got ${avifAnimToJxl.estimatedBytes}", avifAnimToJxl.estimatedBytes >= 2_500_000L)

        // 若把 10MB 动态 GIF 转成静态 JPG，只导出首帧静图，估算应回落到单帧体量 (< 400KB)
        val gifToStaticJpg = ImageTransformService.estimateConvertedSize(
            beforeBytes = gifBytes,
            sourceExt = "gif",
            targetFormat = TargetImageFormat.JPEG,
            quality = 85,
            sourceWidth = 720,
            sourceHeight = 720,
            outputWidth = 720,
            outputHeight = 720,
            isAnimatedImage = true
        )
        assertTrue("10MB GIF->static JPG exports 1 frame (<400KB), got ${gifToStaticJpg.estimatedBytes}", gifToStaticJpg.estimatedBytes < 400_000L)
    }

    @Test
    fun alistFileOperations_uploadReportsLiveByteAndServerTaskProgress() = kotlinx.coroutines.runBlocking {
        val tempFile = java.nio.file.Files.createTempFile("alist_progress_upload", ".bin").toFile()
        try {
            val payload = ByteArray(256 * 1024) { (it % 251).toByte() }
            tempFile.writeBytes(payload)

            val replies = java.util.ArrayDeque(
                listOf(
                    """{"code":200,"message":"success","data":null}""",
                    """{"code":200,"message":"success","data":{"task":{"id":"tid-99","state":1,"progress":10.0}}}""",
                    """{"code":200,"message":"success","data":{"id":"tid-99","state":1,"progress":65.0}}""",
                    """{"code":200,"message":"success","data":{"id":"tid-99","state":2,"progress":100.0}}""",
                    """{"code":200,"message":"success","data":{"content":[{"name":"demo.bin","size":${payload.size},"is_dir":false}]}}"""
                )
            )
            var putBodyLen = 0L
            val client = okhttp3.OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    if (req.url.encodedPath == "/api/fs/put") {
                        val buf = okio.Buffer()
                        req.body?.writeTo(buf)
                        putBodyLen = buf.size
                    }
                    val bodyStr = replies.removeFirst()
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(okhttp3.ResponseBody.create(null, bodyStr))
                        .build()
                }
                .build()

            val byteEvents = mutableListOf<Pair<Long, Long>>()
            val serverPcts = mutableListOf<Float>()
            val ops = com.example.albumassistant.data.service.AlistFileOperations(
                client = client,
                pollDelayMs = 0L,
                maxPolls = 10
            )
            val ok = ops.uploadFile(
                server = "https://alist.test",
                token = "tok",
                remoteDir = "/backup",
                localFile = tempFile,
                remoteName = "demo.bin",
                onProgress = { sent, total -> byteEvents.add(sent to total) },
                onServerTaskProgress = { pct -> serverPcts.add(pct) }
            )
            assertTrue(ok)
            assertEquals(payload.size.toLong(), putBodyLen)
            assertTrue("Expected byte progress events, got $byteEvents", byteEvents.isNotEmpty())
            assertEquals(payload.size.toLong(), byteEvents.last().first)
            assertEquals(payload.size.toLong(), byteEvents.last().second)
            assertTrue(
                "Expected server progress 10, 65, 100, got $serverPcts",
                serverPcts.contains(10f) && serverPcts.contains(65f) && serverPcts.contains(100f)
            )
        } finally {
            tempFile.delete()
        }
    }
}
