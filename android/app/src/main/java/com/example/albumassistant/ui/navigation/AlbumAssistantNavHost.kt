package com.example.albumassistant.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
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
 * 应用主导航宿主
 * 
 * 包含底部导航栏和各个页面的导航逻辑
 */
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
    val currentDestination = navBackStackEntry?.destination
    val isViewerRoute = currentDestination?.route?.startsWith("viewer/") == true
    val isAssistantRoute = currentDestination?.route == "assistant"
    val isPrivacyVaultRoute = currentDestination?.route == "privacy_vault"
    val openAssistant: () -> Unit = {
        navController.navigate("assistant") {
            launchSingleTop = true
        }
    }
    val openPrivacyVault: () -> Unit = {
        navController.navigate("privacy_vault") {
            launchSingleTop = true
        }
    }
    var pendingSettingsSectionKey by rememberSaveable { mutableStateOf<String?>(null) }
    val navigateToBottomTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }
    androidx.compose.runtime.LaunchedEffect(pendingGuideAction) {
        val action = pendingGuideAction ?: return@LaunchedEffect
        when (action) {
            com.example.albumassistant.ui.components.GuideAction.REQUEST_STORAGE_PERMISSION -> {
                onRequestStoragePermission()
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_SOURCE -> {
                pendingSettingsSectionKey = "source"
                navigateToBottomTab(BottomNavDestination.Settings.route)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_AI_CLOUD -> {
                pendingSettingsSectionKey = "ai"
                navigateToBottomTab(BottomNavDestination.Settings.route)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_AI_TWO_STAGE -> {
                pendingSettingsSectionKey = "ai_two_stage"
                navigateToBottomTab(BottomNavDestination.Settings.route)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_MODEL_STORE -> {
                pendingSettingsSectionKey = "model_store"
                navigateToBottomTab(BottomNavDestination.Settings.route)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_SETTINGS_STORAGE -> {
                pendingSettingsSectionKey = "storage"
                navigateToBottomTab(BottomNavDestination.Settings.route)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_GALLERY_TO_TAG -> {
                navigateToBottomTab(BottomNavDestination.Gallery.route)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_TASKS_TAB -> {
                navigateToBottomTab(BottomNavDestination.Tasks.route)
            }
            com.example.albumassistant.ui.components.GuideAction.OPEN_ASSISTANT -> {
                openAssistant()
            }
        }
        onPendingGuideActionConsumed()
    }
    val searchViewModel: com.example.albumassistant.ui.screens.search.SearchViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val openSearch: (String) -> Unit = { link ->
        searchViewModel.openSearchLink(link)
        navController.navigate(BottomNavDestination.Search.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    var showBottomBar by rememberSaveable { mutableStateOf(true) }
    var isBottomBarCollapsed by rememberSaveable { mutableStateOf(false) }
    var isScenarioDeckOpen by remember { mutableStateOf(false) }
    var pendingGalleryScenario by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingSearchAction by rememberSaveable { mutableStateOf<String?>(null) }
    var scenarioNonce by remember { androidx.compose.runtime.mutableIntStateOf(0) }

    androidx.compose.runtime.LaunchedEffect(isViewerRoute, isAssistantRoute, isPrivacyVaultRoute, showBottomBar) {
        if (isViewerRoute || isAssistantRoute || isPrivacyVaultRoute || !showBottomBar) {
            isScenarioDeckOpen = false
        }
    }

    var navigateToTarget by rememberSaveable { mutableStateOf<NavigateToTarget?>(null) }

    androidx.compose.runtime.LaunchedEffect(pendingOpenTab) {
        if (pendingOpenTab == com.example.albumassistant.service.ClassificationService.TAB_TASKS) {
            navController.navigate(BottomNavDestination.Tasks.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
            onPendingOpenTabConsumed()
        }
    }
    
    // 悬浮底栏采用叠层覆盖而非 Scaffold.bottomBar 动态挤压 NavHost 高度，
    // 彻底消除从画报/图库进入看图器或 AI 助手时因底栏退场导致画面持续纵向位移的跳动问题
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        NavHost(
            navController = navController,
            startDestination = BottomNavDestination.Gallery.route,
            modifier = Modifier.fillMaxSize(),
            enterTransition = {
                val fromIdx = bottomTabOrderIndex(initialState.destination.route)
                val toIdx = bottomTabOrderIndex(targetState.destination.route)
                if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                    val dir = if (toIdx > fromIdx) 1 else -1
                    slideInHorizontally(tween(260, easing = FluidTabEasing)) { (it * 0.14f * dir).toInt() } +
                        scaleIn(initialScale = 0.96f, animationSpec = tween(260, easing = FluidTabEasing)) +
                        fadeIn(tween(180))
                } else {
                    fadeIn(tween(130))
                }
            },
            exitTransition = {
                val fromIdx = bottomTabOrderIndex(initialState.destination.route)
                val toIdx = bottomTabOrderIndex(targetState.destination.route)
                if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                    val dir = if (toIdx > fromIdx) -1 else 1
                    slideOutHorizontally(tween(220, easing = FluidTabEasing)) { (it * 0.10f * dir).toInt() } +
                        scaleOut(targetScale = 0.97f, animationSpec = tween(220, easing = FluidTabEasing)) +
                        fadeOut(tween(150))
                } else {
                    ExitTransition.None
                }
            },
            popEnterTransition = {
                val fromIdx = bottomTabOrderIndex(initialState.destination.route)
                val toIdx = bottomTabOrderIndex(targetState.destination.route)
                if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                    val dir = if (toIdx > fromIdx) 1 else -1
                    slideInHorizontally(tween(240, easing = FluidTabEasing)) { (it * 0.12f * dir).toInt() } +
                        scaleIn(initialScale = 0.97f, animationSpec = tween(240, easing = FluidTabEasing)) +
                        fadeIn(tween(160))
                } else {
                    fadeIn(tween(130))
                }
            },
            popExitTransition = { ExitTransition.None }
        ) {
            composable(BottomNavDestination.Gallery.route) {
                GalleryScreen(
                    onNavigateToSearch = openSearch,
                    onNavigateToViewer = { image ->
                        val encodedPath = java.net.URLEncoder.encode(image.path, "UTF-8")
                        navController.navigate("viewer/$encodedPath")
                    },
                    onOpenPrivacyVault = openPrivacyVault,
                    onHideBottomBar = { showBottomBar = !it },
                    navigateToTarget = navigateToTarget,
                    onNavigateToTargetConsumed = { navigateToTarget = null },
                    pendingViewScenario = pendingGalleryScenario,
                    onPendingViewScenarioConsumed = { pendingGalleryScenario = null },
                    hasStoragePermission = hasStoragePermission,
                    onRequestStoragePermission = onRequestStoragePermission
                )
            }
            
            composable(
                route = "${BottomNavDestination.Search.route}?query={query}",
                arguments = listOf(
                    androidx.navigation.navArgument("query") { 
                        type = androidx.navigation.NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { entry ->
                val initialQuery = entry.arguments?.getString("query")
                SearchScreen(
                    initialQuery = initialQuery,
                    viewModel = searchViewModel,
                    onNavigateToViewer = { image ->
                        val encodedPath = java.net.URLEncoder.encode(image.path, "UTF-8")
                        navController.navigate("viewer/$encodedPath")
                    },
                    onOpenAssistant = openAssistant,
                    onHideBottomBar = { showBottomBar = !it },
                    pendingSearchAction = pendingSearchAction,
                    onPendingSearchActionConsumed = { pendingSearchAction = null }
                )
            }
            
            composable(BottomNavDestination.Tasks.route) {
                TasksScreen(
                    onOpenAssistant = openAssistant,
                    onNavigateToPath = { path ->
                        // 判断是文件路径还是目录路径
                        val isFile = path.substringAfterLast('/').contains('.')
                        val target = if (isFile) {
                            NavigateToTarget(
                                dirPath = path.substringBeforeLast('/'),
                                imageName = path.substringAfterLast('/')
                            )
                        } else {
                            NavigateToTarget(dirPath = path)
                        }
                        navigateToTarget = target
                        navController.navigate(BottomNavDestination.Gallery.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = false
                            }
                            launchSingleTop = true
                            restoreState = false
                        }
                    }
                )
            }
            
            composable(BottomNavDestination.Settings.route) {
                SettingsScreen(
                    hasStoragePermission = hasStoragePermission,
                    onRequestStoragePermission = onRequestStoragePermission,
                    onNavigateToGallery = { navigateToBottomTab(BottomNavDestination.Gallery.route) },
                    onNavigateToTasks = { navigateToBottomTab(BottomNavDestination.Tasks.route) },
                    onOpenAssistant = openAssistant,
                    onOpenPrivacyVault = openPrivacyVault,
                    pendingSectionKey = pendingSettingsSectionKey,
                    onPendingSectionConsumed = { pendingSettingsSectionKey = null }
                )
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
                        navController.navigate(BottomNavDestination.Tasks.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onNavigateToGalleryPath = { dirPath, highlightName ->
                        navigateToTarget = NavigateToTarget(dirPath = dirPath, imageName = highlightName)
                        navController.navigate(BottomNavDestination.Gallery.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = false
                            }
                            launchSingleTop = true
                            restoreState = false
                        }
                    },
                    onNavigateToSearch = openSearch
                )
            }
            
            composable(
                route = "viewer/{path}",
                arguments = listOf(
                    androidx.navigation.navArgument("path") { type = androidx.navigation.NavType.StringType }
                ),
                enterTransition = { fadeIn(tween(200)) + scaleIn(initialScale = 0.96f, animationSpec = tween(220)) },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(180)) },
                popExitTransition = { fadeOut(tween(160)) + scaleOut(targetScale = 0.96f, animationSpec = tween(160)) }
            ) {
                com.example.albumassistant.ui.screens.viewer.ImageViewerScreen(
                    onBack = { navController.popBackStack() },
                    onNavigateToSearch = openSearch,
                    onNavigateToPath = { dirPath ->
                        // 从图片路径提取目录和文件名
                        val dir = dirPath.substringBeforeLast('/')
                        val fileName = dirPath.substringAfterLast('/')
                        navigateToTarget = NavigateToTarget(dir, fileName)
                        navController.navigate(BottomNavDestination.Gallery.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = false
                            }
                            launchSingleTop = true
                            restoreState = false
                        }
                    }
                )
            }
        }

        val activeTabIndex = BottomNavDestination.items.indexOfFirst { destination ->
            currentDestination?.hierarchy?.any {
                it.route?.substringBefore("?") == destination.route
            } == true
        }.coerceAtLeast(0)

        // 上滑底栏唤出的「场景感知快捷面板」（按相册/搜索/任务/设置动态展示对应功能，支持面板内左右滑切换）
        QuickScenarioDeckOverlay(
            visible = isScenarioDeckOpen && showBottomBar && !isViewerRoute && !isAssistantRoute && !isPrivacyVaultRoute,
            activeTabIndex = activeTabIndex,
            onSwitchTab = { idx ->
                val dest = BottomNavDestination.items.getOrNull(idx) ?: return@QuickScenarioDeckOverlay
                navigateToBottomTab(dest.route)
            },
            onDismiss = { isScenarioDeckOpen = false },
            onSelectScenario = { scenario ->
                isScenarioDeckOpen = false
                isBottomBarCollapsed = false
                scenarioNonce += 1
                when (scenario) {
                    QuickScenarioAction.GALLERY_PHOTOS_STREAM -> {
                        pendingGalleryScenario = "photos#$scenarioNonce"
                        navigateToBottomTab(BottomNavDestination.Gallery.route)
                    }
                    QuickScenarioAction.GALLERY_FOLDERS_VIEW -> {
                        pendingGalleryScenario = "folders#$scenarioNonce"
                        navigateToBottomTab(BottomNavDestination.Gallery.route)
                    }
                    QuickScenarioAction.GALLERY_REFRESH -> {
                        pendingGalleryScenario = "refresh#$scenarioNonce"
                        navigateToBottomTab(BottomNavDestination.Gallery.route)
                    }
                    QuickScenarioAction.GALLERY_OPEN_MENU -> {
                        pendingGalleryScenario = "menu#$scenarioNonce"
                        navigateToBottomTab(BottomNavDestination.Gallery.route)
                    }
                    QuickScenarioAction.SEARCH_OPEN_BAR -> {
                        pendingSearchAction = "open_bar#$scenarioNonce"
                        navigateToBottomTab(BottomNavDestination.Search.route)
                    }
                    QuickScenarioAction.SEARCH_SHUFFLE -> {
                        searchViewModel.shuffleRandomPoster()
                        navigateToBottomTab(BottomNavDestination.Search.route)
                    }
                    QuickScenarioAction.SEARCH_ALL_TAGS -> {
                        pendingSearchAction = "all_tags#$scenarioNonce"
                        navigateToBottomTab(BottomNavDestination.Search.route)
                    }
                    QuickScenarioAction.SEARCH_TOGGLE_ALIST -> {
                        searchViewModel.togglePosterIncludeAlist()
                        navigateToBottomTab(BottomNavDestination.Search.route)
                    }
                    QuickScenarioAction.SEARCH_TOGGLE_NSFW -> {
                        searchViewModel.toggleShowNsfw()
                        navigateToBottomTab(BottomNavDestination.Search.route)
                    }
                    QuickScenarioAction.OPEN_AI_ASSISTANT -> openAssistant()
                    QuickScenarioAction.OPEN_PRIVACY_VAULT -> openPrivacyVault()
                    QuickScenarioAction.GOTO_GALLERY -> navigateToBottomTab(BottomNavDestination.Gallery.route)
                    QuickScenarioAction.GOTO_SEARCH -> navigateToBottomTab(BottomNavDestination.Search.route)
                    QuickScenarioAction.SETTINGS_SOURCE -> {
                        pendingSettingsSectionKey = "source"
                        navigateToBottomTab(BottomNavDestination.Settings.route)
                    }
                    QuickScenarioAction.SETTINGS_AI_CLOUD -> {
                        pendingSettingsSectionKey = "ai"
                        navigateToBottomTab(BottomNavDestination.Settings.route)
                    }
                    QuickScenarioAction.SETTINGS_AI_TWO_STAGE -> {
                        pendingSettingsSectionKey = "ai_two_stage"
                        navigateToBottomTab(BottomNavDestination.Settings.route)
                    }
                    QuickScenarioAction.SETTINGS_MODEL_STORE -> {
                        pendingSettingsSectionKey = "model_store"
                        navigateToBottomTab(BottomNavDestination.Settings.route)
                    }
                    QuickScenarioAction.SETTINGS_STORAGE -> {
                        pendingSettingsSectionKey = "storage"
                        navigateToBottomTab(BottomNavDestination.Settings.route)
                    }
                }
            }
        )

        AnimatedVisibility(
            visible = showBottomBar && !isViewerRoute && !isAssistantRoute && !isPrivacyVaultRoute,
            enter = slideInVertically(tween(240, easing = FluidTabEasing)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220, easing = FluidTabEasing)) { it } + fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            FloatingGestureShortcutBar(
                items = BottomNavDestination.items,
                selectedIndex = activeTabIndex,
                isCollapsed = isBottomBarCollapsed,
                isScenarioDeckOpen = isScenarioDeckOpen,
                onSelect = { destination, selected ->
                    if (selected && destination.route == BottomNavDestination.Gallery.route) {
                        navController.navigate(destination.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                inclusive = true
                            }
                            launchSingleTop = true
                        }
                    } else {
                        navController.navigate(destination.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                },
                onOpenScenarioDeck = { isScenarioDeckOpen = true },
                onCollapsedChange = { isBottomBarCollapsed = it }
            )
        }
    }
}
