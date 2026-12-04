package com.example.albumassistant.ui.screens.settings

import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.albumassistant.data.service.AlistAutoSyncService
import com.example.albumassistant.data.service.AlistSyncConfig
import com.example.albumassistant.data.service.AlistSyncRuntimeState
import com.example.albumassistant.data.service.LocalAlbumSyncFolder
import com.example.albumassistant.data.service.SyncFolderCheckState
import com.example.albumassistant.data.service.SyncFolderTreeHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置页中的「AList 自动云同步备份」入口与空间占用概览卡片（紧邻照片来源）。
 */
@Composable
fun AlistAutoSyncCard(
    alistConfigured: Boolean,
    config: AlistSyncConfig,
    runtimeState: AlistSyncRuntimeState,
    isEnglish: Boolean,
    onOpenConfigSheet: () -> Unit,
    onSyncNow: () -> Unit,
    onStopSync: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val deviceBackupRoot = remember(config.remoteRootPath, config.deviceFolderName) {
        AlistAutoSyncService.buildDeviceBackupRoot(config.remoteRootPath, config.deviceFolderName)
    }
    val syncedBytesText = remember(runtimeState.syncedBytes) {
        AlistAutoSyncService.formatStorageBytes(runtimeState.syncedBytes)
    }
    val pendingBytesText = remember(runtimeState.pendingBytes) {
        AlistAutoSyncService.formatStorageBytes(runtimeState.pendingBytes)
    }
    val remoteBytesText = remember(runtimeState.remoteMeasuredBytes) {
        runtimeState.remoteMeasuredBytes?.let { AlistAutoSyncService.formatStorageBytes(it) }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenConfigSheet() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (config.enabled) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (config.enabled) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (runtimeState.isSyncing) Icons.Default.CloudSync else Icons.Default.CloudUpload,
                            contentDescription = null,
                            tint = if (config.enabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isEnglish) "AList Cloud Sync" else "AList 自动云同步",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = when {
                                runtimeState.isSyncing -> MaterialTheme.colorScheme.primaryContainer
                                config.enabled -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerHighest
                            }
                        ) {
                            Text(
                                text = when {
                                    !alistConfigured -> if (isEnglish) "Source Off" else "来源未启"
                                    runtimeState.isSyncing -> if (isEnglish) "Syncing" else "同步中"
                                    config.enabled -> if (isEnglish) "Auto" else "已开启"
                                    else -> if (isEnglish) "Off" else "未开启"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    runtimeState.isSyncing -> MaterialTheme.colorScheme.onPrimaryContainer
                                    config.enabled -> MaterialTheme.colorScheme.onSecondaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = if (isEnglish) {
                            "Target: $deviceBackupRoot"
                        } else {
                            "路径：$deviceBackupRoot"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = alistConfigured && config.enabled,
                    enabled = alistConfigured,
                    onCheckedChange = onToggleEnabled
                )
            }

            // 手机同步量 & 云端占用摘要条
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SyncCompactMetric(
                        label = if (isEnglish) "Synced" else "本机已同步",
                        value = "${runtimeState.syncedCount} 项 · $syncedBytesText",
                        modifier = Modifier.weight(1f)
                    )
                    SyncCompactMetric(
                        label = if (isEnglish) "Pending" else "待同步",
                        value = "${runtimeState.pendingCount} 项 · $pendingBytesText",
                        modifier = Modifier.weight(1f)
                    )
                    if (remoteBytesText != null && runtimeState.remoteMeasuredCount != null) {
                        SyncCompactMetric(
                            label = if (isEnglish) "Cloud Used" else "云端占用",
                            value = "${runtimeState.remoteMeasuredCount} 项 · $remoteBytesText",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (runtimeState.isSyncing && runtimeState.totalInRun > 0) {
                val progress = runtimeState.overallRunFraction()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Text(
                        text = formatActiveFileProgressLine(runtimeState, isEnglish),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else if (runtimeState.lastStatusText.isNotBlank()) {
                Text(
                    text = runtimeState.lastStatusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onOpenConfigSheet,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isEnglish) "Paths & Usage" else "路径与占用详情",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (runtimeState.isSyncing) {
                    Button(
                        onClick = onStopSync,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isEnglish) "Stop" else "暂停")
                    }
                } else {
                    Button(
                        onClick = onSyncNow,
                        enabled = alistConfigured,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isEnglish) "Sync Now" else "立即同步")
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncCompactMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 完整的「AList 云相册自动同步」配置与占用统计底部弹窗。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AlistAutoSyncBottomSheet(
    alistConfigured: Boolean,
    alistServerUrl: String,
    config: AlistSyncConfig,
    runtimeState: AlistSyncRuntimeState,
    localFolders: List<LocalAlbumSyncFolder>,
    remoteMounts: List<String>,
    isLoadingMetadata: Boolean,
    isEnglish: Boolean,
    onDismiss: () -> Unit,
    onRefreshMetadata: () -> Unit,
    onUpdateConfig: ((AlistSyncConfig) -> AlistSyncConfig) -> Unit,
    onSyncNow: () -> Unit,
    onStopSync: () -> Unit,
    onRetryFailed: () -> Unit = {},
    onMeasureRemoteUsage: () -> Unit,
    onSyncBackFromCloud: (downloadMissingMedia: Boolean) -> Unit,
    onClearLedger: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var remoteRootInput by remember(config.remoteRootPath) { mutableStateOf(config.remoteRootPath) }
    var deviceNameInput by remember(config.deviceFolderName) { mutableStateOf(config.deviceFolderName) }
    var showClearLedgerConfirm by remember { mutableStateOf(false) }
    var showFolderPickerDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefreshMetadata()
    }

    val previewSamplePath = remember(
        remoteRootInput,
        deviceNameInput,
        config.preserveAlbumStructure
    ) {
        val (dir, name) = AlistAutoSyncService.buildRemoteTargetPath(
            remoteRootPath = remoteRootInput,
            deviceFolderName = deviceNameInput,
            localPath = "/storage/emulated/0/DCIM/Camera/IMG_20261130.jpg",
            preserveAlbumStructure = config.preserveAlbumStructure,
            modifiedMs = System.currentTimeMillis()
        )
        "$dir/$name".replace(Regex("/{2,}"), "/")
    }

    val scopeSyncedRatio = remember(runtimeState.localScopeTotalCount, runtimeState.pendingCount) {
        val total = runtimeState.localScopeTotalCount
        if (total <= 0) 0f else ((total - runtimeState.pendingCount).coerceAtLeast(0).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 标题栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEnglish) "AList Cloud Album Sync" else "AList 本机自动云同步",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (alistConfigured) {
                            alistServerUrl
                        } else {
                            if (isEnglish) "Enable AList in Photo Source and sign in first" else "请先在「照片来源」开启 AList 网盘并配置服务"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (alistConfigured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onRefreshMetadata, enabled = !isLoadingMetadata) {
                    if (isLoadingMetadata) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                }
            }

            // 1. 手机同步量 & 云端空间占用仪表盘卡片
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhoneAndroid,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isEnglish) {
                                "Phone Sync Volume & Cloud Occupancy (${config.deviceFolderName})"
                            } else {
                                "本机同步量与云端占用 (${config.deviceFolderName})"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DashboardMetricTile(
                            title = if (isEnglish) "Synced" else "本机已同步",
                            primary = AlistAutoSyncService.formatStorageBytes(runtimeState.syncedBytes),
                            secondary = "${runtimeState.syncedCount} 项",
                            modifier = Modifier.weight(1f)
                        )
                        DashboardMetricTile(
                            title = if (isEnglish) "Pending" else "待同步增量",
                            primary = AlistAutoSyncService.formatStorageBytes(runtimeState.pendingBytes),
                            secondary = "${runtimeState.pendingCount} 项",
                            modifier = Modifier.weight(1f)
                        )
                        DashboardMetricTile(
                            title = if (isEnglish) "Cloud Used" else "云端实测占用",
                            primary = runtimeState.remoteMeasuredBytes?.let {
                                AlistAutoSyncService.formatStorageBytes(it)
                            } ?: if (runtimeState.isMeasuringRemote) "测算中..." else "未测算",
                            secondary = runtimeState.remoteMeasuredCount?.let { "$it 项" } ?: "点击下方测算",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // 范围完成度与单文件实时字节进度条
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val barProgress = if (runtimeState.isSyncing && runtimeState.totalInRun > 0) {
                            runtimeState.overallRunFraction()
                        } else {
                            scopeSyncedRatio
                        }
                        LinearProgressIndicator(
                            progress = { barProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (runtimeState.isSyncing) {
                                    val prefix = when {
                                        runtimeState.currentFileStage == "server_transfer" ->
                                            if (isEnglish) "Server saving" else "云端转存中"
                                        runtimeState.syncDirection == "download" ->
                                            if (isEnglish) "Pulling" else "正在拉回"
                                        else ->
                                            if (isEnglish) "Uploading" else "正在上传"
                                    }
                                    val currentOrd = if (runtimeState.totalInRun > 0) {
                                        (runtimeState.completedInRun + 1).coerceAtMost(runtimeState.totalInRun)
                                    } else runtimeState.completedInRun
                                    "$prefix $currentOrd/${runtimeState.totalInRun}：${runtimeState.currentFileName}"
                                } else {
                                    "当前范围总计 ${runtimeState.localScopeTotalCount} 项 (${AlistAutoSyncService.formatStorageBytes(runtimeState.localScopeTotalBytes)})"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${(barProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (runtimeState.isSyncing && (runtimeState.currentFileTotalBytes > 0L || runtimeState.currentFileStage == "server_transfer")) {
                            val detailLine = if (runtimeState.currentFileStage == "server_transfer" && runtimeState.currentServerProgress >= 0f) {
                                if (isEnglish) "AList background transfer: ${runtimeState.currentServerProgress.toInt()}%"
                                else "AList 服务端后台转存中：${runtimeState.currentServerProgress.toInt()}%"
                            } else {
                                val sentStr = AlistAutoSyncService.formatStorageBytes(runtimeState.currentFileSentBytes)
                                val totalStr = AlistAutoSyncService.formatStorageBytes(runtimeState.currentFileTotalBytes)
                                val speedStr = if (runtimeState.currentFileSpeedBps > 0L) {
                                    "  ${AlistAutoSyncService.formatStorageBytes(runtimeState.currentFileSpeedBps)}/s"
                                } else ""
                                if (isEnglish) {
                                    "Transferred $sentStr / $totalStr (${runtimeState.currentFilePercent()}%)$speedStr"
                                } else {
                                    "当前文件进度 $sentStr / $totalStr (${runtimeState.currentFilePercent()}%)$speedStr"
                                }
                            }
                            Text(
                                text = detailLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (runtimeState.skippedFailedCount > 0 || runtimeState.skippedOversizeCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                val skipParts = buildList {
                                    if (runtimeState.skippedFailedCount > 0) {
                                        add(
                                            if (isEnglish) "${runtimeState.skippedFailedCount} failed quarantined"
                                            else "已隔离 ${runtimeState.skippedFailedCount} 项失败大文件（不影响新照片）"
                                        )
                                    }
                                    if (runtimeState.skippedOversizeCount > 0) {
                                        add(
                                            if (isEnglish) "${runtimeState.skippedOversizeCount} oversize skipped"
                                            else "已按上限跳过 ${runtimeState.skippedOversizeCount} 项"
                                        )
                                    }
                                }
                                Text(
                                    text = skipParts.joinToString("；"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (runtimeState.skippedFailedCount > 0 && !runtimeState.isSyncing) {
                                    TextButton(
                                        onClick = onRetryFailed,
                                        enabled = alistConfigured,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = if (isEnglish) "Retry" else "重试失败项",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (runtimeState.lastStatusText.isNotBlank()) {
                        val timePrefix = if (runtimeState.lastSyncAtMs > 0L) {
                            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(runtimeState.lastSyncAtMs)) + " · "
                        } else ""
                        Text(
                            text = timePrefix + runtimeState.lastStatusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (runtimeState.isSyncing) {
                            Button(
                                onClick = onStopSync,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                )
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("暂停同步", maxLines = 1, softWrap = false)
                            }
                        } else {
                            Button(
                                onClick = onSyncNow,
                                enabled = alistConfigured,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isEnglish) "Sync Now" else "立即同步", maxLines = 1, softWrap = false)
                            }
                        }
                        OutlinedButton(
                            onClick = onMeasureRemoteUsage,
                            enabled = alistConfigured && !runtimeState.isMeasuringRemote,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            if (runtimeState.isMeasuringRemote) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.CloudDone, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(if (isEnglish) "Measure Cloud" else "测算占用", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            // 2. 自定义同步路径 & 手机机型目录命名
            Text(
                text = if (isEnglish) "Cloud Backup Path & Device Name" else "云端备份路径与机型目录",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            OutlinedTextField(
                value = remoteRootInput,
                onValueChange = { raw ->
                    remoteRootInput = raw
                    onUpdateConfig { it.copy(remoteRootPath = raw) }
                },
                label = { Text(if (isEnglish) "AList Backup Root Path" else "AList 同步根路径（含网盘目录）", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                placeholder = { Text("/网盘名/相册备份") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (remoteMounts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isEnglish) "Quick pick AList mount (${remoteMounts.size}, swipe):" else "快捷选择 AList 挂载盘（共 ${remoteMounts.size} 个，左右滑动）：",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(remoteMounts) { mount ->
                            val target = "$mount/相册备份".replace(Regex("/{2,}"), "/")
                            val selected = AlistAutoSyncService.normalizeRemotePath(remoteRootInput)
                                .equals(target, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    remoteRootInput = target
                                    onUpdateConfig { it.copy(remoteRootPath = target) }
                                },
                                label = { Text(target, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = {
                                    Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(15.dp))
                                }
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = deviceNameInput,
                    onValueChange = { raw ->
                        deviceNameInput = raw
                        onUpdateConfig { it.copy(deviceFolderName = raw) }
                    },
                    label = { Text(if (isEnglish) "Phone Folder Name" else "手机目录名（按机型隔离）", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text(AlistAutoSyncService.defaultDeviceFolderName()) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        val model = AlistAutoSyncService.defaultDeviceFolderName()
                        deviceNameInput = model
                        onUpdateConfig { it.copy(deviceFolderName = model) }
                    }
                ) {
                    Text(if (isEnglish) "Model" else "本机型号", maxLines = 1, softWrap = false)
                }
            }

            // 组织方式选择：保留原相册目录 vs 按年月归档
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = config.preserveAlbumStructure,
                    onClick = { onUpdateConfig { it.copy(preserveAlbumStructure = true) } },
                    label = { Text(if (isEnglish) "By Album" else "按原相册目录", maxLines = 1, softWrap = false) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = !config.preserveAlbumStructure,
                    onClick = { onUpdateConfig { it.copy(preserveAlbumStructure = false) } },
                    label = { Text(if (isEnglish) "By Month" else "按年月平铺", maxLines = 1, softWrap = false) },
                    modifier = Modifier.weight(1f)
                )
            }

            // 实时路径预览条
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isEnglish) "Upload target preview: $previewSamplePath" else "上传路径预览：$previewSamplePath",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 3. 紧凑型本机相册同步范围卡片（点选弹出文件管理器式目录树选择窗，避免长列表冗余）
            Text(
                text = if (isEnglish) "Local Folders to Sync" else "要同步的本机相册范围",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            val storageRoot = remember { Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') }
            val selectedSummary = remember(config.selectedLocalDirs, localFolders) {
                SyncFolderTreeHelper.summarizeSelectedMedia(config.selectedLocalDirs, localFolders)
            }
            val selectedItemsCount = if (runtimeState.localScopeTotalCount > 0 || selectedSummary.first == 0) {
                runtimeState.localScopeTotalCount
            } else {
                selectedSummary.first
            }
            val selectedTotalBytes = if (runtimeState.localScopeTotalCount > 0 || selectedSummary.first == 0) {
                runtimeState.localScopeTotalBytes
            } else {
                selectedSummary.second
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showFolderPickerDialog = true }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (config.selectedLocalDirs.isEmpty()) {
                                    if (isEnglish) "All Standard Albums" else "全部标准相册 (DCIM / Pictures / Movies)"
                                } else {
                                    if (isEnglish) {
                                        "${config.selectedLocalDirs.size} folder(s) selected"
                                    } else {
                                        "已指定 ${config.selectedLocalDirs.size} 个目录"
                                    }
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (config.selectedLocalDirs.isEmpty()) {
                                    if (isEnglish) {
                                        "${localFolders.size} albums discovered · ${runtimeState.localScopeTotalCount} items"
                                    } else {
                                        "已扫描 ${localFolders.size} 个本地目录 · 共 ${runtimeState.localScopeTotalCount} 项"
                                    }
                                } else {
                                    if (isEnglish) {
                                        "$selectedItemsCount items · ${AlistAutoSyncService.formatStorageBytes(selectedTotalBytes)}"
                                    } else {
                                        "共 $selectedItemsCount 项 · ${AlistAutoSyncService.formatStorageBytes(selectedTotalBytes)}"
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { showFolderPickerDialog = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (isEnglish) "Choose" else "选择目录",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (config.selectedLocalDirs.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val rootLabel = if (isEnglish) "Internal Storage" else "内部存储"
                            val previewList = config.selectedLocalDirs.take(3).map { path ->
                                SyncFolderTreeHelper.toRelativeDisplayName(path, storageRoot, rootLabel)
                            }
                            previewList.forEach { name ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                ) {
                                    Text(
                                        text = name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (config.selectedLocalDirs.size > 3) {
                                Text(
                                    text = "+${config.selectedLocalDirs.size - 3}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 4. 自动同步策略与标签双向同步
            Text(
                text = if (isEnglish) "Auto-Sync & Tag Rules" else "自动同步策略与标签联动",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            SyncToggleRow(
                title = if (isEnglish) "Enable AList Auto Cloud Sync" else "开启本机自动同步至 AList",
                subtitle = if (isEnglish) "Master switch for automatic background photo backup" else "开启后可自动检测新拍照片与截图并增量备份到云端",
                checked = config.enabled,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(enabled = checked) } }
            )
            SyncToggleRow(
                title = if (isEnglish) "Sync AI Tags & Descriptions" else "同步 AI 分类标签与描述（无感互通）",
                subtitle = if (isEnglish) "Upload & restore AI metadata via cloud manifest" else "上传时附带云端标签索引，启动或回传时自动无感恢复到相册数据库",
                checked = config.syncTags,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(syncTags = checked) } }
            )
            SyncToggleRow(
                title = if (isEnglish) "Watch New Photos & Videos" else "新增媒体自动静默上传",
                subtitle = if (isEnglish) "Debounced upload right after taking photos or saving images" else "拍照或保存新图片 6 秒后自动发起增量同步",
                checked = config.autoWatchNewMedia,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(autoWatchNewMedia = checked) } }
            )
            SyncToggleRow(
                title = if (isEnglish) "Wi-Fi Only" else "仅在 Wi-Fi 网络下同步",
                subtitle = if (isEnglish) "Avoid mobile data usage during large photo/video uploads" else "防止使用蜂窝流量上传大体积原图或视频",
                checked = config.wifiOnly,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(wifiOnly = checked) } }
            )
            SyncToggleRow(
                title = if (isEnglish) "Charging Only" else "仅在充电时自动同步",
                subtitle = if (isEnglish) "Pause automatic uploads while running on battery" else "更省电，适合海量相册夜间插电静默备份",
                checked = config.chargingOnly,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(chargingOnly = checked) } }
            )
            SyncToggleRow(
                title = if (isEnglish) "Include Videos" else "同时同步视频文件",
                subtitle = if (isEnglish) "Back up MP4 / MOV / MKV videos alongside photos" else "关闭后仅备份静态图片与动图，节省云盘空间",
                checked = config.includeVideos,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(includeVideos = checked) } }
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (isEnglish) "Single-File Upload Size Limit" else "单文件上传体积上限",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = if (isEnglish) {
                        "Files larger than this limit are skipped automatically to prevent reverse-proxy HTTP 413 errors or wasted data."
                    } else {
                        "超过上限的大视频将自动跳过上传，避免服务端报 413 或阻塞新照片备份（小文件默认优先上传）"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val uploadLimitOptions = remember { listOf(0, 50, 100, 300, 500) }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    uploadLimitOptions.forEach { limitMb ->
                        FilterChip(
                            selected = config.maxUploadFileSizeMb == limitMb,
                            onClick = { onUpdateConfig { it.copy(maxUploadFileSizeMb = limitMb) } },
                            label = {
                                Text(
                                    text = if (limitMb == 0) (if (isEnglish) "Unlimited" else "不限") else "${limitMb}MB",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }
            }
            SyncToggleRow(
                title = if (isEnglish) "Skip Privacy Vault Hidden Items" else "自动跳过隐私空间已隐藏照片",
                subtitle = if (isEnglish) "Never upload locked privacy items to remote AList drive" else "保护私密安全舱照片，避免意外上传到网盘",
                checked = config.skipHiddenVaultFiles,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(skipHiddenVaultFiles = checked) } }
            )

            // 4.5 从云端无感同步回手机（支持灵活过滤视频、体积上限与目录范围）
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isEnglish) "Restore & Flexible Pull Policy" else "从云端无感拉回与灵活策略",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (isEnglish) {
                            "Pull missing cloud photos/tags back to local albums (supports Range resume & local-first viewing for synced AList items)."
                        } else {
                            "按需拉回云端备份与 AI 标签（支持断点续传；已同步云端图库打开时自动本地直读，零流量秒开）。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SyncToggleRow(
                        title = if (isEnglish) "Include Videos When Pulling" else "拉回时包含视频",
                        subtitle = if (isEnglish) "Turn off to pull photos only and save phone storage" else "关闭后仅拉回图片与动图，节省手机空间",
                        checked = !config.pullSkipVideos,
                        onCheckedChange = { include -> onUpdateConfig { it.copy(pullSkipVideos = !include) } }
                    )
                    SyncToggleRow(
                        title = if (isEnglish) "Selected Folders Only" else "仅拉回已勾选的相册目录",
                        subtitle = if (isEnglish) "Skip cloud folders outside your selected backup scope" else "仅恢复上方已勾选目录中的缺失媒体",
                        checked = config.pullSelectedFoldersOnly,
                        onCheckedChange = { onlySel -> onUpdateConfig { it.copy(pullSelectedFoldersOnly = onlySel) } }
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (isEnglish) "Pull Max Single-File Size" else "拉回单文件体积上限",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium
                        )
                        val pullLimitOptions = remember { listOf(0, 50, 100, 300) }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pullLimitOptions.forEach { limitMb ->
                                FilterChip(
                                    selected = config.pullMaxFileSizeMb == limitMb,
                                    onClick = { onUpdateConfig { it.copy(pullMaxFileSizeMb = limitMb) } },
                                    label = {
                                        Text(
                                            text = if (limitMb == 0) (if (isEnglish) "Unlimited" else "不限") else "${limitMb}MB",
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onSyncBackFromCloud(false) },
                            enabled = alistConfigured && !runtimeState.isSyncing,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Label, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (isEnglish) "Tags Only" else "仅同步标签", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { onSyncBackFromCloud(true) },
                            enabled = alistConfigured && !runtimeState.isSyncing,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (isEnglish) "Pull Media" else "按策略拉回", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            // 5. 最近同步记录
            if (runtimeState.recentLogs.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Text(
                    text = if (isEnglish) "Recent Sync Activity" else "最近同步动态",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    runtimeState.recentLogs.take(8).forEach { log ->
                        val isFail = log.status == "failed"
                        val isDownload = log.status == "downloaded"
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isFail) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = when {
                                        isFail -> Icons.Default.ErrorOutline
                                        isDownload -> Icons.Default.CloudDownload
                                        else -> Icons.Default.CheckCircle
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        isFail -> MaterialTheme.colorScheme.error
                                        isDownload -> androidx.compose.ui.graphics.Color(0xFF0284C7)
                                        else -> androidx.compose.ui.graphics.Color(0xFF16A34A)
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${log.fileName} · ${AlistAutoSyncService.formatStorageBytes(log.sizeBytes)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = log.detail.ifBlank { log.remotePath },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. 账本维护
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = { showClearLedgerConfirm = true },
                    enabled = !runtimeState.isSyncing && runtimeState.syncedCount > 0
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isEnglish) "Reset Local Sync Ledger" else "重置本机同步账本")
                }
            }
        }
    }

    if (showClearLedgerConfirm) {
        AlertDialog(
            onDismissRequest = { showClearLedgerConfirm = false },
            title = { Text("重置本机同步账本？") },
            text = {
                Text("将清空本机记录的已同步文件清单并重新比对（不会删除 AList 云端已上传的照片；下次同步时云端已存在的同体积文件会自动秒传跳过）。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearLedgerConfirm = false
                        onClearLedger()
                    }
                ) { Text("确认重置") }
            },
            dismissButton = {
                TextButton(onClick = { showClearLedgerConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showFolderPickerDialog) {
        LocalAlbumFolderPickerDialog(
            localFolders = localFolders,
            selectedDirs = config.selectedLocalDirs,
            isEnglish = isEnglish,
            onUpdateSelectedDirs = { nextDirs ->
                onUpdateConfig { it.copy(selectedLocalDirs = nextDirs) }
            },
            onDismiss = { showFolderPickerDialog = false }
        )
    }
}

@Composable
private fun LocalAlbumFolderPickerDialog(
    localFolders: List<LocalAlbumSyncFolder>,
    selectedDirs: List<String>,
    isEnglish: Boolean,
    onUpdateSelectedDirs: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val storageRoot = remember { Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') }
    val rootLabel = if (isEnglish) "Internal Storage" else "内部存储"
    var currentDir by remember { mutableStateOf(storageRoot) }
    var query by remember { mutableStateOf("") }
    var fsChildren by remember { mutableStateOf<List<String>>(emptyList()) }
    var fsChildHasSubDirs by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    LaunchedEffect(currentDir) {
        val loaded = withContext(Dispatchers.IO) {
            val dir = File(currentDir)
            val subDirs = dir.listFiles()
                ?.filter { it.isDirectory && !SyncFolderTreeHelper.isHiddenOrSystemDirName(it.name) }
                ?.sortedBy { it.name.lowercase(Locale.ROOT) }
                .orEmpty()
            val names = subDirs.map { it.name }
            val childCounts = HashMap<String, Int>(subDirs.size)
            for (sub in subDirs) {
                val c = sub.listFiles { f ->
                    f.isDirectory && !SyncFolderTreeHelper.isHiddenOrSystemDirName(f.name)
                }?.size ?: 0
                if (c > 0) {
                    childCounts[SyncFolderTreeHelper.normalizePath(sub.absolutePath).lowercase(Locale.ROOT)] = c
                }
            }
            names to childCounts
        }
        fsChildren = loaded.first
        fsChildHasSubDirs = loaded.second
    }

    val siblingProvider: (String) -> List<String> = remember(localFolders, storageRoot) {
        { parentPath ->
            val fromDisk = File(parentPath).listFiles()
                ?.filter { it.isDirectory && !SyncFolderTreeHelper.isHiddenOrSystemDirName(it.name) }
                ?.map { it.name }
                .orEmpty()
            SyncFolderTreeHelper.buildDirectoryChildren(
                currentDir = parentPath,
                storageRoot = storageRoot,
                discoveredMediaFolders = localFolders,
                extraImmediateSubDirs = fromDisk
            ).map { it.path }
        }
    }

    val currentNodes = remember(currentDir, storageRoot, localFolders, fsChildren, fsChildHasSubDirs) {
        SyncFolderTreeHelper.buildDirectoryChildren(
            currentDir = currentDir,
            storageRoot = storageRoot,
            discoveredMediaFolders = localFolders,
            extraImmediateSubDirs = fsChildren,
            childSubDirCounts = fsChildHasSubDirs
        )
    }

    val searchNodes = remember(query, storageRoot, localFolders) {
        if (query.isBlank()) emptyList()
        else SyncFolderTreeHelper.buildSearchNodes(storageRoot, localFolders, query)
    }

    val breadcrumbs = remember(currentDir, storageRoot, rootLabel) {
        SyncFolderTreeHelper.breadcrumbsFor(currentDir, storageRoot, rootLabel)
    }
    val isAtRoot = SyncFolderTreeHelper.normalizePath(currentDir)
        .equals(SyncFolderTreeHelper.normalizePath(storageRoot), ignoreCase = true)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isEnglish) "Select Sync Folders" else "选择要同步的文件夹",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isEnglish) {
                                "Checking a folder includes all subfolders; tap a folder to open"
                            } else {
                                "勾选目录即包含全部子目录；点击文件夹可进入下级"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = if (isEnglish) "Close" else "关闭"
                        )
                    }
                }

                // Scope mode selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedDirs.isEmpty(),
                        onClick = { onUpdateSelectedDirs(emptyList()) },
                        label = {
                            Text(
                                text = if (isEnglish) "All Standard" else "全部标准相册",
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedDirs.isNotEmpty(),
                        onClick = {
                            if (selectedDirs.isEmpty()) {
                                val firstDefault = currentNodes.firstOrNull { it.recursiveItemCount > 0 }?.path
                                    ?: "$storageRoot/DCIM"
                                onUpdateSelectedDirs(listOf(firstDefault))
                            }
                        },
                        label = {
                            Text(
                                text = if (isEnglish) "Custom (${selectedDirs.size})" else "按目录自选 (${selectedDirs.size})",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Search bar
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            text = if (isEnglish) "Search folders..." else "搜索目录...",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = if (query.isNotBlank()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // File manager breadcrumb bar (when not searching)
                if (query.isBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!isAtRoot) {
                            Surface(
                                onClick = {
                                    val parent = File(currentDir).parentFile?.absolutePath ?: storageRoot
                                    currentDir = if (SyncFolderTreeHelper.isSameOrDescendantPath(parent, storageRoot)) {
                                        parent
                                    } else {
                                        storageRoot
                                    }
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Box(
                                    modifier = Modifier.size(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = if (isEnglish) "Up" else "上一级",
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            items(breadcrumbs.size) { index ->
                                val (segLabel, segPath) = breadcrumbs[index]
                                val isCurrent = index == breadcrumbs.lastIndex
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        onClick = { currentDir = segPath },
                                        shape = CircleShape,
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerLow
                                        }
                                    ) {
                                        Text(
                                            text = segLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isCurrent) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                    if (!isCurrent) {
                                        Text(
                                            text = "›",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Directory list
                val displayNodes = if (query.isBlank()) currentNodes else searchNodes
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(min = 180.dp, max = 330.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (displayNodes.isEmpty()) {
                        item {
                            Text(
                                text = if (query.isNotBlank()) {
                                    if (isEnglish) "No matching directories" else "未找到匹配目录"
                                } else {
                                    if (isEnglish) "No subdirectories" else "当前目录下暂无可同步子目录"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 20.dp, horizontal = 8.dp)
                            )
                        }
                    } else {
                        items(displayNodes, key = { it.path }) { node ->
                            val checkState = SyncFolderTreeHelper.selectionStateOf(node.path, selectedDirs)
                            val partialCount = if (checkState == SyncFolderCheckState.INDETERMINATE) {
                                SyncFolderTreeHelper.countSelectedDescendants(node.path, selectedDirs)
                            } else 0
                            val toggleState = when (checkState) {
                                SyncFolderCheckState.ON -> ToggleableState.On
                                SyncFolderCheckState.INDETERMINATE -> ToggleableState.Indeterminate
                                SyncFolderCheckState.OFF -> ToggleableState.Off
                            }
                            val canDrillDown = node.childDirCount > 0

                            fun handleToggle() {
                                val next = SyncFolderTreeHelper.toggleDirectorySelection(
                                    targetPath = node.path,
                                    selectedDirs = selectedDirs,
                                    siblingProvider = siblingProvider
                                )
                                onUpdateSelectedDirs(next)
                            }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = when (checkState) {
                                    SyncFolderCheckState.ON -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                                    SyncFolderCheckState.INDETERMINATE -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                    SyncFolderCheckState.OFF -> MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = if (checkState != SyncFolderCheckState.OFF) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                                } else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (canDrillDown) {
                                            query = ""
                                            currentDir = node.path
                                        } else {
                                            handleToggle()
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 4.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    TriStateCheckbox(
                                        state = toggleState,
                                        onClick = { handleToggle() }
                                    )
                                    Icon(
                                        imageVector = if (canDrillDown) Icons.Default.FolderOpen else Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = if (checkState != SyncFolderCheckState.OFF) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (query.isNotBlank()) node.relativePath else node.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val metaText = buildString {
                                                if (node.recursiveItemCount > 0) {
                                                    append("${node.recursiveItemCount} 项 · ${AlistAutoSyncService.formatStorageBytes(node.recursiveBytes)}")
                                                } else if (node.childDirCount > 0) {
                                                    append(if (isEnglish) "Folder" else "目录")
                                                } else {
                                                    append(if (isEnglish) "Tap to select" else "点击勾选同步")
                                                }
                                                if (node.childDirCount > 0) {
                                                    append(if (isEnglish) " · ${node.childDirCount} subdirs" else " · ${node.childDirCount} 个子目录")
                                                }
                                            }
                                            Text(
                                                text = metaText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (partialCount > 0) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.primaryContainer
                                                ) {
                                                    Text(
                                                        text = if (isEnglish) "$partialCount picked" else "已选 $partialCount 个子目录",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (canDrillDown) {
                                        Icon(
                                            imageVector = Icons.Default.ChevronRight,
                                            contentDescription = if (isEnglish) "Open" else "进入",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Selected paths removable chips strip
                if (selectedDirs.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(selectedDirs, key = { it }) { selPath ->
                            val relLabel = SyncFolderTreeHelper.toRelativeDisplayName(selPath, storageRoot, rootLabel)
                            Surface(
                                onClick = {
                                    onUpdateSelectedDirs(selectedDirs.filterNot { it.equals(selPath, ignoreCase = true) })
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = relLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Footer action buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selectedDirs.isNotEmpty()) {
                        TextButton(onClick = { onUpdateSelectedDirs(emptyList()) }) {
                            Text(if (isEnglish) "Reset to All" else "恢复全部")
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Button(onClick = onDismiss) {
                        Text(if (isEnglish) "Done" else "完成")
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardMetricTile(
    title: String,
    primary: String,
    secondary: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = primary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = secondary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SyncToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

private fun formatActiveFileProgressLine(
    runtimeState: AlistSyncRuntimeState,
    isEnglish: Boolean
): String {
    if (!runtimeState.isSyncing) return ""
    val prefix = when {
        runtimeState.currentFileStage == "server_transfer" ->
            if (isEnglish) "Server saving" else "云端转存中"
        runtimeState.syncDirection == "download" ->
            if (isEnglish) "Pulling" else "正在拉回"
        else ->
            if (isEnglish) "Uploading" else "正在上传"
    }
    val ordPart = if (runtimeState.totalInRun > 0) {
        val ord = (runtimeState.completedInRun + 1).coerceAtMost(runtimeState.totalInRun)
        " ($ord/${runtimeState.totalInRun})"
    } else ""
    val detailPart = when {
        runtimeState.currentFileStage == "server_transfer" && runtimeState.currentServerProgress >= 0f ->
            " ${runtimeState.currentServerProgress.toInt()}%"
        runtimeState.currentFileTotalBytes > 0L -> {
            val sent = AlistAutoSyncService.formatStorageBytes(runtimeState.currentFileSentBytes)
            val total = AlistAutoSyncService.formatStorageBytes(runtimeState.currentFileTotalBytes)
            val speed = if (runtimeState.currentFileSpeedBps > 0L) {
                " ${AlistAutoSyncService.formatStorageBytes(runtimeState.currentFileSpeedBps)}/s"
            } else ""
            " $sent/$total (${runtimeState.currentFilePercent()}%$speed)"
        }
        else -> ""
    }
    val namePart = runtimeState.currentFileName.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
    return "$prefix$ordPart$detailPart$namePart"
}
