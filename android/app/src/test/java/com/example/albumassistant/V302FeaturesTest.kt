package com.example.albumassistant

import com.example.albumassistant.data.service.AlistAutoSyncService
import com.example.albumassistant.data.service.AlistSyncConfig
import com.example.albumassistant.data.service.AlistSyncedFileRecord
import com.example.albumassistant.data.service.ImageEditSpec
import com.example.albumassistant.data.service.ImageMarkupOp
import com.example.albumassistant.data.service.ImageTransformService
import com.example.albumassistant.data.service.MarkupPoint
import com.example.albumassistant.data.service.MarkupTool
import com.example.albumassistant.data.service.SupportedImageFormats
import com.example.albumassistant.data.service.TargetImageFormat
import com.example.albumassistant.domain.model.ImageAsset
import com.example.albumassistant.ui.components.computeFitVideoBox
import com.example.albumassistant.ui.screens.gallery.TIMELINE_ZOOM_LADDER
import com.example.albumassistant.ui.screens.gallery.TimelineGridEntry
import com.example.albumassistant.ui.screens.gallery.buildTimelineMosaicEntries
import com.example.albumassistant.ui.screens.gallery.groupImagesByTimelineYear
import com.example.albumassistant.ui.screens.gallery.stepTimelineZoomColumns
import com.example.albumassistant.ui.screens.gallery.tapZoomInFromOverview
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class V302FeaturesTest {

    // ==================== 1. Video Aspect-Ratio Fit Box ====================

    @Test
    fun computeFitVideoBox_preservesAspectWithoutOverflow() {
        val phoneW = 400f
        val phoneH = 860f

        // 16:9 landscape video inside portrait phone -> constrained by width
        val (landW, landH) = computeFitVideoBox(phoneW, phoneH, 16f / 9f)
        assertEquals(phoneW, landW, 0.01f)
        assertEquals(phoneW / (16f / 9f), landH, 0.01f)
        assertTrue(landH < phoneH)

        // 9:16 portrait video inside 400x860 container (container aspect 0.465 < 0.5625) -> constrained by width
        val (portW, portH) = computeFitVideoBox(phoneW, phoneH, 9f / 16f)
        assertEquals(phoneW, portW, 0.01f)
        assertEquals(phoneW / (9f / 16f), portH, 0.01f)
        assertTrue(portH <= phoneH)

        // Ultra-tall 9:21 screenrecording (0.428 < 0.465) -> MUST constrain by height, NEVER stretch or clip!
        val (tallW, tallH) = computeFitVideoBox(phoneW, phoneH, 9f / 21f)
        assertEquals(phoneH, tallH, 0.01f)
        assertEquals(phoneH * (9f / 21f), tallW, 0.01f)
        assertTrue(tallW < phoneW)

        // Square 1:1 video inside landscape container (860x400) -> constrained by height
        val (sqW, sqH) = computeFitVideoBox(860f, 400f, 1f)
        assertEquals(400f, sqW, 0.01f)
        assertEquals(400f, sqH, 0.01f)

        // Zero/degenerate container -> safe 0x0
        val (zeroW, zeroH) = computeFitVideoBox(0f, 500f, 16f / 9f)
        assertEquals(0f, zeroW, 0.01f)
        assertEquals(0f, zeroH, 0.01f)
    }

    // ==================== 2. Vault Video Detection ====================

    @Test
    fun supportedImageFormats_recognizesVaultVideoFiles() {
        assertTrue(SupportedImageFormats.isVideoName("v_12345_clip.mp4.vault"))
        assertTrue(SupportedImageFormats.isVideoName("clip.MOV.vault"))
        assertTrue(SupportedImageFormats.isVideoName("movie.mkv"))
        assertFalse(SupportedImageFormats.isVideoName("photo.avif.vault"))
        assertFalse(SupportedImageFormats.isVideoName("photo.jpg.vault"))
    }

    // ==================== 3. Vivo-Style Multi-Zoom Timeline ====================

    @Test
    fun timelineZoomLadder_pinchAndTapZoomBehaveLikeVivoGallery() {
        assertEquals(listOf(2, 3, 4, 5, 8, 16), TIMELINE_ZOOM_LADDER)

        // Pinch in (zoom out to more columns): 4 -> 5 -> 8 -> 16 -> stays 16
        assertEquals(5, stepTimelineZoomColumns(4, 0.78f))
        assertEquals(8, stepTimelineZoomColumns(5, 0.78f))
        assertEquals(16, stepTimelineZoomColumns(8, 0.78f))
        assertEquals(16, stepTimelineZoomColumns(16, 0.78f))

        // Pinch out (zoom in to fewer columns): 16 -> 8 -> 5 -> 4 -> 3 -> 2 -> stays 2
        assertEquals(8, stepTimelineZoomColumns(16, 1.28f))
        assertEquals(5, stepTimelineZoomColumns(8, 1.28f))
        assertEquals(4, stepTimelineZoomColumns(5, 1.28f))
        assertEquals(3, stepTimelineZoomColumns(4, 1.28f))
        assertEquals(2, stepTimelineZoomColumns(3, 1.28f))
        assertEquals(2, stepTimelineZoomColumns(2, 1.28f))

        // Deadzone stays unchanged
        assertEquals(4, stepTimelineZoomColumns(4, 1.05f))

        // Single-tap progressive zoom-in from high-density overview: 16 -> 8 -> 4 -> null (open viewer)
        assertEquals(8, tapZoomInFromOverview(16))
        assertEquals(4, tapZoomInFromOverview(8))
        assertNull(tapZoomInFromOverview(5))
        assertNull(tapZoomInFromOverview(4))
        assertNull(tapZoomInFromOverview(2))
    }

    @Test
    fun timelineYearGrouping_andHighDensityDisablesHero() {
        val assets = listOf(
            ImageAsset(id = "1", name = "a.jpg", path = "/a.jpg", modified = "2026-11-20 10:00:00"),
            ImageAsset(id = "2", name = "b.jpg", path = "/b.jpg", modified = "2026-03-08 09:00:00"),
            ImageAsset(id = "3", name = "c.jpg", path = "/c.jpg", modified = "2026-01-02 08:00:00"),
            ImageAsset(id = "4", name = "d.jpg", path = "/d.jpg", modified = "2025-12-31 23:00:00"),
            ImageAsset(id = "5", name = "e.jpg", path = "/e.jpg", modified = "")
        )
        val yearSections = groupImagesByTimelineYear(assets, isEnglish = false)
        assertEquals(3, yearSections.size)
        assertEquals("2026年", yearSections[0].displayTitle)
        assertEquals(3, yearSections[0].images.size)
        assertEquals("2025年", yearSections[1].displayTitle)
        assertEquals(1, yearSections[1].images.size)
        assertEquals("0000", yearSections[2].monthKey)

        // At 4 cols -> Hero promoted for 2026 (>=3 items)
        val entries4 = buildTimelineMosaicEntries(yearSections, favoritePaths = emptySet(), columns = 4)
        val heroes4 = entries4.filterIsInstance<TimelineGridEntry.PhotoTile>().filter { it.isHero }
        assertTrue(heroes4.isNotEmpty())

        // At 16 cols -> Hero strictly disabled so every tile is a crisp micro-tile
        val entries16 = buildTimelineMosaicEntries(yearSections, favoritePaths = emptySet(), columns = 16)
        val heroes16 = entries16.filterIsInstance<TimelineGridEntry.PhotoTile>().filter { it.isHero }
        assertTrue(heroes16.isEmpty())
    }

    // ==================== 4. Pre-Conversion Size Estimation & Markup ====================

    @Test
    fun estimateConvertedSize_reflectsFormatQualityAndArea() {
        val srcPngBytes = 4_000_000L // 4 MB PNG

        val avifQ75 = ImageTransformService.estimateConvertedSize(
            beforeBytes = srcPngBytes,
            sourceExt = "png",
            targetFormat = TargetImageFormat.AVIF,
            quality = 75,
            lossless = false
        )
        val jpegQ85 = ImageTransformService.estimateConvertedSize(
            beforeBytes = srcPngBytes,
            sourceExt = "png",
            targetFormat = TargetImageFormat.JPEG,
            quality = 85,
            lossless = false
        )
        val pngLossless = ImageTransformService.estimateConvertedSize(
            beforeBytes = srcPngBytes,
            sourceExt = "png",
            targetFormat = TargetImageFormat.PNG,
            quality = 100,
            lossless = true
        )

        assertTrue(avifQ75.estimatedBytes in 1L until srcPngBytes)
        assertTrue(avifQ75.savedBytes > 0L)
        assertTrue(avifQ75.estimatedBytes < jpegQ85.estimatedBytes)
        assertTrue(pngLossless.estimatedBytes > avifQ75.estimatedBytes)

        // Higher quality => larger estimated output
        val avifQ95 = ImageTransformService.estimateConvertedSize(
            beforeBytes = srcPngBytes,
            sourceExt = "png",
            targetFormat = TargetImageFormat.AVIF,
            quality = 95,
            lossless = false
        )
        assertTrue(avifQ95.estimatedBytes > avifQ75.estimatedBytes)

        // Halving width & height (1/4 pixel area) dramatically reduces estimated size
        val downscaled = ImageTransformService.estimateConvertedSize(
            beforeBytes = srcPngBytes,
            sourceExt = "png",
            targetFormat = TargetImageFormat.AVIF,
            quality = 75,
            sourceWidth = 4000,
            sourceHeight = 3000,
            outputWidth = 2000,
            outputHeight = 1500
        )
        assertTrue(downscaled.estimatedBytes < avifQ75.estimatedBytes)
    }

    @Test
    fun imageEditSpec_detectsMarkupsAndGsonRoundTrips() {
        val emptySpec = ImageEditSpec()
        assertFalse(emptySpec.hasVisualEdit)

        val markupOp = ImageMarkupOp(
            tool = MarkupTool.MOSAIC,
            points = listOf(MarkupPoint(0.1f, 0.2f), MarkupPoint(0.5f, 0.6f)),
            colorArgb = 0xFFFF3B30.toInt(),
            strokeFraction = 0.03f
        )
        val markedSpec = emptySpec.copy(markups = listOf(markupOp))
        assertTrue(markedSpec.hasVisualEdit)

        val gson = Gson()
        val json = gson.toJson(markupOp)
        val decoded = gson.fromJson(json, ImageMarkupOp::class.java)
        assertEquals(MarkupTool.MOSAIC, decoded.tool)
        assertEquals(2, decoded.points.size)
        assertTrue(abs(decoded.points[1].x - 0.5f) < 1e-4f)
    }

    // ==================== 5. AList Auto Cloud Sync ====================

    @Test
    fun alistAutoSync_remoteTargetPathAndDeviceSanitization() {
        assertEquals("MyPhone", AlistAutoSyncService.sanitizePathSegment("  MyPhone /:*?  "))
        assertEquals("/OneDrive/相册备份", AlistAutoSyncService.normalizeRemotePath("alist://OneDrive//相册备份/"))
        assertEquals("/OneDrive/相册备份/MyPhone", AlistAutoSyncService.buildDeviceBackupRoot("/OneDrive/相册备份", "MyPhone"))

        // Preserve local album directory structure
        val (dirKeep, nameKeep) = AlistAutoSyncService.buildRemoteTargetPath(
            remoteRootPath = "/OneDrive/相册备份",
            deviceFolderName = "MyPhone",
            localPath = "/storage/emulated/0/DCIM/Camera/IMG_20261130.jpg",
            preserveAlbumStructure = true,
            modifiedMs = 1_795_959_046_000L
        )
        assertEquals("/OneDrive/相册备份/MyPhone/DCIM/Camera", dirKeep)
        assertEquals("IMG_20261130.jpg", nameKeep)

        // Flatten by yyyy-MM
        val (dirFlat, nameFlat) = AlistAutoSyncService.buildRemoteTargetPath(
            remoteRootPath = "/OneDrive/相册备份",
            deviceFolderName = "MyPhone",
            localPath = "/storage/emulated/0/Pictures/Screenshots/shot.png",
            preserveAlbumStructure = false,
            modifiedMs = 1_767_225_600_000L // 2026-01-01 00:00:00 UTC -> 2026-01
        )
        assertTrue(dirFlat.startsWith("/OneDrive/相册备份/MyPhone/202"))
        assertEquals("shot.png", nameFlat)
    }

    @Test
    fun alistAutoSync_incrementalDedupAndLedgerRoundTrip() {
        val record = AlistSyncedFileRecord(
            localPath = "/storage/emulated/0/DCIM/Camera/IMG_001.jpg",
            remotePath = "/OneDrive/相册备份/MyPhone/DCIM/Camera/IMG_001.jpg",
            sizeBytes = 2_456_789L,
            modifiedMs = 1_795_000_000_000L,
            syncedAtMs = 1_795_000_100_000L
        )
        val ledger = mapOf(record.localPath.lowercase() to record)

        // Exact match -> skip upload
        assertFalse(AlistAutoSyncService.needsUpload(record.localPath, 2_456_789L, 1_795_000_000_000L, ledger))
        // Within 2s timestamp jitter -> skip upload
        assertFalse(AlistAutoSyncService.needsUpload(record.localPath, 2_456_789L, 1_795_000_001_500L, ledger))
        // Size changed (edited photo) -> re-upload
        assertTrue(AlistAutoSyncService.needsUpload(record.localPath, 2_456_999L, 1_795_000_000_000L, ledger))
        // Timestamp shifted by 10s -> re-upload
        assertTrue(AlistAutoSyncService.needsUpload(record.localPath, 2_456_789L, 1_795_000_010_000L, ledger))
        // New file -> upload
        assertTrue(AlistAutoSyncService.needsUpload("/storage/emulated/0/DCIM/Camera/IMG_002.jpg", 1000L, 1000L, ledger))

        // Gson round-trip + sanitized null resilience
        val gson = Gson()
        val cfg = AlistSyncConfig(
            enabled = true,
            remoteRootPath = "/E5/相册备份",
            deviceFolderName = "MyPhone",
            selectedLocalDirs = listOf("/storage/emulated/0/DCIM/Camera")
        )
        val cfgDecoded = gson.fromJson(gson.toJson(cfg), AlistSyncConfig::class.java).sanitized()
        assertEquals(cfg, cfgDecoded)

        val partialCfg = gson.fromJson("{\"enabled\":true}", AlistSyncConfig::class.java).sanitized()
        assertTrue(partialCfg.enabled)
        assertTrue(partialCfg.remoteRootPath.startsWith("/"))
        assertTrue(partialCfg.deviceFolderName.isNotBlank())
        assertTrue(partialCfg.selectedLocalDirs.isEmpty())
    }
}
