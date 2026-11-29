package com.example.albumassistant.ui.screens.settings

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.ui.i18n.AppLanguage
import com.example.albumassistant.ui.i18n.LocalAppStrings
import com.example.albumassistant.ui.theme.AppThemePalette
import com.example.albumassistant.ui.theme.ThemeModeHelper

/**
 * 主题明暗（浅色/深色/跟随系统/跟随时间）+ 多样主题配色 + 多语言切换选择器
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeAppearanceSelector(
    viewerBackground: String,
    selectedPaletteKey: String,
    selectedLanguage: String = AppLanguage.SYSTEM,
    onSelectBackground: (String) -> Unit,
    onSelectPalette: (String) -> Unit,
    onSelectLanguage: (String) -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val normalizedMode = ThemeModeHelper.normalizeMode(viewerBackground)
    val normalizedLang = AppLanguage.normalize(selectedLanguage)
    val activePalette = AppThemePalette.fromKey(selectedPaletteKey)
    val availablePalettes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        AppThemePalette.entries
    } else {
        AppThemePalette.entries.filter { it != AppThemePalette.DYNAMIC }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 明暗主题模式（4 档 2×2 卡片胶囊：浅色 / 深色 / 跟随系统 / 跟随时间）
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.themeModeTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = ThemeModeHelper.modeDisplayName(normalizedMode, strings.isEnglish),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ThemeModePill(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.LightMode,
                            label = strings.themeLight,
                            selected = normalizedMode == ThemeModeHelper.MODE_WHITE,
                            onClick = { onSelectBackground(ThemeModeHelper.MODE_WHITE) }
                        )
                        ThemeModePill(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.DarkMode,
                            label = strings.themeDark,
                            selected = normalizedMode == ThemeModeHelper.MODE_BLACK,
                            onClick = { onSelectBackground(ThemeModeHelper.MODE_BLACK) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ThemeModePill(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.BrightnessAuto,
                            label = strings.themeSystem,
                            selected = normalizedMode == ThemeModeHelper.MODE_SYSTEM,
                            onClick = { onSelectBackground(ThemeModeHelper.MODE_SYSTEM) }
                        )
                        ThemeModePill(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.Schedule,
                            label = strings.themeSchedule,
                            selected = normalizedMode == ThemeModeHelper.MODE_SCHEDULE,
                            onClick = { onSelectBackground(ThemeModeHelper.MODE_SCHEDULE) }
                        )
                    }
                }
            }
            if (normalizedMode == ThemeModeHelper.MODE_SCHEDULE) {
                Text(
                    text = strings.themeScheduleHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
        }

        // 2. 界面语言选择（跟随系统 / 简体中文 / English）
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = strings.languageTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = when (normalizedLang) {
                        AppLanguage.ZH -> strings.languageZh
                        AppLanguage.EN -> strings.languageEn
                        else -> strings.languageSystem
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        AppLanguage.SYSTEM to strings.languageSystem,
                        AppLanguage.ZH to strings.languageZh,
                        AppLanguage.EN to strings.languageEn
                    ).forEach { (key, label) ->
                        val active = normalizedLang == key
                        Surface(
                            onClick = { onSelectLanguage(key) },
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
                            border = if (active) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)) else null,
                            shadowElevation = if (active) 1.dp else 0.dp
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. 多样主题色板圆点选择（点选即刻全局生效）
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.themePaletteTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = activePalette.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // 严格 4 列等宽居中网格，杜绝不同屏幕宽度下的整体左偏留白
            val rows = availablePalettes.chunked(4)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        rowItems.forEach { palette ->
                            val selected = palette == activePalette
                            ThemeColorSwatchItem(
                                modifier = Modifier.weight(1f),
                                palette = palette,
                                selected = selected,
                                onClick = { onSelectPalette(palette.key) }
                            )
                        }
                        repeat(4 - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeModePill(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)) else null,
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ThemeColorSwatchItem(
    modifier: Modifier = Modifier,
    palette: AppThemePalette,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp)
    ) {
        val swatchBrush = if (palette == AppThemePalette.DYNAMIC) {
            Brush.sweepGradient(
                listOf(
                    Color(0xFF4A90F5),
                    Color(0xFF8B5CF6),
                    Color(0xFFEC4899),
                    Color(0xFFF59E0B),
                    Color(0xFF10B981),
                    Color(0xFF4A90F5)
                )
            )
        } else {
            Brush.linearGradient(
                listOf(palette.swatchContainer, palette.swatchPrimary)
            )
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .then(
                    if (selected) {
                        Modifier.border(2.2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    } else {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), CircleShape)
                    }
                )
                .padding(3.dp)
                .clip(CircleShape)
                .background(swatchBrush),
            contentAlignment = Alignment.Center
        ) {
            when {
                selected -> {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "已选中",
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                palette == AppThemePalette.DYNAMIC -> {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = palette.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
