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
}
