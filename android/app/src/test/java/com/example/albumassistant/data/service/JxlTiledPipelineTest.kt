package com.example.albumassistant.data.service

import com.example.albumassistant.ui.components.JxlTileRoiViewportCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JxlTiledPipelineTest {

    @Test
    fun `disk cache selects discrete buckets and skips full viewer sizes`() {
        assertEquals(160, NativeThumbDiskCache.selectBucketSide(160))
        assertEquals(360, NativeThumbDiskCache.selectBucketSide(360))
        assertEquals(768, NativeThumbDiskCache.selectBucketSide(768))
        assertNull(NativeThumbDiskCache.selectBucketSide(2048))
        assertNull(NativeThumbDiskCache.selectBucketSide(0))
    }

    @Test
    fun `disk cache key invalidates cleanly when file size mtime or bucket changes`() {
        val k1 = NativeThumbDiskCache.buildCacheFileName("/sdcard/DCIM/Camera/a.jxl", 15_000_000L, 1700000L, 360)
        val k2 = NativeThumbDiskCache.buildCacheFileName("/sdcard/DCIM/Camera/a.jxl", 15_000_000L, 1700000L, 360)
        val kModified = NativeThumbDiskCache.buildCacheFileName("/sdcard/DCIM/Camera/a.jxl", 15_000_000L, 1700001L, 360)
        val kBucket = NativeThumbDiskCache.buildCacheFileName("/sdcard/DCIM/Camera/a.jxl", 15_000_000L, 1700000L, 160)

        assertEquals(k1, k2)
        assertTrue(k1.endsWith(".jpg"))
        assertNotEquals(k1, kModified)
        assertNotEquals(k1, kBucket)
    }

    @Test
    fun `jxl tile roi skips low zoom and small images and guards 200MP wide zoom area`() {
        // Small image (<=2048) never needs tiled ROI
        assertNull(
            JxlTileRoiViewportCalculator.computeVisibleJxlCrop(
                srcW = 1920, srcH = 1080, boxW = 1080f, boxH = 2400f,
                scale = 4f, offsetX = 0f, offsetY = 0f
            )
        )
        // Low zoom (<1.65x) uses instant 1/8 LF/DC base
        assertNull(
            JxlTileRoiViewportCalculator.computeVisibleJxlCrop(
                srcW = 12288, srcH = 16320, boxW = 1080f, boxH = 2400f,
                scale = 1.2f, offsetX = 0f, offsetY = 0f
            )
        )
        // 200MP at 2x zoom still covers ~50MP -> safely deferred until zoomed deeper
        assertNull(
            JxlTileRoiViewportCalculator.computeVisibleJxlCrop(
                srcW = 12288, srcH = 16320, boxW = 1080f, boxH = 2400f,
                scale = 2.0f, offsetX = 0f, offsetY = 0f
            )
        )
        // 200MP at 4.2x first double-tap in split viewer (1080x1653) MUST trigger 1:1 JXL tile crop immediately!
        val cropFirstTap = JxlTileRoiViewportCalculator.computeVisibleJxlCrop(
            srcW = 12288, srcH = 16320, boxW = 1080f, boxH = 1653f,
            scale = 4.2f, offsetX = 0f, offsetY = 0f
        )
        assertNotNull(cropFirstTap)

        // 200MP at 8x zoom covers ~4MP -> immediately triggers crisp 1:1 JXL tile crop!
        val crop8x = JxlTileRoiViewportCalculator.computeVisibleJxlCrop(
            srcW = 12288, srcH = 16320, boxW = 1080f, boxH = 2400f,
            scale = 8.0f, offsetX = 0f, offsetY = 0f
        )
        assertNotNull(crop8x)
        assertTrue(crop8x!!.width in 1000..2500)
        assertTrue(crop8x.height in 2000..4800)
        assertTrue(crop8x.left >= 0 && crop8x.top >= 0)
        assertTrue(crop8x.left + crop8x.width <= 12288)
        assertTrue(crop8x.top + crop8x.height <= 16320)

        // Screen rect mapping must cover the entire viewport cleanly
        val screenRect = JxlTileRoiViewportCalculator.computeTileScreenRect(
            crop = crop8x,
            srcW = 12288, srcH = 16320, boxW = 1080f, boxH = 2400f,
            scale = 8.0f, offsetX = 0f, offsetY = 0f
        )
        assertTrue(screenRect.leftPx <= 5f)
        assertTrue(screenRect.leftPx + screenRect.widthPx >= 1075f)
        assertTrue(screenRect.topPx <= 5f)
        assertTrue(screenRect.topPx + screenRect.heightPx >= 2395f)

        // Slight pan within 12% margin stays covered without re-decoding
        assertTrue(
            JxlTileRoiViewportCalculator.isViewportCoveredBy(
                cached = crop8x,
                srcW = 12288, srcH = 16320, boxW = 1080f, boxH = 2400f,
                scale = 8.0f, offsetX = 40f, offsetY = -50f
            )
        )
        // Large pan outside margin triggers fresh tile decode
        assertFalse(
            JxlTileRoiViewportCalculator.isViewportCoveredBy(
                cached = crop8x,
                srcW = 12288, srcH = 16320, boxW = 1080f, boxH = 2400f,
                scale = 8.0f, offsetX = 900f, offsetY = 0f
            )
        )
    }

    @Test
    fun `static base rect maps identically through graphicsLayer transform as screen rect`() {
        val srcW = 12288
        val srcH = 16320
        val boxW = 1080f
        val boxH = 2400f
        val scale = 6.5f
        val offsetX = 320f
        val offsetY = -480f
        val crop = JxlTileRoiViewportCalculator.computeVisibleJxlCrop(
            srcW = srcW, srcH = srcH, boxW = boxW, boxH = boxH,
            scale = scale, offsetX = offsetX, offsetY = offsetY
        )!!

        val staticRect = JxlTileRoiViewportCalculator.computeStaticBaseRect(crop, srcW, srcH, boxW, boxH)
        val screenRect = JxlTileRoiViewportCalculator.computeTileScreenRect(
            crop, srcW, srcH, boxW, boxH, scale, offsetX, offsetY
        )

        // Applying Compose graphicsLayer transform around box center to staticRect MUST match screenRect within 0.01px!
        val cx = boxW * 0.5f
        val cy = boxH * 0.5f
        val transformedLeft = cx + offsetX + (staticRect.leftPx - cx) * scale
        val transformedTop = cy + offsetY + (staticRect.topPx - cy) * scale
        val transformedW = staticRect.widthPx * scale
        val transformedH = staticRect.heightPx * scale

        assertEquals(screenRect.leftPx, transformedLeft, 0.01f)
        assertEquals(screenRect.topPx, transformedTop, 0.01f)
        assertEquals(screenRect.widthPx, transformedW, 0.01f)
        assertEquals(screenRect.heightPx, transformedH, 0.01f)
    }

    @Test
    fun `avif heif grid tile intersection computes exact minimal tile slice`() {
        // 8x8 AVIF HEIF Grid (4096x4096 image made of 512x512 tiles)
        // Viewport crop at (600, 1100) size 800x600 spans cols 1..2 (x: 512..1535) and rows 2..3 (y: 1024..2047)
        val ranges = MediaRegionDecoder.computeIntersectingGridTiles(
            cropX = 600, cropY = 1100, cropW = 800, cropH = 600,
            tileW = 512, tileH = 512, gridCols = 8, gridRows = 8
        )
        assertNotNull(ranges)
        assertEquals(1..2, ranges!!.cols)
        assertEquals(2..3, ranges.rows)
        assertEquals(4, ranges.count) // Only 4 out of 64 tiles!
    }

    @Test
    fun `media resolution info formats short detailed and tiling labels cleanly`() {
        val jxl200mp = MediaResolutionInfo(
            width = 12288, height = 16320, format = "jxl",
            tiled = true, gridCols = 48, gridRows = 64, tileWidth = 256, tileHeight = 256
        )
        assertEquals("12288×16320", jxl200mp.shortLabel)
        assertEquals("12288 × 16320 (200.5 MP)", jxl200mp.detailedLabel())
        assertEquals("JPEG XL 独立分块 (256×256)", jxl200mp.tilingLabel(isEnglish = false))

        val avifGrid = MediaResolutionInfo(
            width = 4096, height = 4096, format = "avif",
            tiled = true, gridCols = 8, gridRows = 8, tileWidth = 512, tileHeight = 512
        )
        assertEquals("AVIF HEIF Grid (8×8 分块)", avifGrid.tilingLabel(isEnglish = false))
        assertEquals("AVIF HEIF Grid (8×8 tiles)", avifGrid.tilingLabel(isEnglish = true))

        val video = MediaResolutionInfo(width = 1920, height = 1080, format = "mp4", isVideo = true)
        assertEquals("1920×1080", video.shortLabel)
        assertEquals("1920 × 1080", video.detailedLabel())
        assertNull(video.tilingLabel(isEnglish = false))
    }
}
