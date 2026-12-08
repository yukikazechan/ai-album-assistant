package com.example.albumassistant.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.ui.i18n.LocalAppStrings
import com.example.albumassistant.ui.navigation.BottomNavDestination
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 3.0.5 快捷场景动作：一键直达高频页面与浏览模式
 */
enum class QuickScenarioAction {
    PHOTOS_STREAM,
    FOLDERS_BROWSER,
    AI_ASSISTANT,
    PRIVACY_VAULT,
    QUICK_SEARCH,
    TASKS_HUB
}

private data class QuickScenarioTileSpec(
    val action: QuickScenarioAction,
    val icon: ImageVector,
    val labelZh: String,
    val labelEn: String,
    val subZh: String,
    val subEn: String
)

private val QUICK_SCENARIO_TILES: List<QuickScenarioTileSpec> = listOf(
    QuickScenarioTileSpec(
        action = QuickScenarioAction.PHOTOS_STREAM,
        icon = Icons.Default.PhotoLibrary,
        labelZh = "照片流",
        labelEn = "Photos",
        subZh = "时间轴 / 瀑布流",
        subEn = "Timeline stream"
    ),
    QuickScenarioTileSpec(
        action = QuickScenarioAction.FOLDERS_BROWSER,
        icon = Icons.Default.FolderOpen,
        labelZh = "文件夹",
        labelEn = "Folders",
        subZh = "目录 / 网盘浏览",
        subEn = "Local & AList"
    ),
    QuickScenarioTileSpec(
        action = QuickScenarioAction.AI_ASSISTANT,
        icon = Icons.Default.AutoAwesome,
        labelZh = "AI 助手",
        labelEn = "Assistant",
        subZh = "自然语言整理",
        subEn = "Smart organize"
    ),
    QuickScenarioTileSpec(
        action = QuickScenarioAction.PRIVACY_VAULT,
        icon = Icons.Default.Lock,
        labelZh = "隐私空间",
        labelEn = "Vault",
        subZh = "加密私密图库",
        subEn = "Locked media"
    ),
    QuickScenarioTileSpec(
        action = QuickScenarioAction.QUICK_SEARCH,
        icon = Icons.Default.Search,
        labelZh = "标签速搜",
        labelEn = "Search",
        subZh = "按标签与语义",
        subEn = "Tags & semantic"
    ),
    QuickScenarioTileSpec(
        action = QuickScenarioAction.TASKS_HUB,
        icon = Icons.Default.TaskAlt,
        labelZh = "分类任务",
        labelEn = "Tasks",
        subZh = "打标与云同步",
        subEn = "Queue & sync"
    )
)

/**
 * 3.0.5 四向物理手势悬浮胶囊快捷键栏
 *
 * - **左右滑**：0 延迟 1:1 跟随胶囊指示器 + 对数边缘阻尼 + 3D Y轴微倾 + 0.3x 环境光晕跨色渡越 + 速度继承欠阻尼弹簧切页
 * - **上滑**：弹性托举唤出「快捷场景面板」，6 枚高频场景卡片按 16ms 阶梯交错喷涌入场
 * - **下滑**：平滑折叠吸附为底部极简边缘胶囊（释放全屏视野，轻点/上滑弹回，左右轻滑仍可切页）
 * - **点击**：原位极速切页并附带微形变阻尼反馈
 */
@Composable
fun FloatingGestureShortcutBar(
    items: List<BottomNavDestination>,
    selectedIndex: Int,
    isCollapsed: Boolean,
    isScenarioDeckOpen: Boolean,
    onSelect: (BottomNavDestination, Boolean) -> Unit,
    onOpenScenarioDeck: () -> Unit,
    onCollapsedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()

    // 锁存系统导航栏高度：沉浸隐藏 systemBars 时防止底栏退场动画中途高度坍塌跳动
    val liveNavBottomPx = WindowInsets.navigationBars.getBottom(density)
    var stableNavBottomPx by remember { mutableIntStateOf(liveNavBottomPx) }
    if (liveNavBottomPx > 0) {
        stableNavBottomPx = liveNavBottomPx
    }
    val stableNavBottomDp = with(density) { stableNavBottomPx.toDp() }

    val colorScheme = MaterialTheme.colorScheme
    val tabAmbientColors = remember(colorScheme) {
        listOf(
            colorScheme.primary,
            colorScheme.tertiary,
            colorScheme.secondary,
            colorScheme.primary.copy(alpha = 0.82f)
        )
    }

    val safeSelectedIndex = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val currentSelectedIndex by rememberUpdatedState(safeSelectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnOpenDeck by rememberUpdatedState(onOpenScenarioDeck)
    val currentOnCollapsedChange by rememberUpdatedState(onCollapsedChange)
    val currentDeckOpen by rememberUpdatedState(isScenarioDeckOpen)

    if (isCollapsed) {
        CollapsedEdgeShortcutPill(
            currentDestination = items.getOrNull(safeSelectedIndex) ?: BottomNavDestination.Gallery,
            stableNavBottomDp = stableNavBottomDp,
            onExpand = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                currentOnCollapsedChange(false)
            },
            onSwipeStep = { delta ->
                val nextIdx = (currentSelectedIndex + delta).coerceIn(0, items.lastIndex)
                if (nextIdx != currentSelectedIndex) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnSelect(items[nextIdx], false)
                }
            },
            modifier = modifier
        )
        return
    }

    val pillIndexAnim = remember { Animatable(safeSelectedIndex.toFloat()) }
    val overScrollXAnim = remember { Animatable(0f) }
    val verticalOffsetAnim = remember { Animatable(0f) }
    val squashXAnim = remember { Animatable(1f) }
    val squashYAnim = remember { Animatable(1f) }

    var isHorizontalDragging by remember { mutableStateOf(false) }
    var isVerticalDragging by remember { mutableStateOf(false) }
    var verticalHintDirection by remember { mutableIntStateOf(0) } // -1 = up (deck), +1 = down (fold)
    var verticalHintArmed by remember { mutableStateOf(false) }

    // 外部点击或路由变更时，以欠阻尼弹簧同步指示器到目标槽位
    LaunchedEffect(safeSelectedIndex) {
        if (!isHorizontalDragging && abs(pillIndexAnim.value - safeSelectedIndex.toFloat()) > 0.001f) {
            pillIndexAnim.animateTo(
                targetValue = safeSelectedIndex.toFloat(),
                animationSpec = GestureMotionPhysics.horizontalSpring(visibilityThreshold = 0.002f)
            )
        }
    }

    val logCPx = with(density) { GestureMotionPhysics.LOG_RESISTANCE_C_DP.dp.toPx() }
    val logDPx = with(density) { GestureMotionPhysics.LOG_RESISTANCE_D_DP.dp.toPx() }
    val touchSlopPx = with(density) { 5.dp.toPx() }
    val upTriggerPx = with(density) { 38.dp.toPx() }
    val downTriggerPx = with(density) { 34.dp.toPx() }
    val horizontalFlingVelPx = with(density) { GestureMotionPhysics.HORIZONTAL_FLING_VELOCITY_DP_S.dp.toPx() }
    val verticalTriggerVelPx = with(density) { GestureMotionPhysics.VERTICAL_TRIGGER_VELOCITY_DP_S.dp.toPx() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = stableNavBottomDp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 纵向手势实时提示胶囊（仅上下拖拽期间瞬时浮现，释放后自动消隐）
        AnimatedVisibility(
            visible = isVerticalDragging && verticalHintDirection != 0,
            enter = fadeIn(tween(110)) + slideInVertically(tween(150)) { it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 2 }
        ) {
            val hintText = when {
                verticalHintDirection < 0 && verticalHintArmed ->
                    if (strings.isEnglish) "Release for Quick Scenarios" else "松手展开快捷场景"
                verticalHintDirection < 0 ->
                    if (strings.isEnglish) "Swipe up · Quick Scenarios" else "上滑展开快捷场景"
                verticalHintDirection > 0 && verticalHintArmed ->
                    if (strings.isEnglish) "Release to fold dock" else "松手收拢至边缘"
                else ->
                    if (strings.isEnglish) "Swipe down · Fold dock" else "下滑收拢底栏"
            }
            Surface(
                modifier = Modifier.padding(bottom = 8.dp),
                shape = CircleShape,
                color = if (verticalHintArmed) colorScheme.primaryContainer else colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    1.dp,
                    if (verticalHintArmed) colorScheme.primary.copy(alpha = 0.65f)
                    else colorScheme.outlineVariant.copy(alpha = 0.55f)
                ),
                shadowElevation = 4.dp
            ) {
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (verticalHintArmed) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (verticalHintArmed) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // 主悬浮胶囊体：所有位移、3D 微倾、挤压回弹、透明度衰减均在 graphicsLayer Draw 阶段求值（0 重组）
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val overX = overScrollXAnim.value
                    val vertY = verticalOffsetAnim.value
                    val liveIdx = pillIndexAnim.value
                    val dragDeltaFromActive = (liveIdx - safeSelectedIndex.toFloat()).coerceIn(-1.4f, 1.4f)

                    translationX = overX
                    translationY = vertY

                    // 空间景深 3D 微倾角：横滑绕 Y 轴偏转，纵滑绕 X 轴偏转
                    val tiltY = GestureMotionPhysics.horizontalRotationY(
                        normalizedOffset = (overX / (logCPx.coerceAtLeast(1f) * 2.2f)) + dragDeltaFromActive * 0.28f,
                        maxDeg = 7.5f
                    )
                    val tiltX = ((-vertY / (upTriggerPx * 1.4f)) * 8.5f).coerceIn(-8.5f, 8.5f)
                    rotationY = tiltY
                    rotationX = tiltX
                    cameraDistance = 12f * this.density

                    // 动量形变 Squash & Stretch + 下滑透明度轻微衰减
                    val overProgress = (abs(overX) / (logCPx * 1.8f)).coerceIn(0f, 1f)
                    scaleX = squashXAnim.value * (1f - overProgress * 0.015f)
                    scaleY = squashYAnim.value * (1f + overProgress * 0.015f)
                    alpha = if (vertY > 0f) {
                        (1f - (vertY / (downTriggerPx * 2.6f)).coerceIn(0f, 0.42f))
                    } else 1f
                },
            shape = RoundedCornerShape(26.dp),
            color = colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(
                width = 1.dp,
                color = colorScheme.outlineVariant.copy(alpha = 0.65f)
            )
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .drawBehind {
                        // Luminous 风格环境光晕与色彩平滑渡越（0.3x 视差差速 + 双色线性插值）
                        val tabCount = items.size.coerceAtLeast(1)
                        val liveIdx = pillIndexAnim.value.coerceIn(0f, (tabCount - 1).toFloat())
                        val ambientColor = GestureMotionPhysics.interpolateTabAccentColor(liveIdx, tabAmbientColors)
                        val centerRatio = (liveIdx + 0.5f) / tabCount.toFloat()
                        val parallaxCenterX = size.width * (0.5f + (centerRatio - 0.5f) * 0.68f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ambientColor.copy(alpha = 0.16f),
                                    Color.Transparent
                                ),
                                center = Offset(parallaxCenterX, size.height * 0.5f),
                                radius = size.width * 0.34f
                            ),
                            radius = size.width * 0.34f,
                            center = Offset(parallaxCenterX, size.height * 0.5f)
                        )
                    }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                val tabCount = items.size.coerceAtLeast(1)
                val tabWidthDp = maxWidth / tabCount
                val tabWidthPx = with(density) { tabWidthDp.toPx() }.coerceAtLeast(1f)
                val maxIndexF = (tabCount - 1).toFloat()

                // 顶缘极简手势提示微条（提示可上下左右滑动）
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 1.dp)
                        .width(22.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(colorScheme.onSurfaceVariant.copy(alpha = 0.22f))
                )

                // 单一 GPU 物理滑块指示器（graphicsLayer 阶段读取，切 Tab 与拖拽全程 0 重组）
                Box(
                    modifier = Modifier
                        .width(tabWidthDp)
                        .fillMaxHeight()
                        .graphicsLayer {
                            val clampedIdx = pillIndexAnim.value.coerceIn(0f, maxIndexF)
                            val overLeft = (0f - pillIndexAnim.value).coerceAtLeast(0f)
                            val overRight = (pillIndexAnim.value - maxIndexF).coerceAtLeast(0f)
                            val edgeStretch = (overLeft + overRight).coerceIn(0f, 0.35f)
                            translationX = clampedIdx * tabWidthPx
                            scaleX = (1f - edgeStretch * 0.16f) * squashXAnim.value
                            scaleY = (1f + edgeStretch * 0.08f) * squashYAnim.value
                        }
                        .clip(CircleShape)
                        .background(colorScheme.primaryContainer.copy(alpha = 0.90f))
                )

                // 统一四向指针手势识别层（0 延迟首帧响应 + ±25° 轴向锁 + VelocityTracker 速度继承）
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(items.size, tabWidthPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downPos = down.position
                                val velocityTracker = VelocityTracker()
                                velocityTracker.addPosition(down.uptimeMillis, downPos)

                                var totalDx = 0f
                                var totalDy = 0f
                                var lockedAxis = GestureMotionPhysics.LockedAxis.NONE
                                var startIndexF = pillIndexAnim.value
                                var lastHapticSlot = startIndexF.roundToInt().coerceIn(0, items.lastIndex)
                                var verticalHapticFired = false

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        if (!change.pressed) break
                                        if (change.positionChanged()) {
                                            val delta = change.positionChange()
                                            totalDx += delta.x
                                            totalDy += delta.y
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)

                                            if (lockedAxis == GestureMotionPhysics.LockedAxis.NONE) {
                                                lockedAxis = GestureMotionPhysics.resolveAxisLock(
                                                    totalDx = totalDx,
                                                    totalDy = totalDy,
                                                    slopPx = touchSlopPx
                                                )
                                                if (lockedAxis == GestureMotionPhysics.LockedAxis.HORIZONTAL) {
                                                    isHorizontalDragging = true
                                                    startIndexF = pillIndexAnim.value
                                                } else if (lockedAxis == GestureMotionPhysics.LockedAxis.VERTICAL) {
                                                    isVerticalDragging = true
                                                }
                                            }

                                            when (lockedAxis) {
                                                GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                                    change.consume()
                                                    val rawIdx = startIndexF + (totalDx / tabWidthPx)
                                                    val boundedIdx = rawIdx.coerceIn(0f, maxIndexF)
                                                    val overflowPx = when {
                                                        rawIdx < 0f -> rawIdx * tabWidthPx
                                                        rawIdx > maxIndexF -> (rawIdx - maxIndexF) * tabWidthPx
                                                        else -> 0f
                                                    }
                                                    val dampedOverX = GestureMotionPhysics.applyLogResistance(
                                                        deltaPx = overflowPx,
                                                        cPx = logCPx,
                                                        dPx = logDPx
                                                    )
                                                    val visualIdx = boundedIdx + (dampedOverX / tabWidthPx) * 0.25f

                                                    val slot = boundedIdx.roundToInt().coerceIn(0, items.lastIndex)
                                                    if (slot != lastHapticSlot) {
                                                        lastHapticSlot = slot
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    scope.launch {
                                                        pillIndexAnim.snapTo(visualIdx)
                                                        overScrollXAnim.snapTo(dampedOverX)
                                                    }
                                                }
                                                GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                                    change.consume()
                                                    // 上滑 1:1 托举，超阈值转对数橡胶阻尼；下滑平滑收拢
                                                    val dampedY = if (totalDy < 0f) {
                                                        val rawUp = -totalDy
                                                        val mapped = if (rawUp <= upTriggerPx) {
                                                            rawUp
                                                        } else {
                                                            upTriggerPx + GestureMotionPhysics.applyLogResistance(
                                                                deltaPx = rawUp - upTriggerPx,
                                                                cPx = logCPx * 0.7f,
                                                                dPx = logDPx
                                                            )
                                                        }
                                                        -mapped
                                                    } else {
                                                        val mapped = if (totalDy <= downTriggerPx) {
                                                            totalDy
                                                        } else {
                                                            downTriggerPx + GestureMotionPhysics.applyLogResistance(
                                                                deltaPx = totalDy - downTriggerPx,
                                                                cPx = logCPx * 0.65f,
                                                                dPx = logDPx
                                                            )
                                                        }
                                                        mapped
                                                    }
                                                    val dir = if (totalDy < 0f) -1 else 1
                                                    val armed = if (dir < 0) -totalDy >= upTriggerPx else totalDy >= downTriggerPx
                                                    verticalHintDirection = dir
                                                    verticalHintArmed = armed
                                                    if (armed && !verticalHapticFired) {
                                                        verticalHapticFired = true
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    } else if (!armed) {
                                                        verticalHapticFired = false
                                                    }
                                                    scope.launch {
                                                        verticalOffsetAnim.snapTo(dampedY)
                                                    }
                                                }
                                                GestureMotionPhysics.LockedAxis.NONE -> Unit
                                            }
                                        }
                                    }
                                } finally {
                                    val velocity = velocityTracker.calculateVelocity()
                                    when (lockedAxis) {
                                        GestureMotionPhysics.LockedAxis.NONE -> {
                                            // 点击：落位精准响应 + 欠阻尼微弹
                                            val tappedIdx = (downPos.x / tabWidthPx).toInt().coerceIn(0, items.lastIndex)
                                            val targetDest = items[tappedIdx]
                                            val alreadySelected = tappedIdx == currentSelectedIndex
                                            currentOnSelect(targetDest, alreadySelected)
                                            scope.launch {
                                                launch {
                                                    pillIndexAnim.animateTo(
                                                        targetValue = tappedIdx.toFloat(),
                                                        animationSpec = GestureMotionPhysics.horizontalSpring(0.002f)
                                                    )
                                                }
                                                triggerSquashImpulse(squashXAnim, squashYAnim, horizontal = true)
                                            }
                                        }
                                        GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                            isHorizontalDragging = false
                                            val releaseOffsetPx = (pillIndexAnim.value - startIndexF) * tabWidthPx
                                            val projectedPx = GestureMotionPhysics.computeProjectedDistance(
                                                releaseOffsetPx = releaseOffsetPx,
                                                velocityPxPerSec = velocity.x
                                            )
                                            val targetIdx = when {
                                                velocity.x > horizontalFlingVelPx ->
                                                    (startIndexF.roundToInt() + 1).coerceAtMost(items.lastIndex)
                                                velocity.x < -horizontalFlingVelPx ->
                                                    (startIndexF.roundToInt() - 1).coerceAtLeast(0)
                                                abs(projectedPx) >= tabWidthPx * 0.35f ->
                                                    (startIndexF + projectedPx / tabWidthPx)
                                                        .roundToInt()
                                                        .coerceIn(0, items.lastIndex)
                                                else ->
                                                    pillIndexAnim.value.roundToInt().coerceIn(0, items.lastIndex)
                                            }
                                            val hitEdge = (pillIndexAnim.value < 0f && targetIdx == 0) ||
                                                (pillIndexAnim.value > maxIndexF && targetIdx == items.lastIndex)
                                            val initialIndexVel = (velocity.x / tabWidthPx).coerceIn(-14f, 14f)

                                            if (targetIdx != currentSelectedIndex) {
                                                currentOnSelect(items[targetIdx], false)
                                            }
                                            scope.launch {
                                                launch {
                                                    pillIndexAnim.animateTo(
                                                        targetValue = targetIdx.toFloat(),
                                                        animationSpec = GestureMotionPhysics.horizontalSpring(0.002f),
                                                        initialVelocity = initialIndexVel
                                                    )
                                                }
                                                launch {
                                                    overScrollXAnim.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec = GestureMotionPhysics.horizontalSpring(0.5f),
                                                        initialVelocity = velocity.x * 0.25f
                                                    )
                                                }
                                                if (hitEdge || targetIdx != currentSelectedIndex) {
                                                    triggerSquashImpulse(squashXAnim, squashYAnim, horizontal = true)
                                                }
                                            }
                                        }
                                        GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                            isVerticalDragging = false
                                            val openDeck = (-totalDy >= upTriggerPx || velocity.y <= -verticalTriggerVelPx) && totalDy < 0f
                                            val foldDock = (totalDy >= downTriggerPx || velocity.y >= verticalTriggerVelPx) && totalDy > 0f
                                            verticalHintDirection = 0
                                            verticalHintArmed = false

                                            if (openDeck && !currentDeckOpen) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                currentOnOpenDeck()
                                            } else if (foldDock) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                currentOnCollapsedChange(true)
                                            }
                                            scope.launch {
                                                launch {
                                                    verticalOffsetAnim.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec = GestureMotionPhysics.verticalSpring(0.5f),
                                                        initialVelocity = velocity.y * 0.25f
                                                    )
                                                }
                                                triggerSquashImpulse(squashXAnim, squashYAnim, horizontal = false)
                                            }
                                        }
                                    }
                                }
                            }
                        },
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEachIndexed { idx, destination ->
                        val selected = idx == safeSelectedIndex
                        val tabLabel = when (destination) {
                            BottomNavDestination.Gallery -> strings.navGallery
                            BottomNavDestination.Search -> strings.navSearch
                            BottomNavDestination.Tasks -> strings.navTasks
                            BottomNavDestination.Settings -> strings.navSettings
                        }
                        val contentColor = if (selected) {
                            colorScheme.primary
                        } else {
                            colorScheme.onSurfaceVariant
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .semantics {
                                    this.role = Role.Tab
                                    this.selected = selected
                                    this.contentDescription = tabLabel
                                    onClick(label = tabLabel) {
                                        currentOnSelect(destination, selected)
                                        true
                                    }
                                }
                                .graphicsLayer {
                                    // 次要文字/图标 0.85x 视差缩放：胶囊经过当前槽位时微距放大 1.07x
                                    val proximity = (1f - abs(pillIndexAnim.value - idx.toFloat())).coerceIn(0f, 1f)
                                    val s = 1f + proximity * 0.06f
                                    scaleX = s
                                    scaleY = s
                                    translationX = overScrollXAnim.value * 0.15f
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                contentDescription = tabLabel,
                                tint = contentColor,
                                modifier = Modifier.size(21.dp)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = tabLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 动量挤压微形变：碰壁回弹或吸附到位瞬间的 ±2% 弹性生命力反馈
 */
private suspend fun triggerSquashImpulse(
    squashX: Animatable<Float, *>,
    squashY: Animatable<Float, *>,
    horizontal: Boolean
) = coroutineScope {
    val peakX = if (horizontal) 0.98f else 1.02f
    val peakY = if (horizontal) 1.02f else 0.98f
    squashX.snapTo(peakX)
    squashY.snapTo(peakY)
    val spec = GestureMotionPhysics.squashSpring()
    launch { squashX.animateTo(1f, spec) }
    launch { squashY.animateTo(1f, spec) }
}

/**
 * 下滑收拢后的底部边缘极简迷你胶囊：
 * - 轻点或上滑：弹簧还原完整四向底栏
 * - 左右轻滑：无需展开即可直接切相邻主页面
 */
@Composable
private fun CollapsedEdgeShortcutPill(
    currentDestination: BottomNavDestination,
    stableNavBottomDp: androidx.compose.ui.unit.Dp,
    onExpand: () -> Unit,
    onSwipeStep: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dragXAnim = remember { Animatable(0f) }
    val dragYAnim = remember { Animatable(0f) }
    val triggerPx = with(density) { 26.dp.toPx() }
    val slopPx = with(density) { 5.dp.toPx() }
    val logCPx = with(density) { 18.dp.toPx() }
    val logDPx = with(density) { 64.dp.toPx() }

    val label = when (currentDestination) {
        BottomNavDestination.Gallery -> strings.navGallery
        BottomNavDestination.Search -> strings.navSearch
        BottomNavDestination.Tasks -> strings.navTasks
        BottomNavDestination.Settings -> strings.navSettings
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = stableNavBottomDp + 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .graphicsLayer {
                    translationX = dragXAnim.value
                    translationY = dragYAnim.value
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var totalDx = 0f
                        var totalDy = 0f
                        var locked = GestureMotionPhysics.LockedAxis.NONE
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (change.positionChanged()) {
                                val d = change.positionChange()
                                totalDx += d.x
                                totalDy += d.y
                                if (locked == GestureMotionPhysics.LockedAxis.NONE) {
                                    locked = GestureMotionPhysics.resolveAxisLock(totalDx, totalDy, slopPx)
                                }
                                if (locked == GestureMotionPhysics.LockedAxis.HORIZONTAL) {
                                    change.consume()
                                    scope.launch {
                                        dragXAnim.snapTo(GestureMotionPhysics.applyLogResistance(totalDx, logCPx, logDPx))
                                    }
                                } else if (locked == GestureMotionPhysics.LockedAxis.VERTICAL && totalDy < 0f) {
                                    change.consume()
                                    scope.launch {
                                        dragYAnim.snapTo(GestureMotionPhysics.applyLogResistance(totalDy, logCPx, logDPx))
                                    }
                                }
                            }
                        }
                        when (locked) {
                            GestureMotionPhysics.LockedAxis.NONE -> onExpand()
                            GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                if (-totalDy >= triggerPx) onExpand()
                            }
                            GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                if (totalDx >= triggerPx) onSwipeStep(1)
                                else if (totalDx <= -triggerPx) onSwipeStep(-1)
                            }
                        }
                        scope.launch {
                            launch { dragXAnim.animateTo(0f, GestureMotionPhysics.horizontalSpring()) }
                            launch { dragYAnim.animateTo(0f, GestureMotionPhysics.verticalSpring()) }
                        }
                    }
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
            tonalElevation = 4.dp,
            shadowElevation = 4.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = if (strings.isEnglish) "Expand Navigation" else "展开导航栏",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * 上滑唤出的「快捷场景面板 (Quick Scenario Deck)」：
 * - 6 大使用场景卡片按 `Delay_i = i * 16ms` 交错阶梯喷涌入场（避免整块铁板死板上移）
 * - 支持直接下拉面板实时跟随 + 透明度衰减 + 速度继承关闭
 */
@Composable
fun QuickScenarioDeckOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    onSelectScenario: (QuickScenarioAction) -> Unit
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val liveNavBottomPx = WindowInsets.navigationBars.getBottom(density)
    var stableNavBottomPx by remember { mutableIntStateOf(liveNavBottomPx) }
    if (liveNavBottomPx > 0) stableNavBottomPx = liveNavBottomPx
    val stableNavBottomDp = with(density) { stableNavBottomPx.toDp() }

    val sheetDragY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 56.dp.toPx() }
    val dismissVelPx = with(density) { GestureMotionPhysics.VERTICAL_TRIGGER_VELOCITY_DP_S.dp.toPx() }
    val viewportEstPx = with(density) { 360.dp.toPx() }
    val logCPx = with(density) { 18.dp.toPx() }
    val logDPx = with(density) { 72.dp.toPx() }

    LaunchedEffect(visible) {
        if (visible) {
            sheetDragY.snapTo(0f)
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(170)),
        exit = fadeOut(tween(150))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = GestureMotionPhysics.pullDownBackdropAlpha(sheetDragY.value, viewportEstPx)
                }
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.34f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = stableNavBottomDp + 84.dp)
                    .padding(horizontal = 16.dp)
                    .graphicsLayer {
                        val dy = sheetDragY.value
                        translationY = dy
                        val scale = GestureMotionPhysics.pullDownScale(dy, viewportEstPx, minScale = 0.92f)
                        scaleX = scale
                        scaleY = scale
                        rotationX = ((-dy / viewportEstPx) * 8f).coerceIn(-8f, 8f)
                        cameraDistance = 12f * this.density
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var totalDy = 0f
                            var dragging = false
                            val slop = 6.dp.toPx()
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.positionChanged()) {
                                    val delta = change.positionChange()
                                    totalDy += delta.y
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    if (!dragging && abs(totalDy) > slop) dragging = true
                                    if (dragging) {
                                        change.consume()
                                        val mapped = if (totalDy >= 0f) {
                                            totalDy
                                        } else {
                                            GestureMotionPhysics.applyLogResistance(totalDy, logCPx, logDPx)
                                        }
                                        scope.launch { sheetDragY.snapTo(mapped) }
                                    }
                                }
                            }
                            if (dragging) {
                                val vel = tracker.calculateVelocity()
                                if (totalDy >= dismissThresholdPx || vel.y >= dismissVelPx) {
                                    onDismiss()
                                } else {
                                    scope.launch {
                                        sheetDragY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = GestureMotionPhysics.verticalSpring(),
                                            initialVelocity = vel.y * 0.25f
                                        )
                                    }
                                }
                            }
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 8.dp,
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 顶部拖拽把手与标题
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.30f))
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (strings.isEnglish) "Quick Scenarios" else "快捷场景切换",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (strings.isEnglish) "Swipe down to close" else "下滑收起",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // 2 行 × 3 列快捷场景卡片：按 Delay_i = i * 16ms 交错阶梯浮现
                    val rows = remember { QUICK_SCENARIO_TILES.chunked(3) }
                    rows.forEachIndexed { rowIdx, rowTiles ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowTiles.forEachIndexed { colIdx, tile ->
                                val staggerIndex = rowIdx * 3 + colIdx
                                StaggeredScenarioCard(
                                    spec = tile,
                                    staggerIndex = staggerIndex,
                                    isEnglish = strings.isEnglish,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectScenario(tile.action)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StaggeredScenarioCard(
    spec: QuickScenarioTileSpec,
    staggerIndex: Int,
    isEnglish: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val progress = remember { Animatable(0f) }
    val enterOffsetPx = with(LocalDensity.current) { 22.dp.toPx() }

    LaunchedEffect(Unit) {
        delay((staggerIndex * GestureMotionPhysics.STAGGER_STEP_MS).toLong())
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = GestureMotionPhysics.VERTICAL_DAMPING_RATIO,
                stiffness = GestureMotionPhysics.VERTICAL_STIFFNESS
            )
        )
    }

    Surface(
        onClick = onClick,
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p.coerceIn(0f, 1f)
            translationY = (1f - p) * enterOffsetPx
            val s = 0.93f + 0.07f * p
            scaleX = s
            scaleY = s
        },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = if (isEnglish) spec.labelEn else spec.labelZh,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = if (isEnglish) spec.labelEn else spec.labelZh,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isEnglish) spec.subEn else spec.subZh,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
