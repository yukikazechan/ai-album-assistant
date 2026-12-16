package com.example.albumassistant.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.data.service.CloudGuardAction
import com.example.albumassistant.data.service.CloudGuardScanProgress
import com.example.albumassistant.data.service.CloudGuardScanSummary
import com.example.albumassistant.data.service.LocalCloudGuardConfig
import com.example.albumassistant.data.service.LocalCloudGuardService
import com.example.albumassistant.data.service.LocalOnnxClassifierService
import com.example.albumassistant.data.service.OnnxDownloadProgress
import com.example.albumassistant.data.service.OnnxModelPackage
import kotlin.math.roundToInt

/**
 * 本地 ONNX 防上云防火墙弹窗：
 * - 在线模型识别前由本地 ONNX 拦截「重要文件（身份证/银行卡/合同/病历/财务/密码）」与「隐私敏感图」；
 * - 命中后自动转入「隐私相册」或「独立隔离相册」，严格阻断上传至在线云端模型；
 * - 支持一键本地离线全相册分拣。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LocalCloudGuardBottomSheet(
    config: LocalCloudGuardConfig,
    effectiveProtectedPath: String,
    installedOnnxPackages: List<OnnxModelPackage>,
    downloadProgress: OnnxDownloadProgress?,
    scanProgress: CloudGuardScanProgress,
    lastScanSummary: CloudGuardScanSummary?,
    onDismiss: () -> Unit,
    onUpdateConfig: ((LocalCloudGuardConfig) -> LocalCloudGuardConfig) -> Unit,
    onDownloadSiglip2: () -> Unit,
    onDownloadFastNsfw: () -> Unit,
    onPauseDownload: () -> Unit,
    onRunLocalSortNow: () -> Unit,
    onCancelLocalSort: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hasSiglip2 = remember(installedOnnxPackages) { installedOnnxPackages.any { it.isSiglip2 } }
    val hasFastNsfw = remember(installedOnnxPackages) { installedOnnxPackages.any { it.isNsfwFast } }
    val hasAnyNsfwModel = remember(installedOnnxPackages) { installedOnnxPackages.isNotEmpty() }

    var albumPathDraft by remember(config.protectedAlbumPath) {
        mutableStateOf(config.protectedAlbumPath.ifBlank { effectiveProtectedPath })
    }
    var customKeywordsDraft by remember(config.customDocKeywords) {
        mutableStateOf(config.safeCustomDocKeywords.joinToString("、"))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "本地防上云防火墙（重要文件与隐私分流）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "在发往任何在线云端模型前，先由本地 ONNX 拦截并分流，绝不上传私密与证件照片",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. 总开关
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (config.enabled) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    0.8.dp,
                    if (config.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "在线识别前自动启用本地拦截",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "开启后，云端大模型、决策模型与决策工坊都会先走本地 ONNX 预筛并自动跳过隔离相册",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = config.enabled,
                        onCheckedChange = { checked -> onUpdateConfig { it.copy(enabled = checked) } }
                    )
                }
            }

            // 2. 本地 ONNX 引擎就绪态与一键下载
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "本地 ONNX 识别引擎状态",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    ModelStatusRow(
                        title = "重要文件零样本（SigLIP 2）",
                        ready = hasSiglip2,
                        readyText = "已就绪（识别身份证/银行卡/合同/病历/票据/自定义词）",
                        missingText = "未安装（仅靠文件名/已有标签兜底，建议安装 ~365MB）",
                        isDownloading = downloadProgress?.presetId == LocalOnnxClassifierService.PRESET_ID_SIGLIP2_BASE_224,
                        downloadProgress = downloadProgress,
                        onDownload = onDownloadSiglip2,
                        onPause = onPauseDownload
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                    ModelStatusRow(
                        title = "隐私敏感首筛（Falconsai NSFW）",
                        ready = hasFastNsfw || hasAnyNsfwModel,
                        readyText = if (hasFastNsfw) "专职 ViT-224 已就绪（40~80ms/张）" else "复用已有 ONNX 模型（推荐装 ~83MB 专职版）",
                        missingText = "未安装（建议下载 ~83MB 极速 NSFW 首筛模型）",
                        isDownloading = downloadProgress?.presetId == LocalOnnxClassifierService.PRESET_ID_NSFW_FAST,
                        downloadProgress = downloadProgress,
                        onDownload = onDownloadFastNsfw,
                        onPause = onPauseDownload,
                        showDownloadWhenReady = !hasFastNsfw
                    )
                }
            }

            // 3. 重要文件 / 证件敏感资料分流策略
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderSpecial,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "拦截重要文件与证件资料",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "身份证、护照、银行卡、合同公章、医疗病历、账单发票、密码助记词",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.detectImportantDocs,
                            onCheckedChange = { checked -> onUpdateConfig { it.copy(detectImportantDocs = checked) } }
                        )
                    }

                    if (config.detectImportantDocs) {
                        Text(
                            text = "命中重要文件后的去向",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ActionChoiceRow(
                            selected = config.safeDocAction,
                            onSelect = { act -> onUpdateConfig { it.copy(importantDocAction = act.key) } }
                        )

                        Text(
                            text = "识别敏感度（当前阈值 ${(config.docSensitivity * 100).roundToInt()}%）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "保守防误伤" to 0.32f,
                                "均衡推荐" to 0.24f,
                                "严格防漏" to 0.18f
                            ).forEach { (label, value) ->
                                val active = kotlin.math.abs(config.docSensitivity - value) < 0.03f
                                GuardChip(
                                    label = label,
                                    selected = active,
                                    onClick = { onUpdateConfig { it.copy(docSensitivity = value) } }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = customKeywordsDraft,
                            onValueChange = { text ->
                                customKeywordsDraft = text
                                val parsed = text.split(",", "，", "、", "\n")
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .distinct()
                                onUpdateConfig { it.copy(customDocKeywords = parsed) }
                            },
                            label = { Text("自定义重要文件词（逗号或顿号分隔）") },
                            placeholder = { Text("如：营业执照、车牌、体检报告、保密合同") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 4. 隐私 / 敏感图片分流策略
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "拦截隐私 / 敏感图片（NSFW）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "本地首筛超阈值即刻拦截，避免上传至云端触发审核或隐私泄露",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.detectPrivacyNsfw,
                            onCheckedChange = { checked -> onUpdateConfig { it.copy(detectPrivacyNsfw = checked) } }
                        )
                    }

                    if (config.detectPrivacyNsfw) {
                        Text(
                            text = "命中隐私图片后的去向",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ActionChoiceRow(
                            selected = config.safeNsfwAction,
                            onSelect = { act -> onUpdateConfig { it.copy(privacyNsfwAction = act.key) } }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "拦截阈值",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${(config.nsfwThreshold * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = config.nsfwThreshold,
                            onValueChange = { v -> onUpdateConfig { it.copy(nsfwThreshold = v.coerceIn(0.30f, 0.92f)) } },
                            valueRange = 0.30f..0.92f
                        )
                    }
                }
            }

            // 5. 独立隔离相册路径设置
            if (config.safeDocAction == CloudGuardAction.MOVE_TO_ALBUM || config.safeNsfwAction == CloudGuardAction.MOVE_TO_ALBUM) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "独立隔离相册目录",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = {
                                    val def = LocalCloudGuardService.defaultProtectedAlbumDirPath()
                                    albumPathDraft = def
                                    onUpdateConfig { it.copy(protectedAlbumPath = "") }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("恢复默认", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        OutlinedTextField(
                            value = albumPathDraft,
                            onValueChange = { path ->
                                albumPathDraft = path
                                onUpdateConfig { it.copy(protectedAlbumPath = path.trim()) }
                            },
                            singleLine = true,
                            label = { Text("目标目录（内部分「重要文件 / 隐私图片」子目录）") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 6. 一键本地离线分拣全相册（全程不上云）
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.40f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "一键离线分拣现有相册（0 云端上传）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "立即用本地 ONNX 扫描全机相册，提前把重要文件与隐私图片分到隐私相册或独立隔离相册，之后再跑云端识别更安心。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (scanProgress.isRunning) {
                        val frac = if (scanProgress.total > 0) {
                            (scanProgress.processed.toFloat() / scanProgress.total.toFloat()).coerceIn(0f, 1f)
                        } else null
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${scanProgress.stageText}（重要 ${scanProgress.matchedDocs} / 隐私 ${scanProgress.matchedNsfw}）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = onCancelLocalSort,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("停止", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (frac != null) {
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    } else {
                        Button(
                            onClick = onRunLocalSortNow,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("立即本地分拣重要文件与隐私图")
                        }
                    }

                    lastScanSummary?.let { summary ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "上次分拣完成：共扫描 ${summary.scannedCount} 张",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "重要文件 ${summary.importantDocCount} 张 | 隐私图 ${summary.privacyNsfwCount} 张 | 隐私相册 +${summary.movedToVaultCount} | 隔离相册 +${summary.movedToAlbumCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "使用引擎：${summary.usedModelsSummary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                summary.warningMessage?.let { w ->
                                    Text(
                                        text = w,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary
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

@Composable
private fun ModelStatusRow(
    title: String,
    ready: Boolean,
    readyText: String,
    missingText: String,
    isDownloading: Boolean,
    downloadProgress: OnnxDownloadProgress?,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    showDownloadWhenReady: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (ready) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null,
                tint = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(16.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (ready) readyText else missingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isDownloading) {
                OutlinedButton(
                    onClick = onPause,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.Pause, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("暂停", style = MaterialTheme.typography.labelSmall)
                }
            } else if (!ready || showDownloadWhenReady) {
                FilledTonalButton(
                    onClick = onDownload,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("下载", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (isDownloading && downloadProgress != null) {
            Text(
                text = "${downloadProgress.stageText} (${downloadProgress.sizeSummary})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val frac = downloadProgress.fraction
            if (frac != null) {
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionChoiceRow(
    selected: CloudGuardAction,
    onSelect: (CloudGuardAction) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        GuardChip(
            label = "移入隐私相册",
            selected = selected == CloudGuardAction.PRIVACY_VAULT,
            onClick = { onSelect(CloudGuardAction.PRIVACY_VAULT) }
        )
        GuardChip(
            label = "单独转入其他相册",
            selected = selected == CloudGuardAction.MOVE_TO_ALBUM,
            onClick = { onSelect(CloudGuardAction.MOVE_TO_ALBUM) }
        )
        GuardChip(
            label = "仅拦截不上云",
            selected = selected == CloudGuardAction.SKIP_ONLY,
            onClick = { onSelect(CloudGuardAction.SKIP_ONLY) }
        )
    }
}

@Composable
private fun GuardChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            0.8.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
        )
    }
}
