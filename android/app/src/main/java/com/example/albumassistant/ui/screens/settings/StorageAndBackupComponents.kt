package com.example.albumassistant.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.data.service.CleanupOptions
import com.example.albumassistant.data.service.StorageHealthSnapshot
import com.example.albumassistant.data.service.StorageMaintenanceService

/**
 * 设置页「存储、清理与备份」完整区块（v2.0 深度打磨版）：
 * 1. 存储空间仪表盘（数据库/本地模型/图片缓存三色占比条 + 数据条数 + 一键打开分项清理抽屉）
 * 2. 缓存策略控制（Coil 缩略图磁盘上限 128/256/512/1024 MB + 启动自动清理 7 天前临时预览）
 * 3. v2 全量/脱敏/智能合并备份与恢复（支持本地路径、SAF 文件选择器与 WebDAV 热恢复）
 * 4. 业务数据导出（Excel 兼容 UTF-8 BOM CSV 表格 + Markdown 全库分析报告）
 * 5. 记录维护（重置整理状态 + 带自动快照保险的清除全库）
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun StorageAndBackupSectionContent(
    uiState: SettingsUiState,
    onRefreshStorage: () -> Unit,
    onRunGranularCleanup: (CleanupOptions) -> Unit,
    onUpdateCoilCacheLimitMb: (Int) -> Unit,
    onUpdateAutoCleanTemp: (Boolean) -> Unit,
    onUpdateBackupFormat: (String) -> Unit,
    onUpdateBackupLocalPath: (String) -> Unit,
    onUpdateBackupIncludeTagRules: (Boolean) -> Unit,
    onUpdateBackupIncludeCustomSkills: (Boolean) -> Unit,
    onUpdateBackupIncludeAppConfig: (Boolean) -> Unit,
    onUpdateBackupSanitizeSecrets: (Boolean) -> Unit,
    onUpdateBackupImportMergeMode: (Boolean) -> Unit,
    onExportBackupLocal: () -> Unit,
    onImportBackupLocal: () -> Unit,
    onPickSafExportBackup: () -> Unit,
    onPickSafImportBackup: () -> Unit,
    onPickSafExportCsv: () -> Unit,
    onPickSafExportMarkdown: () -> Unit,
    onUpdateWebDavUrl: (String) -> Unit,
    onUpdateWebDavUsername: (String) -> Unit,
    onUpdateWebDavPassword: (String) -> Unit,
    onUpdateWebDavRemotePath: (String) -> Unit,
    onUploadWebDav: () -> Unit,
    onDownloadWebDav: () -> Unit,
    onResetOrganizedStatus: () -> Unit,
    onClearAllResults: (autoBackupFirst: Boolean) -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    var showCleanupSheet by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var autoBackupBeforeClear by remember { mutableStateOf(true) }
    var backupExpanded by remember { mutableStateOf(false) }
    var webdavExpanded by remember { mutableStateOf(false) }

    val snap = uiState.storageHealth

    // 1. 存储空间仪表盘
    StorageDashboardCard(
        snapshot = snap,
        isScanning = uiState.isScanningStorage,
        isCleaning = uiState.isRunningCleanup,
        onRefresh = onRefreshStorage,
        onOpenCleanupSheet = {
            onRefreshStorage()
            showCleanupSheet = true
        }
    )

    Spacer(modifier = Modifier.height(12.dp))

    // 2. 缓存规则护栏（防止 Coil 默认吃掉大比例手机空间）
    CacheGuardCard(
        currentLimitMb = snap?.coilCacheLimitMb ?: StorageMaintenanceService.DEFAULT_COIL_CACHE_LIMIT_MB,
        autoCleanTempEnabled = snap?.autoCleanStaleTempEnabled ?: true,
        onSelectLimitMb = onUpdateCoilCacheLimitMb,
        onToggleAutoCleanTemp = onUpdateAutoCleanTemp
    )

    Spacer(modifier = Modifier.height(12.dp))

    // 3. 业务数据导出（CSV + Markdown 体检报告）
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Default.FileDownload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isEn) "Export Library Data" else "业务数据导出",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (isEn) "Export spreadsheets or reports for Excel, Notion & Obsidian"
                        else "导出便于电脑 Excel / Notion / Obsidian 检索与存档的文件",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onPickSafExportCsv,
                    enabled = !uiState.isSaving,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.TableChart, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isEn) "Export CSV" else "导出 CSV", maxLines = 1, softWrap = false)
                }
                FilledTonalButton(
                    onClick = onPickSafExportMarkdown,
                    enabled = !uiState.isSaving,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.Description, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isEn) "Export Report" else "导出报告", maxLines = 1, softWrap = false)
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    // 4. v2 全量/脱敏/合并备份与恢复（窄屏大字零截断重排：FlowRow 芯片 + 简洁短按钮 + 单行浮动标签）
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { backupExpanded = !backupExpanded }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        if (isEn) "Backup & Restore (v2 JSON / DB)" else "备份与恢复（v2 全能包 / DB）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (isEn) "Tags, custom skills, vocab & sanitized config with smart merge"
                        else "含标签、自定义技能、词表与脱敏配置，支持智能合并恢复",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    if (backupExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (backupExpanded) (if (isEn) "Collapse" else "收起") else (if (isEn) "Expand" else "展开")
                )
            }

            AnimatedVisibility(visible = backupExpanded) {
                Column(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (isEn) "Backup Format" else "备份格式",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = uiState.backupFormat == "json",
                            onClick = { onUpdateBackupFormat("json") },
                            label = { Text(if (isEn) "JSON v2 (Rec.)" else "JSON v2（推荐）", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = uiState.backupFormat == "db",
                            onClick = { onUpdateBackupFormat("db") },
                            label = { Text("SQLite .db", maxLines = 1, softWrap = false) }
                        )
                    }

                    if (uiState.backupFormat == "json") {
                        Text(
                            text = if (isEn) "JSON Contents (photo labels & tasks always included)" else "JSON 备份包含内容（图片标签与任务始终包含）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = uiState.backupIncludeTagRules,
                                onClick = { onUpdateBackupIncludeTagRules(!uiState.backupIncludeTagRules) },
                                label = { Text(if (isEn) "Tags & Aliases" else "标签与翻译缓存", maxLines = 1, softWrap = false) }
                            )
                            FilterChip(
                                selected = uiState.backupIncludeCustomSkills,
                                onClick = { onUpdateBackupIncludeCustomSkills(!uiState.backupIncludeCustomSkills) },
                                label = { Text(if (isEn) "Custom Skills" else "自定义技能", maxLines = 1, softWrap = false) }
                            )
                            FilterChip(
                                selected = uiState.backupIncludeAppConfig,
                                onClick = { onUpdateBackupIncludeAppConfig(!uiState.backupIncludeAppConfig) },
                                label = { Text(if (isEn) "App & AI Config" else "模型与整理配置", maxLines = 1, softWrap = false) }
                            )
                        }

                        if (uiState.backupIncludeAppConfig) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (uiState.backupSanitizeSecrets) {
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = if (uiState.backupSanitizeSecrets) {
                                                if (isEn) "Sanitized Export (On)" else "安全脱敏导出（已开启）"
                                            } else {
                                                if (isEn) "Full Secrets Export (Private)" else "完整密钥导出（换机私密）"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (uiState.backupSanitizeSecrets) {
                                                if (isEn) "Strips API keys & AList passwords; preserves local keys on restore."
                                                else "自动剔除 API Key 与 AList 密码，恢复时保留本机已有密钥。"
                                            } else {
                                                if (isEn) "Includes plaintext API keys & passwords. Keep file strictly private."
                                                else "含明文 API Key 与网盘密码，请仅用于本人换机并妥善保管。"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = uiState.backupSanitizeSecrets,
                                        onCheckedChange = onUpdateBackupSanitizeSecrets
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = if (isEn) "Restore Conflict Mode (smart merge keeps newer local records)" else "恢复冲突策略（智能合并保留本机已有较新记录）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = uiState.backupImportMergeMode,
                            onClick = { onUpdateBackupImportMergeMode(true) },
                            label = { Text(if (isEn) "Smart Merge (Rec.)" else "智能合并（推荐）", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = !uiState.backupImportMergeMode,
                            onClick = { onUpdateBackupImportMergeMode(false) },
                            label = { Text(if (isEn) "Overwrite All" else "完全覆盖", maxLines = 1, softWrap = false) }
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                if (uiState.backupFormat == "json") onPickSafExportBackup()
                                else onExportBackupLocal()
                            },
                            enabled = !uiState.isSaving,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.SaveAlt, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (uiState.backupFormat == "json") (if (isEn) "Export JSON" else "导出备份")
                                else (if (isEn) "Export DB" else "导出 DB"),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        FilledTonalButton(
                            onClick = onPickSafImportBackup,
                            enabled = !uiState.isSaving,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isEn) "Restore" else "导入恢复", maxLines = 1, softWrap = false)
                        }
                    }

                    OutlinedTextField(
                        value = uiState.backupLocalPath,
                        onValueChange = onUpdateBackupLocalPath,
                        label = { Text(if (isEn) "Local Backup Path" else "本地备份路径", maxLines = 1, softWrap = false) },
                        supportingText = {
                            Text(
                                if (uiState.backupFormat == "db") {
                                    if (isEn) "Defaults to Download folder (.db)" else "默认保存至 Download 目录（.db）"
                                } else {
                                    if (isEn) "Defaults to Download folder (.json)" else "默认保存至 Download 目录（.json）"
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onExportBackupLocal,
                            enabled = !uiState.isSaving,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) { Text(if (isEn) "Write Here" else "写入此路径", maxLines = 1, softWrap = false) }
                        OutlinedButton(
                            onClick = onImportBackupLocal,
                            enabled = !uiState.isSaving,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) { Text(if (isEn) "Load Path" else "从路径恢复", maxLines = 1, softWrap = false) }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { webdavExpanded = !webdavExpanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.CloudSync,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (isEn) "WebDAV Cloud Sync (JSON & DB)" else "WebDAV 云端同步（支持 JSON & DB 热恢复）",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            if (webdavExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null
                        )
                    }

                    AnimatedVisibility(visible = webdavExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = uiState.webdavUrl,
                                onValueChange = onUpdateWebDavUrl,
                                label = { Text(if (isEn) "WebDAV URL" else "WebDAV 地址") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = uiState.webdavUsername,
                                onValueChange = onUpdateWebDavUsername,
                                label = { Text(if (isEn) "WebDAV Username" else "WebDAV 用户名") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = uiState.webdavPassword,
                                onValueChange = onUpdateWebDavPassword,
                                label = { Text(if (isEn) "WebDAV Password" else "WebDAV 密码") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation()
                            )
                            OutlinedTextField(
                                value = uiState.webdavRemotePath,
                                onValueChange = onUpdateWebDavRemotePath,
                                label = {
                                    Text(
                                        if (uiState.backupFormat == "db") {
                                            if (isEn) "Remote File Path (.db)" else "WebDAV 远程文件路径（.db）"
                                        } else {
                                            if (isEn) "Remote File Path (.json)" else "WebDAV 远程文件路径（.json）"
                                        }
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = onUploadWebDav,
                                    enabled = !uiState.isSaving,
                                    modifier = Modifier.weight(1f)
                                ) { Text(if (isEn) "Upload" else "上传备份") }
                                Button(
                                    onClick = onDownloadWebDav,
                                    enabled = !uiState.isSaving,
                                    modifier = Modifier.weight(1f)
                                ) { Text(if (isEn) "Pull & Restore" else "拉取并恢复") }
                            }
                        }
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onResetOrganizedStatus,
            modifier = Modifier.fillMaxWidth(),
            enabled = !uiState.isSaving
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (isEn) "Reset All \"Organized\" Flags" else "重置所有图片「已整理」标记", maxLines = 1, softWrap = false)
        }
        Button(
            onClick = { showClearDialog = true },
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error
            ),
            modifier = Modifier.fillMaxWidth(),
            enabled = !uiState.isSaving
        ) {
            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (isEn) "Clear All AI Labels (Keeps Photos)" else "清空全部分析记录（不删原图）", maxLines = 1, softWrap = false)
        }
    }
    Text(
        text = if (isEn) "Resetting flags keeps all tags. Clearing records can auto-snapshot to Download first and never deletes original photos."
        else "重置整理标记不删标签；清空分析记录可先自动导出快照到 Download，且永不删除相册原图。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )

    if (showCleanupSheet) {
        GranularCleanupBottomSheet(
            snapshot = snap,
            isRunning = uiState.isRunningCleanup,
            onDismiss = { showCleanupSheet = false },
            onExecute = { opts ->
                onRunGranularCleanup(opts)
                showCleanupSheet = false
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(if (isEn) "Clear All Analysis Records" else "确认清空分析记录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (isEn) "This removes all categories and tags from the app database (your original photos remain untouched)."
                        else "将删除数据库中的全部分类与标签数据（不删除手机相册原图）。"
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { autoBackupBeforeClear = !autoBackupBeforeClear }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = autoBackupBeforeClear,
                                onCheckedChange = { autoBackupBeforeClear = it }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (isEn) "Auto-export JSON snapshot first" else "清空前先自动导出 JSON 快照",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    if (isEn) "Saves to Download folder so you can restore anytime" else "保存至 Download 目录，防止误删后无法挽回",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllResults(autoBackupBeforeClear)
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(if (isEn) "Clear" else "确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(if (isEn) "Cancel" else "取消")
                }
            }
        )
    }
}

@Composable
private fun StorageDashboardCard(
    snapshot: StorageHealthSnapshot?,
    isScanning: Boolean,
    isCleaning: Boolean,
    onRefresh: () -> Unit,
    onOpenCleanupSheet: () -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val totalBytes = snapshot?.totalAppBytes ?: 0L
    val metaBytes = snapshot?.metadataBytes ?: 0L
    val modelBytes = snapshot?.modelsBytes ?: 0L
    val cacheBytes = snapshot?.cacheBytes ?: 0L

    val safeTotal = totalBytes.coerceAtLeast(1L).toFloat()
    val metaWeight = (metaBytes / safeTotal).coerceAtLeast(if (metaBytes > 0) 0.04f else 0f)
    val modelWeight = (modelBytes / safeTotal).coerceAtLeast(if (modelBytes > 0) 0.04f else 0f)
    val cacheWeight = (cacheBytes / safeTotal).coerceAtLeast(if (cacheBytes > 0) 0.04f else 0f)

    val metaColor = MaterialTheme.colorScheme.primary
    val modelColor = MaterialTheme.colorScheme.tertiary
    val cacheColor = MaterialTheme.colorScheme.secondary

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEn) "App Storage Dashboard" else "应用存储仪表盘",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (snapshot == null) {
                            if (isEn) "Scanning storage usage..." else "正在统计空间占用..."
                        } else {
                            if (isEn) {
                                "Total ${StorageMaintenanceService.formatBytes(totalBytes)} · ${snapshot.labeledImageCount} tagged · ${snapshot.taskCount} tasks · ${snapshot.customSkillCount} skills"
                            } else {
                                "共占用 ${StorageMaintenanceService.formatBytes(totalBytes)} · 已标 ${snapshot.labeledImageCount} 张 · 任务 ${snapshot.taskCount} 条 · 技能 ${snapshot.customSkillCount} 个"
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !isScanning && !isCleaning,
                    modifier = Modifier.size(34.dp)
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = if (isEn) "Refresh storage" else "刷新存储统计", modifier = Modifier.size(18.dp))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (metaWeight > 0f) {
                    Box(modifier = Modifier.weight(metaWeight).fillMaxHeight().background(metaColor))
                }
                if (modelWeight > 0f) {
                    Box(modifier = Modifier.weight(modelWeight).fillMaxHeight().background(modelColor))
                }
                if (cacheWeight > 0f) {
                    Box(modifier = Modifier.weight(cacheWeight).fillMaxHeight().background(cacheColor))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StorageLegendChip(
                    modifier = Modifier.weight(1f),
                    dotColor = metaColor,
                    label = if (isEn) "Database" else "数据库",
                    value = StorageMaintenanceService.formatBytes(metaBytes)
                )
                StorageLegendChip(
                    modifier = Modifier.weight(1f),
                    dotColor = modelColor,
                    label = if (isEn) "Models" else "本地模型",
                    value = StorageMaintenanceService.formatBytes(modelBytes)
                )
                StorageLegendChip(
                    modifier = Modifier.weight(1f),
                    dotColor = cacheColor,
                    label = if (isEn) "Cache" else "缓存临时",
                    value = StorageMaintenanceService.formatBytes(cacheBytes)
                )
            }

            val dirtyCount = snapshot?.totalDirtyRecordCount ?: 0
            val reclaimableBytes = snapshot?.reclaimableCacheBytes ?: 0L
            Button(
                onClick = onOpenCleanupSheet,
                enabled = !isCleaning,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isCleaning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (isEn) "Cleaning & compacting DB..." else "正在清理并压缩数据库...")
                } else {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    val badge = buildString {
                        append(if (isEn) "Health Check & Cleanup" else "数据体检与分项清理")
                        if (reclaimableBytes > 0 || dirtyCount > 0) {
                            append(if (isEn) " (" else "（")
                            val hints = mutableListOf<String>()
                            if (reclaimableBytes > 0) {
                                hints.add(
                                    if (isEn) "Free ${StorageMaintenanceService.formatBytes(reclaimableBytes)}"
                                    else "可释 ${StorageMaintenanceService.formatBytes(reclaimableBytes)}"
                                )
                            }
                            if (dirtyCount > 0) {
                                hints.add(if (isEn) "$dirtyCount stale" else "脏数据 $dirtyCount 条")
                            }
                            append(hints.joinToString(" · "))
                            append(if (isEn) ")" else "）")
                        }
                    }
                    Text(badge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun StorageLegendChip(
    modifier: Modifier,
    dotColor: Color,
    label: String,
    value: String
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CacheGuardCard(
    currentLimitMb: Int,
    autoCleanTempEnabled: Boolean,
    onSelectLimitMb: (Int) -> Unit,
    onToggleAutoCleanTemp: (Boolean) -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (isEn) "Cache Limit & Auto-Cleanup" else "缓存上限与自动清理规则",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (isEn) "Thumbnail disk cache cap to prevent unbounded storage growth" else "缩略图磁盘缓存上限（防止大容量手机缓存无节制膨胀）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StorageMaintenanceService.COIL_CACHE_LIMIT_PRESETS_MB.forEach { mb ->
                    val label = if (mb >= 1024) {
                        if (mb % 1024 == 0) "${mb / 1024} GB"
                        else String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
                    } else "$mb MB"
                    FilterChip(
                        selected = currentLimitMb == mb,
                        onClick = { onSelectLimitMb(mb) },
                        label = { Text(label) }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = if (isEn) "Auto-clean temp files older than 7 days" else "启动时自动清理 7 天前临时残留",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (isEn) "Silently purges stale AList previews & temp decode caches on startup" else "静默清理过期的 AList 外部预览与解码临时文件",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoCleanTempEnabled,
                    onCheckedChange = onToggleAutoCleanTemp
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GranularCleanupBottomSheet(
    snapshot: StorageHealthSnapshot?,
    isRunning: Boolean,
    onDismiss: () -> Unit,
    onExecute: (CleanupOptions) -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    var cleanCaches by remember { mutableStateOf(true) }
    var cleanPartialModels by remember { mutableStateOf((snapshot?.modelPartialCacheBytes ?: 0L) > 0L) }
    var cleanInvalidLocal by remember { mutableStateOf(true) }
    var cleanGhostAndFailed by remember { mutableStateOf(true) }
    var trimHistoryTasks by remember { mutableStateOf((snapshot?.excessHistoryTaskCount ?: 0) > 0) }
    var cleanOrphanOrigin by remember { mutableStateOf(true) }
    var compactVacuum by remember { mutableStateOf(true) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.CleaningServices, null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isEn) "Health Check & Selective Cleanup" else "数据体检与分项清理",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (isEn) "Cleans caches & stale DB rows only — never touches original photos"
                        else "以下选项仅清理缓存与数据库脏数据，绝不删除任何相册原图",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            HorizontalDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val cacheDetailText = if (snapshot != null) {
                    if (isEn) {
                        "Thumbs ${StorageMaintenanceService.formatBytes(snapshot.imageDiskCacheBytes)}" +
                            " · Previews ${StorageMaintenanceService.formatBytes(snapshot.tempPreviewCacheBytes)}" +
                            " · MNN mmap ${StorageMaintenanceService.formatBytes(snapshot.mnnMmapCacheBytes)}"
                    } else {
                        "缩略图 ${StorageMaintenanceService.formatBytes(snapshot.imageDiskCacheBytes)}" +
                            " · 预览 ${StorageMaintenanceService.formatBytes(snapshot.tempPreviewCacheBytes)}" +
                            " · MNN映射 ${StorageMaintenanceService.formatBytes(snapshot.mnnMmapCacheBytes)}"
                    }
                } else {
                    if (isEn) "Coil thumbnails, AList previews & MNN runtime mmap cache" else "Coil 缩略图、AList 外部预览与 MNN 运行时映射缓存"
                }
                CleanupCheckRow(
                    checked = cleanCaches,
                    onCheckedChange = { cleanCaches = it },
                    title = if (isEn) "Image Disk Cache & Temp Previews" else "图片磁盘缓存与临时预览",
                    subtitle = cacheDetailText,
                    badge = StorageMaintenanceService.formatBytes(snapshot?.cacheBytes ?: 0L)
                )
                CleanupCheckRow(
                    checked = cleanPartialModels,
                    onCheckedChange = { cleanPartialModels = it },
                    title = if (isEn) "Incomplete Model Downloads (.part)" else "模型未完成断点缓存（.part）",
                    subtitle = if (isEn) "Leftover ONNX/MNN download parts; keeps all installed models" else "已中断且不再续传的 ONNX / MNN 下载残留，不删除已安装模型",
                    badge = StorageMaintenanceService.formatBytes(snapshot?.modelPartialCacheBytes ?: 0L)
                )
                CleanupCheckRow(
                    checked = cleanInvalidLocal,
                    onCheckedChange = { cleanInvalidLocal = it },
                    title = if (isEn) "Stale Local Path Records" else "失效本地文件路径记录",
                    subtitle = if (isEn) "Broken links for moved/deleted local photos (valid copies unaffected)" else "本地原图已被移走或删除的死链记录（有效副本标签不受影响）",
                    badge = if (isEn) "${snapshot?.invalidLocalRecordCount ?: 0}" else "${snapshot?.invalidLocalRecordCount ?: 0} 条"
                )
                CleanupCheckRow(
                    checked = cleanGhostAndFailed,
                    onCheckedChange = { cleanGhostAndFailed = it },
                    title = if (isEn) "Cleared Ghost & Failed Rows" else "已清除幽灵行与失败记录",
                    subtitle = if (isEn) "Empty cleared rows & error entries left in DB" else "清理标签后残留的 cleared 空行及 error 失败行",
                    badge = if (isEn) "${(snapshot?.ghostClearedRecordCount ?: 0) + (snapshot?.failedRecordCount ?: 0)}" else "${(snapshot?.ghostClearedRecordCount ?: 0) + (snapshot?.failedRecordCount ?: 0)} 条"
                )
                CleanupCheckRow(
                    checked = trimHistoryTasks,
                    onCheckedChange = { trimHistoryTasks = it },
                    title = if (isEn) "Trim Older Task History (Keep 20)" else "裁剪早期已完结任务（保留最近 20 条）",
                    subtitle = if (isEn) "Trims task list only; keeps active tasks and all photo labels" else "仅删任务历史列表项，保留活动任务与全部图片分类标签",
                    badge = if (isEn) "${snapshot?.excessHistoryTaskCount ?: 0}" else "可裁 ${snapshot?.excessHistoryTaskCount ?: 0} 条"
                )
                CleanupCheckRow(
                    checked = cleanOrphanOrigin,
                    onCheckedChange = { cleanOrphanOrigin = it },
                    title = if (isEn) "Orphaned Original-Tag Backups" else "孤儿原标签备份映射",
                    subtitle = if (isEn) "Prunes obsolete entries from tag_origin_backup.json" else "裁剪 tag_origin_backup.json 中库内已不存在的冗余条目",
                    badge = if (isEn) "${snapshot?.orphanOriginBackupCount ?: 0}" else "${snapshot?.orphanOriginBackupCount ?: 0} 条"
                )
                CleanupCheckRow(
                    checked = compactVacuum,
                    onCheckedChange = { compactVacuum = it },
                    title = if (isEn) "Compact Database (SQLite VACUUM)" else "数据库压缩整理（SQLite VACUUM）",
                    subtitle = if (isEn) "Checkpoints WAL and reclaims freed pages on disk" else "执行 WAL 刷盘并物理回收已删记录占用的空闲页",
                    badge = StorageMaintenanceService.formatBytes(snapshot?.dbBytes ?: 0L)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            val anySelected = cleanCaches || cleanPartialModels || cleanInvalidLocal ||
                cleanGhostAndFailed || trimHistoryTasks || cleanOrphanOrigin || compactVacuum
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) { Text(if (isEn) "Cancel" else "取消") }
                Button(
                    onClick = {
                        onExecute(
                            CleanupOptions(
                                cleanImageAndTempCache = cleanCaches,
                                cleanModelPartialCache = cleanPartialModels,
                                cleanInvalidLocalRecords = cleanInvalidLocal,
                                cleanGhostAndFailedRecords = cleanGhostAndFailed,
                                trimHistoryTasksKeepRecent = trimHistoryTasks,
                                keepRecentTaskCount = 20,
                                cleanOrphanOriginBackup = cleanOrphanOrigin,
                                compactDatabaseVacuum = compactVacuum
                            )
                        )
                    },
                    enabled = anySelected && !isRunning,
                    modifier = Modifier.weight(1.4f)
                ) {
                    Icon(Icons.Default.AutoFixHigh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEn) "Run Cleanup" else "立即执行清理")
                }
            }
        }
    }
}

@Composable
private fun CleanupCheckRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    subtitle: String,
    badge: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) },
        shape = RoundedCornerShape(12.dp),
        color = if (checked) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = checked, onCheckedChange = onCheckedChange)
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
