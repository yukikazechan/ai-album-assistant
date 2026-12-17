package com.example.albumassistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.albumassistant.data.service.DecisionModelCodec
import com.example.albumassistant.data.service.DecisionStudioItemResult
import com.example.albumassistant.data.service.DecisionStudioRunResult
import com.example.albumassistant.data.service.DecisionStudioRunState
import kotlin.math.roundToInt

/**
 * 按单一用户场景锁定的智能相册筛选/评估工具面板（v3.1.0 清晰边界重构，不以底层模型名绑死标题）：
 * - [DecisionModelCodec.StudioMode.CURATE_BEST]：任务页「智能选大片与壁纸」（支持综合出片 / 锁屏壁纸 / 连拍择优 / 人像光影预设）
 * - [DecisionModelCodec.StudioMode.FIND_CLUTTER]：任务页「智能废片与临时图清理」（支持全面体检 / 仅模糊误拍 / 仅临时截图预设）
 * - [DecisionModelCodec.StudioMode.CUSTOM_FILTER]：搜索页「AI 智能规则筛图与分桶」（1~8 条自然语言条件 + 可选多路分桶）
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DecisionStudioBottomSheet(
    lockedMode: DecisionModelCodec.StudioMode,
    runState: DecisionStudioRunState,
    lastResult: DecisionStudioRunResult?,
    localCloudGuardEnabled: Boolean,
    activeDecisionModelLabel: String?,
    onDismiss: () -> Unit,
    onRunScan: (
        mode: DecisionModelCodec.StudioMode,
        maxPhotos: Int,
        customRules: List<String>,
        customBuckets: List<String>
    ) -> Unit,
    onCancelScan: () -> Unit,
    onBatchFavorite: (List<String>) -> Unit,
    onBatchTag: (List<String>, String) -> Unit,
    onBatchMoveToAlbum: (List<String>, String) -> Unit,
    onBatchDelete: (List<String>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current

    val selectedMode = lockedMode
    var maxPhotos by remember { mutableIntStateOf(60) }
    var activeCuratePreset by remember { mutableIntStateOf(0) } // 0=综合出片 1=绝美壁纸 2=连拍择优 3=人像光影
    var activeClutterPreset by remember { mutableIntStateOf(0) } // 0=全面废片 1=仅模糊误拍 2=仅临时截图
    var customRulesText by remember { mutableStateOf("画面清晰美观适合发朋友圈，光线构图出众") }
    var customBucketsText by remember { mutableStateOf("精选留念，日常普通，可以清理") }
    var selectedPaths by remember(lastResult) {
        val autoPicked = lastResult?.items.orEmpty()
            .filter { it.error == null && it.primaryScore >= 0.70f }
            .map { it.path }
            .toSet()
        mutableStateOf(autoPicked)
    }
    var activeBucketFilter by remember(lastResult) { mutableStateOf<String?>(null) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var moveAlbumName by remember(selectedMode) {
        mutableStateOf(
            when (selectedMode) {
                DecisionModelCodec.StudioMode.CURATE_BEST -> "精选大片"
                DecisionModelCodec.StudioMode.FIND_CLUTTER -> "待清理废片"
                DecisionModelCodec.StudioMode.CUSTOM_FILTER -> "智能筛选结果"
            }
        )
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val sheetTitle = when (selectedMode) {
        DecisionModelCodec.StudioMode.CURATE_BEST -> "智能选大片与壁纸"
        DecisionModelCodec.StudioMode.FIND_CLUTTER -> "智能废片与临时图清理"
        DecisionModelCodec.StudioMode.CUSTOM_FILTER -> "AI 智能规则筛图"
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
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sheetTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = activeDecisionModelLabel?.let { "当前加速引擎：$it" }
                            ?: "未配置决策加速引擎，请先在「设置 → AI 识别与模型」配置任意决策模型",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (activeDecisionModelLabel != null) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (localCloudGuardEnabled) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Default.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                            Text(
                                text = "本地防上云",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // 按场景展示专属实用预设（不再把三个不相关模式揉在同一个弹窗里）
            when (selectedMode) {
                DecisionModelCodec.StudioMode.CURATE_BEST -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("综合出片精选", "绝美手机壁纸", "连拍择优挑清晰", "人像光影高光").forEachIndexed { idx, label ->
                            StudioModeChip(
                                label = label,
                                selected = activeCuratePreset == idx,
                                onClick = { activeCuratePreset = idx }
                            )
                        }
                    }
                }
                DecisionModelCodec.StudioMode.FIND_CLUTTER -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("全面废片体检", "仅模糊虚焦与误拍", "仅临时截图与验证码").forEachIndexed { idx, label ->
                            StudioModeChip(
                                label = label,
                                selected = activeClutterPreset == idx,
                                onClick = { activeClutterPreset = idx }
                            )
                        }
                    }
                }
                DecisionModelCodec.StudioMode.CUSTOM_FILTER -> Unit
            }

            // 模式说明 + 参数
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
                        text = when (selectedMode) {
                            DecisionModelCodec.StudioMode.CURATE_BEST ->
                                "单次前向并行评估画质、清晰度、光影构图、壁纸适配与精彩瞬间，按 0~100 出片分排序，一键收藏或转入精选相册。"
                            DecisionModelCodec.StudioMode.FIND_CLUTTER ->
                                "单次前向并行识别模糊虚焦、误拍黑屏、临时验证码/快递截图与严重曝光失衡，按清理推荐度排序，助你极速腾出空间。"
                            DecisionModelCodec.StudioMode.CUSTOM_FILTER ->
                                "输入任意自然语言筛选条件与可选分桶，决策模型零训练单次并行输出每张图的精确匹配概率与归属桶。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "评估最近照片数",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(30, 60, 120).forEach { count ->
                                StudioModeChip(
                                    label = "${count}张",
                                    selected = maxPhotos == count,
                                    onClick = { maxPhotos = count }
                                )
                            }
                        }
                    }

                    if (selectedMode == DecisionModelCodec.StudioMode.CUSTOM_FILTER) {
                        OutlinedTextField(
                            value = customRulesText,
                            onValueChange = { customRulesText = it },
                            label = { Text("筛选条件（多条用逗号或换行分隔，最多 8 条）") },
                            placeholder = { Text("例如：画面里有猫、温暖自然光、无杂乱文字") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "高画质二次元壁纸" to "横屏或竖屏高清二次元插画，画风精致无水印",
                                "萌宠高光时刻" to "画面中有清晰可爱的猫或狗，主体清晰不模糊",
                                "朋友圈质感大片" to "风景或人像构图高级、光影通透适合分享"
                            ).forEach { (chipLabel, rulePreset) ->
                                Surface(
                                    onClick = { customRulesText = rulePreset },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = chipLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = customBucketsText,
                            onValueChange = { customBucketsText = it },
                            label = { Text("可选多路分桶（逗号分隔 ≥2 个，留空则仅按概率排序）") },
                            placeholder = { Text("例如：发朋友圈，自己留念，可以清理") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (runState.isRunning) {
                        val frac = if (runState.total > 0) {
                            (runState.processed.toFloat() / runState.total.toFloat()).coerceIn(0f, 1f)
                        } else null
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = runState.stageText.ifBlank { "正在评估..." },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = onCancelScan,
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
                            onClick = {
                                val (dispatchMode, dispatchRules, dispatchBuckets) = when (selectedMode) {
                                    DecisionModelCodec.StudioMode.CURATE_BEST -> when (activeCuratePreset) {
                                        1 -> Triple(
                                            DecisionModelCodec.StudioMode.CUSTOM_FILTER,
                                            listOf("构图干净无杂乱UI文字，色彩质感极佳，适合做高清手机或桌面壁纸"),
                                            listOf("绝美壁纸", "日常普通")
                                        )
                                        2 -> Triple(
                                            DecisionModelCodec.StudioMode.CUSTOM_FILTER,
                                            listOf("主体对焦极其锐利无运动模糊，构图端正，连拍中画质最清晰的最佳一张"),
                                            listOf("连拍最佳", "轻微模糊")
                                        )
                                        3 -> Triple(
                                            DecisionModelCodec.StudioMode.CUSTOM_FILTER,
                                            listOf("人像眼神清晰表情自然，光线层次与肤色质感出众的高光照片"),
                                            listOf("人像高光", "普通随拍")
                                        )
                                        else -> Triple(DecisionModelCodec.StudioMode.CURATE_BEST, emptyList(), emptyList())
                                    }
                                    DecisionModelCodec.StudioMode.FIND_CLUTTER -> when (activeClutterPreset) {
                                        1 -> Triple(
                                            DecisionModelCodec.StudioMode.CUSTOM_FILTER,
                                            listOf("画面明显模糊抖动、失焦，或口袋/地面/遮挡镜头等误拍废片"),
                                            listOf("模糊误拍废片", "正常可保留")
                                        )
                                        2 -> Triple(
                                            DecisionModelCodec.StudioMode.CUSTOM_FILTER,
                                            listOf("一次性临时截图：验证码、快递物流、过期二维码、弹窗或无长期保留价值的界面截图"),
                                            listOf("临时可清截图", "有价值内容")
                                        )
                                        else -> Triple(DecisionModelCodec.StudioMode.FIND_CLUTTER, emptyList(), emptyList())
                                    }
                                    DecisionModelCodec.StudioMode.CUSTOM_FILTER -> {
                                        val rules = customRulesText.split(",", "，", "\n").map { it.trim() }.filter { it.isNotEmpty() }
                                        val buckets = customBucketsText.split(",", "，", "、", "\n").map { it.trim() }.filter { it.isNotEmpty() }
                                        Triple(DecisionModelCodec.StudioMode.CUSTOM_FILTER, rules, buckets)
                                    }
                                }
                                onRunScan(dispatchMode, maxPhotos, dispatchRules, dispatchBuckets)
                            },
                            enabled = activeDecisionModelLabel != null,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when (selectedMode) {
                                    DecisionModelCodec.StudioMode.CURATE_BEST -> "开始选大片（最近 $maxPhotos 张）"
                                    DecisionModelCodec.StudioMode.FIND_CLUTTER -> "开始废片体检（最近 $maxPhotos 张）"
                                    DecisionModelCodec.StudioMode.CUSTOM_FILTER -> "按规则智能筛图（最近 $maxPhotos 张）"
                                }
                            )
                        }
                    }
                }
            }

            // 结果展示区
            lastResult?.let { result ->
                if (!result.error.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                    ) {
                        Text(
                            text = result.error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else if (result.items.isNotEmpty()) {
                    val validItems = remember(result) { result.items.filter { it.error == null } }
                    val buckets = remember(validItems) {
                        validItems.mapNotNull { it.assignedBucket }.distinct()
                    }
                    val visibleItems = remember(validItems, activeBucketFilter) {
                        if (activeBucketFilter == null) validItems
                        else validItems.filter { it.assignedBucket == activeBucketFilter }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "评估完成 ${validItems.size} 张（耗时 ${(result.elapsedMs / 1000f).let { String.format(java.util.Locale.US, "%.1fs", it) }}）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (result.guardedLocallyCount > 0) {
                                Text(
                                    text = "本地防上云防火墙已自动拦截 ${result.guardedLocallyCount} 张重要/隐私图",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                val allVisible = visibleItems.map { it.path }.toSet()
                                selectedPaths = if (selectedPaths.containsAll(allVisible)) emptySet() else allVisible
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = if (selectedPaths.isNotEmpty()) "清空(${selectedPaths.size})" else "全选",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }

                    if (buckets.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StudioModeChip(
                                label = "全部(${validItems.size})",
                                selected = activeBucketFilter == null,
                                onClick = { activeBucketFilter = null }
                            )
                            buckets.forEach { b ->
                                val cnt = validItems.count { it.assignedBucket == b }
                                StudioModeChip(
                                    label = "$b($cnt)",
                                    selected = activeBucketFilter == b,
                                    onClick = { activeBucketFilter = b }
                                )
                            }
                        }
                    }

                    // 3 列评分结果网格
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = 340.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(visibleItems, key = { it.path }) { item ->
                            val isSelected = item.path in selectedPaths
                            DecisionResultTile(
                                item = item,
                                mode = result.mode,
                                isSelected = isSelected,
                                context = context,
                                onToggleSelect = {
                                    selectedPaths = if (isSelected) selectedPaths - item.path else selectedPaths + item.path
                                }
                            )
                        }
                    }

                    // 批量动作栏
                    if (selectedPaths.isNotEmpty()) {
                        val chosenList = selectedPaths.toList()
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { onBatchFavorite(chosenList) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Star, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("收藏(${chosenList.size})", style = MaterialTheme.typography.labelSmall)
                            }
                            FilledTonalButton(
                                onClick = {
                                    val tag = when (result.mode) {
                                        DecisionModelCodec.StudioMode.CURATE_BEST -> "精选大片"
                                        DecisionModelCodec.StudioMode.FIND_CLUTTER -> "建议清理"
                                        DecisionModelCodec.StudioMode.CUSTOM_FILTER -> activeBucketFilter ?: "决策筛选"
                                    }
                                    onBatchTag(chosenList, tag)
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Label, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("打标", style = MaterialTheme.typography.labelSmall)
                            }
                            FilledTonalButton(
                                onClick = { showMoveDialog = true },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.DriveFileMove, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("转入相册", style = MaterialTheme.typography.labelSmall)
                            }
                            if (result.mode == DecisionModelCodec.StudioMode.FIND_CLUTTER) {
                                OutlinedButton(
                                    onClick = { showDeleteConfirm = true },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("删除废片", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMoveDialog) {
        AlertDialog(
            onDismissRequest = { showMoveDialog = false },
            title = { Text("转入独立相册") },
            text = {
                OutlinedTextField(
                    value = moveAlbumName,
                    onValueChange = { moveAlbumName = it },
                    label = { Text("Pictures 下的目标相册名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = moveAlbumName.trim().ifBlank { "决策精选" }
                    onBatchMoveToAlbum(selectedPaths.toList(), target)
                    showMoveDialog = false
                    selectedPaths = emptySet()
                }) {
                    Text("确认移动")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMoveDialog = false }) { Text("取消") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("确认清理选中的废片？") },
            text = { Text("将永久删除选中的 ${selectedPaths.size} 张本地图片，删除后不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    onBatchDelete(selectedPaths.toList())
                    showDeleteConfirm = false
                    selectedPaths = emptySet()
                }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun DecisionResultTile(
    item: DecisionStudioItemResult,
    mode: DecisionModelCodec.StudioMode,
    isSelected: Boolean,
    context: android.content.Context,
    onToggleSelect: () -> Unit
) {
    val scorePct = (item.primaryScore * 100f).roundToInt().coerceIn(0, 100)
    val scoreText = when (mode) {
        DecisionModelCodec.StudioMode.CURATE_BEST -> "${scorePct}分"
        DecisionModelCodec.StudioMode.FIND_CLUTTER -> "废片 ${scorePct}%"
        DecisionModelCodec.StudioMode.CUSTOM_FILTER -> "${scorePct}%"
    }
    val badgeColor = when (mode) {
        DecisionModelCodec.StudioMode.FIND_CLUTTER ->
            if (scorePct >= 70) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
        else ->
            if (scorePct >= 75) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .then(if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier)
            .clickable(onClick = onToggleSelect)
    ) {
        AsyncImage(
            model = remember(item.path) {
                ImageRequest.Builder(context)
                    .data(item.path)
                    .size(320)
                    .memoryCacheKey("tl_grid:${item.path}")
                    .crossfade(false)
                    .build()
            },
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(4.dp),
            shape = CircleShape,
            color = badgeColor.copy(alpha = 0.90f)
        ) {
            Text(
                text = scoreText,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        if (isSelected) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(18.dp)
            )
        }
        val footerText = item.assignedBucket ?: item.badges.firstOrNull().orEmpty()
        if (footerText.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.70f))))
                    .padding(horizontal = 5.dp, vertical = 3.dp)
            ) {
                Text(
                    text = footerText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StudioModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            0.8.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
