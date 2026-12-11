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
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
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
import androidx.compose.ui.input.pointer.PointerEventPass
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
 * 场景感知快捷动作：每个主页面只保留高频实用动作，杜绝凑数
 */
enum class QuickScenarioAction {
    // 相册页专属
    GALLERY_PHOTOS_STREAM,
    GALLERY_FOLDERS_VIEW,
    GALLERY_TOGGLE_YEAR_VIEW,
    GALLERY_OPEN_MENU,

    // 搜索页专属
    SEARCH_OPEN_BAR,
    SEARCH_SHUFFLE,
    SEARCH_ALL_TAGS,
    SEARCH_TOGGLE_ALIST,
    SEARCH_TOGGLE_NSFW,

    // 任务页专属（全部为真实任务批处理操作，绝不拿设置项凑数）
    TASKS_BATCH_TAG,
    TASKS_BATCH_ORGANIZE,
    TASKS_NORMALIZE_TAXONOMY,
    TASKS_CLEAR_HISTORY,

    // 全局核心工具
    OPEN_AI_ASSISTANT,
    OPEN_PRIVACY_VAULT,

    // 设置页专属直达分区
    SETTINGS_SOURCE,
    SETTINGS_AI_CLOUD,
    SETTINGS_AI_TWO_STAGE,
    SETTINGS_APPEARANCE,
    SETTINGS_MODEL_STORE,
    SETTINGS_STORAGE
}

private data class QuickHeroSpec(
    val action: QuickScenarioAction,
    val icon: ImageVector,
    val labelZh: String,
    val labelEn: String,
    val subZh: String,
    val subEn: String,
    val isAccent: Boolean = false
)

private data class QuickChipSpec(
    val action: QuickScenarioAction,
    val icon: ImageVector,
    val labelZh: String,
    val labelEn: String
)

private data class QuickTabDeckSpec(
    val heroes: List<QuickHeroSpec>,
    val chips: List<QuickChipSpec>
)

/**
 * 方向感知的非对称展开/收起决策：
 * - 已展开时下拉：仅需下滑 >= 20dp（或轻甩 >= 140dp/s）即可干脆收起，绝不弹回；
 * - 未展开时上拉：上滑 >= 24dp（或轻甩 <= -200dp/s）即可顺滑展开。
 */
internal fun resolveDeckReleaseOpenState(
    startedOpen: Boolean,
    totalDyPx: Float,
    velocityYPxPerSec: Float,
    progressNow: Float,
    openTriggerPx: Float,
    dismissTriggerPx: Float,
    openFlingVelPx: Float,
    closeFlingVelPx: Float
): Boolean {
    return if (startedOpen) {
        when {
            velocityYPxPerSec >= closeFlingVelPx -> false
            velocityYPxPerSec <= -openFlingVelPx -> true
            totalDyPx >= dismissTriggerPx -> false
            else -> progressNow > 0.86f
        }
    } else {
        when {
            velocityYPxPerSec <= -openFlingVelPx -> true
            velocityYPxPerSec >= closeFlingVelPx -> false
            -totalDyPx >= openTriggerPx -> true
            else -> progressNow >= 0.16f
        }
    }
}

private fun quickDeckForTab(tabIndex: Int): QuickTabDeckSpec = when (tabIndex) {
    // 0: 相册 — 2 主操作 + 3 精选高频工具（无凑数）
    0 -> QuickTabDeckSpec(
        heroes = listOf(
            QuickHeroSpec(
                action = QuickScenarioAction.GALLERY_PHOTOS_STREAM,
                icon = Icons.Default.PhotoLibrary,
                labelZh = "照片流",
                labelEn = "Photos",
                subZh = "原位切时间轴",
                subEn = "Stay in folder",
                isAccent = true
            ),
            QuickHeroSpec(
                action = QuickScenarioAction.GALLERY_FOLDERS_VIEW,
                icon = Icons.Default.FolderOpen,
                labelZh = "文件夹",
                labelEn = "Folders",
                subZh = "原位切目录",
                subEn = "Folder view"
            )
        ),
        chips = listOf(
            QuickChipSpec(
                action = QuickScenarioAction.GALLERY_TOGGLE_YEAR_VIEW,
                icon = Icons.Default.DateRange,
                labelZh = "年度视图",
                labelEn = "Year View"
            ),
            QuickChipSpec(
                action = QuickScenarioAction.GALLERY_OPEN_MENU,
                icon = Icons.Default.Tune,
                labelZh = "视图排序",
                labelEn = "Sort"
            ),
            QuickChipSpec(
                action = QuickScenarioAction.OPEN_PRIVACY_VAULT,
                icon = Icons.Default.Lock,
                labelZh = "隐私空间",
                labelEn = "Vault"
            )
        )
    )

    // 1: 搜索 — 2 主操作 + 3 精选筛选项
    1 -> QuickTabDeckSpec(
        heroes = listOf(
            QuickHeroSpec(
                action = QuickScenarioAction.SEARCH_OPEN_BAR,
                icon = Icons.Default.Search,
                labelZh = "关键词搜索",
                labelEn = "Search",
                subZh = "展开筛选栏",
                subEn = "Type & filter",
                isAccent = true
            ),
            QuickHeroSpec(
                action = QuickScenarioAction.SEARCH_SHUFFLE,
                icon = Icons.Default.Shuffle,
                labelZh = "换一批画报",
                labelEn = "Shuffle",
                subZh = "随机漫游",
                subEn = "Fresh picks"
            )
        ),
        chips = listOf(
            QuickChipSpec(
                action = QuickScenarioAction.SEARCH_ALL_TAGS,
                icon = Icons.AutoMirrored.Filled.Label,
                labelZh = "全部标签",
                labelEn = "Tags"
            ),
            QuickChipSpec(
                action = QuickScenarioAction.SEARCH_TOGGLE_ALIST,
                icon = Icons.Default.CloudSync,
                labelZh = "本机/网盘",
                labelEn = "Source"
            ),
            QuickChipSpec(
                action = QuickScenarioAction.SEARCH_TOGGLE_NSFW,
                icon = Icons.Default.Visibility,
                labelZh = "敏感防护",
                labelEn = "NSFW"
            )
        )
    )

    // 2: 任务 — 100% 真实任务页高频批处理动作（零设置跳转凑数）
    2 -> QuickTabDeckSpec(
        heroes = listOf(
            QuickHeroSpec(
                action = QuickScenarioAction.TASKS_BATCH_TAG,
                icon = Icons.AutoMirrored.Filled.Label,
                labelZh = "跨目录打标",
                labelEn = "Batch Tag",
                subZh = "选目录批量识别",
                subEn = "Tag folders",
                isAccent = true
            ),
            QuickHeroSpec(
                action = QuickScenarioAction.TASKS_BATCH_ORGANIZE,
                icon = Icons.Default.DriveFileMove,
                labelZh = "跨目录整理",
                labelEn = "Organize",
                subZh = "按分类树归档",
                subEn = "Archive tree"
            )
        ),
        chips = listOf(
            QuickChipSpec(
                action = QuickScenarioAction.OPEN_AI_ASSISTANT,
                icon = Icons.Default.AutoAwesome,
                labelZh = "AI 助手",
                labelEn = "Assistant"
            ),
            QuickChipSpec(
                action = QuickScenarioAction.TASKS_NORMALIZE_TAXONOMY,
                icon = Icons.Default.AutoFixHigh,
                labelZh = "规范分类",
                labelEn = "Normalize"
            ),
            QuickChipSpec(
                action = QuickScenarioAction.TASKS_CLEAR_HISTORY,
                icon = Icons.Default.DeleteSweep,
                labelZh = "清除历史",
                labelEn = "Clear Log"
            )
        )
    )

    // 3: 设置 — 100% 真实设置页直达分区（外观/图源/AI/模型/存储）
    else -> QuickTabDeckSpec(
        heroes = listOf(
            QuickHeroSpec(
                action = QuickScenarioAction.SETTINGS_SOURCE,
                icon = Icons.Default.FolderOpen,
                labelZh = "图源与网盘",
                labelEn = "Sources",
                subZh = "本地与 AList",
                subEn = "Local & AList",
                isAccent = true
            ),
            QuickHeroSpec(
                action = QuickScenarioAction.SETTINGS_AI_CLOUD,
                icon = Icons.Default.Hub,
                labelZh = "AI 识别引擎",
                labelEn = "AI Engine",
                subZh = "云端与分流",
                subEn = "Cloud & route"
            )
        ),
        chips = listOf(
            QuickChipSpec(
                action = QuickScenarioAction.SETTINGS_APPEARANCE,
                icon = Icons.Default.Palette,
                labelZh = "外观主题",
                labelEn = "Theme"
            ),
            QuickChipSpec(
                action = QuickScenarioAction.SETTINGS_MODEL_STORE,
                icon = Icons.Default.Download,
                labelZh = "模型商店",
                labelEn = "Models"
            ),
            QuickChipSpec(
                action = QuickScenarioAction.SETTINGS_STORAGE,
                icon = Icons.Default.Storage,
                labelZh = "存储备份",
                labelEn = "Storage"
            )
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

    val slopPx = with(density) { 3.5.dp.toPx() }
    val deckFullDragPx = with(density) { 145.dp.toPx() }
    val deckOpenTriggerPx = with(density) { 22.dp.toPx() }
    val deckDismissTriggerPx = with(density) { 18.dp.toPx() }
    // 底栏本身体积紧凑且紧邻系统底部手势区，将下拉收拢阈值与甩速降到极轻触发并向上扩充 14dp 抓握热区
    val downFoldTriggerPx = with(density) { 12.dp.toPx() }
    val openFlingVelPx = with(density) { 190.dp.toPx() }
    val closeFlingVelPx = with(density) { 130.dp.toPx() }
    val foldFlingVelPx = with(density) { 95.dp.toPx() }
    val logCPx = with(density) { 18.dp.toPx() }
    val logDPx = with(density) { 64.dp.toPx() }
    val topGrabZoneDp = 14.dp
    val sideOuterPadDp = 16.dp
    val innerSidePadDp = 5.dp
    val topGrabZonePx = with(density) { topGrabZoneDp.toPx() }
    val totalSideInsetPx = with(density) { (sideOuterPadDp + innerSidePadDp).toPx() }

    val tabLabels = remember(strings) {
        listOf(strings.navGallery, strings.navSearch, strings.navTasks, strings.navSettings)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = stableNavBottomDp)
            .padding(top = topGrabZoneDp, bottom = 8.dp)
            .pointerInput(items.size) {
                val tabCount = items.size.coerceAtLeast(1)
                val barInnerWidthPx = (size.width.toFloat() - totalSideInsetPx * 2f).coerceAtLeast(1f)
                val tabWidthPx = (barInnerWidthPx / tabCount).coerceAtLeast(1f)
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
                                        change.consume()
                                        currentOnHorizStart()
                                        currentOnHorizDelta(totalDx / tabWidthPx)
                                    } else if (lockedAxis == GestureMotionPhysics.LockedAxis.VERTICAL) {
                                        change.consume()
                                        deckBaseProgress = deckRevealProvider()
                                        verticalMode = if (totalDy < 0f || deckBaseProgress > 0.05f) -1 else 1
                                        if (verticalMode == -1) {
                                            currentOnDeckStart()
                                            val nextProgress = (deckBaseProgress + (-totalDy / deckFullDragPx)).coerceIn(0f, 1.04f)
                                            currentOnDeckProgress(nextProgress)
                                        } else {
                                            val initialDown = totalDy.coerceAtLeast(0f)
                                            lastFoldY = initialDown
                                            liveFoldDownY = initialDown
                                            isDraggingFoldDown = true
                                        }
                                    }
                                } else {
                                    when (lockedAxis) {
                                        GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                            change.consume()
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
                                                val crossed = nextProgress >= 0.24f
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
                                // 仅在真正点中胶囊本体区域时触发 Tab 点击，上方 14dp 扩展抓握带不误触切换
                                if (downPos.y >= topGrabZonePx * 0.55f) {
                                    val localX = (downPos.x - totalSideInsetPx).coerceIn(0f, barInnerWidthPx - 1f)
                                    val tappedIdx = (localX / tabWidthPx).toInt().coerceIn(0, items.lastIndex)
                                    val targetDest = items[tappedIdx]
                                    val alreadySelected = tappedIdx == currentSelectedIndex
                                    currentOnSelect(targetDest, alreadySelected)
                                }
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
                                    val shouldOpen = resolveDeckReleaseOpenState(
                                        startedOpen = deckBaseProgress >= 0.5f,
                                        totalDyPx = totalDy,
                                        velocityYPxPerSec = velocity.y,
                                        progressNow = progressNow,
                                        openTriggerPx = deckOpenTriggerPx,
                                        dismissTriggerPx = deckDismissTriggerPx,
                                        openFlingVelPx = openFlingVelPx,
                                        closeFlingVelPx = closeFlingVelPx
                                    )
                                    currentOnDeckEnd(shouldOpen, -velocity.y / deckFullDragPx)
                                } else {
                                    val shouldFold = totalDy >= downFoldTriggerPx || velocity.y >= foldFlingVelPx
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
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = sideOuterPadDp)
                .graphicsLayer {
                    val foldY = if (isDraggingFoldDown) liveFoldDownY else foldOffsetAnim.value
                    translationY = foldY
                    alpha = if (foldY > 0f) {
                        (1f - (foldY / (downFoldTriggerPx * 2.4f)).coerceIn(0f, 0.45f))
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
                    .padding(horizontal = innerSidePadDp, vertical = 5.dp)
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
                    modifier = Modifier.fillMaxSize(),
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
    val allTabDecks = remember {
        (0..3).map { tabIdx -> quickDeckForTab(tabIdx) }
    }

    val slideDistancePx = with(density) { 220.dp.toPx() }
    val dismissDragSpanPx = with(density) { 140.dp.toPx() }
    val slopPx = with(density) { 6.dp.toPx() }
    val openTriggerPx = with(density) { 24.dp.toPx() }
    val dismissTriggerPx = with(density) { 20.dp.toPx() }
    val openFlingVelPx = with(density) { 200.dp.toPx() }
    val closeFlingVelPx = with(density) { 140.dp.toPx() }

    Box(modifier = Modifier.fillMaxSize()) {
        // 独立兄弟遮罩层：仅接收面板外部的轻点或任意下拉手势，绝不误触面板内切换胶囊
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = revealProgressProvider().coerceIn(0f, 1f)
                }
                .background(colorScheme.scrim.copy(alpha = if (isDarkCanvas) 0.44f else 0.24f))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var totalDx = 0f
                        var totalDy = 0f
                        var locked = GestureMotionPhysics.LockedAxis.NONE
                        var startProgress = 1f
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
                                        if (locked == GestureMotionPhysics.LockedAxis.VERTICAL) {
                                            startProgress = revealProgressProvider().coerceIn(0f, 1f)
                                            currentOnDeckStart()
                                            val nextP = (startProgress - totalDy / dismissDragSpanPx).coerceIn(0f, 1.04f)
                                            currentOnDeckProgress(nextP)
                                        }
                                    } else if (locked == GestureMotionPhysics.LockedAxis.VERTICAL) {
                                        change.consume()
                                        val nextP = (startProgress - totalDy / dismissDragSpanPx).coerceIn(0f, 1.04f)
                                        currentOnDeckProgress(nextP)
                                    }
                                }
                            }
                        } finally {
                            val vel = tracker.calculateVelocity()
                            when (locked) {
                                GestureMotionPhysics.LockedAxis.NONE -> onDismiss()
                                GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                    val progressNow = (startProgress - totalDy / dismissDragSpanPx).coerceIn(0f, 1f)
                                    val stayOpen = resolveDeckReleaseOpenState(
                                        startedOpen = startProgress >= 0.5f,
                                        totalDyPx = totalDy,
                                        velocityYPxPerSec = vel.y,
                                        progressNow = progressNow,
                                        openTriggerPx = openTriggerPx,
                                        dismissTriggerPx = dismissTriggerPx,
                                        openFlingVelPx = openFlingVelPx,
                                        closeFlingVelPx = closeFlingVelPx
                                    )
                                    currentOnDeckEnd(stayOpen, -vel.y / dismissDragSpanPx)
                                }
                                GestureMotionPhysics.LockedAxis.HORIZONTAL -> Unit
                            }
                        }
                    }
                }
        )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = stableNavBottomDp + 82.dp)
                .padding(horizontal = 14.dp)
                .graphicsLayer {
                    val p = revealProgressProvider().coerceIn(0f, 1.04f)
                    val clampedP = p.coerceIn(0f, 1f)
                    translationY = (1f - clampedP) * slideDistancePx - ((p - 1f).coerceAtLeast(0f) * 24f)
                    val s = 0.95f + 0.05f * clampedP
                    scaleX = s
                    scaleY = s
                    alpha = (clampedP * 1.45f).coerceIn(0f, 1f)
                }
                // 在 PointerEventPass.Initial 识别超出 slop 的拖拽：轻点 100% 放行子按钮，轻下拉/横滑即时接管不被卡片拦截！
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var totalDx = 0f
                        var totalDy = 0f
                        var locked = GestureMotionPhysics.LockedAxis.NONE
                        var deckStartProgress = 1f
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)

                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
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
                                            change.consume()
                                            currentOnHorizStart()
                                            currentOnHorizDelta(-totalDx / widthPx)
                                        } else if (locked == GestureMotionPhysics.LockedAxis.VERTICAL) {
                                            change.consume()
                                            deckStartProgress = revealProgressProvider().coerceIn(0f, 1f)
                                            currentOnDeckStart()
                                            val nextP = (deckStartProgress - totalDy / dismissDragSpanPx).coerceIn(0f, 1.04f)
                                            currentOnDeckProgress(nextP)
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
                                    val stayOpen = resolveDeckReleaseOpenState(
                                        startedOpen = deckStartProgress >= 0.5f,
                                        totalDyPx = totalDy,
                                        velocityYPxPerSec = vel.y,
                                        progressNow = progressNow,
                                        openTriggerPx = openTriggerPx,
                                        dismissTriggerPx = dismissTriggerPx,
                                        openFlingVelPx = openFlingVelPx,
                                        closeFlingVelPx = closeFlingVelPx
                                    )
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
            shape = RoundedCornerShape(28.dp),
            color = if (isDarkCanvas) {
                colorScheme.surfaceContainerLow
            } else {
                colorScheme.surfaceContainerLowest
            },
            tonalElevation = 4.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(
                width = 0.85.dp,
                color = colorScheme.outlineVariant.copy(alpha = 0.48f)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 极简顶部抓手条
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(34.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(colorScheme.onSurfaceVariant.copy(alpha = 0.28f))
                )

                // 主题纯色四场景分段切换胶囊（1:1 实时同步主页面，兼任场景标题）
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                    color = colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.6.dp, colorScheme.outlineVariant.copy(alpha = 0.36f))
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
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

                // 精炼两层编辑式命令面板（2 枚横向主操作卡 + 1 行高频精简胶囊，零冗余凑数）
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                ) {
                    val viewportWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        allTabDecks.forEachIndexed { tabIdx, deck ->
                            val isNearActive = abs(tabIdx - safeTab) <= 1
                            if (isNearActive) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            val pageDelta = tabIdx.toFloat() - continuousPageProvider()
                                            translationX = pageDelta * viewportWidthPx
                                            alpha = (1f - abs(pageDelta) * 0.78f).coerceIn(0f, 1f)
                                            val s = 1f - abs(pageDelta).coerceIn(0f, 1f) * 0.035f
                                            scaleX = s
                                            scaleY = s
                                        },
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    // Tier 1: 两枚横向主操作卡片
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                                    ) {
                                        deck.heroes.forEach { hero ->
                                            CompactHeroActionCard(
                                                spec = hero,
                                                isEnglish = strings.isEnglish,
                                                isDarkCanvas = isDarkCanvas,
                                                enabled = tabIdx == safeTab,
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onSelectScenario(hero.action)
                                                }
                                            )
                                        }
                                    }

                                    // Tier 2: 单行精炼工具胶囊条（2~3 枚真实高频功能）
                                    if (deck.chips.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            deck.chips.forEach { chip ->
                                                CompactUtilityActionChip(
                                                    spec = chip,
                                                    isEnglish = strings.isEnglish,
                                                    isDarkCanvas = isDarkCanvas,
                                                    enabled = tabIdx == safeTab,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onSelectScenario(chip.action)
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
private fun CompactHeroActionCard(
    spec: QuickHeroSpec,
    isEnglish: Boolean,
    isDarkCanvas: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val cardBg = if (spec.isAccent) {
        colorScheme.primaryContainer.copy(alpha = if (isDarkCanvas) 0.32f else 0.44f)
    } else {
        if (isDarkCanvas) colorScheme.surfaceContainerHigh.copy(alpha = 0.70f)
        else colorScheme.surfaceContainer.copy(alpha = 0.80f)
    }
    val borderColor = if (spec.isAccent) {
        colorScheme.primary.copy(alpha = if (isDarkCanvas) 0.34f else 0.24f)
    } else {
        colorScheme.outlineVariant.copy(alpha = if (isDarkCanvas) 0.38f else 0.45f)
    }
    val badgeBg = if (spec.isAccent) {
        colorScheme.primaryContainer
    } else {
        colorScheme.surfaceContainerHighest
    }
    val badgeTint = if (spec.isAccent) {
        colorScheme.onPrimaryContainer
    } else {
        colorScheme.primary
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(62.dp),
        shape = RoundedCornerShape(18.dp),
        color = cardBg,
        border = BorderStroke(0.75.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = if (isEnglish) spec.labelEn else spec.labelZh,
                    tint = badgeTint,
                    modifier = Modifier.size(19.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = if (isEnglish) spec.labelEn else spec.labelZh,
                    style = MaterialTheme.typography.labelLarge,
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
}

@Composable
private fun CompactUtilityActionChip(
    spec: QuickChipSpec,
    isEnglish: Boolean,
    isDarkCanvas: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val chipBg = if (isDarkCanvas) {
        colorScheme.surfaceContainerHigh.copy(alpha = 0.56f)
    } else {
        colorScheme.surfaceContainerLow.copy(alpha = 0.92f)
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(14.dp),
        color = chipBg,
        border = BorderStroke(
            width = 0.75.dp,
            color = colorScheme.outlineVariant.copy(alpha = if (isDarkCanvas) 0.36f else 0.44f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = if (isEnglish) spec.labelEn else spec.labelZh,
                tint = colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = if (isEnglish) spec.labelEn else spec.labelZh,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
