package com.example.albumassistant.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import com.example.albumassistant.ui.theme.LocalIsDarkCanvas
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 3.0.5 场景感知快捷动作：根据当前页（相册 / 搜索 / 任务 / 设置）展示并触发专属快捷功能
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
    val accentLight: Color,
    val accentDark: Color
)

private val DECK_TAB_ACCENTS_LIGHT = listOf(
    Color(0xFF2563EB), // 相册：星蓝
    Color(0xFF7C3AED), // 搜索：流光紫
    Color(0xFF059669), // 任务：翡翠青
    Color(0xFFD97706)  // 设置：琥珀金
)

private val DECK_TAB_ACCENTS_DARK = listOf(
    Color(0xFF60A5FA),
    Color(0xFFA78BFA),
    Color(0xFF34D399),
    Color(0xFFFBBF24)
)

private val FluidDeckEasing = CubicBezierEasing(0.20f, 1.0f, 0.32f, 1.0f)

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
            accentLight = Color(0xFF2563EB),
            accentDark = Color(0xFF60A5FA)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GALLERY_FOLDERS_VIEW,
            icon = Icons.Default.FolderOpen,
            labelZh = "文件夹",
            labelEn = "Folders",
            subZh = "原目录切宫格",
            subEn = "Folder grid",
            accentLight = Color(0xFF059669),
            accentDark = Color(0xFF34D399)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GALLERY_REFRESH,
            icon = Icons.Default.Refresh,
            labelZh = "刷新目录",
            labelEn = "Refresh",
            subZh = "重新扫描当前页",
            subEn = "Rescan view",
            accentLight = Color(0xFF0891B2),
            accentDark = Color(0xFF22D3EE)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GALLERY_OPEN_MENU,
            icon = Icons.Default.Tune,
            labelZh = "视图与排序",
            labelEn = "View & Sort",
            subZh = "列数 / 排序面板",
            subEn = "Layout options",
            accentLight = Color(0xFF4F46E5),
            accentDark = Color(0xFF818CF8)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.OPEN_PRIVACY_VAULT,
            icon = Icons.Default.Lock,
            labelZh = "隐私空间",
            labelEn = "Vault",
            subZh = "加密私密图库",
            subEn = "Locked media",
            accentLight = Color(0xFFDB2777),
            accentDark = Color(0xFFF472B6)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.OPEN_AI_ASSISTANT,
            icon = Icons.Default.AutoAwesome,
            labelZh = "AI 助手",
            labelEn = "Assistant",
            subZh = "自然语言整理",
            subEn = "Smart organize",
            accentLight = Color(0xFF7C3AED),
            accentDark = Color(0xFFA78BFA)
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
            accentLight = Color(0xFF7C3AED),
            accentDark = Color(0xFFA78BFA)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SEARCH_SHUFFLE,
            icon = Icons.Default.Shuffle,
            labelZh = "换一批画报",
            labelEn = "Shuffle",
            subZh = "随机漫游推荐",
            subEn = "Fresh picks",
            accentLight = Color(0xFFEA580C),
            accentDark = Color(0xFFFB923C)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SEARCH_ALL_TAGS,
            icon = Icons.AutoMirrored.Filled.Label,
            labelZh = "全部标签",
            labelEn = "All Tags",
            subZh = "按 AI 标签速筛",
            subEn = "Browse tags",
            accentLight = Color(0xFF0284C7),
            accentDark = Color(0xFF38BDF8)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SEARCH_TOGGLE_ALIST,
            icon = Icons.Default.CloudSync,
            labelZh = "切换图源",
            labelEn = "Local / Cloud",
            subZh = "本机 ↔ 含 AList",
            subEn = "Toggle AList",
            accentLight = Color(0xFF059669),
            accentDark = Color(0xFF34D399)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SEARCH_TOGGLE_NSFW,
            icon = Icons.Default.Visibility,
            labelZh = "敏感显示",
            labelEn = "NSFW Blur",
            subZh = "一键切模糊防护",
            subEn = "Toggle filter",
            accentLight = Color(0xFFDB2777),
            accentDark = Color(0xFFF472B6)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.OPEN_AI_ASSISTANT,
            icon = Icons.Default.AutoAwesome,
            labelZh = "AI 语义找图",
            labelEn = "AI Find",
            subZh = "对话式检索图库",
            subEn = "Ask assistant",
            accentLight = Color(0xFF4F46E5),
            accentDark = Color(0xFF818CF8)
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
            accentLight = Color(0xFF7C3AED),
            accentDark = Color(0xFFA78BFA)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_STORAGE,
            icon = Icons.Default.CloudSync,
            labelZh = "云同步配置",
            labelEn = "Cloud Sync",
            subZh = "AList 自动备份",
            subEn = "AList policy",
            accentLight = Color(0xFF059669),
            accentDark = Color(0xFF34D399)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_AI_CLOUD,
            icon = Icons.Default.Hub,
            labelZh = "云端模型",
            labelEn = "Cloud AI",
            subZh = "接口与并发策略",
            subEn = "API profiles",
            accentLight = Color(0xFF2563EB),
            accentDark = Color(0xFF60A5FA)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_MODEL_STORE,
            icon = Icons.Default.Download,
            labelZh = "离线模型库",
            labelEn = "Model Store",
            subZh = "ONNX / MNN 权重",
            subEn = "Local weights",
            accentLight = Color(0xFF0891B2),
            accentDark = Color(0xFF22D3EE)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GOTO_GALLERY,
            icon = Icons.Default.Collections,
            labelZh = "回到相册",
            labelEn = "Gallery",
            subZh = "查看识别成果",
            subEn = "Browse albums",
            accentLight = Color(0xFFD97706),
            accentDark = Color(0xFFFBBF24)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.GOTO_SEARCH,
            icon = Icons.Default.Search,
            labelZh = "标签检视",
            labelEn = "Search",
            subZh = "按结果快速复查",
            subEn = "Verify tags",
            accentLight = Color(0xFFDB2777),
            accentDark = Color(0xFFF472B6)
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
            accentLight = Color(0xFF059669),
            accentDark = Color(0xFF34D399)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_AI_CLOUD,
            icon = Icons.Default.Hub,
            labelZh = "云端 AI",
            labelEn = "Cloud AI",
            subZh = "大模型配置组",
            subEn = "LLM endpoints",
            accentLight = Color(0xFF2563EB),
            accentDark = Color(0xFF60A5FA)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_AI_TWO_STAGE,
            icon = Icons.Default.Memory,
            labelZh = "两步分流",
            labelEn = "Two-Stage",
            subZh = "极速决策与混跑",
            subEn = "Hybrid routing",
            accentLight = Color(0xFF7C3AED),
            accentDark = Color(0xFFA78BFA)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_MODEL_STORE,
            icon = Icons.Default.Download,
            labelZh = "模型商店",
            labelEn = "Models",
            subZh = "端侧视觉下载",
            subEn = "ONNX & MNN",
            accentLight = Color(0xFF0891B2),
            accentDark = Color(0xFF22D3EE)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.SETTINGS_STORAGE,
            icon = Icons.Default.Storage,
            labelZh = "存储与备份",
            labelEn = "Storage",
            subZh = "体检与脱敏导出",
            subEn = "Backup & trim",
            accentLight = Color(0xFFD97706),
            accentDark = Color(0xFFFBBF24)
        ),
        QuickScenarioTileSpec(
            action = QuickScenarioAction.OPEN_PRIVACY_VAULT,
            icon = Icons.Default.Lock,
            labelZh = "隐私空间",
            labelEn = "Vault",
            subZh = "进入加密图库",
            subEn = "Locked media",
            accentLight = Color(0xFFDB2777),
            accentDark = Color(0xFFF472B6)
        )
    )
}

/**
 * 3.0.5 四向物理手势悬浮胶囊快捷键栏（真 120Hz 零协程卡顿版）
 *
 * - **左右滑**：手势期间使用同步 Float 状态 1:1 实时跟踪胶囊（0 协程竞争、0 重组）+ 实时方向浮标 + 3D Y 轴微倾 + Oklab 光晕跨色渡越 + 释放速度继承欠阻尼弹簧切页
 * - **上滑**：零抖动弹性托举，展开当前页专属「快捷场景面板」（支持左右滑切不同页面功能面板）
 * - **下滑**：平滑折叠吸附为底部边缘极简迷你胶囊，支持轻点/上滑还原、左右轻滑直接切页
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
    val isDarkCanvas = LocalIsDarkCanvas.current
    val scope = rememberCoroutineScope()

    val liveNavBottomPx = WindowInsets.navigationBars.getBottom(density)
    var stableNavBottomPx by remember { mutableIntStateOf(liveNavBottomPx) }
    if (liveNavBottomPx > 0) {
        stableNavBottomPx = liveNavBottomPx
    }
    val stableNavBottomDp = with(density) { stableNavBottomPx.toDp() }

    val colorScheme = MaterialTheme.colorScheme
    val tabAmbientColors = remember(isDarkCanvas) {
        if (isDarkCanvas) DECK_TAB_ACCENTS_DARK else DECK_TAB_ACCENTS_LIGHT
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

    // 释放后的物理弹簧动画器（仅在 ACTION_UP 或外部切 Tab 时启动）
    val pillIndexAnim = remember { Animatable(safeSelectedIndex.toFloat()) }
    val overScrollXAnim = remember { Animatable(0f) }
    val verticalOffsetAnim = remember { Animatable(0f) }
    val squashXAnim = remember { Animatable(1f) }
    val squashYAnim = remember { Animatable(1f) }

    // 拖拽期间的同步 120Hz 实时状态（零 scope.launch 竞态，只在 graphicsLayer / drawBehind 读取，0 重组）
    var isDraggingHorizontal by remember { mutableStateOf(false) }
    var isDraggingVertical by remember { mutableStateOf(false) }
    var liveDragIndexF by remember { mutableFloatStateOf(safeSelectedIndex.toFloat()) }
    var liveOverScrollX by remember { mutableFloatStateOf(0f) }
    var liveVerticalY by remember { mutableFloatStateOf(0f) }

    // 浮标 HUD（叠层 Box 固定布局，不改变底栏高度，拖拽首帧 0 重排）
    var hudLabel by remember { mutableStateOf("") }
    var hudArmed by remember { mutableStateOf(false) }
    var hudVisible by remember { mutableStateOf(false) }

    LaunchedEffect(safeSelectedIndex) {
        if (!isDraggingHorizontal && abs(pillIndexAnim.value - safeSelectedIndex.toFloat()) > 0.001f) {
            pillIndexAnim.animateTo(
                targetValue = safeSelectedIndex.toFloat(),
                animationSpec = GestureMotionPhysics.horizontalSpring(visibilityThreshold = 0.002f)
            )
        }
    }

    val logCPx = with(density) { GestureMotionPhysics.LOG_RESISTANCE_C_DP.dp.toPx() }
    val logDPx = with(density) { GestureMotionPhysics.LOG_RESISTANCE_D_DP.dp.toPx() }
    val touchSlopPx = with(density) { 5.dp.toPx() }
    val upTriggerPx = with(density) { 36.dp.toPx() }
    val downTriggerPx = with(density) { 32.dp.toPx() }
    val horizontalFlingVelPx = with(density) { 240.dp.toPx() }
    val verticalTriggerVelPx = with(density) { 380.dp.toPx() }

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
        // 顶部叠层实时手势浮标（支持上下左右全四向即时提示，固定悬浮不挤压底栏）
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .graphicsLayer {
                    val vOff = if (isDraggingVertical) liveVerticalY else verticalOffsetAnim.value
                    translationY = -42.dp.toPx() + (vOff * 0.35f).coerceIn(-18.dp.toPx(), 10.dp.toPx())
                    alpha = if (hudVisible && hudLabel.isNotEmpty()) 1f else 0f
                    val s = if (hudArmed) 1.03f else 0.96f
                    scaleX = s
                    scaleY = s
                }
        ) {
            if (hudLabel.isNotEmpty()) {
                val activeAccent = tabAmbientColors.getOrElse(safeSelectedIndex) { colorScheme.primary }
                Surface(
                    shape = CircleShape,
                    color = if (hudArmed) activeAccent else colorScheme.surfaceContainerHighest,
                    border = BorderStroke(
                        1.dp,
                        if (hudArmed) activeAccent.copy(alpha = 0.85f) else colorScheme.outlineVariant.copy(alpha = 0.55f)
                    ),
                    shadowElevation = 6.dp
                ) {
                    Text(
                        text = hudLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hudArmed) Color.White else colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // 主悬浮胶囊体：全链路 GPU 物理形变（0 重组）
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val overX = if (isDraggingHorizontal) liveOverScrollX else overScrollXAnim.value
                    val vertY = if (isDraggingVertical) liveVerticalY else verticalOffsetAnim.value
                    val activeIdxF = if (isDraggingHorizontal) liveDragIndexF else pillIndexAnim.value
                    val dragDeltaFromActive = (activeIdxF - safeSelectedIndex.toFloat()).coerceIn(-1.5f, 1.5f)

                    translationX = overX
                    translationY = vertY

                    val tiltY = GestureMotionPhysics.horizontalRotationY(
                        normalizedOffset = (overX / (logCPx.coerceAtLeast(1f) * 2.2f)) + dragDeltaFromActive * 0.32f,
                        maxDeg = 7.5f
                    )
                    val tiltX = ((-vertY / (upTriggerPx * 1.35f)) * 8.5f).coerceIn(-8.5f, 8.5f)
                    rotationY = tiltY
                    rotationX = tiltX
                    cameraDistance = 12f * this.density

                    val overProgress = (abs(overX) / (logCPx * 1.8f)).coerceIn(0f, 1f)
                    scaleX = squashXAnim.value * (1f - overProgress * 0.015f)
                    scaleY = squashYAnim.value * (1f + overProgress * 0.015f)
                    alpha = if (vertY > 0f) {
                        (1f - (vertY / (downTriggerPx * 2.4f)).coerceIn(0f, 0.42f))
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
                        val tabCount = items.size.coerceAtLeast(1)
                        val liveIdx = (if (isDraggingHorizontal) liveDragIndexF else pillIndexAnim.value)
                            .coerceIn(0f, (tabCount - 1).toFloat())
                        val ambientColor = GestureMotionPhysics.interpolateTabAccentColor(liveIdx, tabAmbientColors)
                        val centerRatio = (liveIdx + 0.5f) / tabCount.toFloat()
                        val parallaxCenterX = size.width * (0.5f + (centerRatio - 0.5f) * 0.72f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ambientColor.copy(alpha = if (isDarkCanvas) 0.24f else 0.16f),
                                    Color.Transparent
                                ),
                                center = Offset(parallaxCenterX, size.height * 0.5f),
                                radius = size.width * 0.36f
                            ),
                            radius = size.width * 0.36f,
                            center = Offset(parallaxCenterX, size.height * 0.5f)
                        )
                    }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                val tabCount = items.size.coerceAtLeast(1)
                val tabWidthDp = maxWidth / tabCount
                val tabWidthPx = with(density) { tabWidthDp.toPx() }.coerceAtLeast(1f)
                val maxIndexF = (tabCount - 1).toFloat()

                // 顶缘极简手势提示条
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 1.dp)
                        .width(24.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(colorScheme.onSurfaceVariant.copy(alpha = 0.24f))
                )

                // 单一 GPU 物理胶囊指示器（同步直读，120Hz 零延迟）
                Box(
                    modifier = Modifier
                        .width(tabWidthDp)
                        .fillMaxHeight()
                        .graphicsLayer {
                            val activeIdxF = if (isDraggingHorizontal) liveDragIndexF else pillIndexAnim.value
                            val clampedIdx = activeIdxF.coerceIn(0f, maxIndexF)
                            val overLeft = (0f - activeIdxF).coerceAtLeast(0f)
                            val overRight = (activeIdxF - maxIndexF).coerceAtLeast(0f)
                            val edgeStretch = (overLeft + overRight).coerceIn(0f, 0.35f)
                            translationX = clampedIdx * tabWidthPx
                            scaleX = (1f - edgeStretch * 0.16f) * squashXAnim.value
                            scaleY = (1f + edgeStretch * 0.08f) * squashYAnim.value
                        }
                        .clip(CircleShape)
                        .background(colorScheme.primaryContainer.copy(alpha = 0.90f))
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
                                var startIndexF = pillIndexAnim.value
                                var lastVisualIdx = startIndexF
                                var lastOverX = 0f
                                var lastVertY = 0f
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
                                                    startIndexF = pillIndexAnim.value
                                                    liveDragIndexF = startIndexF
                                                    liveOverScrollX = 0f
                                                    isDraggingHorizontal = true
                                                    hudVisible = true
                                                } else if (lockedAxis == GestureMotionPhysics.LockedAxis.VERTICAL) {
                                                    liveVerticalY = 0f
                                                    isDraggingVertical = true
                                                    hudVisible = true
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

                                                    // 同步写入，120Hz 零协程排队延迟
                                                    lastVisualIdx = visualIdx
                                                    lastOverX = dampedOverX
                                                    liveDragIndexF = visualIdx
                                                    liveOverScrollX = dampedOverX

                                                    val slot = boundedIdx.roundToInt().coerceIn(0, items.lastIndex)
                                                    val targetName = tabLabels.getOrElse(slot) { "" }
                                                    val arrow = if (totalDx >= 0f) "→" else "←"
                                                    hudLabel = "$arrow $targetName"
                                                    hudArmed = slot != currentSelectedIndex

                                                    if (slot != lastHapticSlot) {
                                                        lastHapticSlot = slot
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        // 快捷面板打开时，横滑胶囊实时联动切换面板页面！
                                                        if (currentDeckOpen) {
                                                            currentOnSelect(items[slot], false)
                                                        }
                                                    }
                                                }
                                                GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                                    change.consume()
                                                    val dampedY = if (totalDy < 0f) {
                                                        val rawUp = -totalDy
                                                        val mapped = if (rawUp <= upTriggerPx) {
                                                            rawUp
                                                        } else {
                                                            upTriggerPx + GestureMotionPhysics.applyLogResistance(
                                                                deltaPx = rawUp - upTriggerPx,
                                                                cPx = logCPx * 0.65f,
                                                                dPx = logDPx
                                                            )
                                                        }
                                                        -mapped
                                                    } else {
                                                        if (totalDy <= downTriggerPx) {
                                                            totalDy
                                                        } else {
                                                            downTriggerPx + GestureMotionPhysics.applyLogResistance(
                                                                deltaPx = totalDy - downTriggerPx,
                                                                cPx = logCPx * 0.60f,
                                                                dPx = logDPx
                                                            )
                                                        }
                                                    }
                                                    lastVertY = dampedY
                                                    liveVerticalY = dampedY

                                                    val activeName = tabLabels.getOrElse(currentSelectedIndex) { "" }
                                                    val armed = if (totalDy < 0f) -totalDy >= upTriggerPx else totalDy >= downTriggerPx
                                                    hudArmed = armed
                                                    hudLabel = when {
                                                        totalDy < 0f && armed ->
                                                            if (strings.isEnglish) "↑ Release · $activeName Shortcuts" else "↑ 松手展开「$activeName」快捷面板"
                                                        totalDy < 0f ->
                                                            if (strings.isEnglish) "↑ Swipe up · $activeName Panel" else "↑ 上滑展开「$activeName」功能"
                                                        armed ->
                                                            if (strings.isEnglish) "↓ Release to fold bar" else "↓ 松手收拢至边缘"
                                                        else ->
                                                            if (strings.isEnglish) "↓ Swipe down to fold" else "↓ 下滑收拢底栏"
                                                    }
                                                    if (armed && !verticalHapticFired) {
                                                        verticalHapticFired = true
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    } else if (!armed) {
                                                        verticalHapticFired = false
                                                    }
                                                }
                                                GestureMotionPhysics.LockedAxis.NONE -> Unit
                                            }
                                        }
                                    }
                                } finally {
                                    val velocity = velocityTracker.calculateVelocity()
                                    hudVisible = false
                                    hudArmed = false

                                    when (lockedAxis) {
                                        GestureMotionPhysics.LockedAxis.NONE -> {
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
                                            val releaseOffsetPx = totalDx
                                            val projectedPx = GestureMotionPhysics.computeProjectedDistance(
                                                releaseOffsetPx = releaseOffsetPx,
                                                velocityPxPerSec = velocity.x
                                            )
                                            val startSlot = startIndexF.roundToInt().coerceIn(0, items.lastIndex)
                                            val targetIdx = when {
                                                // 快速轻扫或拖动超过 24% 槽位宽度即触发顺滑切页
                                                velocity.x >= horizontalFlingVelPx ->
                                                    (startSlot + 1).coerceAtMost(items.lastIndex)
                                                velocity.x <= -horizontalFlingVelPx ->
                                                    (startSlot - 1).coerceAtLeast(0)
                                                abs(releaseOffsetPx) >= tabWidthPx * 0.24f || abs(projectedPx) >= tabWidthPx * 0.35f -> {
                                                    val rawTarget = (startIndexF + projectedPx / tabWidthPx)
                                                        .roundToInt()
                                                        .coerceIn(0, items.lastIndex)
                                                    if (rawTarget == startSlot && abs(releaseOffsetPx) >= tabWidthPx * 0.24f) {
                                                        (startSlot + if (releaseOffsetPx > 0f) 1 else -1).coerceIn(0, items.lastIndex)
                                                    } else rawTarget
                                                }
                                                else ->
                                                    lastVisualIdx.roundToInt().coerceIn(0, items.lastIndex)
                                            }
                                            val hitEdge = (lastVisualIdx < 0f && targetIdx == 0) ||
                                                (lastVisualIdx > maxIndexF && targetIdx == items.lastIndex)
                                            val initialIndexVel = (velocity.x / tabWidthPx).coerceIn(-14f, 14f)

                                            if (targetIdx != currentSelectedIndex) {
                                                currentOnSelect(items[targetIdx], false)
                                            }
                                            val snapIdx = lastVisualIdx
                                            val snapOver = lastOverX
                                            isDraggingHorizontal = false
                                            scope.launch {
                                                pillIndexAnim.snapTo(snapIdx)
                                                overScrollXAnim.snapTo(snapOver)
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
                                            val openDeck = (-totalDy >= upTriggerPx || velocity.y <= -verticalTriggerVelPx) && totalDy < 0f
                                            val foldDock = (totalDy >= downTriggerPx || velocity.y >= verticalTriggerVelPx) && totalDy > 0f
                                            val snapVert = lastVertY
                                            isDraggingVertical = false

                                            if (openDeck && !currentDeckOpen) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                currentOnOpenDeck()
                                            } else if (foldDock) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                currentOnCollapsedChange(true)
                                            }
                                            scope.launch {
                                                verticalOffsetAnim.snapTo(snapVert)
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
                        val tabLabel = tabLabels.getOrElse(idx) { destination.label }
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
                                    val liveIdx = if (isDraggingHorizontal) liveDragIndexF else pillIndexAnim.value
                                    val overX = if (isDraggingHorizontal) liveOverScrollX else overScrollXAnim.value
                                    val proximity = (1f - abs(liveIdx - idx.toFloat())).coerceIn(0f, 1f)
                                    val s = 1f + proximity * 0.06f
                                    scaleX = s
                                    scaleY = s
                                    translationX = overX * 0.15f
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
 * 下滑折叠后的底部边缘极简迷你胶囊（支持点击/上滑还原、左右轻滑直接切主页面）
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
    var isDragging by remember { mutableStateOf(false) }
    var liveX by remember { mutableFloatStateOf(0f) }
    var liveY by remember { mutableFloatStateOf(0f) }

    val triggerPx = with(density) { 24.dp.toPx() }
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
                    translationX = if (isDragging) liveX else dragXAnim.value
                    translationY = if (isDragging) liveY else dragYAnim.value
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var totalDx = 0f
                        var totalDy = 0f
                        var locked = GestureMotionPhysics.LockedAxis.NONE
                        liveX = 0f
                        liveY = 0f
                        isDragging = true
                        try {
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
                                        liveX = GestureMotionPhysics.applyLogResistance(totalDx, logCPx, logDPx)
                                    } else if (locked == GestureMotionPhysics.LockedAxis.VERTICAL && totalDy < 0f) {
                                        change.consume()
                                        liveY = GestureMotionPhysics.applyLogResistance(totalDy, logCPx, logDPx)
                                    }
                                }
                            }
                        } finally {
                            val snapX = liveX
                            val snapY = liveY
                            isDragging = false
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
                                dragXAnim.snapTo(snapX)
                                dragYAnim.snapTo(snapY)
                                launch { dragXAnim.animateTo(0f, GestureMotionPhysics.horizontalSpring()) }
                                launch { dragYAnim.animateTo(0f, GestureMotionPhysics.verticalSpring()) }
                            }
                        }
                    }
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
            tonalElevation = 4.dp,
            shadowElevation = 5.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 6.dp),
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
 * 3.0.5 美化版「场景感知快捷面板 (Context-Aware Quick Scenario Deck)」：
 * - 按当前所在页面自动展示对应专属功能（相册 / 搜索 / 任务 / 设置），支持顶部分段胶囊点切或面板内左右滑切换
 * - 顶部 Luminous 动态主色光晕 + 彩光语义图标徽章 + 16ms 交错阶梯浮现 + 零抖动下拉实时跟手关闭
 */
@Composable
fun QuickScenarioDeckOverlay(
    visible: Boolean,
    activeTabIndex: Int,
    onSwitchTab: (Int) -> Unit,
    onDismiss: () -> Unit,
    onSelectScenario: (QuickScenarioAction) -> Unit
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val isDarkCanvas = LocalIsDarkCanvas.current
    val scope = rememberCoroutineScope()

    val liveNavBottomPx = WindowInsets.navigationBars.getBottom(density)
    var stableNavBottomPx by remember { mutableIntStateOf(liveNavBottomPx) }
    if (liveNavBottomPx > 0) stableNavBottomPx = liveNavBottomPx
    val stableNavBottomDp = with(density) { stableNavBottomPx.toDp() }

    val safeTab = activeTabIndex.coerceIn(0, 3)
    val currentTab by rememberUpdatedState(safeTab)
    val currentOnSwitchTab by rememberUpdatedState(onSwitchTab)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    val tabLabels = remember(strings) {
        listOf(strings.navGallery, strings.navSearch, strings.navTasks, strings.navSettings)
    }
    val tabAccents = remember(isDarkCanvas) {
        if (isDarkCanvas) DECK_TAB_ACCENTS_DARK else DECK_TAB_ACCENTS_LIGHT
    }
    val activeAccent = tabAccents.getOrElse(safeTab) { MaterialTheme.colorScheme.primary }

    val sheetDragXAnim = remember { Animatable(0f) }
    val sheetDragYAnim = remember { Animatable(0f) }
    var isDeckDragging by remember { mutableStateOf(false) }
    var liveDeckX by remember { mutableFloatStateOf(0f) }
    var liveDeckY by remember { mutableFloatStateOf(0f) }

    val dismissThresholdPx = with(density) { 54.dp.toPx() }
    val horizSwitchPx = with(density) { 56.dp.toPx() }
    val horizVelPx = with(density) { 260.dp.toPx() }
    val dismissVelPx = with(density) { 420.dp.toPx() }
    val viewportEstPx = with(density) { 380.dp.toPx() }
    val logCPx = with(density) { 20.dp.toPx() }
    val logDPx = with(density) { 78.dp.toPx() }
    val slopPx = with(density) { 6.dp.toPx() }

    LaunchedEffect(visible) {
        if (visible) {
            isDeckDragging = false
            liveDeckX = 0f
            liveDeckY = 0f
            sheetDragXAnim.snapTo(0f)
            sheetDragYAnim.snapTo(0f)
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(140))
    ) {
        val colorScheme = MaterialTheme.colorScheme
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val dy = if (isDeckDragging) liveDeckY else sheetDragYAnim.value
                    alpha = GestureMotionPhysics.pullDownBackdropAlpha(dy, viewportEstPx)
                }
                .background(colorScheme.scrim.copy(alpha = if (isDarkCanvas) 0.54f else 0.34f))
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
                    .padding(horizontal = 14.dp)
                    .graphicsLayer {
                        val dx = if (isDeckDragging) liveDeckX else sheetDragXAnim.value
                        val dy = if (isDeckDragging) liveDeckY else sheetDragYAnim.value
                        translationX = dx * 0.42f
                        translationY = dy
                        val sDown = GestureMotionPhysics.pullDownScale(dy, viewportEstPx, minScale = 0.91f)
                        val sHoriz = GestureMotionPhysics.horizontalScale(dx / viewportEstPx, maxShrink = 0.04f)
                        val s = sDown * sHoriz
                        scaleX = s
                        scaleY = s
                        rotationX = ((-dy / viewportEstPx) * 8f).coerceIn(-8f, 8f)
                        rotationY = GestureMotionPhysics.horizontalRotationY(dx / viewportEstPx, maxDeg = 7f)
                        cameraDistance = 12f * this.density
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var totalDx = 0f
                            var totalDy = 0f
                            var locked = GestureMotionPhysics.LockedAxis.NONE
                            liveDeckX = 0f
                            liveDeckY = 0f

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
                                            if (locked != GestureMotionPhysics.LockedAxis.NONE) {
                                                isDeckDragging = true
                                            }
                                        }
                                        when (locked) {
                                            GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                                change.consume()
                                                val atEdge = (currentTab == 0 && totalDx > 0f) || (currentTab == 3 && totalDx < 0f)
                                                liveDeckX = if (atEdge) {
                                                    GestureMotionPhysics.applyLogResistance(totalDx, logCPx, logDPx)
                                                } else {
                                                    totalDx
                                                }
                                            }
                                            GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                                change.consume()
                                                liveDeckY = if (totalDy >= 0f) {
                                                    totalDy
                                                } else {
                                                    GestureMotionPhysics.applyLogResistance(totalDy, logCPx, logDPx)
                                                }
                                            }
                                            GestureMotionPhysics.LockedAxis.NONE -> Unit
                                        }
                                    }
                                }
                            } finally {
                                val vel = tracker.calculateVelocity()
                                val snapX = liveDeckX
                                val snapY = liveDeckY
                                isDeckDragging = false
                                when (locked) {
                                    GestureMotionPhysics.LockedAxis.HORIZONTAL -> {
                                        // 左滑切下一页（相册→搜索），右滑切上一页（搜索→相册）
                                        val nextDelta = when {
                                            totalDx <= -horizSwitchPx || vel.x <= -horizVelPx -> 1
                                            totalDx >= horizSwitchPx || vel.x >= horizVelPx -> -1
                                            else -> 0
                                        }
                                        val nextIdx = (currentTab + nextDelta).coerceIn(0, 3)
                                        if (nextIdx != currentTab) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            currentOnSwitchTab(nextIdx)
                                        }
                                        scope.launch {
                                            sheetDragXAnim.snapTo(snapX)
                                            sheetDragXAnim.animateTo(
                                                targetValue = 0f,
                                                animationSpec = GestureMotionPhysics.horizontalSpring(),
                                                initialVelocity = vel.x * 0.25f
                                            )
                                        }
                                    }
                                    GestureMotionPhysics.LockedAxis.VERTICAL -> {
                                        if (totalDy >= dismissThresholdPx || vel.y >= dismissVelPx) {
                                            currentOnDismiss()
                                        } else {
                                            scope.launch {
                                                sheetDragYAnim.snapTo(snapY)
                                                sheetDragYAnim.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec = GestureMotionPhysics.verticalSpring(),
                                                    initialVelocity = vel.y * 0.25f
                                                )
                                            }
                                        }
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
                    colorScheme.surfaceContainerLow.copy(alpha = 0.96f)
                } else {
                    colorScheme.surface.copy(alpha = 0.97f)
                },
                tonalElevation = 8.dp,
                shadowElevation = 14.dp,
                border = BorderStroke(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(
                            activeAccent.copy(alpha = if (isDarkCanvas) 0.42f else 0.30f),
                            colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    )
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            // 顶部 Luminous 环境主色柔光晕
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        activeAccent.copy(alpha = if (isDarkCanvas) 0.22f else 0.12f),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.5f, 0f),
                                    radius = size.width * 0.72f
                                ),
                                radius = size.width * 0.72f,
                                center = Offset(size.width * 0.5f, 0f)
                            )
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 15.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 顶部拖拽把手 + 上下文标题
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(3.5.dp)
                                    .clip(CircleShape)
                                    .background(activeAccent.copy(alpha = 0.45f))
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(activeAccent)
                                    )
                                    val activeTitle = tabLabels.getOrElse(safeTab) { "" }
                                    Text(
                                        text = if (strings.isEnglish) "$activeTitle Quick Actions" else "${activeTitle}快捷功能",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (strings.isEnglish) "Swipe ◀▶ / ▼" else "左右切页 · 下滑关闭",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // 四大场景分页指示胶囊条（点按或左右滑动切换各页专属快捷面板）
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = CircleShape,
                            color = colorScheme.surfaceContainerHigh.copy(alpha = if (isDarkCanvas) 0.72f else 0.82f),
                            border = BorderStroke(0.6.dp, colorScheme.outlineVariant.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                tabLabels.forEachIndexed { idx, label ->
                                    val selected = idx == safeTab
                                    val pillAccent = tabAccents.getOrElse(idx) { colorScheme.primary }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) pillAccent.copy(alpha = if (isDarkCanvas) 0.28f else 0.16f)
                                                else Color.Transparent
                                            )
                                            .clickable {
                                                if (!selected) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onSwitchTab(idx)
                                                }
                                            }
                                            .padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) pillAccent else colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        // 对应页面的 2×3 彩光质感快捷卡片（带方向平滑切换 + 16ms 交错入场）
                        AnimatedContent(
                            targetState = safeTab,
                            transitionSpec = {
                                val dir = if (targetState > initialState) 1 else -1
                                (slideInHorizontally(tween(240, easing = FluidDeckEasing)) { (it * 0.20f * dir).toInt() } +
                                    scaleIn(initialScale = 0.96f, animationSpec = tween(240, easing = FluidDeckEasing)) +
                                    fadeIn(tween(170))) togetherWith
                                    (slideOutHorizontally(tween(180, easing = FluidDeckEasing)) { (-it * 0.16f * dir).toInt() } +
                                        scaleOut(targetScale = 0.96f, animationSpec = tween(180)) +
                                        fadeOut(tween(130)))
                            },
                            label = "quick_scenario_tab_content"
                        ) { pageTab ->
                            val rows = remember(pageTab) { quickTilesForTab(pageTab).chunked(3) }
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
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
                                                isDarkCanvas = isDarkCanvas,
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

@Composable
private fun StaggeredScenarioCard(
    spec: QuickScenarioTileSpec,
    staggerIndex: Int,
    isEnglish: Boolean,
    isDarkCanvas: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val progress = remember(spec.action) { Animatable(0f) }
    val enterOffsetPx = with(LocalDensity.current) { 18.dp.toPx() }
    val tileAccent = if (isDarkCanvas) spec.accentDark else spec.accentLight
    val colorScheme = MaterialTheme.colorScheme

    LaunchedEffect(spec.action) {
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
            val s = 0.94f + 0.06f * p
            scaleX = s
            scaleY = s
        },
        shape = RoundedCornerShape(20.dp),
        color = Color.Transparent,
        border = BorderStroke(
            width = 0.85.dp,
            brush = Brush.verticalGradient(
                listOf(
                    tileAccent.copy(alpha = if (isDarkCanvas) 0.34f else 0.24f),
                    colorScheme.outlineVariant.copy(alpha = if (isDarkCanvas) 0.28f else 0.42f)
                )
            )
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = if (isDarkCanvas) {
                            listOf(
                                tileAccent.copy(alpha = 0.14f),
                                colorScheme.surfaceContainerHigh.copy(alpha = 0.86f)
                            )
                        } else {
                            listOf(
                                tileAccent.copy(alpha = 0.09f),
                                colorScheme.surfaceContainerLow.copy(alpha = 0.96f)
                            )
                        }
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    tileAccent.copy(alpha = if (isDarkCanvas) 0.34f else 0.20f),
                                    tileAccent.copy(alpha = if (isDarkCanvas) 0.14f else 0.07f)
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = if (isEnglish) spec.labelEn else spec.labelZh,
                        tint = tileAccent,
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
}
