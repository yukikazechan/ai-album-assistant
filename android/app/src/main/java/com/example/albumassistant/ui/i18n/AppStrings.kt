package com.example.albumassistant.ui.i18n

import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

/**
 * 应用界面多语言体系（支持「跟随系统 / 简体中文 / English」，切换 0 延迟无重启闪烁）
 */
object AppLanguage {
    const val SYSTEM = "system"
    const val ZH = "zh"
    const val EN = "en"

    fun normalize(raw: String?): String = when (raw?.trim()?.lowercase(Locale.ROOT)) {
        ZH, "zh-cn", "zh-hans", "zh_cn" -> ZH
        EN, "en-us", "en-gb", "en_us" -> EN
        else -> SYSTEM
    }

    fun resolveUseEnglish(
        appLanguage: String?,
        systemLanguageTag: String = Locale.getDefault().language
    ): Boolean {
        return when (normalize(appLanguage)) {
            EN -> true
            ZH -> false
            else -> !systemLanguageTag.lowercase(Locale.ROOT).startsWith("zh")
        }
    }

    fun forConfig(
        appLanguage: String?,
        systemLanguageTag: String = Locale.getDefault().language
    ): AppStrings {
        return if (resolveUseEnglish(appLanguage, systemLanguageTag)) EnAppStrings else ZhAppStrings
    }
}

data class AppStrings(
    val isEnglish: Boolean,
    // Bottom Navigation
    val navGallery: String,
    val navSearch: String,
    val navTasks: String,
    val navSettings: String,
    // Settings Header & Groups
    val settingsTitle: String,
    val quickGuide: String,
    val groupSourceAndModels: String,
    val groupAiAndDisplay: String,
    val groupDataAndSystem: String,
    // Settings Section Titles & Descriptions
    val sectionPhotoSource: String,
    val sectionPhotoSourceDesc: String,
    val sectionAiModels: String,
    val sectionOrgRules: String,
    val sectionOrgRulesDesc: String,
    val sectionDisplay: String,
    val sectionStorageBackup: String,
    val sectionStorageBackupDesc: String,
    val sectionSystem: String,
    val sectionSystemDesc: String,
    // Appearance & Language
    val themeModeTitle: String,
    val themeLight: String,
    val themeDark: String,
    val themeSystem: String,
    val themeSchedule: String,
    val themeScheduleHint: String,
    val themePaletteTitle: String,
    val languageTitle: String,
    val languageSystem: String,
    val languageZh: String,
    val languageEn: String,
    val blurNsfwLabel: String,
    val searchPosterLabel: String,
    val slideshowLabel: String,
    val posterHideNsfwLabel: String,
    val posterIncludeAlistLabel: String,
    // Common TopBar / Actions
    val galleryTitle: String,
    val searchTitle: String,
    val searchHint: String,
    val tasksTitle: String,
    val assistantTitle: String,
    val actionCopy: String,
    val actionMove: String,
    val actionFavorite: String,
    val actionUnfavorite: String,
    val actionClearTags: String,
    val actionDelete: String,
    val actionEditImage: String,
    val videoBadge: String,
    // Usage Guide
    val guideTitle: String,
    val guideStep1: String,
    val guideStep2: String,
    val guideStep3: String,
    val guideStep4: String,
    val guidePrev: String,
    val guideLater: String,
    val guideNext: String,
    val guideStart: String,
    val guideSubtitleFmt: (Int) -> String
)

val ZhAppStrings = AppStrings(
    isEnglish = false,
    navGallery = "相册",
    navSearch = "搜索",
    navTasks = "任务",
    navSettings = "设置",
    settingsTitle = "设置",
    quickGuide = "上手教程",
    groupSourceAndModels = "数据源与模型",
    groupAiAndDisplay = "整理与外观",
    groupDataAndSystem = "数据与系统",
    sectionPhotoSource = "照片来源",
    sectionPhotoSourceDesc = "本地相册与 AList 网盘连接配置",
    sectionAiModels = "AI 识别与模型",
    sectionOrgRules = "整理与重命名规则",
    sectionOrgRulesDesc = "分类归档目录、复制/移动模式与自动命名",
    sectionDisplay = "显示与浏览",
    sectionStorageBackup = "存储、清理与备份",
    sectionStorageBackupDesc = "空间仪表盘、分项清理、全量脱敏备份与 CSV/报告导出",
    sectionSystem = "系统与权限",
    sectionSystemDesc = "存储授权、应用图标与高级诊断",
    themeModeTitle = "界面明暗与画报底色",
    themeLight = "浅色",
    themeDark = "深色",
    themeSystem = "跟随系统",
    themeSchedule = "跟随时间",
    themeScheduleHint = "19:00–07:00 自动深色，白天自动浅色",
    themePaletteTitle = "主题强调色",
    languageTitle = "界面语言",
    languageSystem = "跟随系统",
    languageZh = "简体中文",
    languageEn = "English",
    blurNsfwLabel = "模糊 NSFW 内容",
    searchPosterLabel = "启用搜索页画报功能",
    slideshowLabel = "启用搜索页随机轮播",
    posterHideNsfwLabel = "画报隐藏 NSFW 内容",
    posterIncludeAlistLabel = "搜索页画报包含 AList 图片",
    galleryTitle = "相册",
    searchTitle = "搜索",
    searchHint = "搜索标签、分类、文件名或路径…",
    tasksTitle = "任务",
    assistantTitle = "AI 助手",
    actionCopy = "复制",
    actionMove = "移动",
    actionFavorite = "收藏",
    actionUnfavorite = "去收藏",
    actionClearTags = "清标签",
    actionDelete = "删除",
    actionEditImage = "修图",
    videoBadge = "视频",
    guideTitle = "快速上手",
    guideStep1 = "来源",
    guideStep2 = "模型",
    guideStep3 = "整理",
    guideStep4 = "助手",
    guidePrev = "上一步",
    guideLater = "稍后再看",
    guideNext = "下一步",
    guideStart = "开始使用",
    guideSubtitleFmt = { ready -> "已就绪 $ready/3 项基础配置 · 左右滑动或点击切换" }
)

val EnAppStrings = AppStrings(
    isEnglish = true,
    navGallery = "Gallery",
    navSearch = "Search",
    navTasks = "Tasks",
    navSettings = "Settings",
    settingsTitle = "Settings",
    quickGuide = "Guide",
    groupSourceAndModels = "Sources & Models",
    groupAiAndDisplay = "Organize & Appearance",
    groupDataAndSystem = "Data & System",
    sectionPhotoSource = "Photo Sources",
    sectionPhotoSourceDesc = "Local storage and AList cloud drive",
    sectionAiModels = "AI Recognition & Models",
    sectionOrgRules = "Organize & Rename Rules",
    sectionOrgRulesDesc = "Archive folders, copy/move mode and naming rules",
    sectionDisplay = "Appearance & Display",
    sectionStorageBackup = "Storage, Cleanup & Backup",
    sectionStorageBackupDesc = "Space dashboard, cleanup, sanitized backup & export",
    sectionSystem = "System & Permissions",
    sectionSystemDesc = "Storage access, app icon and diagnostics",
    themeModeTitle = "Appearance & Canvas Mode",
    themeLight = "Light",
    themeDark = "Dark",
    themeSystem = "System",
    themeSchedule = "Schedule",
    themeScheduleHint = "Auto Dark 19:00–07:00, Auto Light during daytime",
    themePaletteTitle = "Accent Color",
    languageTitle = "Interface Language",
    languageSystem = "System",
    languageZh = "简体中文",
    languageEn = "English",
    blurNsfwLabel = "Blur NSFW Content",
    searchPosterLabel = "Enable Search Poster",
    slideshowLabel = "Enable Poster Slideshow",
    posterHideNsfwLabel = "Hide NSFW in Poster",
    posterIncludeAlistLabel = "Include AList Images in Poster",
    galleryTitle = "Gallery",
    searchTitle = "Search",
    searchHint = "Search tags, categories, filenames or paths…",
    tasksTitle = "Tasks",
    assistantTitle = "AI Assistant",
    actionCopy = "Copy",
    actionMove = "Move",
    actionFavorite = "Fav",
    actionUnfavorite = "Unfav",
    actionClearTags = "Clear",
    actionDelete = "Delete",
    actionEditImage = "Edit",
    videoBadge = "Video",
    guideTitle = "Quick Guide",
    guideStep1 = "Source",
    guideStep2 = "Models",
    guideStep3 = "Sort",
    guideStep4 = "Agent",
    guidePrev = "Back",
    guideLater = "Later",
    guideNext = "Next",
    guideStart = "Start",
    guideSubtitleFmt = { ready -> "$ready/3 core setups ready · Swipe or tap to switch" }
)

val LocalAppStrings = staticCompositionLocalOf { ZhAppStrings }

fun AppStrings.t(zh: String, en: String): String = if (isEnglish) en else zh

@androidx.compose.runtime.Composable
fun tr(zh: String, en: String): String = if (LocalAppStrings.current.isEnglish) en else zh
