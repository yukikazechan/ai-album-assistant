package com.example.albumassistant.ui.screens.gallery

import com.example.albumassistant.domain.model.analysisNsfwText
import com.example.albumassistant.domain.model.buildBreadcrumbs
import com.example.albumassistant.domain.model.userVisibleTags
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.Velocity
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyColumnItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LightMode
import com.example.albumassistant.data.local.entity.TaskStatus
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.TextButton
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import com.example.albumassistant.domain.model.FolderNode
import com.example.albumassistant.domain.model.ImageAsset

/**
 * 相册主页面
 * 
 * 包含：
 * - 顶部应用栏（可选的返回按钮）
 * - 文件夹/图片网格
 * - 底部 FAB（开始分类）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onNavigateToSearch: (String) -> Unit = {},
    onNavigateToViewer: (ImageAsset) -> Unit,
    onOpenPrivacyVault: () -> Unit = {},
    onHideBottomBar: (Boolean) -> Unit,
    navigateToTarget: com.example.albumassistant.ui.navigation.NavigateToTarget? = null,
    onNavigateToTargetConsumed: () -> Unit = {},
    pendingViewScenario: String? = null,
    onPendingViewScenarioConsumed: () -> Unit = {},
    hasStoragePermission: Boolean = true,
    onRequestStoragePermission: () -> Unit = {},
    viewModel: GalleryViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val alistSyncConfig by viewModel.alistSyncConfig.collectAsState()
    val alistSyncState by viewModel.alistSyncState.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val displayPreferences = remember(context) { context.getSharedPreferences("gallery_display", android.content.Context.MODE_PRIVATE) }
    var showAnalysis by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(displayPreferences.getBoolean("show_analysis", true)) }
    var showFormatBadges by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(displayPreferences.getBoolean("show_format_badges", true))
    }
    var showCloudSyncStatus by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(displayPreferences.getBoolean("show_cloud_sync_status", true))
    }
    val isCloudBadgeTrackingEnabled = alistSyncConfig.enabled || alistSyncState.isSyncing ||
        uiState.sourceMode.equals("alist", ignoreCase = true) ||
        uiState.currentPath.startsWith("alist://")
    val resolveFolderSyncBadge: (FolderNode) -> com.example.albumassistant.data.service.CloudSyncBadgeState = { folder ->
        if (!showCloudSyncStatus || !isCloudBadgeTrackingEnabled || folder.path.startsWith("favorites://")) {
            com.example.albumassistant.data.service.CloudSyncBadgeState.NONE
        } else {
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFolderSyncBadge(
                folderPath = folder.path,
                isAlistSourceEnabled = isCloudBadgeTrackingEnabled,
                config = alistSyncConfig,
                state = alistSyncState
            )
        }
    }
    val resolveFileSyncBadge: (ImageAsset) -> com.example.albumassistant.data.service.CloudSyncBadgeState = { image ->
        if (!showCloudSyncStatus || !isCloudBadgeTrackingEnabled) {
            com.example.albumassistant.data.service.CloudSyncBadgeState.NONE
        } else {
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveFileSyncBadge(
                path = image.path,
                isAlistSourceEnabled = isCloudBadgeTrackingEnabled,
                config = alistSyncConfig,
                state = alistSyncState
            )
        }
    }
    var hideDotFolders by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(displayPreferences.getBoolean("hide_dot_folders", true))
    }
    var useBottomSheetMenu by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(displayPreferences.getBoolean("gallery_menu_bottom_sheet", true))
    }
    var gridColumnCount by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableIntStateOf(
            displayPreferences.getInt("gallery_grid_columns", 3).coerceIn(2, 16)
        )
    }
    var lastPhotoStreamMode by remember {
        mutableStateOf(
            if (displayPreferences.getString("gallery_last_photo_mode", "timeline") == "waterfall") {
                ViewMode.WATERFALL
            } else {
                ViewMode.TIMELINE
            }
        )
    }
    var lastFolderBrowseMode by remember {
        mutableStateOf(
            if (displayPreferences.getString("gallery_last_folder_mode", "gallery") == "list") {
                ViewMode.LIST
            } else {
                ViewMode.GALLERY
            }
        )
    }
    var prevGalleryPath by remember { mutableStateOf(uiState.currentPath) }
    androidx.compose.runtime.LaunchedEffect(uiState.viewMode, uiState.currentPath) {
        if (uiState.currentPath.isEmpty()) {
            // 从子目录返回根目录时，若此前在子目录切过时间轴/瀑布流，自动回到「文件夹」Tab，不意外跳去「照片」全库流
            if (prevGalleryPath.isNotEmpty() &&
                (uiState.viewMode == ViewMode.TIMELINE || uiState.viewMode == ViewMode.WATERFALL)
            ) {
                viewModel.setViewMode(lastFolderBrowseMode)
            } else if (uiState.viewMode == ViewMode.TIMELINE || uiState.viewMode == ViewMode.WATERFALL) {
                lastPhotoStreamMode = uiState.viewMode
                displayPreferences.edit().putString(
                    "gallery_last_photo_mode",
                    if (uiState.viewMode == ViewMode.WATERFALL) "waterfall" else "timeline"
                ).apply()
            } else {
                val resolvedFolderMode = if (uiState.viewMode == ViewMode.LIST) ViewMode.LIST else ViewMode.GALLERY
                lastFolderBrowseMode = resolvedFolderMode
                displayPreferences.edit().putString(
                    "gallery_last_folder_mode",
                    if (resolvedFolderMode == ViewMode.LIST) "list" else "gallery"
                ).apply()
            }
        } else {
            if (uiState.viewMode == ViewMode.TIMELINE || uiState.viewMode == ViewMode.WATERFALL) {
                lastPhotoStreamMode = uiState.viewMode
                displayPreferences.edit().putString(
                    "gallery_last_photo_mode",
                    if (uiState.viewMode == ViewMode.WATERFALL) "waterfall" else "timeline"
                ).apply()
            } else if (uiState.viewMode == ViewMode.LIST || uiState.viewMode == ViewMode.GALLERY || uiState.viewMode == ViewMode.GRID) {
                val resolvedFolderMode = if (uiState.viewMode == ViewMode.LIST) ViewMode.LIST else ViewMode.GALLERY
                lastFolderBrowseMode = resolvedFolderMode
                displayPreferences.edit().putString(
                    "gallery_last_folder_mode",
                    if (resolvedFolderMode == ViewMode.LIST) "list" else "gallery"
                ).apply()
            }
        }
        prevGalleryPath = uiState.currentPath
    }

    var showViewModeMenu by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(uiState.currentPath, uiState.hasSelection) {
        showViewModeMenu = false
    }

    var folderImmersiveEnabled by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(displayPreferences.getBoolean("folder_immersive_enabled", true))
    }

    // 折叠月份集合（时间轴模式点击月份标题即可折叠/展开，快速跳到早年月份）
    var collapsedMonths by remember { mutableStateOf<Set<String>>(emptySet()) }

    val isPhotoStreamMode = uiState.viewMode == ViewMode.TIMELINE || uiState.viewMode == ViewMode.WATERFALL
    val isInSubfolder = uiState.currentPath.isNotEmpty()
    // 首页照片流 & 文件夹/子文件夹开启专属沉浸模式均使用零抖动悬浮顶栏 + 自动沉浸
    val isImmersiveEligible = (isPhotoStreamMode && !isInSubfolder) || (isInSubfolder && folderImmersiveEnabled)
    var isImmersiveChromeHidden by remember { mutableStateOf(false) }
    var lastImmersiveWakeMs by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }

    // 锁存系统状态栏高度：进入全屏隐藏 systemBars 瞬间顶栏高度不坍塌，彻底消除沉浸动画跳动
    val density = androidx.compose.ui.platform.LocalDensity.current
    val liveStatusBarTopPx = WindowInsets.statusBars.getTop(density)
    var stableStatusBarTopPx by remember { androidx.compose.runtime.mutableIntStateOf(liveStatusBarTopPx) }
    if (liveStatusBarTopPx > 0) {
        stableStatusBarTopPx = liveStatusBarTopPx
    }
    val stableStatusBarTopDp = with(density) { stableStatusBarTopPx.toDp() }
    var measuredTopBarHeightPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val measuredTopBarHeightDp = with(density) { measuredTopBarHeightPx.toDp() }
    val fallbackOverlayTopPaddingDp = when {
        !isImmersiveEligible -> 0.dp
        isInSubfolder && !uiState.hasSelection -> stableStatusBarTopDp + 114.dp
        else -> stableStatusBarTopDp + 64.dp
    }
    val targetOverlayTopPaddingDp = when {
        !isImmersiveEligible -> 0.dp
        isImmersiveChromeHidden && !uiState.hasSelection && !uiState.isPasteMode -> 8.dp
        measuredTopBarHeightPx > 0 -> measuredTopBarHeightDp
        else -> fallbackOverlayTopPaddingDp
    }
    val floatingOverlayTopPaddingDp by androidx.compose.animation.core.animateDpAsState(
        targetValue = targetOverlayTopPaddingDp,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 230,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
        label = "gallery_immersive_top_padding"
    )

    // 下拉顶部进入隐私空间（橡胶阻尼偏移）
    val hapticFeedback = androidx.compose.ui.platform.LocalHapticFeedback.current
    val pullVaultTriggerPx = with(density) { 86.dp.toPx() }
    val pullVaultMaxPx = with(density) { 128.dp.toPx() }
    var pullVaultOffsetPx by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var pullVaultHapticFired by remember { mutableStateOf(false) }

    // 返回前台（如从系统相机拍完照、或从隐私空间收回返回）静默检测并同步最新相册
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.onScreenResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 不满足沉浸条件、进入多选/粘贴模式时自动退出沉浸态
    androidx.compose.runtime.LaunchedEffect(isImmersiveEligible, uiState.hasSelection, uiState.isPasteMode) {
        if (!isImmersiveEligible || uiState.hasSelection || uiState.isPasteMode) {
            isImmersiveChromeHidden = false
            lastImmersiveWakeMs = System.currentTimeMillis()
        }
    }

    // 进入多选、粘贴或全屏沉浸态时隐藏底部悬浮导航胶囊
    val shouldHideFloatingNavBar = uiState.hasSelection || uiState.isPasteMode || (isImmersiveEligible && isImmersiveChromeHidden)
    androidx.compose.runtime.LaunchedEffect(shouldHideFloatingNavBar) {
        onHideBottomBar(shouldHideFloatingNavBar)
    }

    // 真正全屏沉浸：延迟 70ms 再通知 WindowManager 隐藏系统栏，与手指拖拽首帧解耦防卡顿抖动
    val hostView = androidx.compose.ui.platform.LocalView.current
    val enableSystemImmersive = isImmersiveEligible && isImmersiveChromeHidden && !uiState.hasSelection && !uiState.isPasteMode
    androidx.compose.runtime.LaunchedEffect(enableSystemImmersive) {
        val window = (context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val controller = androidx.core.view.WindowInsetsControllerCompat(window, hostView)
        controller.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (enableSystemImmersive) {
            kotlinx.coroutines.delay(70L)
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            onHideBottomBar(false)
            val window = (context as? android.app.Activity)?.window
            if (window != null) {
                androidx.core.view.WindowInsetsControllerCompat(window, hostView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    var prevStoragePermission by remember { mutableStateOf(hasStoragePermission) }
    androidx.compose.runtime.LaunchedEffect(hasStoragePermission) {
        if (hasStoragePermission && !prevStoragePermission) {
            viewModel.refresh()
        }
        prevStoragePermission = hasStoragePermission
    }
    
    // 从其他页面跳转过来时自动导航到指定目录（去重，避免重复触发导致回顶）
    var lastHandledNavigateTarget by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(navigateToTarget) {
        if (navigateToTarget != null) {
            val key = "${navigateToTarget.dirPath}#${navigateToTarget.imageName ?: ""}"
            if (key != lastHandledNavigateTarget) {
                if (navigateToTarget.dirPath.isEmpty() && navigateToTarget.imageName == null) {
                    viewModel.navigateTo("")
                } else {
                    viewModel.navigateTo(
                        path = navigateToTarget.dirPath,
                        scrollToImage = navigateToTarget.imageName
                    )
                }
                lastHandledNavigateTarget = key
                onNavigateToTargetConsumed()
            }
        }
    }
    
    val gridState = androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.foundation.lazy.grid.LazyGridState.Saver
    ) { androidx.compose.foundation.lazy.grid.LazyGridState() }
    val listState = androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.foundation.lazy.LazyListState.Saver
    ) { androidx.compose.foundation.lazy.LazyListState() }
    val staggeredState = androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState()

    // 仅在用户点击“排序项”时回顶，避免切页返回误触发
    val sortScrollScope = androidx.compose.runtime.rememberCoroutineScope()
    var pendingSortScrollTop by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(pendingSortScrollTop) {
        if (pendingSortScrollTop > 0) {
            kotlinx.coroutines.delay(100)
            gridState.scrollToItem(0)
            listState.scrollToItem(0)
            pendingSortScrollTop = 0
        }
    }
    
    // Classification Confirmation Sheet
    var showClassifyDialog by remember { mutableStateOf(false) }
    var classifyCount by remember { mutableStateOf(0) }
    var classifySelectionScope by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(pendingViewScenario) {
        val rawScenario = pendingViewScenario ?: return@LaunchedEffect
        val action = rawScenario.substringBefore('#')
        when (action) {
            // 原位保留当前目录层级：根目录切照片流仍留根目录，子目录切照片流仍留当前子目录！
            "photos" -> {
                viewModel.setViewMode(lastPhotoStreamMode)
                isImmersiveChromeHidden = false
                lastImmersiveWakeMs = System.currentTimeMillis()
            }
            "folders" -> {
                viewModel.setViewMode(lastFolderBrowseMode)
                isImmersiveChromeHidden = false
                lastImmersiveWakeMs = System.currentTimeMillis()
            }
            "refresh" -> {
                viewModel.refresh()
            }
            "menu" -> {
                showMenu = true
            }
        }
        onPendingViewScenarioConsumed()
    }
    var showJumpDialog by remember { mutableStateOf(false) }
    var jumpPathInput by remember { mutableStateOf("") }
    var showClearCurrentPathDialog by remember { mutableStateOf(false) }
    var showClearSelectionDialog by remember { mutableStateOf(false) }
    var skipClearCurrentPathPrompt by remember { mutableStateOf(false) }
    var skipClearSelectionPrompt by remember { mutableStateOf(false) }

    var suppressClearCurrentPathPromptInSession by remember { mutableStateOf(false) }
    var suppressClearSelectionPromptInSession by remember { mutableStateOf(false) }
    val shouldPromptClearCurrentPath = !suppressClearCurrentPathPromptInSession
    val shouldPromptClearSelection = !suppressClearSelectionPromptInSession

    if (showClassifyDialog) {
        val targetSummary = if (classifySelectionScope && uiState.hasSelection) {
            val dirCount = uiState.selectedFolderPaths.size
            val imgCount = uiState.selectedIds.size
            buildList {
                if (dirCount > 0) add("$dirCount 个选中文件夹（含子目录）")
                if (imgCount > 0) add("$imgCount 张选中图片")
            }.joinToString(" 与 ").ifEmpty { "$classifyCount 项选中内容" }
        } else {
            "当前文件夹及全部子目录"
        }
        val outputPreview = if (uiState.currentPath.startsWith("alist://")) {
            runCatching { com.example.albumassistant.domain.model.remoteAlbumRoot("", uiState.albumsRoot, uiState.currentPath) }
                .getOrElse { "当前目录" }
        } else uiState.albumsRoot.ifBlank { "原目录" }

        val isSelectedImagesOnly = classifySelectionScope && uiState.hasSelection && uiState.selectedFolderPaths.isEmpty()

        com.example.albumassistant.ui.components.StartClassifyBottomSheet(
            targetSummary = targetSummary,
            isSelectedImagesOnly = isSelectedImagesOnly,
            defaultTaskMode = uiState.taskMode,
            defaultMoveMode = uiState.moveMode,
            defaultSkipProcessed = uiState.skipProcessed,
            outputPreview = outputPreview,
            classificationDepth = uiState.classificationDepth,
            onUpdateMoveMode = { viewModel.updateMoveMode(it) },
            onOpenCrossFolderOrganize = { viewModel.openCrossFolderOrganizeSheet() },
            onConfirm = { chosenMode, chosenSkip ->
                showClassifyDialog = false
                if (classifySelectionScope && uiState.hasSelection) {
                    viewModel.classifySelectedImages(
                        overrideTaskMode = chosenMode,
                        overrideSkipProcessed = chosenSkip
                    )
                } else {
                    viewModel.startClassification(
                        overrideTaskMode = chosenMode,
                        overrideSkipProcessed = chosenSkip
                    )
                }
            },
            onDismiss = { showClassifyDialog = false }
        )
    }

    if (uiState.showCrossFolderTagSheet) {
        com.example.albumassistant.ui.components.CrossFolderTagBottomSheet(
            folderGroups = uiState.photoFolderGroups,
            isLoadingGroups = uiState.isLoadingPhotoFolderGroups,
            isLaunching = uiState.isLaunchingCrossFolderTag,
            activeEngineSummary = uiState.activeEngineSummary,
            alistEnabled = uiState.sourceMode == "alist" && uiState.alistUrl.isNotBlank(),
            defaultSkipProcessed = uiState.skipProcessed,
            onDismiss = { viewModel.dismissCrossFolderTagSheet() },
            onStartTagging = { paths, mode, skip ->
                viewModel.startCrossFolderTagging(paths, mode, skip)
            }
        )
    }

    if (uiState.showCrossFolderSheet) {
        com.example.albumassistant.ui.components.CrossFolderOrganizeBottomSheet(
            folderGroups = uiState.labeledFolderGroups,
            isLoadingGroups = uiState.isLoadingFolderGroups,
            isLaunching = uiState.isLaunchingCrossFolder,
            defaultLocalTarget = uiState.albumsRoot,
            defaultMoveMode = uiState.moveMode,
            defaultDepth = uiState.classificationDepth,
            onDismiss = { viewModel.dismissCrossFolderOrganizeSheet() },
            onStartOrganize = { paths, isLocal, target, move, depth, includeOrg, normFirst ->
                viewModel.startCrossFolderOrganize(
                    selectedImagePaths = paths,
                    isLocalScope = isLocal,
                    targetRootDir = target,
                    moveMode = move,
                    subcategoryDepth = depth,
                    includeAlreadyOrganized = includeOrg,
                    normalizeBeforeOrganize = normFirst
                )
            }
        )
    }
    
    if (showDeleteDialog) {
        val hasAlistTarget = (uiState.selectedIds + uiState.selectedFolderPaths).any { it.startsWith("alist://") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(if (hasAlistTarget) "删除 AList 远程文件" else "删除选中项") },
            text = {
                Text(
                    if (hasAlistTarget) {
                        "将从 AList 网盘删除 ${uiState.selectedCount} 个选中项（包含文件夹及内容），此操作无法撤销。"
                    } else {
                        "将删除 ${uiState.selectedCount} 个选中项。文件夹及其内容也会删除，此操作无法撤销。"
                    }
                )
            },
            confirmButton = { TextButton(onClick = {
                showDeleteDialog = false
                viewModel.deleteSelectedItems()
            }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text("取消") } }
        )
    }

    // Handle system back press
    androidx.activity.compose.BackHandler(enabled = uiState.hasSelection || uiState.isPasteMode || uiState.currentPath.isNotEmpty()) {
        when {
            uiState.hasSelection -> viewModel.clearSelection()
            uiState.isPasteMode -> viewModel.cancelPaste()
            else -> viewModel.navigateUp()
        }
    }
    
    val snackbarHostState = remember { SnackbarHostState() }
    val galleryFeedback = remember(uiState.message, uiState.error, uiState.images.size, uiState.folders.size, uiState.isPasteMode) {
        val raw = listOfNotNull(uiState.message, uiState.error).joinToString("\n")
        if (raw.isNotEmpty() && (uiState.message != null || uiState.images.isNotEmpty() || uiState.folders.isNotEmpty() || uiState.isPasteMode)) {
            raw
        } else null
    }
    com.example.albumassistant.ui.components.TransientSnackbarEffect(
        message = galleryFeedback,
        onConsumed = { viewModel.clearMessage() },
        hostState = snackbarHostState
    )
    var localToastMessage by remember { mutableStateOf<String?>(null) }
    com.example.albumassistant.ui.components.TransientSnackbarEffect(
        message = localToastMessage,
        onConsumed = { localToastMessage = null },
        hostState = snackbarHostState,
        durationMs = 1500L
    )
    var sortHintReady by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(uiState.sortBy, uiState.sortOrder) {
        if (sortHintReady) {
            localToastMessage = "已按${uiState.sortBy.label}${if (uiState.sortOrder == SortOrder.ASC) "升序" else "降序"}"
        } else {
            sortHintReady = true
        }
    }

    val anyOverlayOpen = showMenu || showViewModeMenu || showJumpDialog || showClassifyDialog || showDeleteDialog ||
        showClearCurrentPathDialog || showClearSelectionDialog ||
        uiState.showCrossFolderSheet || uiState.showCrossFolderTagSheet || uiState.showFolderConvertSheet

    // 首页照片流或文件夹/子文件夹沉浸态无操作 3 秒自动隐藏顶栏、底栏与系统状态栏
    androidx.compose.runtime.LaunchedEffect(
        isImmersiveEligible, isImmersiveChromeHidden, lastImmersiveWakeMs,
        anyOverlayOpen, uiState.hasSelection, uiState.isPasteMode, uiState.isLoading, uiState.images.isNotEmpty(), uiState.folders.isNotEmpty()
    ) {
        if (isImmersiveEligible && !isImmersiveChromeHidden && !anyOverlayOpen &&
            !uiState.hasSelection && !uiState.isPasteMode && !uiState.isLoading &&
            (uiState.images.isNotEmpty() || uiState.folders.isNotEmpty())
        ) {
            kotlinx.coroutines.delay(3000L)
            if (pullVaultOffsetPx <= 4f) {
                isImmersiveChromeHidden = true
            }
        }
    }

    val canPullDownToVault = !uiState.hasSelection && !uiState.isPasteMode && !uiState.isLoading && !anyOverlayOpen
    val galleryNestedScroll = remember(
        isImmersiveEligible, canPullDownToVault, pullVaultTriggerPx, pullVaultMaxPx,
        uiState.hasSelection, uiState.isPasteMode
    ) {
        object : NestedScrollConnection {
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                if (source != NestedScrollSource.Drag) return androidx.compose.ui.geometry.Offset.Zero
                if (pullVaultOffsetPx > 0f && available.y < 0f) {
                    val next = (pullVaultOffsetPx + available.y).coerceAtLeast(0f)
                    val consumedY = next - pullVaultOffsetPx
                    pullVaultOffsetPx = next
                    if (next < pullVaultTriggerPx) pullVaultHapticFired = false
                    return androidx.compose.ui.geometry.Offset(0f, consumedY)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }

            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                if (source != NestedScrollSource.Drag) return androidx.compose.ui.geometry.Offset.Zero
                if (isImmersiveEligible && !uiState.hasSelection && !uiState.isPasteMode) {
                    if (consumed.y < -14f && !isImmersiveChromeHidden) {
                        isImmersiveChromeHidden = true
                    } else if (consumed.y > 14f) {
                        if (isImmersiveChromeHidden) isImmersiveChromeHidden = false
                        lastImmersiveWakeMs = System.currentTimeMillis()
                    }
                }
                if (canPullDownToVault && available.y > 0f) {
                    if (isImmersiveChromeHidden) {
                        isImmersiveChromeHidden = false
                        lastImmersiveWakeMs = System.currentTimeMillis()
                    }
                    val next = (pullVaultOffsetPx + available.y * 0.48f).coerceIn(0f, pullVaultMaxPx)
                    pullVaultOffsetPx = next
                    if (next >= pullVaultTriggerPx && !pullVaultHapticFired) {
                        pullVaultHapticFired = true
                        hapticFeedback.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    }
                    return androidx.compose.ui.geometry.Offset(0f, available.y)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullVaultOffsetPx > 0f) {
                    val triggered = pullVaultOffsetPx >= pullVaultTriggerPx
                    pullVaultOffsetPx = 0f
                    pullVaultHapticFired = false
                    if (triggered) {
                        onOpenPrivacyVault()
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val galleryTopBarContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .background(
                    if (isImmersiveEligible) MaterialTheme.colorScheme.background.copy(alpha = 0.96f)
                    else MaterialTheme.colorScheme.background
                )
                .onGloballyPositioned { coords ->
                    val h = coords.size.height
                    if (h > 0 && h != measuredTopBarHeightPx) {
                        measuredTopBarHeightPx = h
                    }
                }
        ) {
            val isEnTop = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
            TopAppBar(
                windowInsets = if (isImmersiveEligible) {
                    WindowInsets(top = stableStatusBarTopPx)
                } else {
                    TopAppBarDefaults.windowInsets
                },
                title = {
                    if (uiState.hasSelection) {
                        Text(if (isEnTop) "${uiState.selectedCount} Selected" else "${uiState.selectedCount} 已选择")
                    } else if (uiState.currentPath.isEmpty()) {
                        val isPhotoStream = uiState.viewMode == ViewMode.TIMELINE || uiState.viewMode == ViewMode.WATERFALL
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            listOf(
                                true to (if (isEnTop) "Photos" else "照片"),
                                false to (if (isEnTop) "Folders" else "文件夹")
                            ).forEach { (photoTab, tabLabel) ->
                                val selected = isPhotoStream == photoTab
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (!selected) {
                                                viewModel.setViewMode(if (photoTab) lastPhotoStreamMode else lastFolderBrowseMode)
                                                isImmersiveChromeHidden = false
                                                lastImmersiveWakeMs = System.currentTimeMillis()
                                            }
                                        }
                                        .padding(horizontal = 2.dp, vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = tabLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onBackground
                                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Box(
                                        modifier = Modifier
                                            .width(if (selected) 16.dp else 0.dp)
                                            .height(2.5.dp)
                                            .clip(CircleShape)
                                            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                                    )
                                }
                            }
                        }
                    } else {
                        val normalizedCurrentPath = uiState.currentPath.trimEnd('/')
                        val titleText = when {
                            uiState.currentPath.startsWith("alist://") -> "AList"
                            normalizedCurrentPath == "/storage/emulated/0" ->
                                if (isEnTop) "Internal Storage" else "内部存储"
                            else -> normalizedCurrentPath.substringAfterLast('/').ifBlank {
                                if (isEnTop) "Local Storage" else "本地存储"
                            }
                        }
                        Text(
                            text = titleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                    navigationIcon = {
                        if (uiState.currentPath.isNotEmpty()) {
                            Row {
                                IconButton(onClick = { viewModel.navigateUp() }) {
                                    Icon(Icons.Default.ArrowBack, contentDescription = if (isEnTop) "Back" else "返回")
                                }

                            }
                        }
                    },
                    actions = {
                            if (uiState.hasSelection) {
                                // 多选模式顶栏精简为「全选 + 退出」，不再与底部操作栏重复堆叠三点菜单
                                Surface(
                                    modifier = Modifier.padding(end = 10.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Surface(
                                            onClick = { viewModel.toggleSelectAll() },
                                            shape = CircleShape,
                                            color = Color.Transparent
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.SelectAll,
                                                    contentDescription = if (isEnTop) "Select All" else "全选",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = if (isEnTop) "All" else "全选",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Surface(
                                            onClick = { viewModel.clearSelection() },
                                            shape = CircleShape,
                                            color = Color.Transparent
                                        ) {
                                            Box(
                                                modifier = Modifier.size(32.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Default.Close,
                                                    contentDescription = "取消选择",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                val isPhotoStream = uiState.viewMode == ViewMode.TIMELINE || uiState.viewMode == ViewMode.WATERFALL
                                val isPureFolderDir = isInSubfolder && uiState.images.isEmpty() && uiState.folders.isNotEmpty()
                                val normalizedMode = when {
                                    isPureFolderDir && isPhotoStream -> ViewMode.GALLERY
                                    uiState.viewMode == ViewMode.GRID -> ViewMode.GALLERY
                                    else -> uiState.viewMode
                                }
                                val viewIcon = when (normalizedMode) {
                                    ViewMode.TIMELINE -> Icons.Default.DateRange
                                    ViewMode.WATERFALL -> Icons.Default.Dashboard
                                    ViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                                    ViewMode.GRID, ViewMode.GALLERY -> Icons.Default.GridView
                                }
                                val viewDesc = when (normalizedMode) {
                                    ViewMode.TIMELINE -> if (isEnTop) "Timeline" else "时间轴"
                                    ViewMode.WATERFALL -> if (isEnTop) "Waterfall" else "瀑布流"
                                    ViewMode.LIST -> if (isEnTop) "List" else "列表"
                                    ViewMode.GRID, ViewMode.GALLERY -> if (isEnTop) "Grid" else "宫格"
                                }

                                Surface(
                                    modifier = Modifier.padding(end = 10.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        // 文件夹/子文件夹内：专属沉浸模式开关（开启后在当前目录与全部子目录持续保持专一沉浸）
                                        if (isInSubfolder) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (folderImmersiveEnabled) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                                        else Color.Transparent
                                                    )
                                                    .clickable {
                                                        val next = !folderImmersiveEnabled
                                                        folderImmersiveEnabled = next
                                                        displayPreferences.edit().putBoolean("folder_immersive_enabled", next).apply()
                                                        isImmersiveChromeHidden = next
                                                        lastImmersiveWakeMs = System.currentTimeMillis()
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (folderImmersiveEnabled) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                                    contentDescription = if (isEnTop) "Folder Immersion" else "目录沉浸",
                                                    tint = if (folderImmersiveEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }
                                        // 精简视图切换：
                                        // - 根目录「照片」：时间轴 ↔ 瀑布流（2 选 1 秒切）
                                        // - 根目录「文件夹」或纯目录层：宫格 ↔ 列表（2 选 1 秒切）
                                        // - 含图片的子目录：在顶栏内平滑展开 4 等分齐平切换条（宫格 / 瀑布流 / 时间轴 / 列表）
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (showViewModeMenu && isInSubfolder && !isPureFolderDir) {
                                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
                                                    } else Color.Transparent
                                                )
                                                .clickable {
                                                    if (!isInSubfolder && isPhotoStream) {
                                                        viewModel.setViewMode(
                                                            if (normalizedMode == ViewMode.TIMELINE) ViewMode.WATERFALL else ViewMode.TIMELINE
                                                        )
                                                    } else if (!isInSubfolder || isPureFolderDir) {
                                                        viewModel.setViewMode(
                                                            if (normalizedMode == ViewMode.LIST) ViewMode.GALLERY else ViewMode.LIST
                                                        )
                                                    } else {
                                                        showViewModeMenu = !showViewModeMenu
                                                    }
                                                    lastImmersiveWakeMs = System.currentTimeMillis()
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                viewIcon,
                                                contentDescription = viewDesc,
                                                tint = if (showViewModeMenu && isInSubfolder && !isPureFolderDir) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                        Box {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .clickable { showMenu = true },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Default.MoreVert,
                                                    contentDescription = "更多",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }

                                            // 经典下拉菜单模式（用户可在经典下拉菜单与新版底部面板间随时自由切换）
                                            androidx.compose.material3.DropdownMenu(
                                                expanded = showMenu && !useBottomSheetMenu,
                                                onDismissRequest = { showMenu = false },
                                                modifier = Modifier.heightIn(max = 520.dp)
                                            ) {
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text("刷新") },
                                                    onClick = {
                                                        showMenu = false
                                                        viewModel.refresh()
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text("返回根目录") },
                                                    onClick = {
                                                        showMenu = false
                                                        viewModel.navigateToRoot()
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text("跨目录批量打标") },
                                                    onClick = {
                                                        showMenu = false
                                                        viewModel.openCrossFolderTagSheet()
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text("跨目录统一整理") },
                                                    onClick = {
                                                        showMenu = false
                                                        viewModel.openCrossFolderOrganizeSheet()
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text("隐私空间") },
                                                    onClick = {
                                                        showMenu = false
                                                        onOpenPrivacyVault()
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text("切换明暗主题") },
                                                    onClick = {
                                                        showMenu = false
                                                        viewModel.toggleViewerBackground()
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text("跳转到路径") },
                                                    onClick = {
                                                        showMenu = false
                                                        jumpPathInput = uiState.currentPath.ifEmpty { "/storage/emulated/0" }
                                                        showJumpDialog = true
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text(if (showAnalysis) "隐藏分析信息（纯相册）" else "显示分析信息") },
                                                    onClick = {
                                                        showMenu = false
                                                        showAnalysis = !showAnalysis
                                                        displayPreferences.edit().putBoolean("show_analysis", showAnalysis).apply()
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text(if (hideDotFolders) "显示 . 开头文件夹" else "隐藏 . 开头文件夹") },
                                                    onClick = {
                                                        showMenu = false
                                                        hideDotFolders = !hideDotFolders
                                                        displayPreferences.edit().putBoolean("hide_dot_folders", hideDotFolders).apply()
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text(if (showFormatBadges) "隐藏格式小标签" else "显示格式小标签") },
                                                    onClick = {
                                                        showMenu = false
                                                        showFormatBadges = !showFormatBadges
                                                        displayPreferences.edit().putBoolean("show_format_badges", showFormatBadges).apply()
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text(if (showCloudSyncStatus) "隐藏云同步状态" else "显示云同步状态") },
                                                    onClick = {
                                                        showMenu = false
                                                        showCloudSyncStatus = !showCloudSyncStatus
                                                        displayPreferences.edit().putBoolean("show_cloud_sync_status", showCloudSyncStatus).apply()
                                                    }
                                                )
                                                androidx.compose.material3.HorizontalDivider()
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text(if (uiState.blurNsfw) "显示敏感内容" else "隐藏敏感内容") },
                                                    leadingIcon = {
                                                        Icon(
                                                            if (uiState.blurNsfw) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                                            contentDescription = null
                                                        )
                                                    },
                                                    onClick = {
                                                        showMenu = false
                                                        viewModel.toggleBlurNsfw()
                                                    }
                                                )
                                                androidx.compose.material3.HorizontalDivider()
                                                Text(
                                                    text = "排序方式",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                                )
                                                listOf(
                                                    SortBy.NAME to "名称",
                                                    SortBy.SIZE to "大小",
                                                    SortBy.TIME to "时间",
                                                    SortBy.NSFW to "NSFW 程度"
                                                ).forEach { (sort, label) ->
                                                    val isCurrent = uiState.sortBy == sort
                                                    androidx.compose.material3.DropdownMenuItem(
                                                        text = { Text(label) },
                                                        trailingIcon = if (isCurrent) {
                                                            {
                                                                Text(
                                                                    text = if (uiState.sortOrder == SortOrder.ASC) "↑" else "↓",
                                                                    color = MaterialTheme.colorScheme.primary
                                                                )
                                                            }
                                                        } else null,
                                                        onClick = {
                                                            showMenu = false
                                                            if (uiState.sortBy == sort) {
                                                                viewModel.toggleSortOrder()
                                                            } else {
                                                                viewModel.setSortBy(sort)
                                                            }
                                                            pendingSortScrollTop += 1
                                                        }
                                                    )
                                                }
                                                androidx.compose.material3.HorizontalDivider()
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            "切换新版底部面板",
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    },
                                                    onClick = {
                                                        useBottomSheetMenu = true
                                                        displayPreferences.edit().putBoolean("gallery_menu_bottom_sheet", true).apply()
                                                        showMenu = true
                                                    }
                                                )
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            "清除此目录数据",
                                                            color = MaterialTheme.colorScheme.error
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            Icons.Default.DeleteForever,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.error
                                                        )
                                                    },
                                                    onClick = {
                                                        showMenu = false
                                                        if (shouldPromptClearCurrentPath) {
                                                            showClearCurrentPathDialog = true
                                                        } else {
                                                            viewModel.clearCurrentPathData()
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    )
                )

                val showSubfolderViewDock = showViewModeMenu && isInSubfolder &&
                    !uiState.hasSelection && !(uiState.images.isEmpty() && uiState.folders.isNotEmpty())
                val normalizedDockMode = when (uiState.viewMode) {
                    ViewMode.GRID -> ViewMode.GALLERY
                    else -> uiState.viewMode
                }
                AnimatedVisibility(
                    visible = showSubfolderViewDock,
                    enter = androidx.compose.animation.expandVertically(
                        androidx.compose.animation.core.tween(180)
                    ) + fadeIn(androidx.compose.animation.core.tween(150)),
                    exit = androidx.compose.animation.shrinkVertically(
                        androidx.compose.animation.core.tween(150)
                    ) + fadeOut(androidx.compose.animation.core.tween(120))
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(
                                Triple(ViewMode.GALLERY, Icons.Default.GridView, if (isEnTop) "Grid" else "宫格"),
                                Triple(ViewMode.WATERFALL, Icons.Default.Dashboard, if (isEnTop) "Waterfall" else "瀑布流"),
                                Triple(ViewMode.TIMELINE, Icons.Default.DateRange, if (isEnTop) "Timeline" else "时间轴"),
                                Triple(ViewMode.LIST, Icons.AutoMirrored.Filled.ViewList, if (isEnTop) "List" else "列表")
                            ).forEach { (mode, icon, label) ->
                                val active = normalizedDockMode == mode
                                Surface(
                                    onClick = {
                                        showViewModeMenu = false
                                        viewModel.setViewMode(mode)
                                        lastImmersiveWakeMs = System.currentTimeMillis()
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (!uiState.hasSelection && uiState.currentPath.isNotEmpty()) {
                    val breadcrumbs = remember(uiState.currentPath) { buildBreadcrumbs(uiState.currentPath) }
                    val canFlattenSubfolders = !uiState.currentPath.startsWith("alist://") &&
                        uiState.currentPath != GalleryViewModel.FAVORITE_IMAGES_PATH
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = if (isImmersiveEligible) Color.Transparent else MaterialTheme.colorScheme.background
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                breadcrumbs.forEachIndexed { index, segment ->
                                    val isLast = index == breadcrumbs.lastIndex
                                    Surface(
                                        onClick = {
                                            if (!isLast) viewModel.navigateTo(segment.path)
                                        },
                                        shape = CircleShape,
                                        color = if (isLast) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                                        else MaterialTheme.colorScheme.surfaceContainerLow
                                    ) {
                                        Text(
                                            text = segment.label,
                                            maxLines = 1,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isLast) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                    if (!isLast) {
                                        Text(
                                            text = "›",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 2.dp)
                                        )
                                    }
                                }
                            }
                            if (canFlattenSubfolders) {
                                Surface(
                                    onClick = {
                                        viewModel.toggleIncludeSubfoldersInFolder()
                                        lastImmersiveWakeMs = System.currentTimeMillis()
                                    },
                                    shape = CircleShape,
                                    color = if (uiState.includeSubfoldersInFolder) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.90f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                    border = BorderStroke(
                                        0.8.dp,
                                        if (uiState.includeSubfoldersInFolder) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Layers,
                                            contentDescription = null,
                                            tint = if (uiState.includeSubfoldersInFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = if (isEnTop) "Subdirs" else "含子目录",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (uiState.includeSubfoldersInFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val showCloudSyncStrip = showCloudSyncStatus && !uiState.hasSelection && (
                    alistSyncState.isSyncing || (
                        alistSyncConfig.enabled && uiState.currentPath.startsWith("alist://")
                        )
                    )
                if (showCloudSyncStrip) {
                    val isEnSyncStrip = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                    val stripBadgeState = when {
                        alistSyncState.isSyncing -> com.example.albumassistant.data.service.CloudSyncBadgeState.SYNCING
                        else -> com.example.albumassistant.data.service.CloudSyncBadgeState.CLOUD_ONLY
                    }
                    val stripText = when {
                        alistSyncState.isSyncing && alistSyncState.currentFileStage == "server_transfer" -> {
                            val pct = alistSyncState.currentServerProgress.toInt().coerceIn(0, 100)
                            if (isEnSyncStrip) "Server saving ($pct%)" else "云端转存中 ($pct%)"
                        }
                        alistSyncState.isSyncing && alistSyncState.syncDirection == "download" -> {
                            val total = alistSyncState.totalInRun.coerceAtLeast(1)
                            val ord = (alistSyncState.completedInRun + 1).coerceAtMost(total)
                            val pctPart = if (alistSyncState.currentFileTotalBytes > 0L) {
                                val speed = if (alistSyncState.currentFileSpeedBps > 0L) {
                                    " ${com.example.albumassistant.data.service.AlistAutoSyncService.formatStorageBytes(alistSyncState.currentFileSpeedBps)}/s"
                                } else ""
                                " (${alistSyncState.currentFilePercent()}%$speed)"
                            } else ""
                            if (isEnSyncStrip) {
                                "Pulling $ord/$total$pctPart"
                            } else {
                                "正在拉回 $ord/$total$pctPart"
                            }
                        }
                        alistSyncState.isSyncing -> {
                            val total = alistSyncState.totalInRun.coerceAtLeast(1)
                            val ord = (alistSyncState.completedInRun + 1).coerceAtMost(total)
                            val pctPart = if (alistSyncState.currentFileTotalBytes > 0L) {
                                val sent = com.example.albumassistant.data.service.AlistAutoSyncService.formatStorageBytes(alistSyncState.currentFileSentBytes)
                                val tot = com.example.albumassistant.data.service.AlistAutoSyncService.formatStorageBytes(alistSyncState.currentFileTotalBytes)
                                val speed = if (alistSyncState.currentFileSpeedBps > 0L) {
                                    " ${com.example.albumassistant.data.service.AlistAutoSyncService.formatStorageBytes(alistSyncState.currentFileSpeedBps)}/s"
                                } else ""
                                " $sent/$tot (${alistSyncState.currentFilePercent()}%$speed)"
                            } else ""
                            if (isEnSyncStrip) {
                                "Uploading $ord/$total$pctPart"
                            } else {
                                "正在上传 $ord/$total$pctPart"
                            }
                        }
                        else -> {
                            if (isEnSyncStrip) "AList Cloud Folder" else "AList 云端目录"
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                com.example.albumassistant.ui.components.CloudSyncStatusBadge(
                                    state = stripBadgeState,
                                    showText = false
                                )
                                Text(
                                    text = stripText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (alistSyncState.isSyncing) {
                                    Surface(
                                        onClick = { viewModel.stopAlistSync() },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Text(
                                            text = if (isEnSyncStrip) "Stop" else "停止",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                } else {
                                    Surface(
                                        onClick = { viewModel.triggerAlistPullFromCloud() },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = if (isEnSyncStrip) "Pull" else "拉取",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                    Surface(
                                        onClick = { viewModel.triggerAlistSyncNow() },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            text = if (isEnSyncStrip) "Sync" else "同步",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                            if (alistSyncState.isSyncing && alistSyncState.totalInRun > 0) {
                                LinearProgressIndicator(
                                    progress = { alistSyncState.overallRunFraction() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(2.5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (isImmersiveEligible) {
            androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
        } else {
            androidx.compose.material3.ScaffoldDefaults.contentWindowInsets
        },
        topBar = {
            if (!isImmersiveEligible) {
                galleryTopBarContent()
            }
        },
        floatingActionButton = {
            val fabBottomOffset by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (shouldHideFloatingNavBar) 0.dp else 76.dp,
                animationSpec = androidx.compose.animation.core.tween(200),
                label = "gallery_fab_bottom_offset"
            )
            val showFab = (uiState.currentPath.isNotEmpty() || uiState.hasSelection) &&
                !uiState.isLoading && !uiState.isPasteMode &&
                (!isImmersiveEligible || !isImmersiveChromeHidden || uiState.hasSelection)
            AnimatedVisibility(
                visible = showFab,
                enter = fadeIn(androidx.compose.animation.core.tween(180)) +
                    scaleIn(androidx.compose.animation.core.tween(180), initialScale = 0.88f),
                exit = fadeOut(androidx.compose.animation.core.tween(140)) +
                    scaleOut(androidx.compose.animation.core.tween(140), targetScale = 0.88f)
            ) {
                ExtendedFloatingActionButton(
                modifier = Modifier.padding(bottom = fabBottomOffset),
                onClick = { 
                    if (uiState.hasSelection) {
                        classifyCount = uiState.selectedCount
                        classifySelectionScope = true
                        showClassifyDialog = true
                    } else {
                        classifyCount = uiState.images.size
                        classifySelectionScope = false
                        showClassifyDialog = true
                    }
                },
                icon = { 
                    Icon(
                        if (uiState.hasSelection) Icons.Default.CheckCircle else Icons.Default.PlayArrow,
                        contentDescription = null
                    ) 
                },
                text = { 
                    val isEnFab = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                    Text(
                        if (uiState.hasSelection) {
                            if (isEnFab) "Tag Selected (${uiState.selectedCount})" else "分类选中 (${uiState.selectedCount})"
                        } else {
                            if (isEnFab) "Start Tagging" else "开始分类"
                        }
                    )
                },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
            }
        },
        bottomBar = {
            if (uiState.isPasteMode) {
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                ) {
                    val isEnPaste = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                    val inAlistDir = uiState.currentPath.startsWith("alist://")
                    val canJumpAlist = uiState.alistUrl.isNotBlank() && !inAlistDir
                    val isCrossToAlist = inAlistDir && uiState.itemsToPaste.any { !it.startsWith("alist://") }
                    val canPasteHere = !uiState.isLoading && uiState.currentPath.isNotEmpty() && uiState.currentPath != "alist://" && uiState.currentPath != "alist:///"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (isEnPaste) {
                                "${if (uiState.pasteOp == "move") "Move" else "Copy"} ${uiState.itemsToPaste.size} item(s)"
                            } else {
                                "${if (uiState.pasteOp == "move") "移动" else "复制"} ${uiState.itemsToPaste.size} 项" +
                                    if (isCrossToAlist) " → 上传到 AList" else ""
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = when {
                                uiState.currentPath == "alist://" || uiState.currentPath == "alist:///" ->
                                    if (isEnPaste) "Open a target AList folder" else "请先进入具体 AList 目录"
                                canJumpAlist ->
                                    if (isEnPaste) "Select folder or jump to AList" else "选择本机目录或点「去 AList」"
                                else ->
                                    if (isEnPaste) "Select target folder and paste" else "进入目标目录后点击粘贴"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (canJumpAlist) {
                                    androidx.compose.material3.FilledTonalButton(
                                        onClick = { viewModel.navigateTo("alist://") },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Text(if (isEnPaste) "To AList" else "去 AList", style = MaterialTheme.typography.labelMedium)
                                    }
                                } else if (inAlistDir) {
                                    androidx.compose.material3.FilledTonalButton(
                                        onClick = { viewModel.navigateToRoot() },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Text(if (isEnPaste) "To Local" else "去本地", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { viewModel.cancelPaste() }) { Text(if (isEnPaste) "Cancel" else "取消") }
                                TextButton(onClick = { viewModel.pasteHere() }, enabled = canPasteHere) {
                                    Text(if (isEnPaste) "Paste Here" else "粘贴到此处")
                                }
                            }
                        }
                    }
                }
            } else if (uiState.hasSelection) {
                val hasRemoteSelection = (uiState.selectedIds + uiState.selectedFolderPaths).any { it.startsWith("alist://") }
                val singleLocalPath = uiState.selectedIds.singleOrNull()
                    ?.takeIf { uiState.selectedFolderPaths.isEmpty() && !it.startsWith("alist://") }
                val hasConvertibleLocalImages = uiState.selectedIds.any {
                    !it.startsWith("alist://") && com.example.albumassistant.data.service.SupportedImageFormats.isSupportedMediaName(it)
                }
                val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GallerySelectionBarAction(
                            icon = Icons.Default.ContentCopy,
                            label = if (isEn) "Copy" else "复制",
                            modifier = Modifier.widthIn(min = 62.dp),
                            onClick = { viewModel.startCopySelected() }
                        )
                        GallerySelectionBarAction(
                            icon = Icons.Default.ExitToApp,
                            label = if (isEn) "Move" else "移动",
                            modifier = Modifier.widthIn(min = 62.dp),
                            onClick = { viewModel.startMoveSelected() }
                        )
                        if (hasConvertibleLocalImages) {
                            GallerySelectionBarAction(
                                icon = Icons.Default.AutoAwesome,
                                label = if (isEn) "Convert" else "转格式",
                                modifier = Modifier.widthIn(min = 64.dp),
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = { viewModel.openSelectedConvertSheet() }
                            )
                        }
                        val allSelectedFavorited = uiState.hasSelection &&
                            uiState.selectedIds.all { uiState.favoriteImages.contains(it) } &&
                            uiState.selectedFolderPaths.all { uiState.favoriteFolders.contains(it) }
                        GallerySelectionBarAction(
                            icon = if (allSelectedFavorited) Icons.Default.Star else Icons.Default.StarBorder,
                            label = if (allSelectedFavorited) (if (isEn) "Unfav" else "去收藏") else (if (isEn) "Fav" else "收藏"),
                            modifier = Modifier.widthIn(min = 62.dp),
                            tint = if (allSelectedFavorited) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurface,
                            onClick = { viewModel.toggleSelectionAllFavorites() }
                        )
                        GallerySelectionBarAction(
                            icon = Icons.Default.Close,
                            label = if (isEn) "Clear" else "清标签",
                            modifier = Modifier.widthIn(min = 62.dp),
                            onClick = {
                                if (shouldPromptClearSelection) {
                                    showClearSelectionDialog = true
                                } else {
                                    viewModel.clearSelectedImagesData()
                                }
                            }
                        )
                        if (singleLocalPath != null) {
                            GallerySelectionBarAction(
                                icon = Icons.Default.OpenInNew,
                                label = if (isEn) "Open" else "外开",
                                modifier = Modifier.widthIn(min = 62.dp),
                                onClick = {
                                    try {
                                        val file = java.io.File(singleLocalPath)
                                        val uri = androidx.core.content.FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            file
                                        )
                                        val mime = com.example.albumassistant.data.service.SupportedImageFormats.mimeTypeForPath(singleLocalPath)
                                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, mime)
                                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(android.content.Intent.createChooser(intent, if (isEn) "Open with" else "使用其他应用打开"))
                                    } catch (_: Exception) {
                                        android.widget.Toast.makeText(context, if (isEn) "Open failed" else "外部打开失败", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                        if (uiState.selectedIds.any { !it.startsWith("alist://") }) {
                            GallerySelectionBarAction(
                                icon = Icons.Default.Lock,
                                label = if (isEn) "Hide" else "隐藏",
                                modifier = Modifier.widthIn(min = 62.dp),
                                onClick = { viewModel.quarantineSelectedImages() }
                            )
                        }
                        GallerySelectionBarAction(
                            icon = Icons.Default.Delete,
                            label = if (isEn) "Delete" else "删除",
                            modifier = Modifier.widthIn(min = 62.dp),
                            enabled = true,
                            tint = MaterialTheme.colorScheme.error,
                            onClick = { showDeleteDialog = true }
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .nestedScroll(galleryNestedScroll)
        ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            if (!hasStoragePermission && !uiState.currentPath.startsWith("alist://")) {
                val isEnPerm = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEnPerm) "Local Storage Permission Off" else "本地存储权限未开启",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = if (isEnPerm) "Grant to manage phone albums; skip if using AList only" else "如需管理本机相册请授权；仅使用 AList 可忽略",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        TextButton(onClick = onRequestStoragePermission) {
                            Text(if (isEnPerm) "Grant" else "去授权")
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
                    .pointerInput(uiState.currentPath, uiState.hasSelection, isPhotoStreamMode, lastPhotoStreamMode, lastFolderBrowseMode) {
                        if (uiState.currentPath.isNotEmpty() || uiState.hasSelection) return@pointerInput
                        val edgeMarginPx = 32.dp.toPx()
                        val triggerPx = 68.dp.toPx()
                        val flingVelPx = 340.dp.toPx()
                        val slopPx = 12.dp.toPx()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (down.position.x < edgeMarginPx || down.position.x > size.width - edgeMarginPx) {
                                return@awaitEachGesture
                            }
                            val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var totalDx = 0f
                            var totalDy = 0f
                            var locked = com.example.albumassistant.ui.components.GestureMotionPhysics.LockedAxis.NONE
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } > 1) return@awaitEachGesture
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.isConsumed) return@awaitEachGesture
                                val d = change.positionChange()
                                if (d != androidx.compose.ui.geometry.Offset.Zero) {
                                    totalDx += d.x
                                    totalDy += d.y
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    if (locked == com.example.albumassistant.ui.components.GestureMotionPhysics.LockedAxis.NONE) {
                                        locked = com.example.albumassistant.ui.components.GestureMotionPhysics.resolveAxisLock(
                                            totalDx = totalDx,
                                            totalDy = totalDy,
                                            slopPx = slopPx
                                        )
                                        if (locked == com.example.albumassistant.ui.components.GestureMotionPhysics.LockedAxis.VERTICAL) {
                                            return@awaitEachGesture
                                        }
                                    }
                                    if (locked == com.example.albumassistant.ui.components.GestureMotionPhysics.LockedAxis.HORIZONTAL) {
                                        change.consume()
                                    }
                                }
                            }
                            if (locked == com.example.albumassistant.ui.components.GestureMotionPhysics.LockedAxis.HORIZONTAL) {
                                val velX = tracker.calculateVelocity().x
                                // 顶栏顺序「照片 | 文件夹」：左滑进入文件夹，右滑回到照片流
                                if (isPhotoStreamMode && (totalDx <= -triggerPx || velX <= -flingVelPx)) {
                                    hapticFeedback.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                    viewModel.setViewMode(lastFolderBrowseMode)
                                    isImmersiveChromeHidden = false
                                    lastImmersiveWakeMs = System.currentTimeMillis()
                                } else if (!isPhotoStreamMode && (totalDx >= triggerPx || velX >= flingVelPx)) {
                                    hapticFeedback.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                    viewModel.setViewMode(lastPhotoStreamMode)
                                    isImmersiveChromeHidden = false
                                    lastImmersiveWakeMs = System.currentTimeMillis()
                                }
                            }
                        }
                    }
            ) {
            when {
                uiState.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                uiState.error != null && uiState.images.isEmpty() && uiState.folders.isEmpty() && !uiState.isPasteMode && uiState.message == null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = uiState.error ?: "未知错误",
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        ExtendedFloatingActionButton(
                            onClick = { viewModel.refresh() },
                            text = { Text("重试") },
                            icon = { Icon(Icons.Default.Refresh, null) }
                        )
                    }
                }
                else -> {
                    val visibleFolders = remember(uiState.folders, hideDotFolders) {
                        if (hideDotFolders) {
                            uiState.folders.filterNot { it.name.trimStart().startsWith(".") }
                        } else {
                            uiState.folders
                        }
                    }
                    Crossfade(targetState = uiState.sortBy to uiState.sortOrder, label = "gallerySortTransition") {
                        GalleryContent(
                            folders = visibleFolders,
                            images = uiState.images,
                            selectedIds = uiState.selectedIds,
                            selectedFolderPaths = uiState.selectedFolderPaths,
                            blurNsfw = uiState.blurNsfw,
                            nsfwThreshold = uiState.nsfwThreshold,
                            viewerBackground = uiState.viewerBackground,
                            viewMode = uiState.viewMode,
                            showAnalysis = showAnalysis,
                            showFormatBadges = showFormatBadges,
                            onTagClick = { onNavigateToSearch("tag:$it") },
                            onFolderClick = { folder ->
                                if (uiState.hasSelection) {
                                    viewModel.toggleFolderSelection(folder.path)
                                } else {
                                    viewModel.navigateTo(folder.path)
                                }
                            },
                            onFolderSelect = { viewModel.toggleFolderSelection(it.path) },
                            onImageClick = { image ->
                        // 优先处理选择模式逻辑
                        val isSelecting = uiState.hasSelection || uiState.selectedIds.isNotEmpty()
                        if (isSelecting) {
                            viewModel.toggleSelection(image.id)
                        } else {
                            viewModel.prepareViewerData() // 确保查看器数据是最新的
                            onNavigateToViewer(image)
                        }
                    },
                            onImageSelect = { viewModel.toggleSelection(it.id) },
                            onLoadMore = { viewModel.loadNextPage() },
                            hasMore = uiState.hasMore,
                            isLoadingMore = uiState.isLoadingMore,
                            onStartCopy = { viewModel.startCopySelected() },
                            onStartMove = { viewModel.startMoveSelected() },
                            onDeleteSelected = { viewModel.deleteSelectedItems() },
                            onClassifySelected = {
                                classifyCount = uiState.selectedCount
                                classifySelectionScope = true
                                showClassifyDialog = true
                            },
                            onClearData = {
                                if (shouldPromptClearSelection) {
                                    showClearSelectionDialog = true
                                } else {
                                    viewModel.clearSelectedImagesData()
                                }
                            },
                            scrollToImageName = uiState.scrollToImageName,
                            onScrollConsumed = { viewModel.clearScrollTarget() },

                            favoriteFolders = uiState.favoriteFolders,
                            onToggleFolderFavorite = { viewModel.toggleFavorite(it) },
                            favoriteImages = uiState.favoriteImages,
                            onToggleImageFavorite = { viewModel.toggleImageFavorite(it) },
                            isRoot = uiState.currentPath.isEmpty(),

                            alistUrl = uiState.alistUrl,
                            alistToken = uiState.alistToken,
                            gridState = gridState,
                            listState = listState,
                            staggeredState = staggeredState,
                            gridColumnCount = gridColumnCount,
                            onGridColumnsChange = { nextCols ->
                                val maxCols = if (uiState.viewMode == ViewMode.TIMELINE) 16 else 5
                                val clamped = nextCols.coerceIn(2, maxCols)
                                if (clamped != gridColumnCount) {
                                    gridColumnCount = clamped
                                    displayPreferences.edit().putInt("gallery_grid_columns", clamped).apply()
                                }
                            },
                            collapsedMonths = collapsedMonths,
                            onToggleMonthCollapse = { monthKey ->
                                collapsedMonths = if (monthKey in collapsedMonths) {
                                    collapsedMonths - monthKey
                                } else {
                                    collapsedMonths + monthKey
                                }
                                lastImmersiveWakeMs = System.currentTimeMillis()
                            },
                            onToggleCollapseAll = { allKeys ->
                                collapsedMonths = if (allKeys.isNotEmpty() && allKeys.all { it in collapsedMonths }) {
                                    emptySet()
                                } else {
                                    allKeys.toSet()
                                }
                                lastImmersiveWakeMs = System.currentTimeMillis()
                            },
                            photoStreamTopPadding = floatingOverlayTopPaddingDp,
                            showTimelineStickyControls = !isImmersiveChromeHidden || uiState.hasSelection,
                            timelineMonthIndex = uiState.timelineMonthIndex,
                            onEnsureTimelineMonthLoaded = { key -> viewModel.ensureTimelineMonthLoaded(key) },
                            resolveFolderSyncBadge = resolveFolderSyncBadge,
                            resolveFileSyncBadge = resolveFileSyncBadge
                        )
                    }
                }
            }
        }
        }

        // 首页照片流 & 文件夹/子文件夹沉浸模式共用的零抖动悬浮顶栏
        if (isImmersiveEligible) {
            AnimatedVisibility(
                visible = !isImmersiveChromeHidden || uiState.hasSelection || uiState.isPasteMode,
                enter = slideInVertically(
                    androidx.compose.animation.core.tween(230, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                ) { -it } + fadeIn(androidx.compose.animation.core.tween(200)),
                exit = slideOutVertically(
                    androidx.compose.animation.core.tween(210, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                ) { -it } + fadeOut(androidx.compose.animation.core.tween(170)),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                galleryTopBarContent()
            }
            // 全屏沉浸态顶部轻触唤醒区（不干扰照片正常点击）
            if (isImmersiveChromeHidden && !uiState.hasSelection && !uiState.isPasteMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(30.dp)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) {
                            isImmersiveChromeHidden = false
                            lastImmersiveWakeMs = System.currentTimeMillis()
                        }
                )
            }
        }

        // 顶部下拉进入隐私空间手势指示胶囊（仅下拉超过阈值时柔和浮现，平时完全不可见）
        if (pullVaultOffsetPx > 6f) {
            val isEnPull = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
            val ready = pullVaultOffsetPx >= pullVaultTriggerPx
            val fraction = (pullVaultOffsetPx / pullVaultTriggerPx).coerceIn(0f, 1f)
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = (with(density) { (pullVaultOffsetPx * 0.45f).toDp() }).coerceIn(6.dp, 54.dp)),
                shape = CircleShape,
                color = if (ready) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f)
                else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                border = BorderStroke(
                    1.dp,
                    if (ready) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                ),
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = if (ready) Icons.Default.LockOpen else Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (ready) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f + 0.4f * fraction),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (ready) {
                            if (isEnPull) "Release to open Privacy Vault" else "松手进入隐私空间"
                        } else {
                            if (isEnPull) "Pull down for Privacy Vault" else "继续下拉进入隐私空间"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (ready) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (ready) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // 轻提示胶囊置于最顶层（严格高于悬浮顶栏与状态栏），彻底杜绝删除/操作提示被顶部容器遮挡
        val toastTopPadding = when {
            !isImmersiveEligible -> 10.dp
            isImmersiveChromeHidden && !uiState.hasSelection && !uiState.isPasteMode -> stableStatusBarTopDp + 14.dp
            else -> floatingOverlayTopPaddingDp + 10.dp
        }
        com.example.albumassistant.ui.components.CompactToastSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.TopCenter),
            topPadding = toastTopPadding
        )
        }
    }

    if (showJumpDialog) {
        val isEnDlg = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text(if (isEnDlg) "Jump to Path" else "路径跳转") },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = jumpPathInput,
                    onValueChange = { jumpPathInput = it },
                    singleLine = true,
                    label = { Text(if (isEnDlg) "Path (local or alist://)" else "输入路径（本地或 alist://）") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showJumpDialog = false
                    viewModel.navigateToRawPath(jumpPathInput)
                }) { Text(if (isEnDlg) "Go" else "确定") }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text(if (isEnDlg) "Cancel" else "取消") }
            }
        )
    }

    if (showClearCurrentPathDialog) {
        val isEnDlg = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showClearCurrentPathDialog = false },
            title = { Text(if (isEnDlg) "Confirm Clear" else "确认清理") },
            text = {
                Column {
                    Text(
                        if (isEnDlg) "Clear all AI labels under this folder and subfolders? Original photos are never deleted."
                        else "将清理当前目录及其子文件夹的全部分类数据（仅清理识别结果，不删除原图）。"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = skipClearCurrentPathPrompt,
                            onCheckedChange = { skipClearCurrentPathPrompt = it }
                        )
                        Text(if (isEnDlg) "Don't ask again this session" else "本次打开应用期间不再提示")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearCurrentPathDialog = false
                    if (skipClearCurrentPathPrompt) {
                        suppressClearCurrentPathPromptInSession = true
                    }
                    viewModel.clearCurrentPathData()
                }) { Text(if (isEnDlg) "Clear" else "确认清理") }
            },
            dismissButton = {
                TextButton(onClick = { showClearCurrentPathDialog = false }) { Text(if (isEnDlg) "Cancel" else "取消") }
            }
        )
    }

    if (showClearSelectionDialog) {
        val isEnDlg = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showClearSelectionDialog = false },
            title = { Text(if (isEnDlg) "Confirm Clear" else "确认清理") },
            text = {
                Column {
                    Text(
                        if (isEnDlg) "Clear AI labels for the selected photos? Original photos are never deleted."
                        else "将清理当前已选图片的分类数据（仅清理识别结果，不删除原图）。"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = skipClearSelectionPrompt,
                            onCheckedChange = { skipClearSelectionPrompt = it }
                        )
                        Text(if (isEnDlg) "Don't ask again this session" else "本次打开应用期间不再提示")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearSelectionDialog = false
                    if (skipClearSelectionPrompt) {
                        suppressClearSelectionPromptInSession = true
                    }
                    viewModel.clearSelectedImagesData()
                }) { Text(if (isEnDlg) "Clear" else "确认清理") }
            },
            dismissButton = {
                TextButton(onClick = { showClearSelectionDialog = false }) { Text(if (isEnDlg) "Cancel" else "取消") }
            }
        )
    }

    if (showMenu && useBottomSheetMenu) {
        val isPureFolderMenuDir = isInSubfolder && uiState.images.isEmpty() && uiState.folders.isNotEmpty()
        GalleryMoreActionsBottomSheet(
            isDark = com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current,
            viewMode = uiState.viewMode,
            isInSubfolder = isInSubfolder,
            isPhotoStreamRoot = !isInSubfolder && isPhotoStreamMode,
            isPureFolderDir = isPureFolderMenuDir,
            gridColumns = gridColumnCount,
            onSelectViewMode = { mode ->
                showMenu = false
                viewModel.setViewMode(mode)
            },
            onSelectColumns = { cols ->
                gridColumnCount = cols
                displayPreferences.edit().putInt("gallery_grid_columns", cols).apply()
            },
            showAnalysis = showAnalysis,
            hideDotFolders = hideDotFolders,
            showFormatBadges = showFormatBadges,
            showCloudSyncStatus = showCloudSyncStatus,
            blurNsfw = uiState.blurNsfw,
            sortBy = uiState.sortBy,
            sortOrder = uiState.sortOrder,
            onDismiss = { showMenu = false },
            onSwitchToClassicMenu = {
                useBottomSheetMenu = false
                displayPreferences.edit().putBoolean("gallery_menu_bottom_sheet", false).apply()
                showMenu = true
            },
            onRefresh = {
                showMenu = false
                viewModel.refresh()
            },
            onNavigateRoot = {
                showMenu = false
                viewModel.navigateToRoot()
            },
            onToggleTheme = {
                showMenu = false
                viewModel.toggleViewerBackground()
            },
            onJumpPath = {
                showMenu = false
                jumpPathInput = uiState.currentPath.ifEmpty { "/storage/emulated/0" }
                showJumpDialog = true
            },
            onToggleAnalysis = {
                showAnalysis = !showAnalysis
                displayPreferences.edit().putBoolean("show_analysis", showAnalysis).apply()
            },
            onToggleHideDotFolders = {
                hideDotFolders = !hideDotFolders
                displayPreferences.edit().putBoolean("hide_dot_folders", hideDotFolders).apply()
            },
            onToggleFormatBadges = {
                showFormatBadges = !showFormatBadges
                displayPreferences.edit().putBoolean("show_format_badges", showFormatBadges).apply()
            },
            onToggleCloudSyncStatus = {
                showCloudSyncStatus = !showCloudSyncStatus
                displayPreferences.edit().putBoolean("show_cloud_sync_status", showCloudSyncStatus).apply()
            },
            onToggleBlurNsfw = {
                viewModel.toggleBlurNsfw()
            },
            onSelectSort = { sort ->
                if (uiState.sortBy == sort) {
                    viewModel.toggleSortOrder()
                } else {
                    viewModel.setSortBy(sort)
                }
                pendingSortScrollTop += 1
            },
            onCrossFolderTag = {
                showMenu = false
                viewModel.openCrossFolderTagSheet()
            },
            onCrossFolderOrganize = {
                showMenu = false
                viewModel.openCrossFolderOrganizeSheet()
            },
            canBatchConvertFolder = uiState.currentPath.isNotBlank() && !uiState.currentPath.startsWith("alist://"),
            onBatchConvertFolder = {
                showMenu = false
                viewModel.openFolderConvertSheet()
            },
            onOpenPrivacyVault = {
                showMenu = false
                onOpenPrivacyVault()
            },
            onClearCurrentPath = {
                showMenu = false
                if (shouldPromptClearCurrentPath) {
                    showClearCurrentPathDialog = true
                } else {
                    viewModel.clearCurrentPathData()
                }
            }
        )
    }

    if (uiState.showFolderConvertSheet && (uiState.batchConvertSelectedPaths.isNotEmpty() || uiState.currentPath.isNotBlank())) {
        val selectedCount = uiState.batchConvertSelectedPaths.size.takeIf { it > 0 }
        com.example.albumassistant.ui.components.FolderBatchConvertSheet(
            folderPath = uiState.currentPath,
            selectedPathsCount = selectedCount,
            isRunning = uiState.isBatchConvertingFolder,
            progressText = uiState.batchConvertProgressText,
            onDismiss = { viewModel.dismissFolderConvertSheet() },
            onStartConvert = { fmt, q, maxSide, replace, recursive, skipIfNotSmaller ->
                if (selectedCount != null) {
                    viewModel.startBatchConvertSelectedImages(
                        targetFormat = fmt,
                        quality = q,
                        maxSide = maxSide,
                        replaceOriginal = replace,
                        skipIfNotSmaller = skipIfNotSmaller
                    )
                } else {
                    viewModel.startBatchConvertCurrentFolder(
                        targetFormat = fmt,
                        quality = q,
                        maxSide = maxSide,
                        replaceOriginal = replace,
                        recursive = recursive,
                        skipIfNotSmaller = skipIfNotSmaller
                    )
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GalleryMoreActionsBottomSheet(
    isDark: Boolean,
    viewMode: ViewMode,
    isInSubfolder: Boolean,
    isPhotoStreamRoot: Boolean,
    isPureFolderDir: Boolean,
    gridColumns: Int,
    onSelectViewMode: (ViewMode) -> Unit,
    onSelectColumns: (Int) -> Unit,
    showAnalysis: Boolean,
    hideDotFolders: Boolean,
    showFormatBadges: Boolean = true,
    showCloudSyncStatus: Boolean = true,
    blurNsfw: Boolean,
    sortBy: SortBy,
    sortOrder: SortOrder,
    onDismiss: () -> Unit,
    onSwitchToClassicMenu: () -> Unit,
    onRefresh: () -> Unit,
    onNavigateRoot: () -> Unit,
    onToggleTheme: () -> Unit,
    onJumpPath: () -> Unit,
    onToggleAnalysis: () -> Unit,
    onToggleHideDotFolders: () -> Unit,
    onToggleFormatBadges: () -> Unit = {},
    onToggleCloudSyncStatus: () -> Unit = {},
    onToggleBlurNsfw: () -> Unit,
    onSelectSort: (SortBy) -> Unit,
    onCrossFolderTag: () -> Unit,
    onCrossFolderOrganize: () -> Unit,
    canBatchConvertFolder: Boolean = false,
    onBatchConvertFolder: () -> Unit = {},
    onOpenPrivacyVault: () -> Unit = {},
    onClearCurrentPath: () -> Unit
) {
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val isEnSheet = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isEnSheet) "Gallery Menu & View Options" else "相册菜单与视图设置",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onSwitchToClassicMenu)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (isEnSheet) "Classic Menu" else "切经典菜单",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // 顶部 4 枚快捷操作宫格
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GalleryQuickTile(
                    icon = Icons.Default.Refresh,
                    label = if (isEnSheet) "Refresh" else "刷新",
                    modifier = Modifier.weight(1f),
                    onClick = onRefresh
                )
                GalleryQuickTile(
                    icon = Icons.Default.Home,
                    label = if (isEnSheet) "Root" else "根目录",
                    modifier = Modifier.weight(1f),
                    onClick = onNavigateRoot
                )
                GalleryQuickTile(
                    icon = if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                    label = if (isDark) (if (isEnSheet) "Light" else "浅色") else (if (isEnSheet) "Dark" else "深色"),
                    modifier = Modifier.weight(1f),
                    onClick = onToggleTheme
                )
                GalleryQuickTile(
                    icon = Icons.Default.FolderOpen,
                    label = if (isEnSheet) "Go Path" else "跳路径",
                    modifier = Modifier.weight(1f),
                    onClick = onJumpPath
                )
            }

            // 视图切换（按当前页面场景只展示有意义的精简视图，彻底告别 5 组混排）
            val normalizedSheetMode = when {
                isPureFolderDir && (viewMode == ViewMode.TIMELINE || viewMode == ViewMode.WATERFALL) -> ViewMode.GALLERY
                viewMode == ViewMode.GRID -> ViewMode.GALLERY
                else -> viewMode
            }
            val viewOptions = when {
                isPhotoStreamRoot -> listOf(
                    ViewMode.TIMELINE to (if (isEnSheet) "Timeline" else "时间轴"),
                    ViewMode.WATERFALL to (if (isEnSheet) "Waterfall" else "瀑布流")
                )
                !isInSubfolder || isPureFolderDir -> listOf(
                    ViewMode.GALLERY to (if (isEnSheet) "Grid" else "宫格"),
                    ViewMode.LIST to (if (isEnSheet) "List" else "列表")
                )
                else -> listOf(
                    ViewMode.GALLERY to (if (isEnSheet) "Grid" else "宫格"),
                    ViewMode.WATERFALL to (if (isEnSheet) "Waterfall" else "瀑布流"),
                    ViewMode.TIMELINE to (if (isEnSheet) "Timeline" else "时间轴"),
                    ViewMode.LIST to (if (isEnSheet) "List" else "列表")
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isEnSheet) "View" else "视图",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    viewOptions.forEach { (mode, label) ->
                        val active = normalizedSheetMode == mode
                        Surface(
                            onClick = { onSelectViewMode(mode) },
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp)
                            )
                        }
                    }
                }
                if (normalizedSheetMode != ViewMode.LIST) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEnSheet) "Columns" else "列数",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                        val columnChoices = if (normalizedSheetMode == ViewMode.TIMELINE) {
                            TIMELINE_ZOOM_LADDER
                        } else if (normalizedSheetMode == ViewMode.WATERFALL) {
                            listOf(2, 3, 4)
                        } else {
                            listOf(2, 3, 4, 5)
                        }
                        columnChoices.forEach { col ->
                            val sel = gridColumns == col
                            val colText = when {
                                col >= 10 -> if (isEnSheet) "Yr" else "年"
                                isEnSheet -> "$col"
                                columnChoices.size >= 6 -> "$col"
                                else -> "${col}列"
                            }
                            Surface(
                                onClick = { onSelectColumns(col) },
                                modifier = Modifier.weight(1f),
                                shape = CircleShape,
                                color = if (sel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Text(
                                    text = colText,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (sel) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 排序方式（单行紧凑芯片，点选中项直接切换升/降序）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isEnSheet) "Sort By (tap active to reverse)" else "排序方式（再次点击切换升降序）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SortBy.values().forEach { sort ->
                        val active = sortBy == sort
                        val arrow = if (active) (if (sortOrder == SortOrder.ASC) " ↑" else " ↓") else ""
                        val shortLabel = when (sort) {
                            SortBy.NAME -> if (isEnSheet) "Name" else "名称"
                            SortBy.SIZE -> if (isEnSheet) "Size" else "大小"
                            SortBy.TIME -> if (isEnSheet) "Time" else "时间"
                            SortBy.NSFW -> "NSFW"
                        }
                        Surface(
                            onClick = { onSelectSort(sort) },
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Text(
                                text = "$shortLabel$arrow",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                            )
                        }
                    }
                }
            }

            // 显示开关卡片
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleAnalysis)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(if (isEnSheet) "Pure Gallery Mode (Hide Tags)" else "纯相册模式（隐藏分析信息）", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (isEnSheet) "Show clean thumbnails only without category/tag overlays" else "仅看图片缩略图，隐藏底部标签与分类角标",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = !showAnalysis,
                            onCheckedChange = { onToggleAnalysis() }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleHideDotFolders)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(if (isEnSheet) "Hide Dot Folders (.*)" else "隐藏 . 开头文件夹", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (isEnSheet) "Filter out hidden system folders like .thumbnails / .cache" else "过滤 .thumbnails / .cache 等系统隐藏目录",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = hideDotFolders,
                            onCheckedChange = { onToggleHideDotFolders() }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleBlurNsfw)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(if (isEnSheet) "Blur Sensitive Content (NSFW)" else "模糊敏感内容（NSFW）", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (isEnSheet) "Automatically blur photos above the sensitivity threshold" else "对高于敏感阈值的图片自动高斯模糊遮罩",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = blurNsfw,
                            onCheckedChange = { onToggleBlurNsfw() }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleFormatBadges)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(if (isEnSheet) "Show Format Badges" else "显示格式小标签", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (isEnSheet) "Show JPG / PNG / AVIF / MP4 pills on thumbnails" else "在缩略图右上角展示 JPG / PNG / AVIF / MP4 格式标识",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = showFormatBadges,
                            onCheckedChange = { onToggleFormatBadges() }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleCloudSyncStatus)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(if (isEnSheet) "Show Cloud Sync Status" else "显示云同步状态", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (isEnSheet) "Show sync status bar and cloud/synced icons on items" else "展示同步状态条及相册/照片云端同步状态角标",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = showCloudSyncStatus,
                            onCheckedChange = { onToggleCloudSyncStatus() }
                        )
                    }
                }
            }

            // 批量与目录维护操作
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.FilledTonalButton(
                    onClick = onCrossFolderTag,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (isEnSheet) "Batch Tag" else "跨目录打标", maxLines = 1, softWrap = false)
                }
                androidx.compose.material3.FilledTonalButton(
                    onClick = onCrossFolderOrganize,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.DriveFileMove, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (isEnSheet) "Batch Organize" else "跨目录整理", maxLines = 1, softWrap = false)
                }
            }

            if (canBatchConvertFolder) {
                androidx.compose.material3.FilledTonalButton(
                    onClick = onBatchConvertFolder,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEnSheet) "Batch Convert (JXL / AVIF / WebP)" else "批量转格式压缩（JXL / AVIF / WebP）", maxLines = 1, softWrap = false)
                }
            }

            androidx.compose.material3.FilledTonalButton(
                onClick = onOpenPrivacyVault,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Default.VisibilityOff, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (isEnSheet) "Privacy Vault" else "隐私空间",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            androidx.compose.material3.OutlinedButton(
                onClick = onClearCurrentPath,
                modifier = Modifier.fillMaxWidth(),
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
            ) {
                Icon(Icons.Default.DeleteForever, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isEnSheet) "Clear Folder AI Data (Keeps Photos)" else "清除此目录分析数据（不删原图）", maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun GalleryQuickTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 相册内容：文件夹和图片网格
 */
@Composable
private fun GalleryContent(
    folders: List<FolderNode>,
    images: List<ImageAsset>,
    selectedIds: Set<String>,
    selectedFolderPaths: Set<String>,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    viewMode: ViewMode,
    showAnalysis: Boolean,
    showFormatBadges: Boolean = true,
    onTagClick: (String) -> Unit,
    viewerBackground: String,
    onFolderClick: (FolderNode) -> Unit,
    onFolderSelect: (FolderNode) -> Unit,
    onImageClick: (ImageAsset) -> Unit,
    onImageSelect: (ImageAsset) -> Unit,
    onLoadMore: () -> Unit,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    onStartCopy: () -> Unit,
    onStartMove: () -> Unit,
    onDeleteSelected: () -> Unit,
    onClassifySelected: () -> Unit,
    onClearData: () -> Unit,
    scrollToImageName: String? = null,
    onScrollConsumed: () -> Unit = {},

    favoriteFolders: Set<String> = emptySet(),
    onToggleFolderFavorite: (String) -> Unit = {},
    favoriteImages: Set<String> = emptySet(),
    onToggleImageFavorite: (String) -> Unit = {},
    isRoot: Boolean = false,
    
    alistUrl: String = "",
    alistToken: String = "",
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    staggeredState: androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState,
    gridColumnCount: Int = 3,
    onGridColumnsChange: (Int) -> Unit = {},
    collapsedMonths: Set<String> = emptySet(),
    onToggleMonthCollapse: (String) -> Unit = {},
    onToggleCollapseAll: (List<String>) -> Unit = {},
    photoStreamTopPadding: androidx.compose.ui.unit.Dp = 0.dp,
    showTimelineStickyControls: Boolean = true,
    timelineMonthIndex: List<com.example.albumassistant.domain.model.TimelineMonthIndexItem> = emptyList(),
    onEnsureTimelineMonthLoaded: (suspend (String) -> Boolean)? = null,
    resolveFolderSyncBadge: (FolderNode) -> com.example.albumassistant.data.service.CloudSyncBadgeState = { com.example.albumassistant.data.service.CloudSyncBadgeState.NONE },
    resolveFileSyncBadge: (ImageAsset) -> com.example.albumassistant.data.service.CloudSyncBadgeState = { com.example.albumassistant.data.service.CloudSyncBadgeState.NONE }
) {
    
    // 高亮闪烁状态
    var highlightImageName by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val highlightAlpha = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    
    // 高亮动画：闪烁 3 次
    androidx.compose.runtime.LaunchedEffect(highlightImageName) {
        if (highlightImageName != null) {
            repeat(3) {
                highlightAlpha.animateTo(1f, androidx.compose.animation.core.tween(250))
                highlightAlpha.animateTo(0f, androidx.compose.animation.core.tween(250))
            }
            highlightImageName = null
        }
    }
    
    // 监听滚动位置，通过 snapshotFlow 更加高效 (GRID / GALLERY)
    androidx.compose.runtime.LaunchedEffect(gridState, hasMore, isLoadingMore) {
        androidx.compose.runtime.snapshotFlow {
            val layoutInfo = gridState.layoutInfo
            val totalItemsInfo = layoutInfo.totalItemsCount
            val lastVisibleItemIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            
            // 预加载阈值：倒数第 10 个项目时触发加载
            totalItemsInfo > 0 && lastVisibleItemIndex >= (totalItemsInfo - 10)
        }.collect { shouldLoadMore ->
            if (shouldLoadMore && hasMore && !isLoadingMore) {
                onLoadMore()
            }
        }
    }

    // LIST 模式单独监听（此前仅监听了 gridState，导致列表到底不触发加载更多）
    androidx.compose.runtime.LaunchedEffect(listState, hasMore, isLoadingMore) {
        androidx.compose.runtime.snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val totalItemsInfo = layoutInfo.totalItemsCount
            val lastVisibleItemIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItemsInfo > 0 && lastVisibleItemIndex >= (totalItemsInfo - 10)
        }.collect { shouldLoadMore ->
            if (shouldLoadMore && hasMore && !isLoadingMore) {
                onLoadMore()
            }
        }
    }
    
    // 滚动到指定图片 (所有视图模式)
    androidx.compose.runtime.LaunchedEffect(scrollToImageName, images, viewMode) {
        if (scrollToImageName != null && images.isNotEmpty()) {
            val targetIndex = images.indexOfFirst { it.name == scrollToImageName }
            if (targetIndex >= 0) {
                // 等待布局稳定后再滚动
                kotlinx.coroutines.delay(300)
                val scrollViewMode = when {
                    folders.isNotEmpty() && images.isEmpty() &&
                        (viewMode == ViewMode.TIMELINE || viewMode == ViewMode.WATERFALL) -> ViewMode.GALLERY
                    viewMode == ViewMode.GRID -> ViewMode.GALLERY
                    else -> viewMode
                }
                when (scrollViewMode) {
                    ViewMode.TIMELINE -> {
                        val gridIndex = folders.size + targetIndex
                        gridState.animateScrollToItem(gridIndex)
                    }
                    ViewMode.GRID -> {
                        val gridIndex = folders.size + targetIndex
                        gridState.animateScrollToItem(gridIndex)
                    }
                    ViewMode.WATERFALL -> {
                        val wfIndex = folders.size + targetIndex
                        staggeredState.animateScrollToItem(wfIndex)
                    }
                    ViewMode.LIST -> {
                        val listIndex = folders.size + targetIndex
                        listState.animateScrollToItem(listIndex)
                    }
                    ViewMode.GALLERY -> {
                        val galleryIndex = folders.size + targetIndex
                        gridState.animateScrollToItem(galleryIndex)
                    }
                }
                // 触发高亮
                highlightImageName = scrollToImageName
                
                // 只有在成功找到并滚动后才消耗事件
                onScrollConsumed()
            }
        }
    }
    
    // 监听排序变化，重置滚动位置
    androidx.compose.runtime.LaunchedEffect(images) {
        // 当图片列表发生显著变化（如排序、刷新）时，如果不是在加载更多或滚动目标中，尝试回到顶部？
        // 实际上 images 变化频繁，只在排序变化时需要。
        // 由于 images 是结果，ViewModel 应该传递排序变更信号，或者我们比较 items？
        // 简单做法：如果 scrollToImageName 为空，且 images 列表引用变化（排序通常产生新列表），我们可以滚动到顶。
        // 但加载更多也会产生新列表。如果不加区分会影响体验。
        // 更好的方式是依靠 ViewModel 的 Event。
        // 但这里我们没有 Event。
        // 只能依靠 key。
    }

    // 视图模式统一规整：
    // 1. 纯文件夹目录（无直属图片）遇到时间轴/瀑布流自动以标准多列宫格渲染，彻底避免空屏横条；
    // 2. 历史残留的 GRID 统一收敛到高密度现代「宫格 (GALLERY)」，消除「网格 vs 图墙」重复；
    // 3. 子目录保留「列表 (LIST)」模式供文件管理式浏览。
    val effectiveViewMode = when {
        folders.isNotEmpty() && images.isEmpty() &&
            (viewMode == ViewMode.TIMELINE || viewMode == ViewMode.WATERFALL) -> ViewMode.GALLERY
        viewMode == ViewMode.GRID -> ViewMode.GALLERY
        else -> viewMode
    }

    when (effectiveViewMode) {
        ViewMode.TIMELINE -> {
            GalleryTimelineView(
                folders = folders,
                images = images,
                columns = gridColumnCount,
                selectedIds = selectedIds,
                selectedFolderPaths = selectedFolderPaths,
                favoriteFolders = favoriteFolders,
                favoriteImages = favoriteImages,
                blurNsfw = blurNsfw,
                nsfwThreshold = nsfwThreshold,
                showAnalysis = showAnalysis,
                viewerBackground = viewerBackground,
                alistUrl = alistUrl,
                alistToken = alistToken,
                isLoadingMore = isLoadingMore,
                gridState = gridState,
                onFolderClick = onFolderClick,
                onFolderSelect = onFolderSelect,
                onImageClick = onImageClick,
                onImageSelect = onImageSelect,
                onColumnsChange = onGridColumnsChange,
                collapsedMonths = collapsedMonths,
                onToggleMonthCollapse = onToggleMonthCollapse,
                onToggleCollapseAll = onToggleCollapseAll,
                topContentPadding = photoStreamTopPadding,
                showStickyControls = showTimelineStickyControls,
                timelineMonthIndex = timelineMonthIndex,
                onEnsureTimelineMonthLoaded = onEnsureTimelineMonthLoaded,
                syncBadgeResolver = resolveFileSyncBadge,
                showFormatBadges = showFormatBadges
            )
        }

        ViewMode.WATERFALL -> {
            GalleryWaterfallView(
                folders = folders,
                images = images,
                columns = gridColumnCount.coerceIn(2, 4),
                selectedIds = selectedIds,
                selectedFolderPaths = selectedFolderPaths,
                favoriteFolders = favoriteFolders,
                favoriteImages = favoriteImages,
                blurNsfw = blurNsfw,
                nsfwThreshold = nsfwThreshold,
                showAnalysis = showAnalysis,
                viewerBackground = viewerBackground,
                alistUrl = alistUrl,
                alistToken = alistToken,
                hasMore = hasMore,
                isLoadingMore = isLoadingMore,
                staggeredState = staggeredState,
                onLoadMore = onLoadMore,
                onFolderClick = onFolderClick,
                onFolderSelect = onFolderSelect,
                onImageClick = onImageClick,
                onImageSelect = onImageSelect,
                onColumnsChange = onGridColumnsChange,
                topContentPadding = photoStreamTopPadding,
                syncBadgeResolver = resolveFileSyncBadge,
                showFormatBadges = showFormatBadges
            )
        }

        ViewMode.GRID -> {
            val gridHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            val effectiveGridCols = gridColumnCount.coerceIn(2, 4)
            // 图标视图（支持双指捏合动态调整 2~4 列，预留底部悬浮导航与 FAB 安全距离）
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(effectiveGridCols),
                modifier = Modifier.pinchGridColumnResizer(
                    currentColumns = effectiveGridCols,
                    minColumns = 2,
                    maxColumns = 4,
                    onColumnsChange = { next ->
                        gridHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        onGridColumnsChange(next)
                    }
                ),
                contentPadding = PaddingValues(bottom = 156.dp, start = 10.dp, end = 10.dp, top = photoStreamTopPadding + 8.dp),
                horizontalArrangement = Arrangement.spacedBy(if (effectiveGridCols >= 4) 6.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (effectiveGridCols >= 4) 6.dp else 10.dp)
            ) {


                // 收藏图片入口
                if (isRoot && favoriteImages.isNotEmpty()) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = "我的收藏", 
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    
                    item {
                        FolderCard(
                            folder = FolderNode(
                                name = "所有收藏图片",
                                path = "favorites://images",
                                imageCount = favoriteImages.size
                            ),
                            columns = effectiveGridCols,
                            isSelected = false,
                            isFavorite = true,
                            onClick = { onFolderClick(FolderNode("所有收藏图片", "favorites://images", favoriteImages.size)) },
                            onLongClick = { },
                            onToggleFavorite = { } // Can't toggle this special folder
                        )
                    }
                }

                // 收藏文件夹区
                if (isRoot && favoriteFolders.isNotEmpty()) {
                     item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                         Text(
                             text = "收藏文件夹", 
                             style = MaterialTheme.typography.titleSmall,
                             modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                             color = MaterialTheme.colorScheme.primary
                         )
                     }
                     
                     items(favoriteFolders.toList(), key = { "fav_$it" }) { path ->
                         val favFolderNode = FolderNode(
                             name = path.substringAfterLast('/'),
                             path = path,
                             imageCount = null
                         )
                         FolderCard(
                             folder = favFolderNode,
                             columns = effectiveGridCols,
                             isSelected = selectedFolderPaths.contains(path),
                             isFavorite = true,
                             syncBadge = resolveFolderSyncBadge(favFolderNode),
                             onClick = { onFolderClick(FolderNode(path.substringAfterLast('/'), path, null)) },
                             onLongClick = { onFolderSelect(FolderNode(path.substringAfterLast('/'), path, null)) },
                             onToggleFavorite = { onToggleFolderFavorite(path) }
                         )
                     }
                     
                     // 只有当有普通文件夹显示时，才显示"全部文件夹"标题
                     if (folders.isNotEmpty()) {
                         item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                             Text(
                                 text = "全部文件夹", 
                                 style = MaterialTheme.typography.titleSmall,
                                 modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                 color = MaterialTheme.colorScheme.primary
                             )
                         }
                     }
                }

                // 文件夹项
                items(folders, key = { it.path }, contentType = { "folder_card" }) { folder ->
                    FolderCard(
                        folder = folder,
                        columns = effectiveGridCols,
                        isSelected = selectedFolderPaths.contains(folder.path),
                        isFavorite = favoriteFolders.contains(folder.path),
                        syncBadge = resolveFolderSyncBadge(folder),
                        onClick = { onFolderClick(folder) },
                        onLongClick = { onFolderSelect(folder) },
                        onToggleFavorite = { onToggleFolderFavorite(folder.path) }
                    )
                }
                
                // 图片项
                items(images, key = { it.id }, contentType = { "image_card" }) { image ->
                    val isHighlighted = highlightImageName == image.name
                    Box {
                        ImageCard(
                            image = image,
                            showAnalysis = showAnalysis,
                            showFormatBadge = showFormatBadges,
                            onTagClick = onTagClick,
                            isSelected = selectedIds.contains(image.id),
                            isFavorite = favoriteImages.contains(image.path),
                            syncBadge = resolveFileSyncBadge(image),
                            blurNsfw = blurNsfw,
                            nsfwThreshold = nsfwThreshold,
                            onClick = { onImageClick(image) },
                            onLongClick = { onImageSelect(image) },
                            onSelect = { onImageSelect(image) },
                            viewerBackground = viewerBackground,
                            onCopy = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onStartCopy()
                            },
                            onMove = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onStartMove()
                            },
                            onDelete = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onDeleteSelected()
                            },
                            onClassify = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onClassifySelected()
                            },
                            onClearData = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onClearData()
                            },
                            onToggleFavorite = { onToggleImageFavorite(image.path) },
                            
                            alistUrl = alistUrl,
                            alistToken = alistToken
                        )
                        
                        // Flash Overlay
                        if (isHighlighted) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = highlightAlpha.value * 0.5f),
                                        shape = MaterialTheme.shapes.medium
                                    )
                                    .border(
                                        width = 3.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = highlightAlpha.value),
                                        shape = MaterialTheme.shapes.medium
                                    )
                            )
                        }
                    }
                }
                
                // 底部加载指示器
                if (isLoadingMore) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.width(32.dp))
                        }
                    }
                }
            }
        }
        
        ViewMode.LIST -> {
            // 列表视图 - 紧凑列表
            // listState is now lifted
            
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 156.dp, start = 10.dp, end = 10.dp, top = photoStreamTopPadding + 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 收藏图片入口
                if (isRoot && favoriteImages.isNotEmpty()) {
                    item {
                        FolderListItem(
                            folder = FolderNode(
                                name = "我的所有收藏",
                                path = "favorites://images",
                                imageCount = favoriteImages.size
                            ),
                            isSelected = false,
                            onClick = { onFolderClick(FolderNode("我的所有收藏", "favorites://images", favoriteImages.size)) },
                            onLongClick = { }
                        )
                    }
                }
                
                // 收藏文件夹 (ViewMode.LIST 缺失部分)
                if (isRoot && favoriteFolders.isNotEmpty()) {
                     lazyColumnItems(favoriteFolders.toList(), key = { "fav_$it" }) { path ->
                         val favFolderNode = FolderNode(
                             name = path.substringAfterLast('/'),
                             path = path,
                             imageCount = null
                         )
                         FolderListItem(
                             folder = favFolderNode,
                             isSelected = selectedFolderPaths.contains(path),
                             isFavorite = true,
                             syncBadge = resolveFolderSyncBadge(favFolderNode),
                             onClick = { onFolderClick(FolderNode(path.substringAfterLast('/'), path, null)) },
                             onLongClick = { onFolderSelect(FolderNode(path.substringAfterLast('/'), path, null)) },
                             onToggleFavorite = { onToggleFolderFavorite(path) }
                         )
                     }
                }

                // 文件夹项 - 紧凑行
                lazyColumnItems(folders, key = { it.path }, contentType = { "folder_row" }) { folder ->
                    FolderListItem(
                        folder = folder,
                        isSelected = selectedFolderPaths.contains(folder.path),
                        isFavorite = favoriteFolders.contains(folder.path),
                        syncBadge = resolveFolderSyncBadge(folder),
                        onClick = { onFolderClick(folder) },
                        onLongClick = { onFolderSelect(folder) },
                        onToggleFavorite = if (favoriteFolders.contains(folder.path)) ({ onToggleFolderFavorite(folder.path) }) else null
                    )
                }
                
                // 图片项 - 紧凑行
                lazyColumnItems(images, key = { it.id }, contentType = { "image_row" }) { image ->
                    val isHighlighted = highlightImageName == image.name
                    Box {
                        ImageListItem(
                            image = image,
                            showAnalysis = showAnalysis,
                            showFormatBadge = showFormatBadges,
                            onTagClick = onTagClick,
                            isSelected = selectedIds.contains(image.id),
                            isFavorite = favoriteImages.contains(image.path),
                            syncBadge = resolveFileSyncBadge(image),
                            blurNsfw = blurNsfw,
                            nsfwThreshold = nsfwThreshold,
                            onClick = { onImageClick(image) },
                            onLongClick = { onImageSelect(image) },
                            onSelect = { onImageSelect(image) },
                            viewerBackground = viewerBackground,
                            onCopy = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onStartCopy()
                            },
                            onMove = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onStartMove()
                            },
                            onDelete = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onDeleteSelected()
                            },
                            onClassify = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onClassifySelected()
                            },
                            onClearData = {
                                if (!selectedIds.contains(image.id)) onImageSelect(image)
                                onClearData()
                            },
                            onToggleFavorite = { onToggleImageFavorite(image.path) },
                            
                            alistUrl = alistUrl,
                            alistToken = alistToken
                        )
                        
                        // Flash Overlay
                        if (isHighlighted) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = highlightAlpha.value * 0.5f),
                                        shape = MaterialTheme.shapes.medium
                                    )
                                    .border(
                                        width = 3.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = highlightAlpha.value),
                                        shape = MaterialTheme.shapes.medium
                                    )
                            )
                        }
                    }
                }
                
                // 底部加载指示器
                if (isLoadingMore) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.width(32.dp))
                        }
                    }
                }
            }
        }
        
        ViewMode.GALLERY -> {
            val wallHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            val effectiveWallCols = gridColumnCount.coerceIn(2, 5)
            // 沉浸图墙（支持双指捏合动态 2~5 列：等高正方形纯图块 + 极简角标）
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(effectiveWallCols),
                modifier = Modifier.pinchGridColumnResizer(
                    currentColumns = effectiveWallCols,
                    minColumns = 2,
                    maxColumns = 5,
                    onColumnsChange = { next ->
                        wallHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        onGridColumnsChange(next)
                    }
                ),
                contentPadding = PaddingValues(bottom = 156.dp, start = 4.dp, end = 4.dp, top = photoStreamTopPadding + 6.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (isRoot && favoriteImages.isNotEmpty()) {
                    item {
                        CompactFolderTile(
                            folder = FolderNode(
                                name = "所有收藏图片",
                                path = "favorites://images",
                                imageCount = favoriteImages.size
                            ),
                            columns = effectiveWallCols,
                            isSelected = false,
                            isFavorite = true,
                            onClick = { onFolderClick(FolderNode("所有收藏图片", "favorites://images", favoriteImages.size)) },
                            onLongClick = {}
                        )
                    }
                }
                if (isRoot && favoriteFolders.isNotEmpty()) {
                    items(favoriteFolders.toList(), key = { "fav_gallery_$it" }) { path ->
                        val favFolderNode = FolderNode(
                            name = path.substringAfterLast('/'),
                            path = path,
                            imageCount = null
                        )
                        CompactFolderTile(
                            folder = favFolderNode,
                            columns = effectiveWallCols,
                            isSelected = selectedFolderPaths.contains(path),
                            isFavorite = true,
                            syncBadge = resolveFolderSyncBadge(favFolderNode),
                            onClick = { onFolderClick(FolderNode(path.substringAfterLast('/'), path, null)) },
                            onLongClick = { onFolderSelect(FolderNode(path.substringAfterLast('/'), path, null)) }
                        )
                    }
                }
                items(folders, key = { it.path }, contentType = { "compact_folder" }) { folder ->
                    CompactFolderTile(
                        folder = folder,
                        columns = effectiveWallCols,
                        isSelected = selectedFolderPaths.contains(folder.path),
                        isFavorite = favoriteFolders.contains(folder.path),
                        syncBadge = resolveFolderSyncBadge(folder),
                        onClick = { onFolderClick(folder) },
                        onLongClick = { onFolderSelect(folder) }
                    )
                }
                items(images, key = { it.id }, contentType = { "photo_tile" }) { image ->
                    val isHighlighted = highlightImageName == image.name
                    Box {
                        GalleryPhotoTile(
                            image = image,
                            showAnalysis = showAnalysis,
                            showFormatBadge = showFormatBadges,
                            isSelected = selectedIds.contains(image.id),
                            isFavorite = favoriteImages.contains(image.path),
                            syncBadge = resolveFileSyncBadge(image),
                            blurNsfw = blurNsfw,
                            nsfwThreshold = nsfwThreshold,
                            viewerBackground = viewerBackground,
                            alistUrl = alistUrl,
                            alistToken = alistToken,
                            onClick = { onImageClick(image) },
                            onLongClick = { onImageSelect(image) }
                        )

                        // Flash Overlay
                        if (isHighlighted) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = highlightAlpha.value * 0.45f),
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .border(
                                        width = 2.5.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = highlightAlpha.value),
                                        shape = RoundedCornerShape(6.dp)
                                    )
                            )
                        }
                    }
                }

                // 底部加载指示器
                if (isLoadingMore) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.width(32.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 列数自适应文件夹卡片尺寸指标（纯函数，保证 2~5 列均不截断文件夹名）。
 */
internal data class FolderTileLayoutMetrics(
    val aspectRatio: Float,
    val iconBoxDp: Int,
    val iconDp: Int,
    val horizontalPadDp: Int,
    val verticalPadDp: Int,
    val spacerDp: Int,
    val titleFontSp: Float,
    val titleLineHeightSp: Float,
    val titleMaxLines: Int,
    val showBottomCount: Boolean,
    val showTopRightCountBadge: Boolean,
    val compactFavIconOnly: Boolean
)

internal fun computeFolderTileMetrics(columns: Int, isCompactWall: Boolean): FolderTileLayoutMetrics {
    val cols = columns.coerceIn(2, 5)
    return if (isCompactWall) {
        when {
            cols >= 5 -> FolderTileLayoutMetrics(
                aspectRatio = 0.86f,
                iconBoxDp = 24,
                iconDp = 15,
                horizontalPadDp = 3,
                verticalPadDp = 4,
                spacerDp = 3,
                titleFontSp = 10f,
                titleLineHeightSp = 12f,
                titleMaxLines = 2,
                showBottomCount = false,
                showTopRightCountBadge = true,
                compactFavIconOnly = true
            )
            cols == 4 -> FolderTileLayoutMetrics(
                aspectRatio = 0.92f,
                iconBoxDp = 28,
                iconDp = 17,
                horizontalPadDp = 4,
                verticalPadDp = 5,
                spacerDp = 4,
                titleFontSp = 11f,
                titleLineHeightSp = 13f,
                titleMaxLines = 2,
                showBottomCount = false,
                showTopRightCountBadge = true,
                compactFavIconOnly = true
            )
            else -> FolderTileLayoutMetrics(
                aspectRatio = 1f,
                iconBoxDp = 34,
                iconDp = 20,
                horizontalPadDp = 6,
                verticalPadDp = 7,
                spacerDp = 5,
                titleFontSp = 12f,
                titleLineHeightSp = 15f,
                titleMaxLines = 1,
                showBottomCount = true,
                showTopRightCountBadge = false,
                compactFavIconOnly = true
            )
        }
    } else {
        when {
            cols >= 4 -> FolderTileLayoutMetrics(
                aspectRatio = 0.95f,
                iconBoxDp = 30,
                iconDp = 18,
                horizontalPadDp = 5,
                verticalPadDp = 6,
                spacerDp = 4,
                titleFontSp = 11.5f,
                titleLineHeightSp = 14f,
                titleMaxLines = 2,
                showBottomCount = false,
                showTopRightCountBadge = true,
                compactFavIconOnly = true
            )
            cols == 3 -> FolderTileLayoutMetrics(
                aspectRatio = 1.06f,
                iconBoxDp = 38,
                iconDp = 22,
                horizontalPadDp = 8,
                verticalPadDp = 8,
                spacerDp = 6,
                titleFontSp = 12.5f,
                titleLineHeightSp = 15.5f,
                titleMaxLines = 2,
                showBottomCount = true,
                showTopRightCountBadge = false,
                compactFavIconOnly = true
            )
            else -> FolderTileLayoutMetrics(
                aspectRatio = 1.25f,
                iconBoxDp = 46,
                iconDp = 26,
                horizontalPadDp = 12,
                verticalPadDp = 12,
                spacerDp = 10,
                titleFontSp = 14f,
                titleLineHeightSp = 18f,
                titleMaxLines = 2,
                showBottomCount = true,
                showTopRightCountBadge = false,
                compactFavIconOnly = false
            )
        }
    }
}

/**
 * 文件夹卡片（支持 2~4 列自适应尺寸，避免多列下名称与角标互相遮挡）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderCard(
    folder: FolderNode,
    columns: Int = 2,
    isSelected: Boolean = false,
    isFavorite: Boolean = false,
    syncBadge: com.example.albumassistant.data.service.CloudSyncBadgeState = com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onToggleFavorite: () -> Unit = {}
) {
    val metrics = remember(columns) { computeFolderTileMetrics(columns, isCompactWall = false) }
    val cornerRadius = if (columns >= 4) 12.dp else 16.dp
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(metrics.aspectRatio)
            .clip(RoundedCornerShape(cornerRadius))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(cornerRadius),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = metrics.horizontalPadDp.dp, vertical = metrics.verticalPadDp.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(metrics.iconBoxDp.dp)
                        .clip(RoundedCornerShape((metrics.iconBoxDp / 3).coerceAtLeast(8).dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(metrics.iconDp.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(metrics.spacerDp.dp))
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = metrics.titleFontSp.sp,
                        lineHeight = metrics.titleLineHeightSp.sp
                    ),
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = metrics.titleMaxLines,
                    overflow = TextOverflow.Ellipsis
                )
                if (metrics.showBottomCount) {
                    folder.imageCount?.let { count ->
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$count 张",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            if (isFavorite) {
                if (metrics.compactFavIconOnly) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "已收藏",
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                            .size(13.dp),
                        tint = Color(0xFFF59E0B)
                    )
                } else {
                    Surface(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(7.dp),
                        shape = CircleShape,
                        color = Color(0xFFFFB300).copy(alpha = 0.16f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = "已收藏",
                                modifier = Modifier.size(13.dp),
                                tint = Color(0xFFF59E0B)
                            )
                            Text(
                                text = "收藏",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFD97706),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "已选中",
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(if (columns >= 4) 5.dp else 9.dp)
                        .size(if (columns >= 4) 17.dp else 20.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            } else if (metrics.showTopRightCountBadge) {
                folder.imageCount?.let { count ->
                    Text(
                        text = "$count",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 4.dp, end = 5.dp)
                    )
                }
            }
            if (syncBadge != com.example.albumassistant.data.service.CloudSyncBadgeState.NONE) {
                com.example.albumassistant.ui.components.CloudSyncStatusBadge(
                    state = syncBadge,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                )
            }
        }
    }
}

/**
 * 图墙模式下的紧凑文件夹块（支持 2~5 列自适应尺寸，确保 5 列下文件夹名清晰完整无截断）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactFolderTile(
    folder: FolderNode,
    columns: Int = 3,
    isSelected: Boolean = false,
    isFavorite: Boolean = false,
    syncBadge: com.example.albumassistant.data.service.CloudSyncBadgeState = com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val metrics = remember(columns) { computeFolderTileMetrics(columns, isCompactWall = true) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(metrics.aspectRatio)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(8.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isSelected) 1.6.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = metrics.horizontalPadDp.dp, vertical = metrics.verticalPadDp.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(metrics.iconBoxDp.dp)
                        .clip(RoundedCornerShape((metrics.iconBoxDp / 3).coerceAtLeast(6).dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(metrics.iconDp.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(metrics.spacerDp.dp))
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = metrics.titleFontSp.sp,
                        lineHeight = metrics.titleLineHeightSp.sp
                    ),
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = metrics.titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (metrics.showBottomCount) {
                    folder.imageCount?.let { count ->
                        Text(
                            text = "$count 张",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
            if (isFavorite) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = "已收藏",
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(if (columns >= 5) 3.dp else 5.dp)
                        .size(if (columns >= 5) 11.dp else 13.dp),
                    tint = Color(0xFFFFB300)
                )
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "已选中",
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(if (columns >= 5) 3.dp else 5.dp)
                        .size(if (columns >= 5) 15.dp else 18.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            } else if (metrics.showTopRightCountBadge) {
                folder.imageCount?.let { count ->
                    Text(
                        text = "$count",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 3.dp, end = 4.dp)
                    )
                }
            }
            if (syncBadge != com.example.albumassistant.data.service.CloudSyncBadgeState.NONE) {
                com.example.albumassistant.ui.components.CloudSyncStatusBadge(
                    state = syncBadge,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                )
            }
        }
    }
}

/**
 * 3列「图片」模式专用纯图块：等高 1:1 沉浸画面 + 极简不遮挡角标
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryPhotoTile(
    image: ImageAsset,
    showAnalysis: Boolean,
    showFormatBadge: Boolean = true,
    isSelected: Boolean,
    isFavorite: Boolean,
    syncBadge: com.example.albumassistant.data.service.CloudSyncBadgeState = com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    viewerBackground: String,
    alistUrl: String,
    alistToken: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val effectiveNsfwScore = effectiveNsfwForTheme(image, viewerBackground)
    val shouldBlur = blurNsfw && effectiveNsfwScore > nsfwThreshold
    val context = androidx.compose.ui.platform.LocalContext.current
    val syncedLocalPath = remember(image.path) {
        if (image.path.startsWith("alist://")) {
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(image.path)
        } else null
    }
    val effectivePath = syncedLocalPath ?: image.path
    val isAlist = effectivePath.startsWith("alist://")

    val candidateUrls = remember(effectivePath, isAlist, image.path, image.thumbUrl, image.rawUrl, image.alistSign, alistUrl) {
        if (isAlist) {
            listOfNotNull(
                image.thumbUrl?.takeIf { it.isNotBlank() },
                image.rawUrl?.takeIf { it.isNotBlank() },
                if (alistUrl.isNotEmpty()) {
                    com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                        alistUrl, image.path, image.alistSign
                    ).takeIf { it.isNotBlank() }
                } else null
            ).distinct().ifEmpty { listOf(image.path) }
        } else {
            listOf(effectivePath)
        }
    }
    var candidateIndex by remember(image.path, candidateUrls) { androidx.compose.runtime.mutableIntStateOf(0) }
    val imageUrl = candidateUrls.getOrElse(candidateIndex) { candidateUrls.last() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current) Color.Black else Color.White
            )
            .then(
                if (isSelected) Modifier.border(2.2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        var isTileLoaded by remember(imageUrl) { mutableStateOf(false) }
        if (!isTileLoaded) {
            com.example.albumassistant.ui.components.LiquidWaveLoadingBackdrop()
        }
        AsyncImage(
            model = remember(imageUrl, alistUrl, alistToken, isAlist) {
                coil.request.ImageRequest.Builder(context)
                    .data(imageUrl)
                    .memoryCacheKey("grid_thumb:$imageUrl")
                    .size(360)
                    .apply {
                        if (alistToken.isNotEmpty() && isAlist &&
                            com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, imageUrl)
                        ) {
                            addHeader("Authorization", alistToken)
                        }
                        if (com.example.albumassistant.data.service.AlistService.isBaiduHost(imageUrl)) {
                            addHeader("User-Agent", "pan.baidu.com")
                        }
                    }
                    .crossfade(false)
                    .build()
            },
            contentDescription = image.name,
            modifier = Modifier
                .fillMaxSize()
                .then(if (shouldBlur) Modifier.blur(18.dp) else Modifier),
            contentScale = ContentScale.Crop,
            onSuccess = { isTileLoaded = true },
            onError = {
                if (candidateIndex + 1 < candidateUrls.size) {
                    candidateIndex += 1
                } else {
                    isTileLoaded = true
                }
            }
        )

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "已选中",
                    modifier = Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (isFavorite) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = "已收藏",
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .size(14.dp),
                tint = Color(0xFFFFB300)
            )
        }

        val gridMediaKind = com.example.albumassistant.ui.components.rememberMediaKindBadge(
            path = image.path,
            name = image.name,
            isVideo = image.isVideo,
            size = image.size,
            modified = image.modified
        )
        if (showFormatBadge && !isSelected) {
            val gridFormatLabel = com.example.albumassistant.ui.components.resolveCompactFormatLabel(
                name = image.name,
                path = image.path,
                formatHint = image.format
            )
            com.example.albumassistant.ui.components.MediaFormatBadgePill(
                formatLabel = gridFormatLabel,
                kind = gridMediaKind,
                compact = true,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
            )
        }
        if (syncBadge != com.example.albumassistant.data.service.CloudSyncBadgeState.NONE) {
            com.example.albumassistant.ui.components.CloudSyncStatusBadge(
                state = syncBadge,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
            )
        }

        // 仅在开启分析且已标注时，左下角展示极简磨砂主分类徽章（不破坏 1:1 纯图墙节奏）
        val cat = if (showAnalysis) image.label?.safeCategory?.takeIf { it.isNotBlank() } else null
        if (cat != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp),
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.54f)
            ) {
                Text(
                    text = cat,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
    }
}

/**
 * 图片卡片
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ImageCard(
    showAnalysis: Boolean = true,
    showFormatBadge: Boolean = true,
    onTagClick: (String) -> Unit = {},
    image: ImageAsset,
    isSelected: Boolean,
    isFavorite: Boolean = false,
    syncBadge: com.example.albumassistant.data.service.CloudSyncBadgeState = com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSelect: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onClassify: () -> Unit,
    onClearData: () -> Unit,
    onToggleFavorite: () -> Unit = {},
    viewerBackground: String,

    alistUrl: String = "",
    alistToken: String = ""
) {
    val effectiveNsfwScore = effectiveNsfwForTheme(image, viewerBackground)
    val shouldBlur = blurNsfw && effectiveNsfwScore > nsfwThreshold
    val hasLabel = showAnalysis && image.label != null
    
    var showMenu by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    onSelect() // Auto-select on long press
                }
            ),
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (isSelected) 1.6.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Column {
            // 图片区域
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(
                        if (com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current) Color.Black else Color.White
                    )
            ) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val syncedLocalPath = remember(image.path) {
                    if (image.path.startsWith("alist://")) {
                        com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(image.path)
                    } else null
                }
                val effectivePath = syncedLocalPath ?: image.path
                val isAlist = effectivePath.startsWith("alist://")
                val isRemote = effectivePath.startsWith("http")
                
                // Construct URL (已同步云端媒体优先直读本机副本，未同步走容灾候选链)
                val candidateUrls = remember(effectivePath, isAlist, image.path, image.thumbUrl, image.rawUrl, image.alistSign, alistUrl) {
                    if (isAlist) {
                        listOfNotNull(
                            image.thumbUrl?.takeIf { it.isNotBlank() },
                            image.rawUrl?.takeIf { it.isNotBlank() },
                            if (alistUrl.isNotEmpty()) {
                                com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                                    alistUrl, image.path, image.alistSign
                                ).takeIf { it.isNotBlank() }
                            } else null
                        ).distinct().ifEmpty { listOf(image.path) }
                    } else {
                        listOf(effectivePath)
                    }
                }
                var candidateIndex by remember(image.path, candidateUrls) { androidx.compose.runtime.mutableIntStateOf(0) }
                val imageUrl = candidateUrls.getOrElse(candidateIndex) { candidateUrls.last() }

                var isCardLoaded by remember(imageUrl) { mutableStateOf(false) }
                if (!isCardLoaded) {
                    com.example.albumassistant.ui.components.LiquidWaveLoadingBackdrop(
                        modifier = Modifier.clip(MaterialTheme.shapes.medium)
                    )
                }
                AsyncImage(
                    model = androidx.compose.runtime.remember(imageUrl, alistUrl, alistToken, isAlist) {
                         coil.request.ImageRequest.Builder(context)
                             .data(imageUrl)
                             .memoryCacheKey("grid_thumb:$imageUrl")
                             .size(360)
                             .apply {
                                 if (alistToken.isNotEmpty() && isAlist &&
                                     com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, imageUrl)
                                 ) {
                                     addHeader("Authorization", alistToken)
                                 }
                                 if (com.example.albumassistant.data.service.AlistService.isBaiduHost(imageUrl)) {
                                     addHeader("User-Agent", "pan.baidu.com")
                                 }
                             }
                             .crossfade(false)
                             .build()
                    },
                    contentDescription = image.name,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.medium)
                        .then(if (shouldBlur) Modifier.blur(20.dp) else Modifier),
                    contentScale = ContentScale.Crop,
                    onSuccess = { isCardLoaded = true },
                    onError = {
                        if (candidateIndex + 1 < candidateUrls.size) {
                            candidateIndex += 1
                        } else {
                            isCardLoaded = true
                        }
                    }
                )
                
                // 选中指示器
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "已选中",
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                
                // 格式 / 视频 / 动图标识徽章
                val cardMediaKind = com.example.albumassistant.ui.components.rememberMediaKindBadge(
                    path = image.path,
                    name = image.name,
                    isVideo = image.isVideo,
                    size = image.size,
                    modified = image.modified
                )
                if (showFormatBadge && !isSelected) {
                    val cardFormatLabel = com.example.albumassistant.ui.components.resolveCompactFormatLabel(
                        name = image.name,
                        path = image.path,
                        formatHint = image.format
                    )
                    com.example.albumassistant.ui.components.MediaFormatBadgePill(
                        formatLabel = cardFormatLabel,
                        kind = cardMediaKind,
                        compact = true,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    )
                }
                if (syncBadge != com.example.albumassistant.data.service.CloudSyncBadgeState.NONE) {
                    com.example.albumassistant.ui.components.CloudSyncStatusBadge(
                        state = syncBadge,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                    )
                }

                // 收藏指示器 (仅收藏时显示)
                if (isFavorite) {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "收藏",
                            modifier = Modifier.size(20.dp),
                            tint = androidx.compose.ui.graphics.Color(0xFFFFB300)
                        )
                    }
                }
            }
            
            // 信息区域 (图片下方：已标注展示分类/子分类 + NSFW + 圆胶囊标签；未标注在开启分析时展示精简文件名)
            if (hasLabel) {
                image.label?.let { label ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                    ) {
                        val catTitle = listOfNotNull(
                            label.safeCategory.takeIf { it.isNotBlank() },
                            label.subcategory?.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                        // 第一行: 分类/子分类 + NSFW
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (catTitle.isNotEmpty()) {
                                Text(
                                    text = catTitle,
                                    modifier = Modifier.weight(1f).padding(end = 4.dp),
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                            }

                            val percentage = (effectiveNsfwScore * 100).toInt()
                            val nsfwColor = when {
                                percentage >= 70 -> MaterialTheme.colorScheme.error
                                percentage >= 30 -> Color(0xFFF59E0B)
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                text = analysisNsfwText(image, viewerBackground).orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = nsfwColor,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        // 胶囊标签（最多 3 个，单行防截断）
                        val visibleCardTags = userVisibleTags(label.safeTags).take(3)
                        if (visibleCardTags.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(5.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                visibleCardTags.forEach { tag ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f),
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            text = tag,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier
                                                .clickable { onTagClick(tag) }
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (showAnalysis) {
                Text(
                    text = image.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
            
        }
    }
}

/**
 * 任务进度数据（用于图库后台任务状态联动刷新，具体进度展示统一收口至底部「任务」页）
 */
data class TaskProgress(
    val taskId: String,
    val status: TaskStatus,
    val total: Int,
    val processed: Int,
    val percentage: Float
)

/**
 * 文件夹列表项 - 用于 LIST 视图
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderListItem(
    folder: FolderNode,
    isSelected: Boolean,
    isFavorite: Boolean = false,
    syncBadge: com.example.albumassistant.data.service.CloudSyncBadgeState = com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        color = if (isSelected) 
            MaterialTheme.colorScheme.primaryContainer 
        else 
            MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                Icons.Default.Folder,
                contentDescription = null,
                tint = if (isSelected) 
                    MaterialTheme.colorScheme.onPrimaryContainer 
                else 
                    MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(32.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = folder.imageCount?.let { "$it 项" } ?: if (isFavorite) "已收藏文件夹" else "文件夹",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (syncBadge != com.example.albumassistant.data.service.CloudSyncBadgeState.NONE) {
                com.example.albumassistant.ui.components.CloudSyncStatusBadge(
                    state = syncBadge,
                    showText = true
                )
            }
            if (isFavorite) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFFFFB300).copy(alpha = 0.16f),
                    modifier = if (onToggleFavorite != null) Modifier.clickable(onClick = onToggleFavorite) else Modifier
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = "取消收藏",
                            tint = Color(0xFFFFB300),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "收藏",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD97706),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            if (isSelected) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = "已选择",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(24.dp)
                )
            }
        }
    }
}

/**
 * 图片列表项 - 用于 LIST 视图
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ImageListItem(
    showAnalysis: Boolean = true,
    showFormatBadge: Boolean = true,
    onTagClick: (String) -> Unit = {},
    image: ImageAsset,
    isSelected: Boolean,
    isFavorite: Boolean = false,
    syncBadge: com.example.albumassistant.data.service.CloudSyncBadgeState = com.example.albumassistant.data.service.CloudSyncBadgeState.NONE,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSelect: () -> Unit,
    onCopy: () -> Unit = {},
    onMove: () -> Unit = {},
    onDelete: () -> Unit = {},
    onClassify: () -> Unit = {},
    onClearData: () -> Unit = {},
    onToggleFavorite: () -> Unit = {},
    viewerBackground: String,

    alistUrl: String = "",
    alistToken: String = ""
) {
    val nsfwScore = effectiveNsfwForTheme(image, viewerBackground)
    val shouldBlur = blurNsfw && nsfwScore >= nsfwThreshold
    
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        color = if (isSelected) 
            MaterialTheme.colorScheme.primaryContainer 
        else 
            MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 小缩略图
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .aspectRatio(1f)
                    .clip(MaterialTheme.shapes.small)
                    .background(
                        if (com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current) Color.Black else Color.White
                    )
            ) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val isAlist = image.path.startsWith("alist://")
                // Construct URL (带容灾候选链 + 签名与同源鉴权隔离，并与查看器全图缓存键分离)
                val candidateUrls = remember(image.path, image.thumbUrl, image.rawUrl, image.alistSign, alistUrl) {
                    if (isAlist) {
                        listOfNotNull(
                            image.thumbUrl?.takeIf { it.isNotBlank() },
                            image.rawUrl?.takeIf { it.isNotBlank() },
                            if (alistUrl.isNotEmpty()) {
                                com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                                    alistUrl, image.path, image.alistSign
                                ).takeIf { it.isNotBlank() }
                            } else null
                        ).distinct().ifEmpty { listOf(image.path) }
                    } else {
                        listOf(image.path)
                    }
                }
                var candidateIndex by remember(image.path, candidateUrls) { androidx.compose.runtime.mutableIntStateOf(0) }
                val imageUrl = candidateUrls.getOrElse(candidateIndex) { candidateUrls.last() }

                var isListThumbLoaded by remember(imageUrl) { mutableStateOf(false) }
                if (!isListThumbLoaded) {
                    com.example.albumassistant.ui.components.LiquidWaveLoadingBackdrop()
                }
                AsyncImage(
                    model = androidx.compose.runtime.remember(imageUrl, alistUrl, alistToken, isAlist) {
                         coil.request.ImageRequest.Builder(context)
                             .data(imageUrl)
                             .memoryCacheKey("list_thumb:$imageUrl")
                             .size(160)
                             .apply {
                                 if (alistToken.isNotEmpty() && isAlist &&
                                     com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, imageUrl)
                                 ) {
                                     addHeader("Authorization", alistToken)
                                 }
                                 if (com.example.albumassistant.data.service.AlistService.isBaiduHost(imageUrl)) {
                                     addHeader("User-Agent", "pan.baidu.com")
                                 }
                             }
                             .crossfade(120)
                             .build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onSuccess = { isListThumbLoaded = true },
                    onError = {
                        if (candidateIndex + 1 < candidateUrls.size) {
                            candidateIndex += 1
                        } else {
                            isListThumbLoaded = true
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (shouldBlur) Modifier.blur(16.dp) else Modifier
                        )
                )
                val listMediaKind = com.example.albumassistant.ui.components.rememberMediaKindBadge(
                    path = image.path,
                    name = image.name,
                    isVideo = image.isVideo,
                    size = image.size,
                    modified = image.modified
                )
                if (listMediaKind.isVideo) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.62f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                } else if (listMediaKind.isAnimated) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp),
                        shape = RoundedCornerShape(4.dp),
                        color = Color(0xCC141926)
                    ) {
                        Text(
                            text = listMediaKind.compactListTag(com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = androidx.compose.ui.unit.TextUnit(8f, androidx.compose.ui.unit.TextUnitType.Sp),
                                lineHeight = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp)
                            ),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            
            // 信息
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = image.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // 详情信息：将 NSFW 独立一行，避免收藏星标挤压时被截断
                val dateStr = try {
                    val modLong = image.modified.toLongOrNull()
                    if (modLong != null) {
                        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(modLong))
                    } else {
                        image.modified
                    }
                } catch(e: Exception) { "" }

                val sizeStr = com.example.albumassistant.data.service.ImageTransformService.formatBytesShort(image.size)
                val listFormatLabel = com.example.albumassistant.ui.components.resolveCompactFormatLabel(
                    name = image.name,
                    path = image.path,
                    formatHint = image.format
                )
                val listRowMediaKind = com.example.albumassistant.ui.components.rememberMediaKindBadge(
                    path = image.path,
                    name = image.name,
                    isVideo = image.isVideo,
                    size = image.size,
                    modified = image.modified
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = listOf(dateStr, sizeStr).filter { it.isNotEmpty() }.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (showFormatBadge) {
                        com.example.albumassistant.ui.components.MediaFormatBadgePill(
                            formatLabel = listFormatLabel,
                            kind = listRowMediaKind,
                            compact = true
                        )
                    }
                    if (syncBadge != com.example.albumassistant.data.service.CloudSyncBadgeState.NONE) {
                        com.example.albumassistant.ui.components.CloudSyncStatusBadge(
                            state = syncBadge,
                            showText = false
                        )
                    }
                }

                if (showAnalysis && image.label != null) {
                val nsfwPct = (nsfwScore * 100).toInt()
                val nsfwColor = when {
                    nsfwPct >= 70 -> MaterialTheme.colorScheme.error
                    nsfwPct >= 30 -> androidx.compose.ui.graphics.Color(0xFFFF9800)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                    text = analysisNsfwText(image, viewerBackground).orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = nsfwColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 3.dp)
                ) {
                    image.label?.category?.let { cat ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = cat,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    val displayTags = userVisibleTags(image.label?.safeTags.orEmpty()).take(3)

                    displayTags.forEach { tag ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clickable { onTagClick(tag) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                }
            }

            if (isSelected) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = "已选择",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(24.dp)
                )
            }

            // 收藏按钮 (仅收藏时显示)
            if (isFavorite) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "收藏",
                        tint = androidx.compose.ui.graphics.Color(0xFFFFB300)
                    )
                }
            }
        }
        
    }
}

@Composable
private fun ThemeToggleButton(
    isDark: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        shape = CircleShape,
        color = if (isDark) Color.Black else Color(0xFFE8E8E8)
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text(
                text = if (isDark) "☾" else "☼",
                color = if (isDark) Color.White else Color(0xFF333333)
            )
        }
    }
}

private fun effectiveNsfwForTheme(image: ImageAsset, viewerBackground: String): Float {
    val safeTags = image.label?.safeTags.orEmpty()
    val black = safeTags.firstOrNull { it.startsWith("PT黑底NSFW:") }
        ?.substringAfter(':')
        ?.trim()
        ?.toFloatOrNull()
    val white = safeTags.firstOrNull { it.startsWith("PT白底NSFW:") }
        ?.substringAfter(':')
        ?.trim()
        ?.toFloatOrNull()
    return if (viewerBackground.equals("black", ignoreCase = true)) {
        black ?: image.label?.nsfw ?: 0f
    } else {
        white ?: image.label?.nsfw ?: 0f
    }
}

@Composable
private fun GallerySelectionBarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    val effectiveTint = if (enabled) tint else tint.copy(alpha = 0.38f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = effectiveTint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = effectiveTint,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
