package com.example.albumassistant.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.albumassistant.ui.components.FloatingGestureShortcutBar
import com.example.albumassistant.ui.components.QuickScenarioAction
import com.example.albumassistant.ui.components.QuickScenarioDeckOverlay
import com.example.albumassistant.ui.screens.gallery.GalleryScreen
import com.example.albumassistant.ui.screens.search.SearchScreen
import com.example.albumassistant.ui.screens.settings.SettingsScreen
import com.example.albumassistant.ui.screens.tasks.TasksScreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val ROUTE_MAIN_TABS = "main_tabs"
private val FluidTabEasing = CubicBezierEasing(0.20f, 1.0f, 0.32f, 1.0f)

private fun bottomTabOrderIndex(route: String?): Int {
    val clean = route?.substringBefore("?") ?: return -1
    return BottomNavDestination.items.indexOfFirst { it.route == clean }
}

/**
 * 导航目标：目录路径 + 可选的图片名
 */
data class NavigateToTarget(
    val dirPath: String,
    val imageName: String? = null
) : java.io.Serializable

/**
 * 应用主导航宿主（3.0.7 全局 HorizontalPager 四向实时手势架构）
 *
 * - 四大主页面（相册 / 搜索 / 任务 / 设置）常驻统一 `HorizontalPager`，支持全屏任意位置与底栏/快捷面板
 *   1:1 实时跟手横向滑切并展示完整中间过渡（零冷重建延迟、零跳变断层）；
 * - 快捷场景面板支持 1:1 上滑托举与下滑收起，与底栏、分段条、主页面四方同步；
 * - 看图器 / AI 助手 / 隐私空间保持独立全屏叠层路由，退回时无损保留所有主页面滚动状态。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumAssistantNavHost(
    hasStoragePermission: Boolean = true,
    onRequestStoragePermission: () -> Unit = {},
    pendingOpenTab: String? = null,
    onPendingOpenTabConsumed: () -> Unit = {},
    pendingGuideAction: com.example.albumassistant.ui.components.GuideAction? = null,
    onPendingGuideActionConsumed: () -> Unit = {}
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val isMainTabsRoute = currentRoute == null || currentRoute == ROUTE_MAIN_TABS
    val isViewerRoute = currentRoute?.startsWith("viewer/") == true
    val isAssistantRoute = currentRoute == "assistant"
    val isPrivacyVaultRoute = currentRoute == "privacy_vault"

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val fallbackScreenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }.coerceAtLeast(1f)

    val tabItems = BottomNavDestination.items
    val mainPagerState = rememberPagerState(initialPage = 0, pageCount = { tabItems.size })
    var pagerScrollJob by remember { mutableStateOf<Job?>(null) }
    var scrubStartContinuousPage by remember { mutableFloatStateOf(0f) }

    // 快捷场景面板 1:1 实时跟手展开进度（0f=关闭，1f=全开）
    val deckRevealAnim = remember { Animatable(0f) }
    var isDeckScrubbing by remember { mutableStateOf(false) }
    var liveDeckReveal by remember { mutableFloatStateOf(0f) }
    val currentDeckProgress: () -> Float = {
        if (isDeckScrubbing) liveDeckReveal else deckRevealAnim.value
    }
    val isDeckVisible by remember {
        derivedStateOf {
            isDeckScrubbing || deckRevealAnim.value > 0.005f
        }
    }

    fun animateDeckTo(open: Boolean, initialVelocityNorm: Float = 0f) {
        val start = currentDeckProgress().coerceIn(0f, 1.04f)
        isDeckScrubbing = false
        scope.launch {
            deckRevealAnim.snapTo(start)
            deckRevealAnim.animateTo(
                targetValue = if (open) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = if (open) 0.88f else 0.92f,
                    stiffness = if (open) 520f else 580f,
                    visibilityThreshold = 0.002f
                ),
                initialVelocity = initialVelocityNorm.coerceIn(-6f, 6f)
            )
        }
    }

    fun closeDeckImmediately() {
        isDeckScrubbing = false
        liveDeckReveal = 0f
        scope.launch { deckRevealAnim.snapTo(0f) }
    }

    fun scrollToMainTab(index: Int, animate: Boolean = true) {
        val target = index.coerceIn(0, tabItems.lastIndex)
        if (!isMainTabsRoute) {
            navController.popBackStack(ROUTE_MAIN_TABS, inclusive = false)
        }
        pagerScrollJob?.cancel()
        pagerScrollJob = scope.launch {
            if (animate) {
                mainPagerState.animateScrollToPage(
                    page = target,
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 540f)
                )
            } else {
                mainPagerState.scrollToPage(target)
            }
        }
    }

    val openAssistant: () -> Unit = {
        closeDeckImmediately()
        navController.navigate("assistant") {
            launchSingleTop = true
        }
    }
    val openPrivacyVault: () -> Unit = {
        closeDeckImmediately()
        navController.navigate("privacy_vault") {
            launchSingleTop = true
        }
    }

    var pendingSettingsSectionKey by rememberSaveable { mutableStateOf<String?>(null) }
    var galleryHideBottomBar by remember { mutableStateOf(false) }
    var searchHideBottomBar by remember { mutableStateOf(false) }
    var isBottomBarCollapsed by rememberSaveable { mutableStateOf(false) }
    var pendingGalleryScenario by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingSearchAction by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingTaskAction by rememberSaveable { mutableStateOf<String?>(null) }
    var scenarioNonce by remember { mutableIntStateOf(0) }
    var navigateToTarget by rememberSaveable { mutableStateOf<NavigateToTarget?>(null) }

    val searchViewModel: com.example.albumassistant.ui.screens.search.SearchViewModel =
        androidx.hilt.navigation.compose.hiltViewModel()

    val openSearch: (String) -> Unit = { link ->
        closeDeckImmediately()
        searchViewModel.openSearchLink(link)
        scrollToMainTab(1, animate = true)
    }

    LaunchedEffect(pendingGuideAction) {
        val action = pendingGuideAction ?: return@LaunchedEffect
        when (action) {
            com.example.albumassistant.ui.components.GuideAction.REQUEST_STORAGE_PERMISSION -> {
                onRequestStoragePermission()
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_SOURCE -> {
                pendingSettingsSectionKey = "source"
                scrollToMainTab(3, animate = true)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_AI_CLOUD -> {
                pendingSettingsSectionKey = "ai"
                scrollToMainTab(3, animate = true)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_AI_TWO_STAGE -> {
                pendingSettingsSectionKey = "ai_two_stage"
                scrollToMainTab(3, animate = true)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_MODEL_STORE -> {
                pendingSettingsSectionKey = "model_store"
                scrollToMainTab(3, animate = true)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_STORAGE -> {
                pendingSettingsSectionKey = "storage"
                scrollToMainTab(3, animate = true)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_GALLERY_TO_TAG -> {
                scrollToMainTab(0, animate = true)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_TASKS_TAB -> {
                scrollToMainTab(2, animate = true)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_ASSISTANT -> {
                openAssistant()
            }
        }
        onPendingGuideActionConsumed()
    }

    LaunchedEffect(pendingOpenTab) {
        if (pendingOpenTab == com.example.albumassistant.service.ClassificationService.TAB_TASKS) {
            scrollToMainTab(2, animate = true)
            onPendingOpenTabConsumed()
        }
    }

    val activeHideBottomBar = when (mainPagerState.currentPage) {
        0 -> galleryHideBottomBar
        1 -> searchHideBottomBar
        else -> false
    }
    val showBottomBar = isMainTabsRoute && !activeHideBottomBar

    LaunchedEffect(showBottomBar, isViewerRoute, isAssistantRoute, isPrivacyVaultRoute) {
        if (!showBottomBar || isViewerRoute || isAssistantRoute || isPrivacyVaultRoute) {
            closeDeckImmediately()
        }
    }

    BackHandler(enabled = isMainTabsRoute && isDeckVisible) {
        animateDeckTo(false)
    }

    val continuousPageProvider: () -> Float = {
        (mainPagerState.currentPage + mainPagerState.currentPageOffsetFraction)
            .coerceIn(0f, (tabItems.size - 1).toFloat())
    }

    val onHorizontalScrubStart: () -> Unit = {
        pagerScrollJob?.cancel()
        scrubStartContinuousPage = continuousPageProvider()
    }

    val onHorizontalScrubPagesDelta: (Float) -> Unit = { deltaPages ->
        val layoutInfo = mainPagerState.layoutInfo
        val stride = (layoutInfo.pageSize + layoutInfo.pageSpacing).toFloat()
            .takeIf { it > 1f } ?: fallbackScreenWidthPx
        // Compose PagerState.dispatchRawDelta 约定：正值向前翻页（0→1→2→3），负值向后回退（3→2→1→0）
        mainPagerState.dispatchRawDelta(deltaPages * stride)
    }

    val onHorizontalScrubEnd: (Float, Float) -> Unit = { totalDeltaPages, velocityPagesPerSec ->
        val currentContinuous = continuousPageProvider()
        val startSlot = scrubStartContinuousPage.roundToInt().coerceIn(0, tabItems.lastIndex)
        val movedPages = abs(currentContinuous - startSlot)
        val target = when {
            movedPages >= 0.65f -> {
                val boost = (velocityPagesPerSec * 0.08f).coerceIn(-0.45f, 0.45f)
                (currentContinuous + boost).roundToInt().coerceIn(0, tabItems.lastIndex)
            }
            velocityPagesPerSec >= 1.4f -> (startSlot + 1).coerceAtMost(tabItems.lastIndex)
            velocityPagesPerSec <= -1.4f -> (startSlot - 1).coerceAtLeast(0)
            abs(totalDeltaPages) >= 0.22f -> {
                (startSlot + if (totalDeltaPages > 0f) 1 else -1).coerceIn(0, tabItems.lastIndex)
            }
            else -> currentContinuous.roundToInt().coerceIn(0, tabItems.lastIndex)
        }
        scrollToMainTab(target, animate = true)
    }

    val onDeckScrubStart: () -> Unit = {
        liveDeckReveal = currentDeckProgress()
        isDeckScrubbing = true
    }

    val onDeckScrubProgress: (Float) -> Unit = { progress ->
        liveDeckReveal = progress
    }

    val onDeckScrubEnd: (Boolean, Float) -> Unit = { shouldOpen, velNorm ->
        animateDeckTo(shouldOpen, velNorm)
    }

    // 悬浮底栏采用叠层覆盖而非 Scaffold.bottomBar 动态挤压高度，消除进入看图器/助手时纵向跳动
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        NavHost(
            navController = navController,
            startDestination = ROUTE_MAIN_TABS,
            modifier = Modifier.fillMaxSize(),
            enterTransition = { fadeIn(tween(150)) },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { fadeIn(tween(150)) },
            popExitTransition = { ExitTransition.None }
        ) {
            composable(ROUTE_MAIN_TABS) {
                val pagerFlingBehavior = PagerDefaults.flingBehavior(
                    state = mainPagerState,
                    snapPositionalThreshold = 0.24f,
                    snapAnimationSpec = spring(dampingRatio = 0.88f, stiffness = 540f)
                )
                HorizontalPager(
                    state = mainPagerState,
                    beyondBoundsPageCount = 1,
                    userScrollEnabled = !isDeckVisible && !activeHideBottomBar,
                    flingBehavior = pagerFlingBehavior,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val pageOffset = ((mainPagerState.currentPage - page) + mainPagerState.currentPageOffsetFraction)
                                    .coerceIn(-1f, 1f)
                                val dist = abs(pageOffset)
                                val s = 1f - dist * 0.032f
                                scaleX = s
                                scaleY = s
                                alpha = 1f - dist * 0.14f
                            }
                    ) {
                        when (page) {
                            0 -> GalleryScreen(
                                isActivePage = isMainTabsRoute && mainPagerState.currentPage == 0,
                                isExternalOverlayOpen = isDeckVisible,
                                onNavigateToSearch = openSearch,
                                onNavigateToViewer = { image ->
                                    closeDeckImmediately()
                                    val encodedPath = java.net.URLEncoder.encode(image.path, "UTF-8")
                                    navController.navigate("viewer/$encodedPath")
                                },
                                onOpenPrivacyVault = openPrivacyVault,
                                onHideBottomBar = { galleryHideBottomBar = it },
                                navigateToTarget = navigateToTarget,
                                onNavigateToTargetConsumed = { navigateToTarget = null },
                                pendingViewScenario = pendingGalleryScenario,
                                onPendingViewScenarioConsumed = { pendingGalleryScenario = null },
                                hasStoragePermission = hasStoragePermission,
                                onRequestStoragePermission = onRequestStoragePermission
                            )

                            1 -> SearchScreen(
                                isActivePage = isMainTabsRoute && mainPagerState.currentPage == 1,
                                initialQuery = null,
                                viewModel = searchViewModel,
                                onNavigateToViewer = { image ->
                                    closeDeckImmediately()
                                    val encodedPath = java.net.URLEncoder.encode(image.path, "UTF-8")
                                    navController.navigate("viewer/$encodedPath")
                                },
                                onOpenAssistant = openAssistant,
                                onHideBottomBar = { searchHideBottomBar = it },
                                pendingSearchAction = pendingSearchAction,
                                onPendingSearchActionConsumed = { pendingSearchAction = null }
                            )

                            2 -> TasksScreen(
                                onOpenAssistant = openAssistant,
                                pendingTaskAction = pendingTaskAction,
                                onPendingTaskActionConsumed = { pendingTaskAction = null },
                                onNavigateToPath = { path ->
                                    val isFile = path.substringAfterLast('/').contains('.')
                                    navigateToTarget = if (isFile) {
                                        NavigateToTarget(
                                            dirPath = path.substringBeforeLast('/'),
                                            imageName = path.substringAfterLast('/')
                                        )
                                    } else {
                                        NavigateToTarget(dirPath = path)
                                    }
                                    scrollToMainTab(0, animate = true)
                                }
                            )

                            else -> SettingsScreen(
                                hasStoragePermission = hasStoragePermission,
                                onRequestStoragePermission = onRequestStoragePermission,
                                onNavigateToGallery = { scrollToMainTab(0, animate = true) },
                                onNavigateToTasks = { scrollToMainTab(2, animate = true) },
                                onOpenAssistant = openAssistant,
                                onOpenPrivacyVault = openPrivacyVault,
                                pendingSectionKey = pendingSettingsSectionKey,
                                onPendingSectionConsumed = { pendingSettingsSectionKey = null }
                            )
                        }
                    }
                }
            }

            composable(
                route = "privacy_vault",
                enterTransition = { slideInHorizontally(tween(220)) { it / 4 } + fadeIn(tween(180)) },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(180)) },
                popExitTransition = { slideOutHorizontally(tween(200)) { it / 4 } + fadeOut(tween(160)) }
            ) {
                com.example.albumassistant.ui.screens.vault.PrivacyVaultScreen(
                    onBack = { navController.popBackStack() },
                    onOpenImageViewer = { imagePath ->
                        val encodedPath = java.net.URLEncoder.encode(imagePath, "UTF-8")
                        navController.navigate("viewer/$encodedPath")
                    }
                )
            }

            composable(
                route = "assistant",
                enterTransition = { slideInHorizontally(tween(240)) { it / 4 } + fadeIn(tween(180)) },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(180)) },
                popExitTransition = { slideOutHorizontally(tween(200)) { it / 4 } + fadeOut(tween(160)) }
            ) {
                com.example.albumassistant.ui.screens.assistant.AlbumAssistantScreen(
                    onBack = { navController.popBackStack() },
                    onOpenImageViewer = { imagePath ->
                        val encodedPath = java.net.URLEncoder.encode(imagePath, "UTF-8")
                        navController.navigate("viewer/$encodedPath")
                    },
                    onOpenTasksTab = {
                        scrollToMainTab(2, animate = true)
                    },
                    onNavigateToGalleryPath = { dirPath, highlightName ->
                        navigateToTarget = NavigateToTarget(dirPath = dirPath, imageName = highlightName)
                        scrollToMainTab(0, animate = true)
                    },
                    onNavigateToSearch = openSearch
                )
            }

            composable(
                route = "viewer/{path}",
                arguments = listOf(
                    androidx.navigation.navArgument("path") { type = androidx.navigation.NavType.StringType }
                ),
                enterTransition = { fadeIn(tween(190)) + scaleIn(initialScale = 0.96f, animationSpec = tween(210)) },
                exitTransition = { fadeOut(tween(140)) },
                popEnterTransition = { fadeIn(tween(160)) },
                popExitTransition = { fadeOut(tween(150)) + scaleOut(targetScale = 0.96f, animationSpec = tween(150)) }
            ) {
                com.example.albumassistant.ui.screens.viewer.ImageViewerScreen(
                    onBack = { navController.popBackStack() },
                    onNavigateToSearch = openSearch,
                    onNavigateToPath = { dirPath ->
                        val dir = dirPath.substringBeforeLast('/')
                        val fileName = dirPath.substringAfterLast('/')
                        navigateToTarget = NavigateToTarget(dir, fileName)
                        scrollToMainTab(0, animate = true)
                    }
                )
            }
        }

        // 1:1 实时跟手展开/下滑关闭的「主题纯色场景快捷面板」
        QuickScenarioDeckOverlay(
            isVisible = isDeckVisible && showBottomBar && !isViewerRoute && !isAssistantRoute && !isPrivacyVaultRoute,
            revealProgressProvider = currentDeckProgress,
            activeTabIndex = mainPagerState.currentPage,
            continuousPageProvider = continuousPageProvider,
            onSwitchTab = { idx -> scrollToMainTab(idx, animate = true) },
            onHorizontalScrubStart = onHorizontalScrubStart,
            onHorizontalScrubPagesDelta = onHorizontalScrubPagesDelta,
            onHorizontalScrubEnd = onHorizontalScrubEnd,
            onDeckScrubStart = onDeckScrubStart,
            onDeckScrubProgress = onDeckScrubProgress,
            onDeckScrubEnd = onDeckScrubEnd,
            onDismiss = { animateDeckTo(false) },
            onSelectScenario = { scenario ->
                animateDeckTo(false)
                isBottomBarCollapsed = false
                scenarioNonce += 1
                when (scenario) {
                    QuickScenarioAction.GALLERY_PHOTOS_STREAM -> {
                        pendingGalleryScenario = "photos#$scenarioNonce"
                        scrollToMainTab(0, animate = true)
                    }
                    QuickScenarioAction.GALLERY_FOLDERS_VIEW -> {
                        pendingGalleryScenario = "folders#$scenarioNonce"
                        scrollToMainTab(0, animate = true)
                    }
                    QuickScenarioAction.GALLERY_TOGGLE_YEAR_VIEW -> {
                        pendingGalleryScenario = "year_toggle#$scenarioNonce"
                        scrollToMainTab(0, animate = true)
                    }
                    QuickScenarioAction.GALLERY_OPEN_MENU -> {
                        pendingGalleryScenario = "menu#$scenarioNonce"
                        scrollToMainTab(0, animate = true)
                    }
                    QuickScenarioAction.SEARCH_OPEN_BAR -> {
                        pendingSearchAction = "open_bar#$scenarioNonce"
                        scrollToMainTab(1, animate = true)
                    }
                    QuickScenarioAction.SEARCH_SHUFFLE -> {
                        searchViewModel.shuffleRandomPoster()
                        scrollToMainTab(1, animate = true)
                    }
                    QuickScenarioAction.SEARCH_ALL_TAGS -> {
                        pendingSearchAction = "all_tags#$scenarioNonce"
                        scrollToMainTab(1, animate = true)
                    }
                    QuickScenarioAction.SEARCH_TOGGLE_ALIST -> {
                        searchViewModel.togglePosterIncludeAlist()
                        scrollToMainTab(1, animate = true)
                    }
                    QuickScenarioAction.SEARCH_TOGGLE_NSFW -> {
                        searchViewModel.toggleShowNsfw()
                        scrollToMainTab(1, animate = true)
                    }
                    QuickScenarioAction.TASKS_BATCH_TAG -> {
                        pendingTaskAction = "batch_tag#$scenarioNonce"
                        scrollToMainTab(2, animate = true)
                    }
                    QuickScenarioAction.TASKS_BATCH_ORGANIZE -> {
                        pendingTaskAction = "batch_organize#$scenarioNonce"
                        scrollToMainTab(2, animate = true)
                    }
                    QuickScenarioAction.TASKS_NORMALIZE_TAXONOMY -> {
                        pendingTaskAction = "normalize#$scenarioNonce"
                        scrollToMainTab(2, animate = true)
                    }
                    QuickScenarioAction.TASKS_CLEAR_HISTORY -> {
                        pendingTaskAction = "clear_history#$scenarioNonce"
                        scrollToMainTab(2, animate = true)
                    }
                    QuickScenarioAction.OPEN_AI_ASSISTANT -> openAssistant()
                    QuickScenarioAction.OPEN_PRIVACY_VAULT -> openPrivacyVault()
                    QuickScenarioAction.SETTINGS_SOURCE -> {
                        pendingSettingsSectionKey = "source"
                        scrollToMainTab(3, animate = true)
                    }
                    QuickScenarioAction.SETTINGS_AI_CLOUD -> {
                        pendingSettingsSectionKey = "ai"
                        scrollToMainTab(3, animate = true)
                    }
                    QuickScenarioAction.SETTINGS_AI_TWO_STAGE -> {
                        pendingSettingsSectionKey = "ai_two_stage"
                        scrollToMainTab(3, animate = true)
                    }
                    QuickScenarioAction.SETTINGS_APPEARANCE -> {
                        pendingSettingsSectionKey = "appearance"
                        scrollToMainTab(3, animate = true)
                    }
                    QuickScenarioAction.SETTINGS_MODEL_STORE -> {
                        pendingSettingsSectionKey = "model_store"
                        scrollToMainTab(3, animate = true)
                    }
                    QuickScenarioAction.SETTINGS_STORAGE -> {
                        pendingSettingsSectionKey = "storage"
                        scrollToMainTab(3, animate = true)
                    }
                }
            }
        )

        AnimatedVisibility(
            visible = showBottomBar && !isViewerRoute && !isAssistantRoute && !isPrivacyVaultRoute,
            enter = slideInVertically(tween(220, easing = FluidTabEasing)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(200, easing = FluidTabEasing)) { it } + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            FloatingGestureShortcutBar(
                items = tabItems,
                selectedIndex = mainPagerState.currentPage,
                continuousPageProvider = continuousPageProvider,
                isCollapsed = isBottomBarCollapsed,
                deckRevealProvider = currentDeckProgress,
                onSelect = { destination, alreadySelected ->
                    if (isDeckVisible) {
                        animateDeckTo(false)
                    }
                    val idx = tabItems.indexOf(destination).coerceAtLeast(0)
                    if (alreadySelected && destination == BottomNavDestination.Gallery) {
                        scenarioNonce += 1
                        pendingGalleryScenario = "root#$scenarioNonce"
                    } else {
                        scrollToMainTab(idx, animate = true)
                    }
                },
                onHorizontalScrubStart = onHorizontalScrubStart,
                onHorizontalScrubPagesDelta = onHorizontalScrubPagesDelta,
                onHorizontalScrubEnd = onHorizontalScrubEnd,
                onDeckScrubStart = onDeckScrubStart,
                onDeckScrubProgress = onDeckScrubProgress,
                onDeckScrubEnd = onDeckScrubEnd,
                onCollapsedChange = { isBottomBarCollapsed = it }
            )
        }
    }
}
