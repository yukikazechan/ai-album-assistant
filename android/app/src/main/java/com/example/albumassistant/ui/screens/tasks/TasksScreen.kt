package com.example.albumassistant.ui.screens.tasks

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.albumassistant.domain.model.TaskInfo
import com.example.albumassistant.domain.model.TaskStatus
import com.example.albumassistant.domain.model.formatTaskDuration
import com.example.albumassistant.domain.model.formatTaskSpeed
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.ui.components.CrossFolderOrganizeBottomSheet
import com.example.albumassistant.ui.components.CrossFolderTagBottomSheet
import com.example.albumassistant.ui.components.TaxonomyNormalizationReportDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.size

/**
 * 任务管理页面
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(
    onOpenAssistant: () -> Unit = {},
    pendingTaskAction: String? = null,
    onPendingTaskActionConsumed: () -> Unit = {},
    onNavigateToPath: ((String) -> Unit)? = null,
    viewModel: TasksViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    
    val taskResultsMap by viewModel.taskResultsMap.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showBatchToolsMenu by remember { mutableStateOf(false) }
    var showCloudGuardSheet by remember { mutableStateOf(false) }
    var activeSmartToolMode by remember { mutableStateOf<com.example.albumassistant.data.service.DecisionModelCodec.StudioMode?>(null) }
    val cloudGuardConfig by viewModel.cloudGuardConfig.collectAsState()
    val cloudGuardScanProgress by viewModel.cloudGuardScanProgress.collectAsState()
    val cloudGuardPreviewResult by viewModel.cloudGuardPreviewResult.collectAsState()
    val cloudGuardCommitSummary by viewModel.cloudGuardCommitSummary.collectAsState()
    val cloudGuardDiagnosticResult by viewModel.cloudGuardDiagnosticResult.collectAsState()
    val isDiagnosingCloudGuard by viewModel.isDiagnosingCloudGuard.collectAsState()
    val cloudGuardAuditLogs by viewModel.cloudGuardAuditLogs.collectAsState()
    val cloudGuardSafeCacheCount by viewModel.cloudGuardSafeCacheCount.collectAsState()
    val cloudGuardExemptCount by viewModel.cloudGuardExemptCount.collectAsState()
    val installedOnnxPackages by viewModel.installedOnnxPackages.collectAsState()
    val installedMnnPackages by viewModel.installedMnnPackages.collectAsState()
    val onnxDownloadProgress by viewModel.onnxDownloadProgress.collectAsState()
    val decisionStudioRunState by viewModel.decisionStudioRunState.collectAsState()
    val decisionStudioLastResult by viewModel.decisionStudioLastResult.collectAsState()
    val activeDecisionModelLabel by viewModel.activeDecisionModelLabel.collectAsState()
    val historyTaskCount = remember(uiState.tasks) { uiState.tasks.count { !it.isActive } }

    androidx.compose.runtime.LaunchedEffect(pendingTaskAction) {
        val raw = pendingTaskAction ?: return@LaunchedEffect
        when (raw.substringBefore('#')) {
            "batch_tag" -> viewModel.openCrossFolderTagSheet()
            "batch_organize" -> viewModel.openCrossFolderOrganizeSheet()
            "normalize" -> viewModel.normalizeAllTaxonomy()
            "clear_history" -> showClearHistoryDialog = true
        }
        onPendingTaskActionConsumed()
    }

    val taskFeedback = remember(uiState.message, uiState.error) {
        listOfNotNull(uiState.message, uiState.error).joinToString("\n").takeIf { it.isNotEmpty() }
    }
    com.example.albumassistant.ui.components.TransientSnackbarEffect(
        message = taskFeedback,
        onConsumed = { viewModel.clearMessage() },
        hostState = snackbarHostState
    )
    
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                modifier = Modifier.background(MaterialTheme.colorScheme.background),
                title = {
                    val strings = com.example.albumassistant.ui.i18n.LocalAppStrings.current
                    Text(
                        text = strings.navTasks,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                ),
                actions = {
                    // 紧凑一体化悬浮胶囊（使用 34dp 精准圆形点击区，避免 Surface(onClick) 强制撑大至 48dp 导致顶栏肥大）
                    Surface(
                        modifier = Modifier.padding(end = 10.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            // AI 助手一键入口（柔和主色高光圆按钮）
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                                    .clickable(onClick = onOpenAssistant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = "AI 助手",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 1.dp)
                                    .width(1.dp)
                                    .height(14.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            )
                            // 批量与任务维护入口（跨目录打标 / 统一整理 / 规范化分类 / 清除历史记录）
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable { showBatchToolsMenu = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (uiState.isNormalizing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(15.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            Icons.Default.AutoFixHigh,
                                            contentDescription = "批量工具与清理",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = showBatchToolsMenu,
                                    onDismissRequest = { showBatchToolsMenu = false }
                                ) {
                                    val isEnTask = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(if (isEnTask) "Cross-Folder Batch Tag" else "跨目录批量打标", style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    if (isEnTask) "Select multiple folders for unified AI tagging" else "勾选多个文件夹统一识别标签",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.Label,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showBatchToolsMenu = false
                                            viewModel.openCrossFolderTagSheet()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(if (isEnTask) "Cross-Folder Organize" else "跨目录统一整理", style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    if (isEnTask) "Archive tagged photos into one clean category tree" else "合并多目录已标图片至统一分类树",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.DriveFileMove,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showBatchToolsMenu = false
                                            viewModel.openCrossFolderOrganizeSheet()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(if (isEnTask) "Normalize Taxonomy" else "规范化全库分类", style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    if (isEnTask) "Merge duplicate and synonym category paths" else "合并中英重复与近义分类目录",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.AutoFixHigh,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        enabled = !uiState.isNormalizing,
                                        onClick = {
                                            showBatchToolsMenu = false
                                            viewModel.normalizeAllTaxonomy()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    if (isEnTask) "Local Safety & Privacy Check" else "本地重要文件与隐私安检",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    if (isEnTask) "Preview local scores before moving to Privacy Vault"
                                                    else "先扫分值再审，确认后统一进隐私相册",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.Shield,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showBatchToolsMenu = false
                                            viewModel.refreshGuardAndStudioMeta()
                                            showCloudGuardSheet = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    if (isEnTask) "Smart Clutter Cleanup" else "智能废片与临时图清理",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    if (isEnTask) "Detect blurry shots, accidental photos & temp screenshots"
                                                    else "找出模糊虚焦、误拍与临时验证码截图",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.DeleteSweep,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showBatchToolsMenu = false
                                            viewModel.refreshGuardAndStudioMeta()
                                            activeSmartToolMode = com.example.albumassistant.data.service.DecisionModelCodec.StudioMode.FIND_CLUTTER
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    if (isEnTask) "Smart Highlights & Wallpapers" else "智能选大片与壁纸",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    if (isEnTask) "Pick standout shots, wallpapers & best burst frames"
                                                    else "挑出高光大片、壁纸与连拍最清晰帧",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.AutoAwesome,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            showBatchToolsMenu = false
                                            viewModel.refreshGuardAndStudioMeta()
                                            activeSmartToolMode = com.example.albumassistant.data.service.DecisionModelCodec.StudioMode.CURATE_BEST
                                        }
                                    )
                                    if (historyTaskCount > 0) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(vertical = 4.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(
                                                        if (isEnTask) "Clear Task History ($historyTaskCount)" else "清理历史任务 ($historyTaskCount)",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                    Text(
                                                        if (isEnTask) "Clears history list only; keeps all photo tags" else "仅清任务列表，保留全部图片标签",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Default.DeleteSweep,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            },
                                            onClick = {
                                                showBatchToolsMenu = false
                                                showClearHistoryDialog = true
                                            }
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable { viewModel.refresh() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "刷新",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable { viewModel.toggleViewerBackground() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (uiState.viewerBackground == "black") Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = "切换主题",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when {
                uiState.isLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                uiState.error != null -> {
                    val isEnErr = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                    Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (isEnErr) "Failed to Load Tasks" else "无法加载任务", style = MaterialTheme.typography.titleMedium)
                        Text(uiState.error.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp))
                        TextButton(onClick = { viewModel.refresh() }) { Text(if (isEnErr) "Reload" else "重新加载") }
                    }
                }
                uiState.tasks.isEmpty() -> {
                    val isEnEmpty = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isEnEmpty) "No Tasks Yet" else "暂无任务",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (isEnEmpty) "Pick a folder in Gallery, or start cross-folder batch tagging / archiving below"
                            else "在相册中选目录，或直接发起跨目录批量打标 / 统一整理",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AssistChip(
                                onClick = { viewModel.openCrossFolderTagSheet() },
                                leadingIcon = {
                                    Icon(Icons.Default.Label, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text(if (isEnEmpty) "Batch Tag" else "跨目录打标") }
                            )
                            AssistChip(
                                onClick = { viewModel.openCrossFolderOrganizeSheet() },
                                leadingIcon = {
                                    Icon(Icons.Default.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text(if (isEnEmpty) "Batch Organize" else "跨目录整理") }
                            )
                        }
                    }
                }
                else -> {
                    val ctxTasks = androidx.compose.ui.platform.LocalContext.current
                    val lifecycleOwnerTasks = androidx.compose.ui.platform.LocalLifecycleOwner.current
                    var ignoringBatteryOpt by remember {
                        mutableStateOf(com.example.albumassistant.service.ClassificationService.isIgnoringBatteryOptimizations(ctxTasks))
                    }
                    androidx.compose.runtime.DisposableEffect(lifecycleOwnerTasks) {
                        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                ignoringBatteryOpt = com.example.albumassistant.service.ClassificationService.isIgnoringBatteryOptimizations(ctxTasks)
                            }
                        }
                        lifecycleOwnerTasks.lifecycle.addObserver(obs)
                        onDispose { lifecycleOwnerTasks.lifecycle.removeObserver(obs) }
                    }
                    val isEnTasksBanner = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = 104.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (!ignoringBatteryOpt) {
                            item(key = "battery_opt_keep_alive_banner") {
                                Surface(
                                    onClick = {
                                        com.example.albumassistant.service.ClassificationService.launchIgnoreBatteryOptimizations(ctxTasks)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f))
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (isEnTasksBanner) "Allow background execution" else "开启后台防冻结保护",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            Text(
                                                text = if (isEnTasksBanner) "Ignore battery optimization so local AI keeps running in background"
                                                else "允许忽略电池优化，防止切后台后本地模型被系统冻结",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                            )
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary
                                        ) {
                                            Text(
                                                text = if (isEnTasksBanner) "Enable" else "去开启",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        items(uiState.tasks, key = { it.id }) { task ->
                            TaskCard(
                                task = task,
                                onPause = { viewModel.pauseTask(task.id) },
                                onResume = { viewModel.resumeTask(task.id) },
                                onStop = { viewModel.stopTask(task.id) },
                                onDelete = { viewModel.deleteTask(task.id) },
                                onShowErrors = { viewModel.showTaskErrors(task.id) },
                                onRetryFailed = { viewModel.retryFailedItems(task.id) },
                                onNavigateToPath = onNavigateToPath,
                                processedImagesState = taskResultsMap[task.id],
                                onToggleResults = { viewModel.toggleTaskResults(task.id) },
                                onLoadPage = { page -> viewModel.loadTaskResultPage(task.id, page) }
                            )
                        }
                    }
                }
            }

            com.example.albumassistant.ui.components.CompactToastSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.TopCenter),
                topPadding = 8.dp
            )
        }
    }

    // 错误弹窗
    val errorDialogState by viewModel.errorDialogState.collectAsState()
    val errorDialogTaskId by viewModel.errorDialogTaskId.collectAsState()
    
    if (errorDialogState != null) {
        ErrorDialog(
            errors = errorDialogState!!,
            onRetryAll = errorDialogTaskId?.let { id -> { viewModel.retryFailedItems(id) } },
            onDismiss = { viewModel.dismissErrorDialog() }
        )
    }

    if (uiState.showNormalizationReport && uiState.lastNormalizationSummary != null) {
        TaxonomyNormalizationReportDialog(
            summary = uiState.lastNormalizationSummary!!,
            onDismiss = { viewModel.dismissNormalizationReport() }
        )
    }

    if (uiState.showCrossFolderTagSheet) {
        CrossFolderTagBottomSheet(
            folderGroups = uiState.photoFolderGroups,
            isLoadingGroups = uiState.isLoadingPhotoFolderGroups,
            isLaunching = uiState.isLaunchingCrossFolderTag,
            activeEngineSummary = uiState.activeEngineSummary,
            alistEnabled = uiState.alistEnabled,
            defaultSkipProcessed = uiState.skipProcessed,
            onDismiss = { viewModel.dismissCrossFolderTagSheet() },
            onStartTagging = { paths, mode, skip ->
                viewModel.startCrossFolderTagging(paths, mode, skip)
            }
        )
    }

    if (uiState.showCrossFolderSheet) {
        CrossFolderOrganizeBottomSheet(
            folderGroups = uiState.labeledFolderGroups,
            isLoadingGroups = uiState.isLoadingFolderGroups,
            isLaunching = uiState.isLaunchingCrossFolder,
            defaultLocalTarget = uiState.albumsRoot,
            defaultMoveMode = uiState.moveMode,
            defaultDepth = uiState.subcategoryDepth,
            onDismiss = { viewModel.dismissCrossFolderOrganizeSheet() },
            onStartOrganize = { paths, isLocal, target, move, depth, includeOrg, normFirst ->
                viewModel.startCrossFolderOrganize(
                    selectedImagePaths = paths,
                    isLocalScope = isLocal,
                    targetRootDir = target,
                    moveMode = move,
                    subcategoryDepth = depth,
                    includeAlreadyOrganized = includeOrg,
                    normalizeBeforeOrganize = normFirst
                )
            }
        )
    }

    if (showCloudGuardSheet) {
        com.example.albumassistant.ui.screens.settings.LocalCloudGuardBottomSheet(
            config = cloudGuardConfig,
            installedOnnxPackages = installedOnnxPackages,
            installedMnnPackages = installedMnnPackages,
            downloadProgress = onnxDownloadProgress,
            scanProgress = cloudGuardScanProgress,
            previewResult = cloudGuardPreviewResult,
            lastCommitSummary = cloudGuardCommitSummary,
            diagnosticResult = cloudGuardDiagnosticResult,
            isDiagnosing = isDiagnosingCloudGuard,
            auditLogs = cloudGuardAuditLogs,
            safeCacheCount = cloudGuardSafeCacheCount,
            exemptCount = cloudGuardExemptCount,
            initialTab = 1,
            onDismiss = { showCloudGuardSheet = false },
            onUpdateConfig = { transform -> viewModel.updateCloudGuardConfig(transform) },
            onDownloadPreset = { presetId -> viewModel.downloadCloudGuardPreset(presetId) },
            onPauseDownload = { viewModel.pauseOnnxDownload() },
            onRunPreviewScan = { scope -> viewModel.runLocalCloudGuardPreview(scope) },
            onCancelScan = { viewModel.cancelLocalCloudGuardSort() },
            onCommitReview = { protect, exempt -> viewModel.commitLocalCloudGuardReview(protect, exempt) },
            onDiagnoseImageBytes = { name, bytes -> viewModel.diagnoseCloudGuardImageBytes(name, bytes) },
            onUndoAuditEntry = { id -> viewModel.undoCloudGuardAuditEntry(id) },
            onUndoAuditBatch = { bid -> viewModel.undoCloudGuardAuditBatch(bid) },
            onClearSafeCache = { viewModel.clearCloudGuardSafeCache() },
            onClearExemptions = { viewModel.clearCloudGuardExemptions() }
        )
    }

    activeSmartToolMode?.let { lockedMode ->
        com.example.albumassistant.ui.components.DecisionStudioBottomSheet(
            lockedMode = lockedMode,
            runState = decisionStudioRunState,
            lastResult = decisionStudioLastResult,
            localCloudGuardEnabled = cloudGuardConfig.enabled,
            activeDecisionModelLabel = activeDecisionModelLabel,
            onDismiss = { activeSmartToolMode = null },
            onRunScan = { mode, maxPhotos, rules, buckets ->
                viewModel.runDecisionStudioScan(mode, maxPhotos, rules, buckets)
            },
            onCancelScan = { viewModel.cancelDecisionStudioScan() },
            onBatchFavorite = { viewModel.decisionStudioBatchFavorite(it) },
            onBatchTag = { paths, tag -> viewModel.decisionStudioBatchTag(paths, tag) },
            onBatchMoveToAlbum = { paths, album -> viewModel.decisionStudioBatchMoveToAlbum(paths, album) },
            onBatchDelete = { viewModel.decisionStudioBatchDelete(it) }
        )
    }

    if (showClearHistoryDialog) {
        val isEnDlg = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text(if (isEnDlg) "Clear Task History" else "清除历史任务记录") },
            text = {
                Text(
                    if (isEnDlg) {
                        "Clear $historyTaskCount completed/errored task record(s)?\n\nRunning or paused tasks will not be interrupted, and all photo categories and tags are preserved."
                    } else {
                        "确定清除 $historyTaskCount 条已完成/出错的历史任务记录吗？\n\n运行中或已暂停的任务不会被中断，已生成的图片分类与标签数据也会完整保留。"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearHistoryDialog = false
                        viewModel.clearHistoryTasks()
                    }
                ) {
                    Text(if (isEnDlg) "Clear" else "确认清除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text(if (isEnDlg) "Cancel" else "取消")
                }
            }
        )
    }
}

/**
 * 任务卡片
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskCard(
    task: TaskInfo,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit,
    onShowErrors: () -> Unit,
    onRetryFailed: () -> Unit = {},
    onNavigateToPath: ((String) -> Unit)? = null,
    processedImagesState: TasksViewModel.TaskResultState? = null,
    onToggleResults: () -> Unit = {},
    onLoadPage: (Int) -> Unit = {}
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val isTagTransformTask = task.taskMode == "tag_translate"
    val isFormatConvertTask = task.taskMode == com.example.albumassistant.data.service.TaskManagerService.TASK_MODE_FORMAT_CONVERT
    val isStatsLogTask = isTagTransformTask || isFormatConvertTask
    val taskModeLabel = when {
        isFormatConvertTask -> if (isEn) "Format Convert" else "格式转换"
        isTagTransformTask && task.tagTransformMode == com.example.albumassistant.data.service.TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN ->
            if (isEn) "Restore Tags" else "还原原标签"
        isTagTransformTask && task.tagTransformMode == com.example.albumassistant.data.service.TaskManagerService.TAG_TRANSFORM_BILINGUAL ->
            if (isEn) "Bilingual Tags" else "标签转双语"
        isTagTransformTask -> if (isEn) "Tag Localize" else "标签中文化"
        task.taskMode == "tag_only" -> if (isEn) "Tag Only" else "仅标签"
        task.taskMode == "organize" -> if (isEn) "Organize Only" else "仅整理"
        task.taskMode == "full" -> if (isEn) "Full Pipeline" else "完整处理"
        else -> task.taskMode
    }
    val statusLabel = if (isEn) {
        when (task.status) {
            TaskStatus.IDLE -> "Idle"
            TaskStatus.SCANNING -> "Scanning"
            TaskStatus.RUNNING -> "Running"
            TaskStatus.PAUSED -> "Paused"
            TaskStatus.COMPLETED -> "Completed"
            TaskStatus.ERROR -> "Error"
        }
    } else {
        task.status.displayName
    }
    var showTransformLogs by remember(task.id) { mutableStateOf(false) }
    val isExpanded = processedImagesState != null
    val isLiveRunning = task.status == TaskStatus.RUNNING || task.status == TaskStatus.SCANNING
    var nowMs by remember(task.id, task.status) { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(task.id, isLiveRunning) {
        if (isLiveRunning) {
            while (true) {
                nowMs = System.currentTimeMillis()
                kotlinx.coroutines.delay(1000L)
            }
        }
    }
    val effectiveElapsedMs: Long? = when {
        isLiveRunning && task.startTimeMs != null -> (nowMs - task.startTimeMs).coerceAtLeast(0L)
        task.elapsedMs != null -> task.elapsedMs
        task.startTimeMs != null && task.endTimeMs != null && task.endTimeMs >= task.startTimeMs ->
            task.endTimeMs - task.startTimeMs
        else -> null
    }
    val speedLabel = remember(effectiveElapsedMs, task.processed) {
        effectiveElapsedMs?.let { formatTaskSpeed(it, task.processed) }
    }
    val liveEtaSec: Int? = remember(isLiveRunning, effectiveElapsedMs, task.processed, task.total) {
        if (!isLiveRunning || effectiveElapsedMs == null || task.processed <= 0 || task.total <= task.processed) {
            task.estimatedTimeRemaining
        } else {
            val remaining = task.total - task.processed
            val msPerItem = effectiveElapsedMs.toDouble() / task.processed.toDouble()
            ((msPerItem * remaining) / 1000.0).toInt().coerceAtLeast(1)
        }
    }
    val startClockLabel = remember(task.startTimeMs) {
        task.startTimeMs?.let { ms ->
            runCatching {
                java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))
            }.getOrNull()
        }
    }
    
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(20.dp),
        color = when (task.status) {
            TaskStatus.COMPLETED -> MaterialTheme.colorScheme.surfaceContainerLow
            TaskStatus.ERROR -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 1.dp,
            color = when (task.status) {
                TaskStatus.RUNNING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                TaskStatus.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // 标题行：状态 + 任务模式标签
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusIcon(task.status)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = taskModeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                
                // 控制按钮
                Row {
                    if (task.failed > 0) {
                        IconButton(onClick = onShowErrors) {
                            Icon(Icons.Default.Error, contentDescription = "查看错误", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    
                    when (task.status) {
                        TaskStatus.RUNNING -> {
                            IconButton(onClick = onPause) {
                                Icon(Icons.Default.Pause, contentDescription = "暂停")
                            }
                            IconButton(onClick = onStop) {
                                Icon(Icons.Default.Stop, contentDescription = "停止")
                            }
                        }
                        TaskStatus.PAUSED -> {
                            IconButton(onClick = onResume) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "继续")
                            }
                            IconButton(onClick = onStop) {
                                Icon(Icons.Default.Stop, contentDescription = "停止")
                            }
                        }
                        else -> {}
                    }
                    // 所有状态都显示删除按钮
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "删除")
                    }
                }
            }

            // 处理模型 + 耗时标记行
            if (task.modelSummary.isNotBlank() || effectiveElapsedMs != null || startClockLabel != null) {
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (task.modelSummary.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Memory,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = task.modelSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (effectiveElapsedMs != null) {
                        val durationPrefix = if (isEn) {
                            if (isLiveRunning) "Elapsed" else "Duration"
                        } else {
                            if (isLiveRunning) "已耗时" else "总耗时"
                        }
                        val durationChipText = buildString {
                            append("$durationPrefix ${formatTaskDuration(effectiveElapsedMs)}")
                            if (!speedLabel.isNullOrBlank()) {
                                append(" · $speedLabel")
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = durationChipText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    if (!startClockLabel.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = startClockLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
            
            // 源路径展示已移除 (用户要求不显示)
            /*
            if (task.sourcePaths.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                task.sourcePaths.forEach { path ->
                    val displayPath = path.substringAfterLast("/storage/emulated/0/", path)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .let { mod ->
                                if (onNavigateToPath != null) {
                                    mod.clickable { onNavigateToPath(path) }
                                } else mod
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            modifier = Modifier.width(16.dp).height(16.dp),
                            tint = if (onNavigateToPath != null) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = displayPath,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (onNavigateToPath != null) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            */
            
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))
            
            // 进度信息 + 批次
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isEn) "Processed: ${task.processed}/${task.total}" else "已处理: ${task.processed}/${task.total}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = if (isEn) "OK: ${task.successful} | Fail: ${task.failed}" else "成功: ${task.successful} | 失败: ${task.failed}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            // 批次信息或格式转换 / 标签转换摘要行
            if (isStatsLogTask && !task.tagTransformStats.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = task.tagTransformStats,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            } else if (task.totalBatches > 0) {
                Spacer(modifier = Modifier.height(4.dp))
                val batchLineText = if (task.totalBatches <= 1 && task.total > 0) {
                    if (isEn) "Single batch · ${task.total} items" else "单批处理 · 共 ${task.total} 张"
                } else {
                    val effectivePerBatch = if (task.total > 0) minOf(task.batchSize, task.total) else task.batchSize
                    val safeCurBatch = task.currentBatch.coerceIn(0, task.totalBatches)
                    if (isEn) "Batch $safeCurBatch/${task.totalBatches} · $effectivePerBatch/batch"
                    else "批次 $safeCurBatch/${task.totalBatches} · 每批 $effectivePerBatch 张"
                }
                Text(
                    text = batchLineText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (task.stage1SettledCount > 0 || task.stage2RefinedCount > 0) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (isEn) {
                            "Two-Stage: Stage 1 ${task.stage1SettledCount} · Refined ${task.stage2RefinedCount}"
                        } else {
                            "两步分流：初筛直出 ${task.stage1SettledCount} 张 · 精标 ${task.stage2RefinedCount} 张"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            // 进度条
            LinearProgressIndicator(
                progress = { task.progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(CircleShape),
                strokeCap = StrokeCap.Round,
                color = when (task.status) {
                    TaskStatus.ERROR -> MaterialTheme.colorScheme.error
                    TaskStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.tertiary
                }
            )
            
            // 预计剩余时间（运行中实时估算）
            liveEtaSec?.let { eta ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (isEn) "ETA: ${formatDuration(eta, true)}" else "预计剩余: ${formatDuration(eta, false)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            // 错误信息（任务级）
            task.error?.let { error ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // 失败项快捷操作行（查看详情 + 一键重试失败项）
            if (task.failed > 0 && task.status != TaskStatus.RUNNING && task.status != TaskStatus.SCANNING) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isFormatConvertTask) {
                        AssistChip(
                            onClick = onRetryFailed,
                            leadingIcon = {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(
                                    if (isEn) "Retry Failed (${task.failed})" else "重试失败项 (${task.failed})",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                    TextButton(onClick = onShowErrors) {
                        Text(
                            if (isEn) "View Failure Details" else "查看失败原因",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            
            // 展开/折叠 变更明细（格式转换 / 标签转换任务）或 处理图片列表（常规分类任务）
            if (isStatsLogTask && task.tagTransformLogs.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider()
                TextButton(
                    onClick = { showTransformLogs = !showTransformLogs },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (showTransformLogs) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isFormatConvertTask) {
                            if (showTransformLogs) {
                                if (isEn) "Hide Conversion Details" else "收起转换明细"
                            } else {
                                if (isEn) "View Conversion Details (${task.tagTransformLogs.size})" else "查看转换明细 (${task.tagTransformLogs.size})"
                            }
                        } else {
                            if (showTransformLogs) {
                                if (isEn) "Hide Change Log" else "收起变更明细"
                            } else {
                                if (isEn) "View Change Log (${task.tagTransformLogs.size})" else "查看变更明细 (${task.tagTransformLogs.size})"
                            }
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                if (showTransformLogs) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            task.tagTransformLogs.forEach { line ->
                                Text(
                                    text = "• $line",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else if (!isStatsLogTask && task.processed > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider()
                
                // 展开按钮
                TextButton(
                    onClick = onToggleResults,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp 
                                      else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isExpanded) {
                            if (isEn) "Hide Processed Media" else "收起处理图片"
                        } else {
                            if (isEn) "View Processed Media (${task.processed})" else "查看处理图片 (${task.processed})"
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                
                // 展开的图片列表
                if (isExpanded && processedImagesState != null) {
                    processedImagesState.results.forEach { result ->
                        val fileName = java.io.File(result.imagePath).name
                        val category = result.category ?: if (isEn) "Uncategorized" else "未分类"
                        val statusColor = when (result.status) {
                            "completed", "success" -> MaterialTheme.colorScheme.primary
                            "error" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }

                        val normalizedImagePath = result.imagePath.removePrefix("alist://")
                        val isSourcePath = task.sourcePaths.any { src ->
                            val normalizedSrc = src.removePrefix("alist://")
                            normalizedImagePath == normalizedSrc || normalizedImagePath.startsWith(normalizedSrc.trimEnd('/') + "/")
                        }
                        val pathRole = if (isSourcePath) {
                            if (isEn) "Src" else "源"
                        } else {
                            if (isEn) "Out" else "处理"
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { mod ->
                                    if (onNavigateToPath != null) {
                                        mod.clickable { onNavigateToPath(result.imagePath) }
                                    } else mod
                                }
                                .padding(vertical = 3.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Image,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = statusColor
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = fileName,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                                color = if (onNavigateToPath != null) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = pathRole,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSourcePath) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = category,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    
                    // 分页控件
                    if (processedImagesState.totalPages > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                             IconButton(
                                 onClick = { onLoadPage(processedImagesState.page - 1) },
                                 enabled = processedImagesState.page > 1
                             ) {
                                  Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "上一页")
                             }
                             
                             Text(
                                 text = "${processedImagesState.page} / ${processedImagesState.totalPages}",
                                 style = MaterialTheme.typography.bodyMedium,
                                 modifier = Modifier.padding(horizontal = 16.dp)
                             )
                             
                             IconButton(
                                 onClick = { onLoadPage(processedImagesState.page + 1) },
                                 enabled = processedImagesState.page < processedImagesState.totalPages
                             ) {
                                  Icon(Icons.Default.KeyboardArrowRight, contentDescription = "下一页")
                             }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 状态图标
 */
@Composable
private fun StatusIcon(status: TaskStatus) {
    when (status) {
        TaskStatus.RUNNING -> CircularProgressIndicator(
            modifier = Modifier.width(24.dp).height(24.dp),
            strokeWidth = 2.dp
        )
        TaskStatus.COMPLETED -> Icon(
            Icons.Default.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        TaskStatus.ERROR -> Icon(
            Icons.Default.Error,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error
        )
        TaskStatus.PAUSED -> Icon(
            Icons.Default.Pause,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary
        )
        else -> {}
    }
}

/**
 * 格式化时长
 */
private fun formatDuration(seconds: Int, isEn: Boolean = false): String {
    return if (isEn) {
        when {
            seconds < 60 -> "${seconds}s"
            seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
            else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
        }
    } else {
        when {
            seconds < 60 -> "${seconds}秒"
            seconds < 3600 -> "${seconds / 60}分${seconds % 60}秒"
            else -> "${seconds / 3600}时${(seconds % 3600) / 60}分"
        }
    }
}

@Composable
fun ErrorDialog(
    errors: List<com.example.albumassistant.data.local.entity.ImageResultEntity>,
    onRetryAll: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = if (isEn) "Failure Details (${errors.size})" else "失败详情 (${errors.size})") },
        text = {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(errors) { error ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.1f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = java.io.File(error.imagePath).name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = error.description ?: if (isEn) "Unknown error" else "未知错误",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onRetryAll != null && errors.isNotEmpty()) {
                    androidx.compose.material3.TextButton(onClick = onRetryAll) {
                        Text(if (isEn) "Retry All Failed" else "重试全部失败项")
                    }
                }
                androidx.compose.material3.TextButton(onClick = onDismiss) {
                    Text(if (isEn) "Close" else "关闭")
                }
            }
        }
    )
}

