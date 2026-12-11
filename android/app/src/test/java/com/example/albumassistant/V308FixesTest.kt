package com.example.albumassistant

import com.example.albumassistant.ui.components.resolveDeckReleaseOpenState
import com.example.albumassistant.ui.screens.gallery.GalleryUiState
import com.example.albumassistant.ui.screens.gallery.ViewMode
import com.example.albumassistant.ui.screens.search.SearchUiState
import com.example.albumassistant.ui.screens.settings.AppConfig
import com.example.albumassistant.ui.screens.settings.SettingsUiState
import com.example.albumassistant.ui.screens.viewer.computeSeamlessTileDrawRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V308FixesTest {

    @Test
    fun seamlessRoiTileBoundsOverlapAdjacentTilesAtHighZoomWithoutOverflow() {
        val maxW = 1080f
        val maxH = 1920f
        val zoom = 12f
        val leftTile = computeSeamlessTileDrawRect(
            leftPx = 100.3f,
            topPx = 200.7f,
            widthPx = 250.4f,
            heightPx = 300.2f,
            zoomScale = zoom,
            maxRightPx = maxW,
            maxBottomPx = maxH
        )
        val rightTile = computeSeamlessTileDrawRect(
            leftPx = 350.7f,
            topPx = 200.7f,
            widthPx = 250.4f,
            heightPx = 300.2f,
            zoomScale = zoom,
            maxRightPx = maxW,
            maxBottomPx = maxH
        )
        // 左分块右边界必须略微盖过右分块左边界（> 0 覆盖，杜绝 12x 放大产生黑/白分割线）
        assertTrue("Expected slight positive sub-pixel overlap, got right=${leftTile[2]} vs nextLeft=${rightTile[0]}", leftTile[2] > rightTile[0])
        assertTrue("Overlap should stay within <= 1 physical px", (leftTile[2] - rightTile[0]) * zoom <= 1.0f)

        // 右下角边缘分块绝不越出画布边界
        val edgeTile = computeSeamlessTileDrawRect(
            leftPx = 900f,
            topPx = 1700f,
            widthPx = 180f,
            heightPx = 220f,
            zoomScale = zoom,
            maxRightPx = maxW,
            maxBottomPx = maxH
        )
        assertEquals(maxW, edgeTile[2], 0.001f)
        assertEquals(maxH, edgeTile[3], 0.001f)
    }

    @Test
    fun quickDeckDismissesCleanlyOnGentleDownwardPullOrFlick() {
        // 展开状态下仅轻轻下拉 22dp（远小于旧版 122dp），松手必须直接收起绝不弹回
        val gentlePullStayOpen = resolveDeckReleaseOpenState(
            startedOpen = true,
            totalDyPx = 66f, // 22dp @ 3x
            velocityYPxPerSec = 80f,
            progressNow = 0.84f,
            openTriggerPx = 72f,
            dismissTriggerPx = 60f,
            openFlingVelPx = 600f,
            closeFlingVelPx = 420f
        )
        assertFalse("Gentle 22dp downward pull should dismiss deck without bouncing back", gentlePullStayOpen)

        // 展开状态下轻快向下甩（160dp/s @ 3x = 480px/s），即使位移很小也必须收起
        val flickDownStayOpen = resolveDeckReleaseOpenState(
            startedOpen = true,
            totalDyPx = 30f,
            velocityYPxPerSec = 480f,
            progressNow = 0.93f,
            openTriggerPx = 72f,
            dismissTriggerPx = 60f,
            openFlingVelPx = 600f,
            closeFlingVelPx = 420f
        )
        assertFalse("Downward flick should dismiss deck", flickDownStayOpen)

        // 展开状态下微小 4dp 抖动应保持打开
        val tinyJitterStayOpen = resolveDeckReleaseOpenState(
            startedOpen = true,
            totalDyPx = 12f,
            velocityYPxPerSec = 20f,
            progressNow = 0.97f,
            openTriggerPx = 72f,
            dismissTriggerPx = 60f,
            openFlingVelPx = 600f,
            closeFlingVelPx = 420f
        )
        assertTrue("Tiny jitter should keep deck open", tinyJitterStayOpen)

        // 关闭状态下轻轻上拉 26dp 应顺滑展开
        val gentlePullUpOpen = resolveDeckReleaseOpenState(
            startedOpen = false,
            totalDyPx = -78f,
            velocityYPxPerSec = -120f,
            progressNow = 0.18f,
            openTriggerPx = 72f,
            dismissTriggerPx = 60f,
            openFlingVelPx = 600f,
            closeFlingVelPx = 420f
        )
        assertTrue("Gentle 26dp upward pull should open deck", gentlePullUpOpen)
    }

    @Test
    fun defaultViewModeIsTimelineNotLegacyGrid() {
        assertEquals("timeline", AppConfig().viewMode)
        assertEquals("timeline", SettingsUiState().viewMode)
        assertEquals(ViewMode.TIMELINE, GalleryUiState().viewMode)
        assertEquals(120, SearchUiState().pageSize)
    }
}
