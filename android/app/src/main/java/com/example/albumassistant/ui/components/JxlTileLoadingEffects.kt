package com.example.albumassistant.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.albumassistant.data.service.MediaKindBadge
import com.example.albumassistant.data.service.SupportedImageFormats
import com.example.albumassistant.data.service.TileStreamDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 全局渲染时间滞后阈值（PLAN.md 专项三）：
 * 80ms 内命中的内存/高速存储图像直出零动效，彻底根治高频闪白与亮度塌陷。
 */
const val RENDER_TEMPORAL_HYSTERESIS_MS = 80L

/**
 * Android 13+ (API 33+) 单 Pass AGSL 能量守恒液态水波着色器：
 * - 严格执行凸组合 `mix(backdropColor, target, m)`，输出 Alpha 恒等于 `1.0`；
 * - 彻底消灭 `BlendMode.DstIn` 在浅色/白色底布下引发的 25% 亮度凹陷与闪烁；
 * - 结合 0.38 宽余弦柔边波前 + 有机方位角微扰，在 Draw 阶段更新 Uniform，0 Compose 重组。
 */
private const val AGSL_LIQUID_REVEAL_SHADER = """
uniform shader image;
uniform float2 resolution;
uniform float progress;
uniform float featherBand;
uniform float4 backdropColor;
uniform float useTransparentBackdrop;

half4 main(float2 fragCoord) {
    float2 center = resolution * 0.5;
    float maxR = max(length(center), 1.0);
    float2 delta = fragCoord - center;
    float rNorm = length(delta) / maxR;
    float angle = atan(delta.y, delta.x);
    float perturb = 0.020 * sin(angle * 5.0 + rNorm * 6.8) + 0.012 * cos(angle * 3.0 - rNorm * 4.5);
    float effR = clamp(rNorm + perturb, 0.0, 1.0);

    float outer = progress * (1.0 + featherBand);
    float t = clamp((outer - effR) / max(featherBand, 0.001), 0.0, 1.0);
    float m = 0.5 - 0.5 * cos(t * 3.14159265);

    half4 target = image.eval(fragCoord);
    if (useTransparentBackdrop > 0.5) {
        return half4(target.rgb * half(m), target.a * half(m));
    }
    half3 baseRgb = half3(backdropColor.rgb);
    half3 composedTarget = mix(baseRgb, target.rgb, target.a);
    half3 finalRgb = mix(baseRgb, composedTarget, half(m));
    return half4(finalRgb, 1.0);
}
"""

/**
 * 极简高级单色调分块渐进加载背景（彻底取代传统转圈加载器，零廉价高饱和彩色方块）：
 * - 网格页采用 3×3 / 2×2 精致暗房分块阵列；大图查看器与随机画报支持按画布比例自适应等比方格（如 4×5 / 5×4）；
 * - 每块独立响应波前推进，带有极克制的中性灰白微光与 0.6dp 细边，兼具真实的“逐块解码加载感”与高端质感；
 * - 加载完毕即刻卸载零常驻重绘。
 */
@Composable
fun TileGridLoadingBackdrop(
    isJxl: Boolean,
    modifier: Modifier = Modifier,
    gridCount: Int = 3,
    aspectMatched: Boolean = false,
    baseColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    @Suppress("UNUSED_PARAMETER") accentColor: Color = MaterialTheme.colorScheme.primary
) {
    val tileTint = MaterialTheme.colorScheme.onSurface
    var waveActive by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(RENDER_TEMPORAL_HYSTERESIS_MS)
        waveActive = true
    }
    val waveStrength by animateFloatAsState(
        targetValue = if (waveActive) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "tileWaveStrength"
    )

    val transition = rememberInfiniteTransition(label = "monochromeTiledLoad")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isJxl) 1280 else 1420, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tileScanPhase"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas

        drawRect(color = baseColor.copy(alpha = 0.44f))

        val cols = gridCount.coerceIn(2, 6)
        val rows = if (aspectMatched) {
            ((h / w) * cols).roundToInt().coerceIn(2, 7)
        } else {
            cols
        }
        val gapPx = (if (aspectMatched) 3.dp else 1.8.dp).toPx()
        val cornerPx = (if (aspectMatched) 6.dp else 3.dp).toPx()
        val strokePx = 0.6.dp.toPx()

        val tileW = ((w - gapPx * (cols + 1)) / cols).coerceAtLeast(2f)
        val tileH = ((h - gapPx * (rows + 1)) / rows).coerceAtLeast(2f)
        val normDenom = (rows * 0.62f + cols * 0.38f).coerceAtLeast(1f)

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val left = gapPx + c * (tileW + gapPx)
                val top = gapPx + r * (tileH + gapPx)

                // 每块拥有独立的对角扫描顺序 + 轻微错落偏移，模拟真实分块流水解码节奏
                val order = (r * 0.62f + c * 0.38f) / normDenom
                val jitter = (((r * 7 + c * 13) % 5) - 2) * 0.025f
                var dist = (phase - (order + jitter)) % 1f
                if (dist < 0f) dist += 1f
                // 波前宽度 0.38，平滑余弦升起再柔和回落至微亮已缓冲态
                val pulse = if (dist < 0.38f) {
                    val u = dist / 0.38f
                    0.5f * (1f - cos(u * 2f * PI.toFloat()))
                } else {
                    0f
                }

                val fillAlpha = 0.032f + (0.095f * pulse) * waveStrength
                val borderAlpha = 0.045f + (0.085f * pulse) * waveStrength

                val corner = CornerRadius(cornerPx, cornerPx)
                drawRoundRect(
                    color = tileTint.copy(alpha = fillAlpha),
                    topLeft = Offset(left, top),
                    size = Size(tileW, tileH),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = tileTint.copy(alpha = borderAlpha),
                    topLeft = Offset(left, top),
                    size = Size(tileW, tileH),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
            }
        }
    }
}

/**
 * 分块逐格揭示遮罩（Tiled Reveal Veil）：
 * - 对 < 75ms 秒开缓存图完全跳过零延迟；
 * - 对真实解码/远端加载的图像在就绪瞬间以 240ms 逐块消散揭示画面，带来精致真实的“分块加载完成”触感。
 */
@Composable
fun TiledRevealOverlay(
    isLoaded: Boolean,
    loadKey: Any?,
    modifier: Modifier = Modifier,
    gridCount: Int = 4,
    aspectMatched: Boolean = false,
    veilColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh
) {
    val startMs = remember(loadKey) { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    var shouldAnimateReveal by remember(loadKey) { mutableStateOf(false) }
    val revealProgress = remember(loadKey) { Animatable(1f) }

    LaunchedEffect(loadKey, isLoaded) {
        if (!isLoaded) {
            startMs.longValue = android.os.SystemClock.elapsedRealtime()
            shouldAnimateReveal = false
            revealProgress.snapTo(1f)
        } else {
            val elapsed = android.os.SystemClock.elapsedRealtime() - startMs.longValue
            if (elapsed >= RENDER_TEMPORAL_HYSTERESIS_MS) {
                shouldAnimateReveal = true
                revealProgress.snapTo(0f)
                revealProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
                )
                shouldAnimateReveal = false
            }
        }
    }

    if (!shouldAnimateReveal || revealProgress.value >= 0.995f) return

    val p = revealProgress.value
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas

        val cols = gridCount.coerceIn(2, 6)
        val rows = if (aspectMatched) ((h / w) * cols).roundToInt().coerceIn(2, 7) else cols
        val tileW = w / cols
        val tileH = h / rows
        val normDenom = ((rows - 1) * 0.6f + (cols - 1) * 0.4f).coerceAtLeast(1f)

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val order = (r * 0.6f + c * 0.4f) / normDenom
                val tileStart = order * 0.56f
                val localProgress = ((p - tileStart) / 0.44f).coerceIn(0f, 1f)
                val alpha = (1f - localProgress) * 0.88f
                if (alpha > 0.01f) {
                    drawRect(
                        color = veilColor.copy(alpha = alpha),
                        topLeft = Offset(c * tileW, r * tileH),
                        size = Size(tileW + 0.75f, tileH + 0.75f)
                    )
                }
            }
        }
    }
}

/**
 * 大图查看器统一液态微光波纹占位背景（80ms 时间滞后保护）：
 * - 前 80ms 严格保持静默低对比底布，命中内存/高速缓存时完全跳过动效，杜绝闪屏；
 * - 冷解码超过 80ms 时柔和浮现双相同心水波微光，视觉纯净无方格感。
 */
@Composable
fun LiquidWaveLoadingBackdrop(
    modifier: Modifier = Modifier,
    tintColor: Color = MaterialTheme.colorScheme.onSurface
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(RENDER_TEMPORAL_HYSTERESIS_MS)
        visible = true
    }
    val strength by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "liquidBackdropStrength"
    )
    if (strength <= 0.01f) return

    val transition = rememberInfiniteTransition(label = "liquidWaveBackdrop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1650, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "liquidWavePhase"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas
        val center = Offset(w * 0.5f, h * 0.5f)
        val maxR = (min(w, h) * 0.52f).coerceAtLeast(32f)

        // 双相错峰柔和同心水波涟漪，零生硬矩形边界
        for (waveIdx in 0..1) {
            val p = (phase + waveIdx * 0.5f) % 1f
            val eased = p * p * (3f - 2f * p)
            val r = (maxR * (0.14f + 0.86f * eased)).coerceAtLeast(8f)
            val fade = kotlin.math.sin(p * PI.toFloat()).coerceIn(0f, 1f) * strength
            val peakAlpha = 0.095f * fade
            if (peakAlpha > 0.003f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.55f to tintColor.copy(alpha = peakAlpha * 0.35f),
                            0.82f to tintColor.copy(alpha = peakAlpha),
                            1.0f to Color.Transparent
                        ),
                        center = center,
                        radius = r
                    ),
                    radius = r,
                    center = center
                )
            }
        }
    }
}

/**
 * 全格式统一单 Pass 能量守恒液态水波揭示修饰符（PLAN.md 专项三）：
 * - **80ms 时间滞后（Temporal Hysteresis）**：80ms 内就绪的缓存图 / 预热纹理 0ms 直出跳过动效；
 * - **Android 13+ (API 33+)**：原生 AGSL `RuntimeShader` 单 Pass 渲染 `mix(Backdrop, Target, m)`，输出 Alpha 恒等于 `1.0`；
 * - **Android 8~12 (API 26~32)**：免离屏单 Pass 不透明底布遮罩平滑回退，同样满足 `mix(Backdrop, Target, m)` 零闪白；
 * - **0 Compose 重组**：动画进度仅在 Draw / GraphicsLayer 阶段读取更新，120Hz 全程零树重组。
 */
fun Modifier.liquidRippleReveal(
    isLoaded: Boolean,
    loadKey: Any?,
    @Suppress("UNUSED_PARAMETER") density: TileStreamDensity = TileStreamDensity.AUTO,
    backdropColor: Color = Color(0xFF14171E),
    hasBackdropImage: Boolean = false,
    onRevealFinished: (() -> Unit)? = null
): Modifier = composed {
    val startNanos = remember(loadKey) { mutableLongStateOf(System.nanoTime()) }
    val sawUnloaded = remember(loadKey) { mutableStateOf(!isLoaded) }
    // 0 = 等待加载完成, 1 = 正在水波揭示, 2 = 已落定完成
    val revealPhase = remember(loadKey) { mutableIntStateOf(if (isLoaded) 2 else 0) }
    val progressState = remember(loadKey) { mutableFloatStateOf(if (isLoaded) 1f else 0f) }
    val runtimeShader = remember(loadKey) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(AGSL_LIQUID_REVEAL_SHADER) }.getOrNull()
        } else null
    }

    // 关键：在组合阶段同步判定首帧状态，彻底杜绝「先闪出一帧完整图 -> 下一帧 LaunchedEffect 重置为 0 变黑屏」的致命时序错位！
    if (!isLoaded) {
        if (!sawUnloaded.value) {
            sawUnloaded.value = true
            startNanos.longValue = System.nanoTime()
        }
        if (revealPhase.intValue != 0) {
            revealPhase.intValue = 0
            progressState.floatValue = 0f
        }
    } else if (revealPhase.intValue == 0) {
        val elapsedMs = (System.nanoTime() - startNanos.longValue) / 1_000_000f
        if (!sawUnloaded.value || elapsedMs < RENDER_TEMPORAL_HYSTERESIS_MS.toFloat()) {
            revealPhase.intValue = 2
            progressState.floatValue = 1f
        } else {
            // 首帧立即从 0.22 中心柔和绽放（而非 0.0 全黑死区），彻底消除 200ms 黑屏停顿
            progressState.floatValue = 0.22f
            revealPhase.intValue = 1
        }
    }

    val phase = revealPhase.intValue
    LaunchedEffect(loadKey, phase) {
        if (phase == 2) {
            onRevealFinished?.invoke()
            return@LaunchedEffect
        }
        if (phase != 1) return@LaunchedEffect
        val durationMs = 240f
        val animStart = System.nanoTime()
        while (true) {
            val t = withFrameNanos { now ->
                (((now - animStart) / 1_000_000.0).toFloat() / durationMs).coerceIn(0f, 1f)
            }
            // 三次快启缓出（Cubic Ease-Out）：首帧立刻流畅扩散，无 t³ 起步黑屏死区
            val inv = 1f - t
            val eased = 1f - inv * inv * inv
            progressState.floatValue = 0.22f + 0.78f * eased
            if (t >= 1f) break
        }
        progressState.floatValue = 1f
        revealPhase.intValue = 2
        onRevealFinished?.invoke()
    }

    if (phase != 1) {
        this
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null) {
        // Android 13+ 单 Pass AGSL RuntimeShader（仅在 graphicsLayer 渲染阶段读进度，0 重组）
        this.graphicsLayer {
            val p = progressState.floatValue
            val w = size.width
            val h = size.height
            if (p < 0.998f && w > 2f && h > 2f) {
                runtimeShader.setFloatUniform("resolution", w, h)
                runtimeShader.setFloatUniform("progress", p)
                runtimeShader.setFloatUniform("featherBand", 0.36f)
                runtimeShader.setFloatUniform(
                    "backdropColor",
                    backdropColor.red,
                    backdropColor.green,
                    backdropColor.blue,
                    1f
                )
                runtimeShader.setFloatUniform(
                    "useTransparentBackdrop",
                    if (hasBackdropImage) 1f else 0f
                )
                renderEffect = RenderEffect.createRuntimeShaderEffect(runtimeShader, "image")
                    .asComposeRenderEffect()
            } else {
                renderEffect = null
            }
        }
    } else if (hasBackdropImage) {
        // 已有缩略图垫底时（如 AList），直接柔和渐显覆盖缩略图，绝不用纯黑底盖掉已有画面
        this.graphicsLayer {
            alpha = progressState.floatValue.coerceIn(0.22f, 1f)
        }
    } else {
        // API 26~32 能量守恒免离屏回退：严格实现 mix(backdrop, target, m)，零闪白与黑屏停顿
        this.drawWithContent {
            drawContent()
            val p = progressState.floatValue
            val w = size.width
            val h = size.height
            if (p < 0.998f && w > 2f && h > 2f) {
                val center = Offset(w * 0.5f, h * 0.5f)
                val maxR = hypot(w * 0.5, h * 0.5).toFloat().coerceAtLeast(1f)
                val featherBand = 0.36f
                val outerNorm = p * (1f + featherBand)
                val outerRadius = (maxR * outerNorm).coerceAtLeast(4f)
                val innerStop = ((outerNorm - featherBand) / outerNorm.coerceAtLeast(0.001f)).coerceIn(0f, 0.98f)
                val midStop = (innerStop + (1f - innerStop) * 0.5f).coerceIn(innerStop, 0.99f)

                drawRect(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0f to Color.Transparent,
                            innerStop to Color.Transparent,
                            midStop to backdropColor.copy(alpha = 0.5f),
                            1f to backdropColor.copy(alpha = 1f)
                        ),
                        center = center,
                        radius = outerRadius
                    )
                )
            }
        }
    }
}

/**
 * 异步零阻塞获取媒体动图/视频类型（缓存命中与视频/GIF 0ms 同步直出，其余在 IO 线程读头 < 0.05ms）。
 */
@Composable
fun rememberMediaKindBadge(
    path: String,
    name: String = path,
    isVideo: Boolean = false,
    size: Long = 0L,
    modified: String = ""
): MediaKindBadge {
    val syncKind = remember(path, name, isVideo, size, modified) {
        SupportedImageFormats.peekMediaKindSync(
            path = path,
            name = name,
            isVideoHint = isVideo,
            sizeHint = size,
            modifiedHint = modified
        )
    }
    var resolved by remember(path, name, isVideo, size, modified) {
        mutableStateOf(syncKind ?: MediaKindBadge.STATIC)
    }
    LaunchedEffect(path, name, isVideo, size, modified, syncKind) {
        if (syncKind != null) {
            resolved = syncKind
        } else {
            val detected = withContext(Dispatchers.IO) {
                SupportedImageFormats.detectMediaKindFast(
                    path = path,
                    name = name,
                    isVideoHint = isVideo,
                    sizeHint = size,
                    modifiedHint = modified
                )
            }
            resolved = detected
        }
    }
    return resolved
}

/**
 * 统一的精致动图 / 视频角标胶囊（适配深浅色图面，防截断、高对比且不喧宾夺主）。
 */
@Composable
fun MediaKindBadgePill(
    kind: MediaKindBadge,
    modifier: Modifier = Modifier,
    compact: Boolean = true,
    shortLabel: Boolean = compact
) {
    if (kind == MediaKindBadge.STATIC) return
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val rawLabel = kind.badgeLabel(isEn)
    val label = if (shortLabel && rawLabel.contains('·')) rawLabel.substringBefore('·').trim() else rawLabel
    if (label.isBlank()) return

    val isVideo = kind.isVideo
    val bgColor = if (isVideo) Color(0xAA0C0E14) else Color(0xBA141926)
    val borderColor = if (isVideo) Color.White.copy(alpha = 0.22f) else Color(0x6693C5FD)

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(0.6.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 5.5.dp else 8.dp,
                vertical = if (compact) 2.dp else 3.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 2.5.dp else 4.dp)
        ) {
            if (isVideo) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(if (compact) 11.dp else 13.dp)
                )
            } else {
                // 极简双环动态图标，视觉上瞬间区分「动图」与「视频」
                Canvas(modifier = Modifier.size(if (compact) 9.dp else 10.5.dp)) {
                    val r = size.minDimension * 0.5f
                    drawCircle(
                        color = Color(0xFF93C5FD),
                        radius = r * 0.42f,
                        center = Offset(size.width * 0.62f, size.height * 0.5f)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = r * 0.72f,
                        center = Offset(size.width * 0.42f, size.height * 0.5f),
                        style = Stroke(width = 1.15.dp.toPx())
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (compact) 9.5.sp else 11.sp,
                    lineHeight = if (compact) 12.sp else 14.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = Color.White,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 解析紧凑格式小标签文本（如 JPG / PNG / AVIF / JXL / WEBP / MP4），自动剥离 `.vault` 后缀并统一别名。
 */
fun resolveCompactFormatLabel(name: String, path: String, formatHint: String = ""): String {
    val extFromPath = com.example.albumassistant.data.service.NativeImageDecodeGuard.effectiveMediaExtension(
        name.ifBlank { path }
    ).ifBlank {
        com.example.albumassistant.data.service.NativeImageDecodeGuard.effectiveMediaExtension(path)
    }
    val raw = extFromPath.ifBlank { formatHint }.trim().trimStart('.').uppercase(java.util.Locale.ROOT)
    if (raw.isBlank()) return ""
    return when (raw) {
        "JPEG" -> "JPG"
        "HEIF" -> "HEIC"
        "TIFF" -> "TIF"
        "APNG" -> "PNG"
        else -> raw.take(4)
    }
}

internal fun resolveFormatBadgeAccentTint(formatLabel: String): Color = when (formatLabel.uppercase()) {
    "AVIF" -> Color(0xFF7DD3FC)
    "JXL" -> Color(0xFFC4B5FD)
    "PNG" -> Color(0xFF6EE7B7)
    "WEBP" -> Color(0xFFFCD34D)
    "GIF" -> Color(0xFF67E8F9)
    "HEIC" -> Color(0xFFFDA4AF)
    "MP4", "MOV", "MKV", "WEBM", "M4V" -> Color(0xFF93C5FD)
    else -> Color.White.copy(alpha = 0.94f)
}

/**
 * 统一的缩略图右上角格式小标签：
 * - 视频：`▶ MP4 / ▶ MOV`
 * - 动图：`◎ GIF / ◎ JXL / ◎ AVIF / ◎ WEBP`
 * - 静态图：`AVIF / JXL / PNG / WEBP / JPG / HEIC`（高对比微缩玻璃胶囊，不遮挡主体）
 */
@Composable
fun MediaFormatBadgePill(
    formatLabel: String,
    kind: MediaKindBadge,
    modifier: Modifier = Modifier,
    compact: Boolean = true
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    if (kind == MediaKindBadge.STATIC) {
        if (formatLabel.isBlank()) return
        val accentTint = resolveFormatBadgeAccentTint(formatLabel)
        val borderTint = if (accentTint == Color.White.copy(alpha = 0.94f)) {
            Color.White.copy(alpha = 0.24f)
        } else {
            accentTint.copy(alpha = 0.36f)
        }
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(if (compact) 5.dp else 6.dp),
            color = Color(0xA60F172A),
            border = BorderStroke(0.55.dp, borderTint)
        ) {
            Text(
                text = formatLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (compact) 8.5.sp else 10.sp,
                    lineHeight = if (compact) 10.5.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.2.sp
                ),
                color = accentTint,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(
                    horizontal = if (compact) 4.5.dp else 6.dp,
                    vertical = if (compact) 1.5.dp else 2.5.dp
                )
            )
        }
        return
    }

    val isVideo = kind.isVideo
    val textLabel = formatLabel.ifBlank {
        val raw = kind.badgeLabel(isEn)
        if (raw.contains('·')) raw.substringBefore('·').trim() else raw
    }
    if (textLabel.isBlank()) return

    val formatTint = resolveFormatBadgeAccentTint(textLabel)
    val bgColor = if (isVideo) Color(0xB80C0E14) else Color(0xC2141926)
    val borderColor = if (isVideo) Color.White.copy(alpha = 0.26f) else formatTint.copy(alpha = 0.48f)

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(0.6.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 5.dp else 7.5.dp,
                vertical = if (compact) 1.5.dp else 2.5.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 3.5.dp)
        ) {
            if (isVideo) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(if (compact) 10.5.dp else 12.5.dp)
                )
            } else {
                Canvas(modifier = Modifier.size(if (compact) 8.5.dp else 10.dp)) {
                    val r = size.minDimension * 0.5f
                    drawCircle(
                        color = formatTint,
                        radius = r * 0.42f,
                        center = Offset(size.width * 0.62f, size.height * 0.5f)
                    )
                    drawCircle(
                        color = formatTint.copy(alpha = 0.88f),
                        radius = r * 0.72f,
                        center = Offset(size.width * 0.42f, size.height * 0.5f),
                        style = Stroke(width = 1.1.dp.toPx())
                    )
                }
            }
            Text(
                text = textLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (compact) 8.8.sp else 10.5.sp,
                    lineHeight = if (compact) 11.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (isVideo) Color.White else formatTint,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 仿 OneDrive 四态云同步图标徽章：
 * - `CLOUD_ONLY`：仅云端（蓝色镂空云）
 * - `SYNCING`：同步中（旋转同步箭头）
 * - `SYNCED`：已与云端同步一致（绿色对勾）
 * - `PENDING_UPLOAD`：在同步作用域内待上传（琥珀云上传）
 */
@Composable
fun CloudSyncStatusBadge(
    state: com.example.albumassistant.data.service.CloudSyncBadgeState,
    modifier: Modifier = Modifier,
    showText: Boolean = false,
    compact: Boolean = true,
    onDarkMedia: Boolean = false
) {
    if (state == com.example.albumassistant.data.service.CloudSyncBadgeState.NONE) return
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val tintColor = when (state) {
        com.example.albumassistant.data.service.CloudSyncBadgeState.CLOUD_ONLY ->
            if (onDarkMedia) Color(0xFF38BDF8) else Color(0xFF0284C7)
        com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCING ->
            MaterialTheme.colorScheme.primary
        com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCED ->
            if (onDarkMedia) Color(0xFF4ADE80) else Color(0xFF16A34A)
        com.example.albumassistant.data.service.CloudSyncBadgeState.PENDING_UPLOAD ->
            if (onDarkMedia) Color(0xFFFBBF24) else Color(0xFFF59E0B)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when (state) {
        com.example.albumassistant.data.service.CloudSyncBadgeState.CLOUD_ONLY -> Icons.Default.CloudQueue
        com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCING -> Icons.Default.Sync
        com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCED -> Icons.Default.CheckCircle
        com.example.albumassistant.data.service.CloudSyncBadgeState.PENDING_UPLOAD -> Icons.Default.CloudUpload
        else -> Icons.Default.CloudQueue
    }
    val rotationDeg = if (state == com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCING) {
        val inf = rememberInfiniteTransition(label = "sync_spin")
        val deg by inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
            label = "sync_deg"
        )
        deg
    } else 0f

    if (onDarkMedia) {
        Surface(
            modifier = modifier.size(if (compact) 17.dp else 20.dp),
            shape = CircleShape,
            color = Color(0xB20F172A),
            border = BorderStroke(0.5.dp, tintColor.copy(alpha = 0.55f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tintColor,
                    modifier = Modifier
                        .size(if (compact) 11.dp else 13.dp)
                        .graphicsLayer { if (rotationDeg != 0f) rotationZ = rotationDeg }
                )
            }
        }
        return
    }

    if (showText) {
        val label = when (state) {
            com.example.albumassistant.data.service.CloudSyncBadgeState.CLOUD_ONLY -> if (isEn) "Cloud" else "仅云端"
            com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCING -> if (isEn) "Syncing" else "同步中"
            com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCED -> if (isEn) "Synced" else "已同步"
            com.example.albumassistant.data.service.CloudSyncBadgeState.PENDING_UPLOAD -> if (isEn) "Pending" else "待同步"
            else -> ""
        }
        Surface(
            modifier = modifier,
            shape = CircleShape,
            color = tintColor.copy(alpha = 0.12f),
            border = BorderStroke(0.6.dp, tintColor.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tintColor,
                    modifier = Modifier
                        .size(12.dp)
                        .graphicsLayer { if (rotationDeg != 0f) rotationZ = rotationDeg }
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = tintColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    } else {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tintColor,
            modifier = modifier
                .size(if (compact) 14.dp else 16.dp)
                .graphicsLayer { if (rotationDeg != 0f) rotationZ = rotationDeg }
        )
    }
}

/**
 * 独立分块 ROI 视口计算器（纯函数，便于 JVM 单元测试与亚像素级精确对齐）。
 */
data class JxlTileCropRegion(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

data class JxlTileScreenRect(
    val leftPx: Float,
    val topPx: Float,
    val widthPx: Float,
    val heightPx: Float
)

object JxlTileRoiViewportCalculator {
    const val MIN_ZOOM_SCALE_FOR_ROI = 1.65f
    const val MIN_SOURCE_SIDE_FOR_ROI = 2049
    const val DEFAULT_MAX_REGION_PIXELS = 22_000_000L

    fun computeVisibleJxlCrop(
        srcW: Int,
        srcH: Int,
        boxW: Float,
        boxH: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        marginFraction: Float = 0.12f,
        maxRegionPixels: Long = DEFAULT_MAX_REGION_PIXELS
    ): JxlTileCropRegion? {
        if (srcW <= 0 || srcH <= 0 || boxW <= 1f || boxH <= 1f) return null
        if (srcW < MIN_SOURCE_SIDE_FOR_ROI && srcH < MIN_SOURCE_SIDE_FOR_ROI) return null
        if (scale < MIN_ZOOM_SCALE_FOR_ROI) return null

        val fitScale = min(boxW / srcW.toFloat(), boxH / srcH.toFloat())
        val totalScale = fitScale * scale
        if (totalScale <= 0f) return null

        val halfSrcW = srcW * 0.5f
        val halfSrcH = srcH * 0.5f
        val halfBoxW = boxW * 0.5f
        val halfBoxH = boxH * 0.5f

        val rawLeft = halfSrcW + (0f - halfBoxW - offsetX) / totalScale
        val rawRight = halfSrcW + (boxW - halfBoxW - offsetX) / totalScale
        val rawTop = halfSrcH + (0f - halfBoxH - offsetY) / totalScale
        val rawBottom = halfSrcH + (boxH - halfBoxH - offsetY) / totalScale

        val visW = (rawRight - rawLeft).coerceAtLeast(1f)
        val visH = (rawBottom - rawTop).coerceAtLeast(1f)
        val effectiveMargin = if (visW * visH > 12_000_000f) min(marginFraction, 0.08f) else marginFraction
        val padX = visW * effectiveMargin
        val padY = visH * effectiveMargin

        val left = (floor((rawLeft - padX) / 16f).toInt() * 16).coerceIn(0, srcW - 1)
        val top = (floor((rawTop - padY) / 16f).toInt() * 16).coerceIn(0, srcH - 1)
        val right = (((rawRight + padX) / 16f).roundToInt() * 16).coerceIn(left + 1, srcW)
        val bottom = (((rawBottom + padY) / 16f).roundToInt() * 16).coerceIn(top + 1, srcH)

        val cropW = (right - left).coerceAtLeast(1)
        val cropH = (bottom - top).coerceAtLeast(1)
        if (cropW.toLong() * cropH.toLong() > maxRegionPixels) {
            return null
        }
        return JxlTileCropRegion(left = left, top = top, width = cropW, height = cropH)
    }

    fun isViewportCoveredBy(
        cached: JxlTileCropRegion,
        srcW: Int,
        srcH: Int,
        boxW: Float,
        boxH: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float
    ): Boolean {
        val tight = computeVisibleJxlCrop(
            srcW = srcW,
            srcH = srcH,
            boxW = boxW,
            boxH = boxH,
            scale = scale,
            offsetX = offsetX,
            offsetY = offsetY,
            marginFraction = 0f,
            maxRegionPixels = Long.MAX_VALUE
        ) ?: return false

        val cachedRight = cached.left + cached.width
        val cachedBottom = cached.top + cached.height
        val tightRight = tight.left + tight.width
        val tightBottom = tight.top + tight.height

        val spatiallyCovered =
            cached.left <= tight.left &&
                cached.top <= tight.top &&
                cachedRight >= tightRight &&
                cachedBottom >= tightBottom
        val areaRatio = (cached.width.toDouble() * cached.height.toDouble()) /
            (tight.width.toDouble() * tight.height.toDouble()).coerceAtLeast(1.0)
        return spatiallyCovered && areaRatio <= 2.4
    }

    fun computeStaticBaseRect(
        crop: JxlTileCropRegion,
        srcW: Int,
        srcH: Int,
        boxW: Float,
        boxH: Float
    ): JxlTileScreenRect {
        val fitScale = min(boxW / srcW.toFloat(), boxH / srcH.toFloat())
        val fittedW = srcW * fitScale
        val fittedH = srcH * fitScale
        val fitLeft = (boxW - fittedW) * 0.5f
        val fitTop = (boxH - fittedH) * 0.5f
        return JxlTileScreenRect(
            leftPx = fitLeft + crop.left * fitScale,
            topPx = fitTop + crop.top * fitScale,
            widthPx = crop.width * fitScale,
            heightPx = crop.height * fitScale
        )
    }

    fun computeTileScreenRect(
        crop: JxlTileCropRegion,
        srcW: Int,
        srcH: Int,
        boxW: Float,
        boxH: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float
    ): JxlTileScreenRect {
        val fitScale = min(boxW / srcW.toFloat(), boxH / srcH.toFloat())
        val totalScale = fitScale * scale
        val halfSrcW = srcW * 0.5f
        val halfSrcH = srcH * 0.5f
        val halfBoxW = boxW * 0.5f
        val halfBoxH = boxH * 0.5f

        val dstLeft = halfBoxW + offsetX + (crop.left - halfSrcW) * totalScale
        val dstTop = halfBoxH + offsetY + (crop.top - halfSrcH) * totalScale
        val dstWidth = crop.width * totalScale
        val dstHeight = crop.height * totalScale
        return JxlTileScreenRect(dstLeft, dstTop, dstWidth, dstHeight)
    }
}
