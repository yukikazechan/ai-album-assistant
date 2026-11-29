package com.example.albumassistant.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val LocalIsDarkCanvas = staticCompositionLocalOf { false }

/**
 * 主题明暗解析器：支持「白底浅色 / 黑底深色 / 跟随系统 / 跟随时间（19:00-07:00 深色）」
 */
object ThemeModeHelper {
    const val MODE_WHITE = "white"
    const val MODE_BLACK = "black"
    const val MODE_SYSTEM = "system"
    const val MODE_SCHEDULE = "schedule"

    fun normalizeMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
        MODE_BLACK -> MODE_BLACK
        MODE_SYSTEM -> MODE_SYSTEM
        MODE_SCHEDULE -> MODE_SCHEDULE
        else -> MODE_WHITE
    }

    fun resolveIsDark(
        mode: String?,
        isSystemDark: Boolean,
        hourOfDay: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    ): Boolean {
        return when (normalizeMode(mode)) {
            MODE_BLACK -> true
            MODE_SYSTEM -> isSystemDark
            MODE_SCHEDULE -> hourOfDay >= 19 || hourOfDay < 7
            else -> false
        }
    }

    fun modeDisplayName(mode: String?, isEnglish: Boolean = false): String = when (normalizeMode(mode)) {
        MODE_BLACK -> if (isEnglish) "Dark" else "黑底深色"
        MODE_SYSTEM -> if (isEnglish) "Follow System" else "跟随系统"
        MODE_SCHEDULE -> if (isEnglish) "Auto Schedule" else "跟随时间"
        else -> if (isEnglish) "Light" else "白底浅色"
    }
}

/**
 * 可选主题强调色体系：
 * - 默认「清透浅蓝 (sky)」还原柔和通透的冰蓝视觉，同时支持多款精选色板与 Android 12+ 动态壁纸取色
 */
enum class AppThemePalette(
    val key: String,
    val label: String,
    val swatchPrimary: Color,
    val swatchContainer: Color
) {
    SKY("sky", "清透浅蓝", Color(0xFF4A90F5), Color(0xFFDCEBFF)),
    COBALT("cobalt", "深邃钴蓝", Color(0xFF2563EB), Color(0xFFDBEAFE)),
    VIOLET("violet", "星雾紫", Color(0xFF6D5DF6), Color(0xFFE9E5FF)),
    EMERALD("emerald", "森系青翠", Color(0xFF0F766E), Color(0xFFCCFBF1)),
    SAKURA("sakura", "樱花粉雾", Color(0xFFDB4C77), Color(0xFFFFE4ED)),
    AMBER("amber", "暖阳琥珀", Color(0xFFC86D1F), Color(0xFFFFEDD5)),
    SLATE("slate", "极简石墨", Color(0xFF475569), Color(0xFFE2E8F0)),
    DYNAMIC("dynamic", "跟随壁纸", Color(0xFF5B8DEF), Color(0xFFE3ECFA));

    companion object {
        fun fromKey(key: String?): AppThemePalette =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: SKY
    }
}

private fun buildLightScheme(
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    tertiary: Color,
    tertiaryContainer: Color,
    onTertiaryContainer: Color,
    inversePrimary: Color
): ColorScheme = lightColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    secondary = secondary,
    onSecondary = Color.White,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    onTertiary = Color.White,
    tertiaryContainer = tertiaryContainer,
    onTertiaryContainer = onTertiaryContainer,
    error = Red40,
    onError = Color.White,
    errorContainer = Red90,
    onErrorContainer = Red10,
    background = SurfaceLight,
    onBackground = Grey10,
    surface = SurfaceLight,
    onSurface = Grey10,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = Grey40,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = Color(0xFFE6EDF6),
    surfaceContainerHighest = Color(0xFFDCE5F1),
    outline = Grey60,
    outlineVariant = Grey80,
    inverseSurface = Grey20,
    inverseOnSurface = Grey95,
    inversePrimary = inversePrimary
)

private fun buildDarkScheme(
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    tertiary: Color,
    tertiaryContainer: Color,
    onTertiaryContainer: Color,
    inversePrimary: Color
): ColorScheme = darkColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    secondary = secondary,
    onSecondary = Color(0xFF101624),
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    onTertiary = Color(0xFF04261E),
    tertiaryContainer = tertiaryContainer,
    onTertiaryContainer = onTertiaryContainer,
    error = Red80,
    onError = Red10,
    errorContainer = Red30,
    onErrorContainer = Red90,
    background = SurfaceDark,
    onBackground = Grey90,
    surface = SurfaceDark,
    onSurface = Grey90,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = Grey60,
    surfaceContainerLowest = Color(0xFF07090D),
    surfaceContainerLow = Color(0xFF121620),
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = Color(0xFF202736),
    surfaceContainerHighest = Color(0xFF2A3346),
    outline = Grey40,
    outlineVariant = Color(0xFF263042),
    inverseSurface = Grey90,
    inverseOnSurface = Grey20,
    inversePrimary = inversePrimary
)

// 1. 清透浅蓝 (Sky Blue) — 通透柔和的冰川浅蓝（回归清新浅蓝胶囊质感）
private val SkyLightColorScheme = buildLightScheme(
    primary = Color(0xFF3A82F6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDEAFF),
    onPrimaryContainer = Color(0xFF0F2B5B),
    secondary = Color(0xFF5674A8),
    secondaryContainer = Color(0xFFE6EEFA),
    onSecondaryContainer = Color(0xFF192E4F),
    tertiary = Color(0xFF0F766E),
    tertiaryContainer = Color(0xFFCCFBF1),
    onTertiaryContainer = Color(0xFF04261E),
    inversePrimary = Color(0xFF93C5FD)
)

private val SkyDarkColorScheme = buildDarkScheme(
    primary = Color(0xFF8CC4FF),
    onPrimary = Color(0xFF08224A),
    primaryContainer = Color(0xFF193C73),
    onPrimaryContainer = Color(0xFFDCEBFF),
    secondary = Color(0xFFA6C0EB),
    secondaryContainer = Color(0xFF223352),
    onSecondaryContainer = Color(0xFFE0EBFF),
    tertiary = Teal80,
    tertiaryContainer = Teal30,
    onTertiaryContainer = Teal90,
    inversePrimary = Color(0xFF3A82F6)
)

// 2. 深邃钴蓝 (Cobalt Blue)
private val CobaltLightColorScheme = buildLightScheme(
    primary = Blue40,
    onPrimary = Color.White,
    primaryContainer = Blue90,
    onPrimaryContainer = Blue10,
    secondary = Violet40,
    secondaryContainer = Violet90,
    onSecondaryContainer = Violet10,
    tertiary = Teal40,
    tertiaryContainer = Teal90,
    onTertiaryContainer = Teal10,
    inversePrimary = Blue80
)

private val CobaltDarkColorScheme = buildDarkScheme(
    primary = Blue80,
    onPrimary = Blue10,
    primaryContainer = Blue30,
    onPrimaryContainer = Blue90,
    secondary = Violet80,
    secondaryContainer = Violet30,
    onSecondaryContainer = Violet90,
    tertiary = Teal80,
    tertiaryContainer = Teal30,
    onTertiaryContainer = Teal90,
    inversePrimary = Blue40
)

// 3. 星雾紫罗兰 (Violet)
private val VioletLightColorScheme = buildLightScheme(
    primary = Color(0xFF6D5DF6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEBE7FF),
    onPrimaryContainer = Color(0xFF221666),
    secondary = Color(0xFF7B6AA6),
    secondaryContainer = Color(0xFFF0EBF9),
    onSecondaryContainer = Color(0xFF281D46),
    tertiary = Color(0xFF0E7A71),
    tertiaryContainer = Color(0xFFD1F7F1),
    onTertiaryContainer = Color(0xFF062C27),
    inversePrimary = Color(0xFFC4BBFF)
)

private val VioletDarkColorScheme = buildDarkScheme(
    primary = Color(0xFFC4BBFF),
    onPrimary = Color(0xFF221666),
    primaryContainer = Color(0xFF3B2F8F),
    onPrimaryContainer = Color(0xFFEBE7FF),
    secondary = Color(0xFFC7B8EA),
    secondaryContainer = Color(0xFF352B52),
    onSecondaryContainer = Color(0xFFEDE8FA),
    tertiary = Teal80,
    tertiaryContainer = Teal30,
    onTertiaryContainer = Teal90,
    inversePrimary = Color(0xFF6D5DF6)
)

// 4. 森系青翠 (Emerald)
private val EmeraldLightColorScheme = buildLightScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2F5EE),
    onPrimaryContainer = Color(0xFF052E2B),
    secondary = Color(0xFF3F7A70),
    secondaryContainer = Color(0xFFE0F2EE),
    onSecondaryContainer = Color(0xFF10312B),
    tertiary = Color(0xFF2563EB),
    tertiaryContainer = Color(0xFFDBEAFE),
    onTertiaryContainer = Color(0xFF0A1E44),
    inversePrimary = Color(0xFF5EEAD4)
)

private val EmeraldDarkColorScheme = buildDarkScheme(
    primary = Color(0xFF6EE7D4),
    onPrimary = Color(0xFF052E2B),
    primaryContainer = Color(0xFF11524B),
    onPrimaryContainer = Color(0xFFD2F5EE),
    secondary = Color(0xFF9AD3C8),
    secondaryContainer = Color(0xFF1D403A),
    onSecondaryContainer = Color(0xFFDCF2ED),
    tertiary = Blue80,
    tertiaryContainer = Blue30,
    onTertiaryContainer = Blue90,
    inversePrimary = Color(0xFF0F766E)
)

// 5. 樱花粉雾 (Sakura Pink)
private val SakuraLightColorScheme = buildLightScheme(
    primary = Color(0xFFDB4C77),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE4ED),
    onPrimaryContainer = Color(0xFF4F0E25),
    secondary = Color(0xFF9E5A74),
    secondaryContainer = Color(0xFFFCEAF0),
    onSecondaryContainer = Color(0xFF3C1625),
    tertiary = Color(0xFF0F766E),
    tertiaryContainer = Color(0xFFCCFBF1),
    onTertiaryContainer = Color(0xFF04261E),
    inversePrimary = Color(0xFFFFB1C8)
)

private val SakuraDarkColorScheme = buildDarkScheme(
    primary = Color(0xFFFFB1C8),
    onPrimary = Color(0xFF4F0E25),
    primaryContainer = Color(0xFF7B2142),
    onPrimaryContainer = Color(0xFFFFE4ED),
    secondary = Color(0xFFE4B4C6),
    secondaryContainer = Color(0xFF4D2434),
    onSecondaryContainer = Color(0xFFFCEAF0),
    tertiary = Teal80,
    tertiaryContainer = Teal30,
    onTertiaryContainer = Teal90,
    inversePrimary = Color(0xFFDB4C77)
)

// 6. 暖阳琥珀 (Warm Amber)
private val AmberLightColorScheme = buildLightScheme(
    primary = Color(0xFFC86D1F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFEDD6),
    onPrimaryContainer = Color(0xFF421F03),
    secondary = Color(0xFF94653F),
    secondaryContainer = Color(0xFFFAEEE2),
    onSecondaryContainer = Color(0xFF361F0E),
    tertiary = Color(0xFF0F766E),
    tertiaryContainer = Color(0xFFCCFBF1),
    onTertiaryContainer = Color(0xFF04261E),
    inversePrimary = Color(0xFFFFBE82)
)

private val AmberDarkColorScheme = buildDarkScheme(
    primary = Color(0xFFFFBE82),
    onPrimary = Color(0xFF421F03),
    primaryContainer = Color(0xFF6B360B),
    onPrimaryContainer = Color(0xFFFFEDD6),
    secondary = Color(0xFFE0BA9B),
    secondaryContainer = Color(0xFF4A311D),
    onSecondaryContainer = Color(0xFFFAEEE2),
    tertiary = Teal80,
    tertiaryContainer = Teal30,
    onTertiaryContainer = Teal90,
    inversePrimary = Color(0xFFC86D1F)
)

// 7. 极简石墨 (Monochrome Studio Slate)
private val SlateLightColorScheme = buildLightScheme(
    primary = Color(0xFF334155),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2E8F0),
    onPrimaryContainer = Color(0xFF0F172A),
    secondary = Color(0xFF64748B),
    secondaryContainer = Color(0xFFEDF2F7),
    onSecondaryContainer = Color(0xFF1E293B),
    tertiary = Color(0xFF0F766E),
    tertiaryContainer = Color(0xFFCCFBF1),
    onTertiaryContainer = Color(0xFF04261E),
    inversePrimary = Color(0xFFCBD5E1)
)

private val SlateDarkColorScheme = buildDarkScheme(
    primary = Color(0xFFCBD5E1),
    onPrimary = Color(0xFF0F172A),
    primaryContainer = Color(0xFF334155),
    onPrimaryContainer = Color(0xFFF1F5F9),
    secondary = Color(0xFF94A3B8),
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = Teal80,
    tertiaryContainer = Teal30,
    onTertiaryContainer = Teal90,
    inversePrimary = Color(0xFF475569)
)

/**
 * AI Album Assistant 主题
 *
 * @param darkTheme 是否使用深色主题
 * @param themePaletteKey 主题配色键（sky / cobalt / violet / emerald / sakura / amber / dynamic）
 * @param dynamicColor 兼容旧参数，当 palette 为 dynamic 时启用 Android 12+ 动态取色
 */
@Composable
fun AIAlbumAssistantTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themePaletteKey: String = AppThemePalette.SKY.key,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = AppThemePalette.fromKey(themePaletteKey)
    val useDynamic = (palette == AppThemePalette.DYNAMIC || dynamicColor) &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val colorScheme = when {
        useDynamic -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        }
        darkTheme -> when (palette) {
            AppThemePalette.SKY, AppThemePalette.DYNAMIC -> SkyDarkColorScheme
            AppThemePalette.COBALT -> CobaltDarkColorScheme
            AppThemePalette.VIOLET -> VioletDarkColorScheme
            AppThemePalette.EMERALD -> EmeraldDarkColorScheme
            AppThemePalette.SAKURA -> SakuraDarkColorScheme
            AppThemePalette.AMBER -> AmberDarkColorScheme
            AppThemePalette.SLATE -> SlateDarkColorScheme
        }
        else -> when (palette) {
            AppThemePalette.SKY, AppThemePalette.DYNAMIC -> SkyLightColorScheme
            AppThemePalette.COBALT -> CobaltLightColorScheme
            AppThemePalette.VIOLET -> VioletLightColorScheme
            AppThemePalette.EMERALD -> EmeraldLightColorScheme
            AppThemePalette.SAKURA -> SakuraLightColorScheme
            AppThemePalette.AMBER -> AmberLightColorScheme
            AppThemePalette.SLATE -> SlateLightColorScheme
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colorScheme.background.toArgb()))
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = Shapes,
        content = content
    )
}
