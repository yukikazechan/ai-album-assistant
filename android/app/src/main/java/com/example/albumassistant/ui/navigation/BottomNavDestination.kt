package com.example.albumassistant.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Task
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Task
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 底部导航栏目的地
 */
sealed class BottomNavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    /**
     * 相册页面 - 浏览文件夹和图片
     */
    data object Gallery : BottomNavDestination(
        route = "gallery",
        label = "相册",
        selectedIcon = Icons.Filled.Collections,
        unselectedIcon = Icons.Outlined.Collections
    )
    
    /**
     * 搜索页面 - 按标签/关键词搜索
     */
    data object Search : BottomNavDestination(
        route = "search",
        label = "搜索",
        selectedIcon = Icons.Filled.Search,
        unselectedIcon = Icons.Outlined.Search
    )
    
    /**
     * 任务页面 - 查看分类任务状态
     */
    data object Tasks : BottomNavDestination(
        route = "tasks",
        label = "任务",
        selectedIcon = Icons.Filled.Task,
        unselectedIcon = Icons.Outlined.Task
    )
    
    /**
     * 设置页面 - 配置后端/模型/偏好
     */
    data object Settings : BottomNavDestination(
        route = "settings",
        label = "设置",
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings
    )
    
    companion object {
        // 使用 by lazy 彻底规避 Kotlin sealed class 子对象与伴生对象 <clinit> 循环初始化导致首项为 null 的 JVM 陷阱
        val items: List<BottomNavDestination> by lazy {
            listOf(Gallery, Search, Tasks, Settings)
        }
    }
}
