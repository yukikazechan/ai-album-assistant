package com.example.albumassistant.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.albumassistant.ui.i18n.LocalAppStrings
import com.example.albumassistant.ui.navigation.BottomNavDestination
import com.example.albumassistant.ui.theme.LocalIsDarkCanvas
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 场景感知快捷动作：根据当前所在主页面（相册 / 搜索 / 任务 / 设置）展示并执行对应功能
 */
enum class QuickScenarioAction {
    // 相册页专属
    GALLERY_PHOTOS_STREAM,
    GALLERY_FOLDERS_VIEW,
    GALLERY_REFRESH,
    GALLERY_OPEN_MENU,

    // 搜索页专属
    SEARCH_OPEN_BAR,
    SEARCH_SHUFFLE,
    SEARCH_ALL_TAGS,
    SEARCH_TOGGLE_ALIST,
    SEARCH_TOGGLE_NSFW,

    // 全局与页面跳转
    OPEN_AI_ASSISTANT,
    OPEN_PRIVACY_VAULT,
    GOTO_GALLERY,
    GOTO_SEARCH,

    // 设置与任务直达分区
    SETTINGS_SOURCE,
    SETTINGS_AI_CLOUD,
    SETTINGS_AI_TWO_STAGE,
    SETTINGS_MODEL_STORE,
    SETTINGS_STORAGE
}

private data class QuickScenarioTileSpec(
    val action: QuickScenarioAction,
    val icon: ImageVector,
    val labelZh: String,
    val labelEn: String,
    val subZh: String,
    val subEn: String,
    val isPrimaryTone: Boolean = false
)

private fun quickTilesForTab(tabIndex: Int): List<QuickScenarioTileSpec> = when (tabIndex) {
    // 0: 相册专属功能
    0 -> listOf(
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GALLERY_PHOTOS_STREAM,
            icon = Icons.Default.PhotoLibrary,
            labelZh = "照片流",
            labelEn = "Photos",
            subZh = "原目录切时间轴",
            subEn = "Stay in folder",
            isPrimaryTone = true
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GALLERY_FOLDERS_VIEW,
            icon = Icons.Default.FolderOpen,
            labelZh = "文件夹",
            labelEn = "Folders",
            subZh = "原目录切宫格",
            subEn = "Folder grid",
            isPrimaryTone = true
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GALLERY_REFRESH,
            icon = Icons.Default.Refresh,
            labelZh = "刷新目录",
            labelEn = "Refresh",
            subZh = "重新扫描当前页",
            subEn = "Rescan view"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GALLERY_OPEN_MENU,
            icon = Icons.Default.Tune,
            labelZh = "视图与排序",
            labelEn = "View & Sort",
            subZh = "列数 / 排序面板",
            subEn = "Layout options"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.OPEN_PRIVACY_VAULT,
            icon = Icons.Default.Lock,
            labelZh = "隐私空间",
            labelEn = "Vault",
            subZh = "加密私密图库",
            subEn = "Locked media"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.OPEN_AI_ASSISTANT,
            icon = Icons.Default.AutoAwesome,
            labelZh = "AI 助手",
            labelEn = "Assistant",
            subZh = "自然语言整理",
            subEn = "Smart organize"
        )
    )

    // 1: 搜索专属功能
    1 -> listOf(
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SEARCH_OPEN_BAR,
            icon = Icons.Default.Search,
            labelZh = "关键词搜索",
            labelEn = "Search Bar",
            subZh = "展开输入与筛选",
            subEn = "Type & filter",
            isPrimaryTone = true
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SEARCH_SHUFFLE,
            icon = Icons.Default.Shuffle,
            labelZh = "换一批画报",
            labelEn = "Shuffle",
            subZh = "随机漫游推荐",
            subEn = "Fresh picks",
            isPrimaryTone = true
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SEARCH_ALL_TAGS,
            icon = Icons.AutoMirrored.Filled.Label,
            labelZh = "全部标签",
            labelEn = "All Tags",
            subZh = "按 AI 标签速筛",
            subEn = "Browse tags"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SEARCH_TOGGLE_ALIST,
            icon = Icons.Default.CloudSync,
            labelZh = "切换图源",
            labelEn = "Local / Cloud",
            subZh = "本机 ↔ 含 AList",
            subEn = "Toggle AList"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SEARCH_TOGGLE_NSFW,
            icon = Icons.Default.Visibility,
            labelZh = "敏感显示",
            labelEn = "NSFW Blur",
            subZh = "一键切模糊防护",
            subEn = "Toggle filter"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.OPEN_AI_ASSISTANT,
            icon = Icons.Default.AutoAwesome,
            labelZh = "AI 语义找图",
            labelEn = "AI Find",
            subZh = "对话式检索图库",
            subEn = "Ask assistant"
        )
    )

    // 2: 任务专属功能
    2 -> listOf(
        QuickScenarioTileSpec(
            action = QuickScenarioAction.OPEN_AI_ASSISTANT,
            icon = Icons.Default.AutoAwesome,
            labelZh = "AI 整理计划",
            labelEn = "AI Planner",
            subZh = "对话批量归档",
            subEn = "Batch organize",
            isPrimaryTone = true
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_STORAGE,
            icon = Icons.Default.CloudSync,
            labelZh = "云同步配置",
            labelEn = "Cloud Sync",
            subZh = "AList 自动备份",
            subEn = "AList policy",
            isPrimaryTone = true
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_AI_CLOUD,
            icon = Icons.Default.Hub,
            labelZh = "云端模型",
            labelEn = "Cloud AI",
            subZh = "接口与并发策略",
            subEn = "API profiles"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_MODEL_STORE,
            icon = Icons.Default.Download,
            labelZh = "离线模型库",
            labelEn = "Model Store",
            subZh = "ONNX / MNN 权重",
            subEn = "Local weights"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GOTO_GALLERY,
            icon = Icons.Default.Collections,
            labelZh = "回到相册",
            labelEn = "Gallery",
            subZh = "查看识别成果",
            subEn = "Browse albums"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GOTO_SEARCH,
            icon = Icons.Default.Search,
            labelZh = "标签检视",
            labelEn = "Search",
            subZh = "按结果快速复查",
            subEn = "Verify tags"
        )
    )

    // 3: 设置专属功能
    else -> listOf(
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_SOURCE,
            icon = Icons.Default.FolderOpen,
            labelZh = "图源与网盘",
            labelEn = "Sources",
            subZh = "本地目录与 AList",
            subEn = "Local & AList",
            isPrimaryTone = true
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_AI_CLOUD,
            icon = Icons.Default.Hub,
            labelZh = "云端 AI",
            labelEn = "Cloud AI",
            subZh = "大模型配置组",
            subEn = "LLM endpoints",
            isPrimaryTone = true
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_AI_TWO_STAGE,
            icon = Icons.Default.Memory,
            labelZh = "两步分流",
            labelEn = "Two-Stage",
            subZh = "极速决策与混跑",
            subEn = "Hybrid routing"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_MODEL_STORE,
            icon = Icons.Default.Download,
            labelZh = "模型商店",
            labelEn = "Models",
            subZh = "端侧视觉下载",
            subEn = "ONNX & MNN"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_STORAGE,
            icon = Icons.Default.Storage,
            labelZh = "存储与备份",
            labelEn = "Storage",
            subZh = "体检与脱敏导出",
            subEn = "Backup & trim"
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.OPEN_PRIVACY_VAULT,
            icon = Icons.Default.Lock,
            labelZh = "隐私空间",
            labelEn = "Vault",
            subZh = "进入加密图库",
            subEn = "Locked media"
        )
    )
}

/**
 * 3.0.7 主题纯色四向手势悬浮胶囊底栏（1:1 实时跟手驱动主页面 HorizontalPager 与快捷面板）
 *
 * - 色彩严格遵循当前 `MaterialTheme.colorScheme` 主题色板，零硬编码杂色渐变；
 * - **左右滑**：同步 1:1 实时驱动主页面 `HorizontalPager` 过渡，松手按速度平滑定格；
 * - **上滑**：1:1 实时托举展开当前页面专属「场景快捷面板」（零松手跳变延迟）；
 * - **下滑**：轻快收拢为底部贴边迷你药丸，支持点按/上滑还原、左右滑直接切页。
 */
@Composable
fun FloatingGestureShortcutBar(
    items: List<BottomNavDestination>,
    selectedIndex: Int,
    continuousPageProvider: () -> Float,
    isCollapsed: Boolean,
    deckRevealProvider: () -> Float,
    onSelect: (BottomNavDestination, Boolean) -> Unit,
    onHorizontalScrubStart: () -> Unit,
    onHorizontalScrubPagesDelta: (Float) -> Unit,
    onHorizontalScrubEnd: (deltaPages: Float, velocityPagesPerSec: Float) -> Unit,
    onDeckScrubStart: () -> Unit,
    onDeckScrubProgress: (Float) -> Unit,
    onDeckScrubEnd: (shouldOpen: Boolean, velocityNorm: Float) -> Unit,
    onCollapsedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme

    val liveNavBottomPx = WindowInsets.navigationBars.getBottom(density)
    var stableNavBottomPx by remember { mutableIntStateOf(liveNavBottomPx) }
    if (liveNavBottomPx > 0) {
        stableNavBottomPx = liveNavBottomPx
    }
    val stableNavBottomDp = with(density) { stableNavBottomPx.toDp() }

    val safeSelectedIndex = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val currentSelectedIndex by rememberUpdatedState(safeSelectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnCollapsedChange by rememberUpdatedState(onCollapsedChange)
    val currentOnHorizStart by rememberUpdatedState(onHorizontalScrubStart)
    val currentOnHorizDelta by rememberUpdatedState(onHorizontalScrubPagesDelta)
    val currentOnHorizEnd by rememberUpdatedState(onHorizontalScrubEnd)
    val currentOnDeckStart by rememberUpdatedState(onDeckScrubStart)
    val currentOnDeckProgress by rememberUpdatedState(onDeckScrubProgress)
    val currentOnDeckEnd by rememberUpdatedState(onDeckScrubEnd)

    if (isCollapsed) {
        CollapsedEdgeShortcutPill(
            currentDestination = items.getOrNull(safeSelectedIndex) ?: BottomNavDestination.Gallery,
            stableNavBottomDp = stableNavBottomDp,
            onExpand = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                currentOnCollapsedChange(false)
            },
            onHorizontalScrubStart = currentOnHorizStart,
            onHorizontalScrubPagesDelta = currentOnHorizDelta,
            onHorizontalScrubEnd = currentOnHorizEnd,
            onDeckScrubStart = currentOnDeckStart,
            onDeckScrubProgress = currentOnDeckProgress,
            onDeckScrubEnd = currentOnDeckEnd,
            modifier = modifier
        )
        return
    }

    val foldOffsetAnim = remember { Animatable(0f) }
    var isDraggingFoldDown by remember { mutableStateOf(false) }
    var liveFoldDownY by remember { mutableFloatStateOf(0f) }

    val slopPx = with(density) { 4.dp.toPx() }
    val deckFullDragPx = with(density) { 170.dp.toPx() }
    val downFoldTriggerPx = with(density) { 28.dp.toPx() }
    val vertFlingVelPx = with(density) { 360.dp.toPx() }
    val logCPx = with(density) { 20.dp.toPx() }
    val logDPx = with(density) { 72.dp.toPx() }

    val tabLabels = remember(strings) {
        listOf(strings.navGallery, strings.navSearch, strings.navTasks, strings.navSettings)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = stableNavBottomDp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val foldY = if (isDraggingFoldDown) liveFoldDownY else foldOffsetAnim.value
                    translationY = foldY
                    alpha = if (foldY > 0f) {
                        (1f - (foldY / (downFoldTriggerPx * 2.2f)).coerceIn(0f, 0.45f))
                    } else 1f
                },
            shape = RoundedCornerShape(26.dp),
            color = colorScheme.surfaceContainerLow,
            tonalElevation = 3.dp,
            shadowElevation = 4.dp,
            border = BorderStroke(
                width = 0.85.dp,
                color = colorScheme.outlineVariant.copy(alpha = 0.55f)
            )
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(horizontal = 5.dp, vertical = 5.dp)
            ) {
                val tabCount = items.size.coerceAtLeast(1)
                val tabWidthDp = maxWidth / tabCount
                val tabWidthPx = with(density) { tabWidthDp.toPx() }.coerceAtLeast(1f)
                val maxIndexF = (tabCount - 1).toFloat()

                // 顶部极简拖拽微条（主题中性灰）
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 1.dp)
                        .width(22.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(colorScheme.onSurfaceVariant.copy(alpha = 0.22f))
                )

                // 单一 GPU 物理胶囊指示器：直接跟随主页面 continuousPage，120Hz 零延迟零重组
                Box(
                    modifier = Modifier
                        .width(tabWidthDp)
                        .fillMaxHeight()
                        .graphicsLayer {
                            val clampedIdx = continuousPageProvider().coerceIn(0f, maxIndexF)
                            translationX = clampedIdx * tabWidthPx
                        }
                        .clip(CircleShape)
                        .background(colorScheme.primaryContainer)
                )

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
                                var verticalMode = 0 // 0=none, -1=up(deck), 1=down(fold)
                                var deckBaseProgress = deckRevealProvider()
                                var lastFoldY = 0f
                                var lastHapticSlot = currentSelectedIndex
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
                                                    slopPx = slopPx
                                                )
                                                if (lockedAxis == GestureMotionPhysics.LockedAxis.HORIZONTAL) {
                                                    currentOnHorizStart()
                                                    // 补偿首帧跨越 slop 的位移，保证绝对跟手无跳动
                                                    currentOnHorizDelta(totalDx / tabWidthPx)
                                                } else if (lockedAxis == GestureMotionPhysics.LockedAxis.VERTICAL) {
                                                    deckBaseProgress = deckRevealProvider()
                                                    verticalMode = if (totalDy < 0f || deckBaseProgress > 0.05f) -1 else 1
                                                    if (verticalMode == -1) {
                                                        currentOnDeckStart()
                                                    } else {
                                                        liveFoldDownY = 0f
                                                        isDraggingFoldDown = true
                                                    }
                                                }
                                            } else {
                                                when (lockedAxis) {
                                                    GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                                        change.consume()
                                                        // 手指在底栏向右滑 1 个 Tab 宽 -> 主页向前过渡 1 页，1:1 实时联动
                                                        currentOnHorizDelta(delta.x / tabWidthPx)
                                                        val slot = continuousPageProvider().roundToInt().coerceIn(0, items.lastIndex)
                                                        if (slot != lastHapticSlot) {
                                                            lastHapticSlot = slot
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                    }
                                                    GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                                        change.consume()
                                                        if (verticalMode == -1) {
                                                            val nextProgress = (deckBaseProgress + (-totalDy / deckFullDragPx)).coerceIn(0f, 1.04f)
                                                            currentOnDeckProgress(nextProgress)
                                                            val crossed = nextProgress >= 0.28f
                                                            if (crossed && !verticalHapticFired) {
                                                                verticalHapticFired = true
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            } else if (!crossed) {
                                                                verticalHapticFired = false
                                                            }
                                                        } else {
                                                            val mappedDown = if (totalDy <= downFoldTriggerPx) {
                                                                totalDy.coerceAtLeast(0f)
                                                            } else {
                                                                downFoldTriggerPx + GestureMotionPhysics.applyLogResistance(
                                                                    deltaPx = totalDy - downFoldTriggerPx,
                                                                    cPx = logCPx,
                                                                    dPx = logDPx
                                                                )
                                                            }
                                                            lastFoldY = mappedDown
                                                            liveFoldDownY = mappedDown
                                                            val armed = totalDy >= downFoldTriggerPx
                                                            if (armed && !verticalHapticFired) {
                                                                verticalHapticFired = true
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            } else if (!armed) {
                                                                verticalHapticFired = false
                                                            }
                                                        }
                                                    }
                                                    GestureMotionPhysics.LockedAxis.NONE -> Unit
                                                }
                                            }
                                        }
                                    }
                                } finally {
                                    val velocity = velocityTracker.calculateVelocity()
                                    when (lockedAxis) {
                                        GestureMotionPhysics.LockedAxis.NONE -> {
                                            val tappedIdx = (downPos.x / tabWidthPx).toInt().coerceIn(0, items.lastIndex)
                                            val targetDest = items[tappedIdx]
                                            val alreadySelected = tappedIdx == currentSelectedIndex
                                            currentOnSelect(targetDest, alreadySelected)
                                        }
                                        GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                            currentOnHorizEnd(
                                                totalDx / tabWidthPx,
                                                velocity.x / tabWidthPx
                                            )
                                        }
                                        GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                            if (verticalMode == -1) {
                                                val progressNow = (deckBaseProgress + (-totalDy / deckFullDragPx)).coerceIn(0f, 1f)
                                                val shouldOpen = when {
                                                    velocity.y <= -vertFlingVelPx -> true
                                                    velocity.y >= vertFlingVelPx -> false
                                                    else -> progressNow >= 0.28f
                                                }
                                                currentOnDeckEnd(shouldOpen, -velocity.y / deckFullDragPx)
                                            } else {
                                                val shouldFold = totalDy >= downFoldTriggerPx || velocity.y >= vertFlingVelPx
                                                val snapY = lastFoldY
                                                isDraggingFoldDown = false
                                                if (shouldFold) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    currentOnCollapsedChange(true)
                                                    scope.launch { foldOffsetAnim.snapTo(0f) }
                                                } else {
                                                    scope.launch {
                                                        foldOffsetAnim.snapTo(snapY)
                                                        foldOffsetAnim.animateTo(
                                                            targetValue = 0f,
                                                            animationSpec = spring(dampingRatio = 0.88f, stiffness = 540f),
                                                            initialVelocity = velocity.y * 0.25f
                                                        )
                                                    }
                                                }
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
                        val tabLabel = tabLabels.getOrElse(idx) { destination.label }
                        val contentColor = if (selected) {
                            colorScheme.onPrimaryContainer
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
                                    val proximity = (1f - abs(continuousPageProvider() - idx.toFloat())).coerceIn(0f, 1f)
                                    val s = 1f + proximity * 0.04f
                                    scaleX = s
                                    scaleY = s
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                contentDescription = tabLabel,
                                tint = contentColor,
                                modifier = Modifier.size(20.dp)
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
 * 下滑折叠后的底部边缘极简迷你胶囊：
 * - 轻点 / 轻上滑：立即还原完整底栏（大幅上滑直接拉出场景快捷面板）；
 * - 左右滑：1:1 实时驱动主页面 `HorizontalPager` 过渡。
 */
@Composable
private fun CollapsedEdgeShortcutPill(
    currentDestination: BottomNavDestination,
    stableNavBottomDp: Dp,
    onExpand: () -> Unit,
    onHorizontalScrubStart: () -> Unit,
    onHorizontalScrubPagesDelta: (Float) -> Unit,
    onHorizontalScrubEnd: (deltaPages: Float, velocityPagesPerSec: Float) -> Unit,
    onDeckScrubStart: () -> Unit,
    onDeckScrubProgress: (Float) -> Unit,
    onDeckScrubEnd: (shouldOpen: Boolean, velocityNorm: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    val dragYAnim = remember { Animatable(0f) }
    var isDraggingY by remember { mutableStateOf(false) }
    var liveY by remember { mutableFloatStateOf(0f) }

    val slopPx = with(density) { 4.dp.toPx() }
    val restoreUpPx = with(density) { 26.dp.toPx() }
    val openDeckUpPx = with(density) { 88.dp.toPx() }
    val pageSwipeSpanPx = with(density) { 120.dp.toPx() }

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
                    translationY = if (isDraggingY) liveY else dragYAnim.value
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var totalDx = 0f
                        var totalDy = 0f
                        var locked = GestureMotionPhysics.LockedAxis.NONE
                        var startedDeckPull = false
                        liveY = 0f

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.positionChanged()) {
                                    val d = change.positionChange()
                                    totalDx += d.x
                                    totalDy += d.y
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    if (locked == GestureMotionPhysics.LockedAxis.NONE) {
                                        locked = GestureMotionPhysics.resolveAxisLock(totalDx, totalDy, slopPx)
                                        if (locked == GestureMotionPhysics.LockedAxis.HORIZONTAL) {
                                            onHorizontalScrubStart()
                                            onHorizontalScrubPagesDelta(totalDx / pageSwipeSpanPx)
                                        } else if (locked == GestureMotionPhysics.LockedAxis.VERTICAL) {
                                            isDraggingY = true
                                        }
                                    } else if (locked == GestureMotionPhysics.LockedAxis.HORIZONTAL) {
                                        change.consume()
                                        onHorizontalScrubPagesDelta(d.x / pageSwipeSpanPx)
                                    } else if (locked == GestureMotionPhysics.LockedAxis.VERTICAL && totalDy < 0f) {
                                        change.consume()
                                        val rawUp = -totalDy
                                        liveY = (-rawUp * 0.4f).coerceAtLeast(-28.dp.toPx())
                                        if (rawUp > restoreUpPx) {
                                            if (!startedDeckPull) {
                                                startedDeckPull = true
                                                onDeckScrubStart()
                                            }
                                            val p = ((rawUp - restoreUpPx) / (openDeckUpPx * 1.4f)).coerceIn(0f, 1f)
                                            onDeckScrubProgress(p)
                                        }
                                    }
                                }
                            }
                        } finally {
                            val vel = tracker.calculateVelocity()
                            val snapY = liveY
                            isDraggingY = false
                            when (locked) {
                                GestureMotionPhysics.LockedAxis.NONE -> onExpand()
                                GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                    onHorizontalScrubEnd(totalDx / pageSwipeSpanPx, vel.x / pageSwipeSpanPx)
                                }
                                GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                    if (startedDeckPull) {
                                        val rawUp = -totalDy
                                        val openDeck = rawUp >= openDeckUpPx || vel.y <= -480.dp.toPx()
                                        if (openDeck) {
                                            onExpand()
                                            onDeckScrubEnd(true, -vel.y / (openDeckUpPx * 1.4f))
                                        } else {
                                            onDeckScrubEnd(false, 0f)
                                            if (rawUp >= restoreUpPx) onExpand()
                                        }
                                    } else if (-totalDy >= restoreUpPx || vel.y <= -320.dp.toPx()) {
                                        onExpand()
                                    }
                                }
                            }
                            scope.launch {
                                dragYAnim.snapTo(snapY)
                                dragYAnim.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = 540f))
                            }
                        }
                    }
                },
            shape = CircleShape,
            color = colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            tonalElevation = 3.dp,
            shadowElevation = 4.dp,
            border = BorderStroke(0.85.dp, colorScheme.outlineVariant.copy(alpha = 0.55f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = if (strings.isEnglish) "Expand Navigation" else "展开导航栏",
                    tint = colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * 3.0.7 主题纯色「场景感知快捷面板 (Context-Aware Quick Scenario Deck)」：
 * - 100% 遵循当前应用主题色板（`surfaceContainerLow` / `surfaceContainerHigh` / `primaryContainer`），绝无冲突杂色渐变；
 * - 1:1 实时跟手展开/下滑关闭（`revealProgressProvider: 0f..1f`），无生硬跳入；
 * - 面板内左右滑动与顶部指示条、背后主页面 `HorizontalPager`、底栏指示器四方 1:1 同步过渡！
 */
@Composable
fun QuickScenarioDeckOverlay(
    isVisible: Boolean,
    revealProgressProvider: () -> Float,
    activeTabIndex: Int,
    continuousPageProvider: () -> Float,
    onSwitchTab: (Int) -> Unit,
    onHorizontalScrubStart: () -> Unit,
    onHorizontalScrubPagesDelta: (Float) -> Unit,
    onHorizontalScrubEnd: (deltaPages: Float, velocityPagesPerSec: Float) -> Unit,
    onDeckScrubStart: () -> Unit,
    onDeckScrubProgress: (Float) -> Unit,
    onDeckScrubEnd: (shouldOpen: Boolean, velocityNorm: Float) -> Unit,
    onDismiss: () -> Unit,
    onSelectScenario: (QuickScenarioAction) -> Unit
) {
    if (!isVisible) return

    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val isDarkCanvas = LocalIsDarkCanvas.current
    val colorScheme = MaterialTheme.colorScheme

    val liveNavBottomPx = WindowInsets.navigationBars.getBottom(density)
    var stableNavBottomPx by remember { mutableIntStateOf(liveNavBottomPx) }
    if (liveNavBottomPx > 0) stableNavBottomPx = liveNavBottomPx
    val stableNavBottomDp = with(density) { stableNavBottomPx.toDp() }

    val safeTab = activeTabIndex.coerceIn(0, 3)
    val currentOnHorizStart by rememberUpdatedState(onHorizontalScrubStart)
    val currentOnHorizDelta by rememberUpdatedState(onHorizontalScrubPagesDelta)
    val currentOnHorizEnd by rememberUpdatedState(onHorizontalScrubEnd)
    val currentOnDeckStart by rememberUpdatedState(onDeckScrubStart)
    val currentOnDeckProgress by rememberUpdatedState(onDeckScrubProgress)
    val currentOnDeckEnd by rememberUpdatedState(onDeckScrubEnd)

    val tabLabels = remember(strings) {
        listOf(strings.navGallery, strings.navSearch, strings.navTasks, strings.navSettings)
    }
    val allTabRows = remember {
        (0..3).map { tabIdx -> quickTilesForTab(tabIdx).chunked(3) }
    }

    val slideDistancePx = with(density) { 280.dp.toPx() }
    val dismissDragSpanPx = with(density) { 180.dp.toPx() }
    val slopPx = with(density) { 5.dp.toPx() }
    val dismissVelPx = with(density) { 360.dp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = revealProgressProvider().coerceIn(0f, 1f)
            }
            .background(colorScheme.scrim.copy(alpha = if (isDarkCanvas) 0.46f else 0.28f))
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
                .padding(bottom = stableNavBottomDp + 82.dp)
                .padding(horizontal = 14.dp)
                .graphicsLayer {
                    val p = revealProgressProvider().coerceIn(0f, 1.04f)
                    val clampedP = p.coerceIn(0f, 1f)
                    translationY = (1f - clampedP) * slideDistancePx - ((p - 1f).coerceAtLeast(0f) * 28f)
                    val s = 0.94f + 0.06f * clampedP
                    scaleX = s
                    scaleY = s
                    alpha = (clampedP * 1.45f).coerceIn(0f, 1f)
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var totalDx = 0f
                        var totalDy = 0f
                        var locked = GestureMotionPhysics.LockedAxis.NONE
                        var deckStartProgress = 1f
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.positionChanged()) {
                                    val delta = change.positionChange()
                                    totalDx += delta.x
                                    totalDy += delta.y
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    if (locked == GestureMotionPhysics.LockedAxis.NONE) {
                                        locked = GestureMotionPhysics.resolveAxisLock(totalDx, totalDy, slopPx)
                                        if (locked == GestureMotionPhysics.LockedAxis.HORIZONTAL) {
                                            currentOnHorizStart()
                                            // 面板内遵循自然页面手势：手指向左拖（dx < 0）进入下一页（deltaPages > 0）
                                            currentOnHorizDelta(-totalDx / widthPx)
                                        } else if (locked == GestureMotionPhysics.LockedAxis.VERTICAL) {
                                            deckStartProgress = revealProgressProvider().coerceIn(0f, 1f)
                                            currentOnDeckStart()
                                        }
                                    } else {
                                        when (locked) {
                                            GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                                change.consume()
                                                currentOnHorizDelta(-delta.x / widthPx)
                                            }
                                            GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                                change.consume()
                                                val nextP = (deckStartProgress - totalDy / dismissDragSpanPx).coerceIn(0f, 1.04f)
                                                currentOnDeckProgress(nextP)
                                            }
                                            GestureMotionPhysics.LockedAxis.NONE -> Unit
                                        }
                                    }
                                }
                            }
                        } finally {
                            val vel = tracker.calculateVelocity()
                            when (locked) {
                                GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                    currentOnHorizEnd(-totalDx / widthPx, -vel.x / widthPx)
                                }
                                GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                    val progressNow = (deckStartProgress - totalDy / dismissDragSpanPx).coerceIn(0f, 1f)
                                    val stayOpen = when {
                                        vel.y >= dismissVelPx -> false
                                        vel.y <= -dismissVelPx -> true
                                        else -> progressNow >= 0.70f
                                    }
                                    currentOnDeckEnd(stayOpen, -vel.y / dismissDragSpanPx)
                                }
                                GestureMotionPhysics.LockedAxis.NONE -> Unit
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
            color = if (isDarkCanvas) {
                colorScheme.surfaceContainerLow
            } else {
                colorScheme.surfaceContainerLowest
            },
            tonalElevation = 4.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(
                width = 0.85.dp,
                color = colorScheme.outlineVariant.copy(alpha = 0.50f)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                // 顶部极简拖拽条 + 主题克制标题栏
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(colorScheme.onSurfaceVariant.copy(alpha = 0.28f))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val activeTitle = tabLabels.getOrElse(safeTab) { "" }
                        Text(
                            text = if (strings.isEnglish) "$activeTitle Shortcuts" else "${activeTitle}快捷操作",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (strings.isEnglish) "Swipe ◀▶ / ▼" else "左右切页 · 下滑收起",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // 主题纯色四场景分段指示条（带 1:1 滑动胶囊，与主页面实时同步）
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                    color = colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.6.dp, colorScheme.outlineVariant.copy(alpha = 0.40f))
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .padding(3.dp)
                    ) {
                        val segWidthDp = maxWidth / 4f
                        val segWidthPx = with(density) { segWidthDp.toPx() }
                        Box(
                            modifier = Modifier
                                .width(segWidthDp)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    translationX = continuousPageProvider().coerceIn(0f, 3f) * segWidthPx
                                }
                                .clip(CircleShape)
                                .background(colorScheme.primaryContainer)
                        )
                        Row(modifier = Modifier.fillMaxSize()) {
                            tabLabels.forEachIndexed { idx, label ->
                                val selected = idx == safeTab
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .clickable {
                                            if (!selected) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSwitchTab(idx)
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                // 1:1 实时横向过渡的 4 场景 2×3 卡片轨道（与主页面完全同步，零卡顿零跳变）
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                ) {
                    val viewportWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        allTabRows.forEachIndexed { tabIdx, rows ->
                            val isNearActive = abs(tabIdx - safeTab) <= 1
                            if (isNearActive) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            val pageDelta = tabIdx.toFloat() - continuousPageProvider()
                                            translationX = pageDelta * viewportWidthPx
                                            alpha = (1f - abs(pageDelta) * 0.75f).coerceIn(0f, 1f)
                                            val s = 1f - abs(pageDelta).coerceIn(0f, 1f) * 0.04f
                                            scaleX = s
                                            scaleY = s
                                        },
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    rows.forEach { rowTiles ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                                        ) {
                                            rowTiles.forEach { tile ->
                                                ThemePureScenarioCard(
                                                    spec = tile,
                                                    isEnglish = strings.isEnglish,
                                                    isDarkCanvas = isDarkCanvas,
                                                    enabled = tabIdx == safeTab,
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
            }
        }
    }
}

@Composable
private fun ThemePureScenarioCard(
    spec: QuickScenarioTileSpec,
    isEnglish: Boolean,
    isDarkCanvas: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val cardBg = if (isDarkCanvas) {
        colorScheme.surfaceContainerHigh.copy(alpha = 0.68f)
    } else {
        colorScheme.surfaceContainer.copy(alpha = 0.72f)
    }
    val iconContainerColor = if (spec.isPrimaryTone) {
        colorScheme.primaryContainer
    } else {
        colorScheme.surfaceContainerHighest
    }
    val iconTintColor = if (spec.isPrimaryTone) {
        colorScheme.onPrimaryContainer
    } else {
        colorScheme.primary
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = cardBg,
        border = BorderStroke(
            width = 0.75.dp,
            color = colorScheme.outlineVariant.copy(alpha = if (isDarkCanvas) 0.40f else 0.48f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 11.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconContainerColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = if (isEnglish) spec.labelEn else spec.labelZh,
                    tint = iconTintColor,
                    modifier = Modifier.size(19.dp)
                )
            }
            Text(
                text = if (isEnglish) spec.labelEn else spec.labelZh,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isEnglish) spec.subEn else spec.subZh,
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
