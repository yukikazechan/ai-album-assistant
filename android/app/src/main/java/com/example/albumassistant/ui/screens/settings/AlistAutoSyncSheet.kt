package com.example.albumassistant.ui.screens.settings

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.data.service.AlistAutoSyncService
import com.example.albumassistant.data.service.AlistSyncConfig
import com.example.albumassistant.data.service.AlistSyncRuntimeState
import com.example.albumassistant.data.service.LocalAlbumSyncFolder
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
                    checked = config.enabled,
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
                val progress = (runtimeState.completedInRun.toFloat() / runtimeState.totalInRun.toFloat()).coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Text(
                        text = "正在上传 (${runtimeState.completedInRun}/${runtimeState.totalInRun}) · ${runtimeState.currentFileName}",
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
    onMeasureRemoteUsage: () -> Unit,
    onClearLedger: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var remoteRootInput by remember(config.remoteRootPath) { mutableStateOf(config.remoteRootPath) }
    var deviceNameInput by remember(config.deviceFolderName) { mutableStateOf(config.deviceFolderName) }
    var showClearLedgerConfirm by remember { mutableStateOf(false) }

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
                            if (isEnglish) "Configure AList server in Photo Source first" else "请先在「照片来源」配置并登录 AList"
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

                    // 范围完成度进度条
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val barProgress = if (runtimeState.isSyncing && runtimeState.totalInRun > 0) {
                            (runtimeState.completedInRun.toFloat() / runtimeState.totalInRun.toFloat()).coerceIn(0f, 1f)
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
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (runtimeState.isSyncing) {
                                    "正在上传 ${runtimeState.completedInRun}/${runtimeState.totalInRun}：${runtimeState.currentFileName}"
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

            // 3. 选择要同步的本机相册目录
            Text(
                text = if (isEnglish) "Local Folders to Sync" else "要同步的本机相册目录",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = config.selectedLocalDirs.isEmpty(),
                    onClick = { onUpdateConfig { it.copy(selectedLocalDirs = emptyList()) } },
                    label = { Text(if (isEnglish) "All Standard Albums" else "全部标准相册 (DCIM/Pictures/Movies)") }
                )
                localFolders.forEach { folder ->
                    val isSelected = config.selectedLocalDirs.any { it.equals(folder.path, ignoreCase = true) }
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            onUpdateConfig { cur ->
                                val next = cur.selectedLocalDirs.toMutableList()
                                val existingIdx = next.indexOfFirst { it.equals(folder.path, ignoreCase = true) }
                                if (existingIdx >= 0) {
                                    next.removeAt(existingIdx)
                                } else {
                                    next.add(folder.path)
                                }
                                cur.copy(selectedLocalDirs = next)
                            }
                        },
                        label = {
                            Text(
                                "${folder.displayName} (${folder.itemCount} · ${AlistAutoSyncService.formatStorageBytes(folder.totalBytes)})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 4. 自动同步策略开关
            Text(
                text = if (isEnglish) "Auto-Sync Rules" else "自动同步策略",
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
            SyncToggleRow(
                title = if (isEnglish) "Skip Privacy Vault Hidden Items" else "自动跳过隐私空间已隐藏照片",
                subtitle = if (isEnglish) "Never upload locked privacy items to remote AList drive" else "保护私密安全舱照片，避免意外上传到网盘",
                checked = config.skipHiddenVaultFiles,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(skipHiddenVaultFiles = checked) } }
            )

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
                                    imageVector = if (isFail) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = if (isFail) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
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
