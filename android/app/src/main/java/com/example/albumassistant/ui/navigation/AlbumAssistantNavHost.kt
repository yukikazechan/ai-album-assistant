package com.example.albumassistant.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.albumassistant.ui.screens.gallery.GalleryScreen
import com.example.albumassistant.ui.screens.search.SearchScreen
import com.example.albumassistant.ui.screens.settings.SettingsScreen
import com.example.albumassistant.ui.screens.tasks.TasksScreen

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
            enterTransition = { fadeIn(tween(110)) },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { fadeIn(tween(110)) },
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
                    onHideBottomBar = { showBottomBar = !it }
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

        AnimatedVisibility(
            visible = showBottomBar && !isViewerRoute && !isAssistantRoute && !isPrivacyVaultRoute,
            enter = slideInVertically(tween(240, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it } + fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            FloatingCapsuleBottomBar(
                items = BottomNavDestination.items,
                isSelected = { destination ->
                    currentDestination?.hierarchy?.any {
                        it.route?.substringBefore("?") == destination.route
                    } == true
                },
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
                }
            )
        }
    }
}

/**
 * 2026 现代悬浮胶囊底部导航栏
 */
@Composable
private fun FloatingCapsuleBottomBar(
    items: List<BottomNavDestination>,
    isSelected: (BottomNavDestination) -> Boolean,
    onSelect: (BottomNavDestination, Boolean) -> Unit
) {
    // 锁存系统导航栏高度：沉浸隐藏 systemBars 时防止底栏退场动画中途高度坍塌跳动
    val density = androidx.compose.ui.platform.LocalDensity.current
    val liveNavBottomPx = androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(density)
    var stableNavBottomPx by remember { androidx.compose.runtime.mutableIntStateOf(liveNavBottomPx) }
    if (liveNavBottomPx > 0) {
        stableNavBottomPx = liveNavBottomPx
    }
    val stableNavBottomDp = with(density) { stableNavBottomPx.toDp() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = stableNavBottomDp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            )
        ) {
            val selectedIndex = items.indexOfFirst { isSelected(it) }.coerceAtLeast(0)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                val tabWidth = maxWidth / items.size.coerceAtLeast(1)
                // 单一滑块指示器：切 Tab 时仅这一个胶囊丝滑平移动位，彻底杜绝旧/新两边同时渐隐渐显的 0.25s 双重残影
                val indicatorOffset by animateDpAsState(
                    targetValue = tabWidth * selectedIndex,
                    animationSpec = spring(
                        dampingRatio = 0.85f,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "nav_single_pill_x"
                )
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f))
                )
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val strings = com.example.albumassistant.ui.i18n.LocalAppStrings.current
                    items.forEachIndexed { idx, destination ->
                        val selected = idx == selectedIndex
                        val tabLabel = when (destination) {
                            BottomNavDestination.Gallery -> strings.navGallery
                            BottomNavDestination.Search -> strings.navSearch
                            BottomNavDestination.Tasks -> strings.navTasks
                            BottomNavDestination.Settings -> strings.navSettings
                        }
                        val contentColor = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val interactionSource = remember { MutableInteractionSource() }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null
                                ) { onSelect(destination, selected) },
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
