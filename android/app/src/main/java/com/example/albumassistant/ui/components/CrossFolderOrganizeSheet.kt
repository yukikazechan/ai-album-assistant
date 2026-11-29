package com.example.albumassistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.data.service.LabeledFolderGroup
import com.example.albumassistant.data.service.PhotoFolderGroup

/**
 * 跨目录统一整理弹窗：
 * 汇总分散在 A 文件夹、B 文件夹与更细分目录里的已打标图片，先统一规范化分类，再一次性归档到同一目标目录树（0 AI 费用）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrossFolderOrganizeBottomSheet(
    folderGroups: List<LabeledFolderGroup>,
    isLoadingGroups: Boolean,
    isLaunching: Boolean,
    defaultLocalTarget: String,
    defaultMoveMode: String,
    defaultDepth: Int,
    onDismiss: () -> Unit,
    onStartOrganize: (
        selectedImagePaths: List<String>,
        isLocalScope: Boolean,
        targetRootDir: String,
        moveMode: String,
        subcategoryDepth: Int,
        includeAlreadyOrganized: Boolean,
        normalizeBeforeOrganize: Boolean
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val localGroups = remember(folderGroups) { folderGroups.filter { it.isLocal } }
    val alistGroups = remember(folderGroups) { folderGroups.filter { !it.isLocal } }

    var isLocalScope by remember(localGroups.size, alistGroups.size) {
        mutableStateOf(localGroups.isNotEmpty() || alistGroups.isEmpty())
    }
    val visibleGroups = if (isLocalScope) localGroups else alistGroups

    var selectedFolders by remember { mutableStateOf<Set<String>>(emptySet()) }
    var includeAlreadyOrganized by remember { mutableStateOf(false) }
    var normalizeBeforeOrganize by remember { mutableStateOf(true) }
    var moveMode by remember { mutableStateOf(if (defaultMoveMode == "move") "move" else "copy") }
    var depth by remember { mutableIntStateOf(defaultDepth.coerceIn(1, 3)) }
    var localTargetDir by remember {
        mutableStateOf(
            defaultLocalTarget.takeIf { it.startsWith("/storage") || it.startsWith("/data") }
                ?: "/storage/emulated/0/Pictures/AI相册整理"
        )
    }
    var alistTargetDir by remember { mutableStateOf("/AI相册整理") }

    // 加载完成或切换本地/AList 来源时，默认勾选所有含未整理图片的目录（若全部已整理则全选）
    LaunchedEffect(visibleGroups) {
        val unorg = visibleGroups.filter { it.unorganizedCount > 0 }.map { it.folderPath }.toSet()
        selectedFolders = unorg.ifEmpty { visibleGroups.map { it.folderPath }.toSet() }
    }

    val selectedGroups = remember(visibleGroups, selectedFolders) {
        visibleGroups.filter { it.folderPath in selectedFolders }
    }
    val selectedImagePaths = remember(selectedGroups) {
        selectedGroups.flatMap { it.imagePaths }.distinct()
    }
    val effectiveImageCount = remember(selectedGroups, includeAlreadyOrganized) {
        if (includeAlreadyOrganized) selectedGroups.sumOf { it.totalCount }
        else selectedGroups.sumOf { it.unorganizedCount }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            // 固定头部
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.DriveFileMove,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "跨目录统一整理",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "合并多个已打标目录至统一分类树",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            if (isLoadingGroups) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = "正在汇总全库已打标目录...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (folderGroups.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderCopy,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "暂无已打标的图片目录",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "建议先在相册中用「仅打标签」分批扫完各杂乱目录，再回来一键跨目录统一归档。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(onClick = onDismiss, shape = CircleShape) {
                        Text("知道了")
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 500.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 来源切换（若同时存在本地与 AList 已打标目录）
                    if (localGroups.isNotEmpty() && alistGroups.isNotEmpty()) {
                        CompactPillChoice(
                            options = listOf(
                                "local" to "本地存储 (${localGroups.size}目录)",
                                "alist" to "AList 网盘 (${alistGroups.size}目录)"
                            ),
                            selectedKey = if (isLocalScope) "local" else "alist",
                            onSelect = { isLocalScope = it == "local" }
                        )
                    }

                    // 来源目录多选列表
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "已选目录 (${selectedGroups.size}/${visibleGroups.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { selectedFolders = visibleGroups.map { it.folderPath }.toSet() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("全选", style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(
                                onClick = {
                                    selectedFolders = visibleGroups
                                        .filter { it.unorganizedCount > 0 }
                                        .map { it.folderPath }
                                        .toSet()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("仅未整理", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            visibleGroups.forEachIndexed { idx, group ->
                                val checked = group.folderPath in selectedFolders
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedFolders = if (checked) {
                                                selectedFolders - group.folderPath
                                            } else {
                                                selectedFolders + group.folderPath
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { isChecked ->
                                            selectedFolders = if (isChecked) {
                                                selectedFolders + group.folderPath
                                            } else {
                                                selectedFolders - group.folderPath
                                            }
                                        },
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = group.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "已标 ${group.totalCount} 张 · 待整理 ${group.unorganizedCount} 张",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                                if (idx < visibleGroups.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 统一输出目录
                    OutlinedTextField(
                        value = if (isLocalScope) localTargetDir else alistTargetDir,
                        onValueChange = {
                            if (isLocalScope) localTargetDir = it else alistTargetDir = it
                        },
                        label = { Text(if (isLocalScope) "统一输出根目录（本地绝对路径）" else "统一输出目录（AList 路径）") },
                        placeholder = { Text(if (isLocalScope) "/storage/emulated/0/Pictures/AI相册整理" else "/AI相册整理") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )

                    // 文件操作 + 目录层数
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1.1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "文件操作",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            CompactPillChoice(
                                options = listOf("copy" to "复制", "move" to "移动"),
                                selectedKey = moveMode,
                                onSelect = { moveMode = it }
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "分类层数",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            CompactPillChoice(
                                options = listOf("1" to "1层", "2" to "2层", "3" to "3层"),
                                selectedKey = depth.toString(),
                                onSelect = { depth = it.toIntOrNull()?.coerceIn(1, 3) ?: 1 }
                            )
                        }
                    }

                    // 规范化与重复整理选项
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "整理前先合并全库相近分类",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "消除不同批次打标产生的目录分裂，确保统一归档",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = normalizeBeforeOrganize,
                            onCheckedChange = { normalizeBeforeOrganize = it }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "包含之前已整理过的图片",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "开启后会重新将已整理记录也汇总到新目标目录",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = includeAlreadyOrganized,
                            onCheckedChange = { includeAlreadyOrganized = it }
                        )
                    }
                }

                // 固定底部 CTA
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        onStartOrganize(
                            selectedImagePaths,
                            isLocalScope,
                            if (isLocalScope) localTargetDir else alistTargetDir,
                            moveMode,
                            depth,
                            includeAlreadyOrganized,
                            normalizeBeforeOrganize
                        )
                    },
                    enabled = !isLaunching && effectiveImageCount > 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = CircleShape
                ) {
                    if (isLaunching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("正在规范化并创建整理任务...", maxLines = 1, softWrap = false)
                    } else {
                        Icon(Icons.Default.DriveFileMove, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (effectiveImageCount > 0) {
                                "开始整理 $effectiveImageCount 张图片"
                            } else {
                                "暂无待整理图片（可开启下方重整）"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

/**
 * 跨目录批量打标弹窗：
 * 清晰展示手机上所有含图目录及未打标数量（支持本地存储 + AList 网盘 + 手动添加隐藏目录），
 * 一键勾选多个目录并直接启动统一打标任务（任务进度实时展示在任务页）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrossFolderTagBottomSheet(
    folderGroups: List<PhotoFolderGroup>,
    isLoadingGroups: Boolean,
    isLaunching: Boolean,
    activeEngineSummary: String,
    alistEnabled: Boolean,
    defaultSkipProcessed: Boolean,
    onDismiss: () -> Unit,
    onStartTagging: (
        selectedFolderPaths: List<String>,
        taskMode: String,
        skipProcessed: Boolean
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var customGroups by remember { mutableStateOf<List<PhotoFolderGroup>>(emptyList()) }
    val mergedGroups = remember(folderGroups, customGroups) {
        (folderGroups + customGroups).distinctBy { it.folderPath }
    }
    val localGroups = remember(mergedGroups) { mergedGroups.filter { it.isLocal } }
    val alistGroups = remember(mergedGroups) { mergedGroups.filter { !it.isLocal } }

    var isLocalScope by remember(localGroups.size, alistGroups.size) {
        mutableStateOf(localGroups.isNotEmpty() || alistGroups.isEmpty())
    }
    val visibleGroups = if (isLocalScope) localGroups else alistGroups

    var selectedFolders by remember { mutableStateOf<Set<String>>(emptySet()) }
    var taskMode by remember { mutableStateOf("tag_only") } // tag_only | full
    var skipProcessed by remember(defaultSkipProcessed) { mutableStateOf(defaultSkipProcessed) }
    var manualPathInput by remember { mutableStateOf("") }
    var showAddPathRow by remember { mutableStateOf(false) }

    LaunchedEffect(visibleGroups.size, isLocalScope) {
        if (selectedFolders.none { path -> visibleGroups.any { it.folderPath == path } }) {
            val unlabeled = visibleGroups.filter { it.unlabeledCount > 0 }.map { it.folderPath }.toSet()
            selectedFolders = unlabeled.ifEmpty { visibleGroups.take(3).map { it.folderPath }.toSet() }
        }
    }

    val selectedGroups = remember(visibleGroups, selectedFolders) {
        visibleGroups.filter { it.folderPath in selectedFolders }
    }
    val pendingCount = remember(selectedGroups, skipProcessed, isLocalScope) {
        if (!isLocalScope) -1
        else if (skipProcessed) selectedGroups.sumOf { it.unlabeledCount }
        else selectedGroups.sumOf { it.totalCount }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            // 固定头部
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Label,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "跨目录批量打标",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeEngineSummary.ifBlank { "勾选多个目录一次识别，标完可统一整理" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            if (isLoadingGroups) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = "正在扫描设备相册目录...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 500.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (alistEnabled || alistGroups.isNotEmpty()) {
                        CompactPillChoice(
                            options = listOf(
                                "local" to "本地存储 (${localGroups.size}目录)",
                                "alist" to "AList 网盘 (${alistGroups.size}目录)"
                            ),
                            selectedKey = if (isLocalScope) "local" else "alist",
                            onSelect = { isLocalScope = it == "local" }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "已选目录 (${selectedGroups.size}/${visibleGroups.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextButton(
                                onClick = { selectedFolders = visibleGroups.map { it.folderPath }.toSet() },
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text("全选", style = MaterialTheme.typography.labelSmall)
                            }
                            if (isLocalScope) {
                                TextButton(
                                    onClick = {
                                        selectedFolders = visibleGroups
                                            .filter { it.unlabeledCount > 0 }
                                            .map { it.folderPath }
                                            .toSet()
                                    },
                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text("仅未标完", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            TextButton(
                                onClick = { showAddPathRow = !showAddPathRow },
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text("+ 路径", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    if (showAddPathRow || visibleGroups.isEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = manualPathInput,
                                onValueChange = { manualPathInput = it },
                                placeholder = {
                                    Text(
                                        if (isLocalScope) "/storage/emulated/0/Pictures/自定义目录" else "/二次元/待打标",
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                singleLine = true
                            )
                            Button(
                                onClick = {
                                    val raw = manualPathInput.trim()
                                    if (raw.isNotEmpty()) {
                                        val normalizedPath = if (isLocalScope) {
                                            if (raw.startsWith("/")) raw else "/storage/emulated/0/$raw"
                                        } else {
                                            if (raw.startsWith("alist://")) raw else "alist://${raw.trimStart('/')}"
                                        }
                                        val display = if (isLocalScope) {
                                            normalizedPath.removePrefix("/storage/emulated/0/").ifBlank { normalizedPath }
                                        } else {
                                            "/" + normalizedPath.removePrefix("alist://").trimStart('/')
                                        }
                                        val added = PhotoFolderGroup(
                                            folderPath = normalizedPath,
                                            displayName = display,
                                            isLocal = isLocalScope,
                                            totalCount = 0,
                                            unlabeledCount = 0
                                        )
                                        customGroups = (customGroups + added).distinctBy { it.folderPath }
                                        selectedFolders = selectedFolders + normalizedPath
                                        manualPathInput = ""
                                        showAddPathRow = false
                                    }
                                },
                                enabled = manualPathInput.isNotBlank(),
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text("添加", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    if (visibleGroups.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Text(
                                text = if (isLocalScope) "暂未扫描到图片目录，可在上方输入路径手动添加。"
                                else "尚未收藏或扫描过 AList 目录，请在上方输入目录路径（如 /相册）添加。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            ) {
                                visibleGroups.forEachIndexed { idx, group ->
                                    val checked = group.folderPath in selectedFolders
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedFolders = if (checked) {
                                                    selectedFolders - group.folderPath
                                                } else {
                                                    selectedFolders + group.folderPath
                                                }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChecked ->
                                                selectedFolders = if (isChecked) {
                                                    selectedFolders + group.folderPath
                                                } else {
                                                    selectedFolders - group.folderPath
                                                }
                                            },
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Icon(
                                            imageVector = Icons.Default.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = group.displayName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val subtitleText = when {
                                                !group.isLocal && group.totalCount > 0 -> "已标 ${group.totalCount} 张 · 含子目录扫描"
                                                !group.isLocal -> "远程目录 · 启动后递归扫描"
                                                group.totalCount == 0 -> "手动添加目录 · 启动后递归扫描"
                                                else -> "共 ${group.totalCount} 张 · 未打标 ${group.unlabeledCount} 张"
                                            }
                                            Text(
                                                text = subtitleText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (group.unlabeledCount > 0) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    if (idx < visibleGroups.lastIndex) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                                            modifier = Modifier.padding(horizontal = 12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 执行模式选择
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = "执行方式",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        CompactPillChoice(
                            options = listOf("tag_only" to "仅打标签(推荐)", "full" to "打标并整理"),
                            selectedKey = taskMode,
                            onSelect = { taskMode = it }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "跳过已打标图片",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "仅识别新增或未标图片，支持断点续扫",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = skipProcessed,
                            onCheckedChange = { skipProcessed = it }
                        )
                    }
                }

                // 固定底部 CTA
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Spacer(modifier = Modifier.height(10.dp))
                val ctaLabel = when {
                    selectedGroups.isEmpty() -> "请先勾选至少一个目录"
                    pendingCount > 0 -> "开始打标 $pendingCount 张图片（${selectedGroups.size}目录）"
                    else -> "开始打标（已选 ${selectedGroups.size} 个目录）"
                }
                Button(
                    onClick = {
                        onStartTagging(
                            selectedGroups.map { it.folderPath },
                            taskMode,
                            skipProcessed
                        )
                    },
                    enabled = !isLaunching && selectedGroups.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = CircleShape
                ) {
                    if (isLaunching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("正在创建打标任务...", maxLines = 1, softWrap = false)
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = ctaLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

/**
 * 相册页「▶ 开始分类」轻量确认面板：
 * 针对杂乱相册有序打标场景，支持当场切换「仅打标签（推荐先扫杂乱目录）/ 完整处理 / 仅整理」、
 * 「跳过已打标」与直达「跨目录统一整理」，无需来回切设置页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartClassifyBottomSheet(
    targetSummary: String,
    isSelectedImagesOnly: Boolean = false,
    defaultTaskMode: String,
    defaultMoveMode: String,
    defaultSkipProcessed: Boolean,
    outputPreview: String,
    classificationDepth: Int,
    onUpdateMoveMode: (String) -> Unit,
    onOpenCrossFolderOrganize: () -> Unit,
    onConfirm: (taskMode: String, skipProcessed: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedMode by remember(defaultTaskMode) { mutableStateOf(defaultTaskMode.ifBlank { "full" }) }
    var skipProcessed by remember(defaultSkipProcessed) { mutableStateOf(defaultSkipProcessed) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "开始分类",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "范围：$targetSummary",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ClassifyModeOptionCard(
                    title = "仅打标签",
                    badge = if (isSelectedImagesOnly) "不移动原文件" else "推荐先扫杂乱目录",
                    description = if (isSelectedImagesOnly) {
                        "只识别分类与标签，保留原图位置不变"
                    } else {
                        "只识别分类与标签，不移动原文件；多个目录全部标完后可一键跨目录统一归档"
                    },
                    icon = Icons.Default.Label,
                    selected = selectedMode == "tag_only",
                    onClick = { selectedMode = "tag_only" }
                )
                ClassifyModeOptionCard(
                    title = "完整处理",
                    badge = "打标 + 整理",
                    description = "识别后立即${if (defaultMoveMode == "move") "移动" else "复制"}到「$outputPreview」（最多 $classificationDepth 层）",
                    icon = Icons.Default.AutoAwesome,
                    selected = selectedMode == "full",
                    onClick = { selectedMode = "full" }
                )
                ClassifyModeOptionCard(
                    title = "仅整理目录",
                    badge = "复用已有标签",
                    description = "复用已有标签直接${if (defaultMoveMode == "move") "移动" else "复制"}归档，跳过未打标图片",
                    icon = Icons.Default.DriveFileMove,
                    selected = selectedMode == "organize",
                    onClick = { selectedMode = "organize" }
                )
            }

            if (selectedMode == "full" || selectedMode == "organize") {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "文件操作",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Box(modifier = Modifier.width(176.dp)) {
                        CompactPillChoice(
                            options = listOf("copy" to "复制原图", "move" to "移动归档"),
                            selectedKey = if (defaultMoveMode == "move") "move" else "copy",
                            onSelect = onUpdateMoveMode
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isSelectedImagesOnly) "跳过已处理图片" else "跳过已处理图片（断点续扫）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (isSelectedImagesOnly) {
                            "已打过标签的图片自动跳过；如需重新识别请关闭"
                        } else {
                            "杂乱目录可放心分批扫、随时停，自动跳过已识别图片"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = skipProcessed,
                    onCheckedChange = { skipProcessed = it }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (isSelectedImagesOnly) Arrangement.End else Arrangement.SpaceBetween
            ) {
                if (!isSelectedImagesOnly) {
                    TextButton(
                        onClick = {
                            onDismiss()
                            onOpenCrossFolderOrganize()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("跨目录统一整理", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                    }
                }
                Button(
                    onClick = { onConfirm(selectedMode, skipProcessed) },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("开始执行", maxLines = 1, softWrap = false)
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun ClassifyModeOptionCard(
    title: String,
    badge: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (selected) Icons.Default.Check else icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CompactPillChoice(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            options.forEach { (key, label) ->
                val selected = key == selectedKey
                Surface(
                    onClick = { onSelect(key) },
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)) else null
                ) {
                    Text(
                        text = label,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
                    )
                }
            }
        }
    }
}
