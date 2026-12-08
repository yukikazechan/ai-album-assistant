package com.example.albumassistant.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureMotionPhysicsTest {

    @Test
    fun boundedLogResistance_isLinearInsideBounds_andSublinearOutside() {
        assertEquals(42f, GestureMotionPhysics.applyBoundedLogResistance(42f, 0f, 100f, 28f, 90f), 0.001f)
        val overRight = GestureMotionPhysics.applyBoundedLogResistance(190f, 0f, 100f, 28f, 90f)
        // 100 + 28 * ln(1 + 90/90) = 100 + 28 * ln(2) ≈ 119.408f
        assertEquals(119.408f, overRight, 0.02f)

        val overLeft = GestureMotionPhysics.applyBoundedLogResistance(-90f, 0f, 100f, 28f, 90f)
        assertEquals(-19.408f, overLeft, 0.02f)
    }

    @Test
    fun resolveAxisLock_respectsTwentyFiveDegreeCone() {
        assertEquals(
            GestureMotionPhysics.LockedAxis.NONE,
            GestureMotionPhysics.resolveAxisLock(totalDx = 3f, totalDy = 2f, slopPx = 10f)
        )
        assertEquals(
            GestureMotionPhysics.LockedAxis.HORIZONTAL,
            GestureMotionPhysics.resolveAxisLock(totalDx = 40f, totalDy = 10f, slopPx = 10f)
        )
        assertEquals(
            GestureMotionPhysics.LockedAxis.VERTICAL,
            GestureMotionPhysics.resolveAxisLock(totalDx = 10f, totalDy = -45f, slopPx = 10f)
        )
    }

    @Test
    fun projectedDistance_inheritsReleaseVelocity() {
        val projected = GestureMotionPhysics.computeProjectedDistance(
            releaseOffsetPx = 30f,
            velocityPxPerSec = 500f,
            tauSec = 0.032f,
            dampingRatio = 0.84f
        )
        // 30 + (500 * 0.032) / 0.16 = 30 + 100 = 130
        assertEquals(130f, projected, 0.05f)
    }

    @Test
    fun pullDownTransformations_matchSpecCurve() {
        assertEquals(1f, GestureMotionPhysics.pullDownBackdropAlpha(0f, 1000f), 0.001f)
        assertEquals(0.8125f, GestureMotionPhysics.pullDownBackdropAlpha(250f, 1000f), 0.001f)
        assertEquals(0f, GestureMotionPhysics.pullDownCornerRadiusDp(0f, 1000f), 0.001f)
        assertEquals(28f, GestureMotionPhysics.pullDownCornerRadiusDp(400f, 1000f), 0.001f)
        assertTrue(GestureMotionPhysics.pullDownScale(250f, 1000f) in 0.86f..0.98f)
    }

    @Test
    fun ambientColorInterpolation_blendsSmoothlyAcrossTabs() {
        val palette = listOf(Color(0xFF0000FF), Color(0xFFFF0000))
        assertEquals(palette[0], GestureMotionPhysics.interpolateTabAccentColor(0f, palette))
        assertEquals(palette[1], GestureMotionPhysics.interpolateTabAccentColor(1f, palette))
        val q1 = GestureMotionPhysics.interpolateTabAccentColor(0.25f, palette)
        val mid = GestureMotionPhysics.interpolateTabAccentColor(0.5f, palette)
        val q3 = GestureMotionPhysics.interpolateTabAccentColor(0.75f, palette)
        // Compose lerp blends in perceptual Oklab space: verify strictly monotonic smooth transition
        assertTrue(q1.red < mid.red && mid.red < q3.red)
        assertTrue(q1.blue > mid.blue && mid.blue > q3.blue)
    }
}
