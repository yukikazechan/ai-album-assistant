package com.example.albumassistant.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ln
import kotlin.math.sign

/**
 * 3.0.5 现代化物理手势与动效数学引擎
 *
 * 严格遵循 `App_Gesture_Motion_Design_Guide.md` 物理规范：
 * - 越界对数橡胶阻尼：x_over = sign(Δx) * c * ln(1 + |Δx| / d)，c = 28dp, d = 90dp
 * - 速度继承与预测投射：Projected = x_release + V0 * τ / (1 - ζ)
 * - 欠阻尼弹簧振子：横向 k=560 / ζ=0.84（紧凑清脆），纵向 k=420 / ζ=0.84（重力托举）
 * - 纵横主轴锁：±25° 角度阈值，锁定主轴后次轴严格阻尼静止
 * - 全程运行于 graphicsLayer / Draw 阶段，0 Layout/Measure 重排，自适应 60/90/120Hz 高刷屏
 */
object GestureMotionPhysics {
    const val AXIS_LOCK_DEGREES: Float = 25f
    /** tan(25°) ≈ 0.4663f */
    const val AXIS_LOCK_TAN: Float = 0.46630766f

    const val HORIZONTAL_DAMPING_RATIO: Float = 0.84f
    const val HORIZONTAL_STIFFNESS: Float = 560f

    const val VERTICAL_DAMPING_RATIO: Float = 0.84f
    const val VERTICAL_STIFFNESS: Float = 420f

    const val BOUNCE_DAMPING_RATIO: Float = 0.78f
    const val BOUNCE_STIFFNESS: Float = 520f

    const val LOG_RESISTANCE_C_DP: Float = 28f
    const val LOG_RESISTANCE_D_DP: Float = 90f

    const val HORIZONTAL_FLING_VELOCITY_DP_S: Float = 450f
    const val VERTICAL_DISMISS_VELOCITY_DP_S: Float = 600f
    const val VERTICAL_TRIGGER_VELOCITY_DP_S: Float = 450f

    const val STAGGER_STEP_MS: Int = 16

    fun horizontalSpring(visibilityThreshold: Float = 0.5f) = spring<Float>(
        dampingRatio = HORIZONTAL_DAMPING_RATIO,
        stiffness = HORIZONTAL_STIFFNESS,
        visibilityThreshold = visibilityThreshold
    )

    fun verticalSpring(visibilityThreshold: Float = 0.5f) = spring<Float>(
        dampingRatio = VERTICAL_DAMPING_RATIO,
        stiffness = VERTICAL_STIFFNESS,
        visibilityThreshold = visibilityThreshold
    )

    fun squashSpring() = spring<Float>(
        dampingRatio = BOUNCE_DAMPING_RATIO,
        stiffness = Spring.StiffnessMedium
    )

    /**
     * 对数越界阻尼模型：在安全区间内 1:1 跟踪，超出 [minBound, maxBound] 后平滑衰减，防止生硬撞墙。
     */
    fun applyBoundedLogResistance(
        rawValuePx: Float,
        minBoundPx: Float,
        maxBoundPx: Float,
        cPx: Float,
        dPx: Float
    ): Float {
        if (rawValuePx in minBoundPx..maxBoundPx) return rawValuePx
        val safeD = dPx.coerceAtLeast(1f)
        return if (rawValuePx < minBoundPx) {
            val over = minBoundPx - rawValuePx
            minBoundPx - cPx * ln(1f + over / safeD)
        } else {
            val over = rawValuePx - maxBoundPx
            maxBoundPx + cPx * ln(1f + over / safeD)
        }
    }

    /**
     * 纯对称对数阻尼：x_over = sign(Δx) * c * ln(1 + |Δx| / d)
     */
    fun applyLogResistance(deltaPx: Float, cPx: Float, dPx: Float): Float {
        if (deltaPx == 0f) return 0f
        val safeD = dPx.coerceAtLeast(1f)
        return sign(deltaPx) * cPx * ln(1f + abs(deltaPx) / safeD)
    }

    /**
     * 释放初速度预测投射距离：
     * Projected = x_release + (V0 * τ) / (1 - ζ)
     * 取有效时间常数 τ = 0.032s、阻尼比 ζ = 0.84（等效 0.20s 惯性投射窗），
     * 兼具快速轻 flick 灵敏度与慢拖防误触稳定性。
     */
    fun computeProjectedDistance(
        releaseOffsetPx: Float,
        velocityPxPerSec: Float,
        tauSec: Float = 0.032f,
        dampingRatio: Float = HORIZONTAL_DAMPING_RATIO
    ): Float {
        val denom = (1f - dampingRatio).coerceAtLeast(0.08f)
        return releaseOffsetPx + (velocityPxPerSec * tauSec) / denom
    }

    /**
     * 基于 ±25° 角度阈值判定锁定轴向。
     */
    enum class LockedAxis { NONE, HORIZONTAL, VERTICAL }

    fun resolveAxisLock(
        totalDx: Float,
        totalDy: Float,
        slopPx: Float
    ): LockedAxis {
        val ax = abs(totalDx)
        val ay = abs(totalDy)
        if (ax < slopPx && ay < slopPx) return LockedAxis.NONE
        val angleDeg = Math.toDegrees(atan2(ay.toDouble(), ax.toDouble())).toFloat()
        return when {
            angleDeg <= AXIS_LOCK_DEGREES -> LockedAxis.HORIZONTAL
            angleDeg >= (90f - AXIS_LOCK_DEGREES) -> LockedAxis.VERTICAL
            // 中间过渡扇区：按主导分量 1.25x 倾向锁轴，避免斜滑悬空
            ax > ay * 1.25f -> LockedAxis.HORIZONTAL
            ay > ax * 1.25f -> LockedAxis.VERTICAL
            else -> LockedAxis.NONE
        }
    }

    /**
     * 水平翻页 / Tab 切卡复合形变参数（纯算术，可在 graphicsLayer 内零分配直接调用）
     */
    fun horizontalScale(normalizedOffset: Float, maxShrink: Float = 0.08f): Float {
        return 1f - abs(normalizedOffset).coerceIn(0f, 1f) * maxShrink
    }

    fun horizontalRotationY(normalizedOffset: Float, maxDeg: Float = 10f): Float {
        return (-normalizedOffset * maxDeg).coerceIn(-maxDeg, maxDeg)
    }

    /**
     * 下拉折叠联动参数（Pull Down to Dismiss）：
     * - 背景透明度：1.0 - 0.75 * (Δy / H)
     * - 动态圆角：0dp -> 28dp
     * - 轻度缩进：1.0 -> 0.86
     */
    fun pullDownBackdropAlpha(deltaY: Float, viewportHeight: Float): Float {
        if (viewportHeight <= 1f || deltaY <= 0f) return 1f
        val progress = (deltaY / viewportHeight).coerceIn(0f, 1f)
        return (1f - 0.75f * progress).coerceIn(0.18f, 1f)
    }

    fun pullDownCornerRadiusDp(deltaY: Float, viewportHeight: Float, maxRadiusDp: Float = 28f): Float {
        if (viewportHeight <= 1f || deltaY <= 0f) return 0f
        val progress = (deltaY / (viewportHeight * 0.32f)).coerceIn(0f, 1f)
        return progress * maxRadiusDp
    }

    fun pullDownScale(deltaY: Float, viewportHeight: Float, minScale: Float = 0.86f): Float {
        if (viewportHeight <= 1f || deltaY <= 0f) return 1f
        val progress = (deltaY / viewportHeight).coerceIn(0f, 1f)
        return (1f - (1f - minScale) * progress * 1.25f).coerceIn(minScale, 1f)
    }

    /**
     * 连续索引跨色平滑渡越（Ambient Color Cross-Fade）：
     * 根据实时连续索引 floatIndex 在色彩表中双通道线性插值，切忌硬跳变色。
     */
    fun interpolateTabAccentColor(continuousIndex: Float, palette: List<Color>): Color {
        if (palette.isEmpty()) return Color.Transparent
        if (palette.size == 1) return palette[0]
        val clamped = continuousIndex.coerceIn(0f, (palette.size - 1).toFloat())
        val low = clamped.toInt().coerceIn(0, palette.size - 1)
        val high = (low + 1).coerceIn(0, palette.size - 1)
        val fraction = (clamped - low).coerceIn(0f, 1f)
        return lerp(palette[low], palette[high], fraction)
    }
}
