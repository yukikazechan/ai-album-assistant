package com.example.albumassistant.ui.screens.settings

import android.content.ComponentName
import android.content.pm.PackageManager
import android.widget.Toast

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import com.example.albumassistant.data.model.ApiProfile
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import com.example.albumassistant.ui.components.GuideAction
import com.example.albumassistant.ui.components.GuideStatusSnapshot
import com.example.albumassistant.ui.components.UsageGuideDialog
import com.example.albumassistant.ui.components.TaxonomyNormalizationReportDialog

/**
 * 设置页面
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
    hasStoragePermission: Boolean = true,
    onRequestStoragePermission: () -> Unit = {},
    onNavigateToGallery: () -> Unit = {},
    onNavigateToTasks: () -> Unit = {},
    onOpenAssistant: () -> Unit = {},
    onOpenPrivacyVault: () -> Unit = {},
    pendingSectionKey: String? = null,
    onPendingSectionConsumed: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val alistSyncConfig by viewModel.alistSyncConfig.collectAsState()
    val alistSyncState by viewModel.alistSyncState.collectAsState()
    val alistSyncLocalFolders by viewModel.alistSyncLocalFolders.collectAsState()
    val alistSyncRemoteMounts by viewModel.alistSyncRemoteMounts.collectAsState()
    val isLoadingAlistSyncMeta by viewModel.isLoadingAlistSyncMeta.collectAsState()
    var showAlistSyncSheet by remember { mutableStateOf(false) }
    val cloudGuardConfig by viewModel.cloudGuardConfig.collectAsState()
    val cloudGuardScanProgress by viewModel.cloudGuardScanProgress.collectAsState()
    val cloudGuardLastSummary by viewModel.cloudGuardLastSummary.collectAsState()
    var showCloudGuardSheet by remember { mutableStateOf(false) }
    val decisionStudioRunState by viewModel.decisionStudioRunState.collectAsState()
    val decisionStudioLastResult by viewModel.decisionStudioLastResult.collectAsState()
    var showDecisionStudioSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val mainScrollState = rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var sourceExpandSignal by remember { mutableIntStateOf(0) }
    var aiExpandSignal by remember { mutableIntStateOf(0) }
    var appearanceExpandSignal by remember { mutableIntStateOf(0) }
    var storageExpandSignal by remember { mutableIntStateOf(0) }

    // 每次回到设置页同步一次本地 ONNX / MNN 模型目录，确保后台下载完成后即时可见并激活
    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.refreshOnnxPackages()
        viewModel.refreshMnnPackages()
    }
    
    // 显示消息（先消费再弹出，切页即消且绝不重弹）
    val settingsFeedback = remember(uiState.message, uiState.error) {
        listOfNotNull(uiState.message, uiState.error).joinToString("\n").takeIf { it.isNotEmpty() }
    }
    com.example.albumassistant.ui.components.TransientSnackbarEffect(
        message = settingsFeedback,
        onConsumed = { viewModel.clearMessage() },
        hostState = snackbarHostState
    )
    
    var showUsageGuide by remember { mutableStateOf(false) }
    var showOnnxStoreSheet by remember { mutableStateOf(false) }
    var modelStoreInitialTab by remember { mutableIntStateOf(0) }
    var showOnnxTagRulesSheet by remember { mutableStateOf(false) }
    var pendingLabelAttachPkgId by remember { mutableStateOf<String?>(null) }

    val onnxModelPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importOnnxModelUri(uri)
        }
    }

    val mnnModelPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importMnnModelUri(uri)
        }
    }

    val onnxLabelPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        val targetId = pendingLabelAttachPkgId
        pendingLabelAttachPkgId = null
        if (uri != null && !targetId.isNullOrBlank()) {
            viewModel.attachOnnxLabelUri(targetId, uri)
        }
    }

    val backupExportSaf = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportDbBackupToUri(uri)
        }
    }

    val backupImportSaf = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importDbBackupFromUri(uri)
        }
    }

    val csvExportSaf = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            viewModel.exportCsvToUri(uri)
        }
    }

    val mdExportSaf = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) {
            viewModel.exportMarkdownReportToUri(uri)
        }
    }

    val openSettingsTarget: (String) -> Unit = { key ->
        when (key) {
            "source" -> {
                sourceExpandSignal++
                scope.launch {
                    kotlinx.coroutines.delay(80)
                    mainScrollState.animateScrollTo(0)
                }
            }
            "ai" -> {
                aiExpandSignal++
                scope.launch {
                    kotlinx.coroutines.delay(80)
                    mainScrollState.animateScrollTo(380)
                }
            }
            "ai_two_stage" -> {
                viewModel.updateAiRunMode(ApiProfile.AI_RUN_MODE_TWO_STAGE)
                aiExpandSignal++
                scope.launch {
                    kotlinx.coroutines.delay(80)
                    mainScrollState.animateScrollTo(380)
                }
            }
            "appearance" -> {
                appearanceExpandSignal++
                scope.launch {
                    kotlinx.coroutines.delay(100)
                    mainScrollState.animateScrollTo((mainScrollState.maxValue * 0.65f).toInt())
                }
            }
            "model_store" -> {
                modelStoreInitialTab = 0
                showOnnxStoreSheet = true
            }
            "storage" -> {
                viewModel.refreshStorageHealth()
                storageExpandSignal++
                scope.launch {
                    kotlinx.coroutines.delay(140)
                    mainScrollState.animateScrollTo(mainScrollState.maxValue)
                }
            }
        }
    }

    LaunchedEffect(pendingSectionKey) {
        if (!pendingSectionKey.isNullOrBlank()) {
            openSettingsTarget(pendingSectionKey)
            onPendingSectionConsumed()
        }
    }

    val strings = com.example.albumassistant.ui.i18n.LocalAppStrings.current
    Scaffold(
        snackbarHost = {
            com.example.albumassistant.ui.components.CompactToastSnackbarHost(
                hostState = snackbarHostState,
                bottomPadding = 84.dp
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                modifier = Modifier.background(MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        strings.settingsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    scrolledContainerColor = androidx.compose.ui.graphics.Color.Transparent
                ),
                actions = {
                    TextButton(onClick = {
                        viewModel.refreshStorageHealth()
                        showUsageGuide = true
                    }) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.quickGuide)
                    }
                }
            )
        }
    ) { paddingValues ->
        val llmProfiles = remember(uiState.apiProfiles) {
            uiState.apiProfiles.filter { ApiProfile.isGenerativeProvider(it.safeProvider) }
        }
        val decisionProfiles = remember(uiState.apiProfiles) {
            uiState.apiProfiles.filter { ApiProfile.isDecisionProvider(it.safeProvider) }
        }
        val activeOnnxPkg = remember(uiState.onnxPackages, uiState.activeOnnxPackageId) {
            uiState.onnxPackages.find { it.id == uiState.activeOnnxPackageId } ?: uiState.onnxPackages.firstOrNull()
        }
        val activeMnnPkg = remember(uiState.mnnPackages, uiState.activeMnnPackageId) {
            uiState.mnnPackages.find { it.id == uiState.activeMnnPackageId } ?: uiState.mnnPackages.firstOrNull()
        }
        val effectiveModeLabel = remember(
            uiState.aiRunMode,
            uiState.localOfflineEngine,
            uiState.enableLocalOnnxPreScreen,
            uiState.onnxPackages
        ) {
            val base = when (uiState.aiRunMode) {
                ApiProfile.AI_RUN_MODE_DECISION -> "决策极速（0 输出 · 无描述）"
                ApiProfile.AI_RUN_MODE_TWO_STAGE -> "智能两步（决策预筛 + 大模型）"
                ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> when (uiState.localOfflineEngine) {
                    ApiProfile.LOCAL_ENGINE_MNN -> "本地 MNN 视觉大模型离线看图"
                    ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN -> "本地离线两步（ONNX 初筛 + MNN 精标）"
                    else -> "使用本地 ONNX 模型离线推理"
                }
                else -> "大模型精标（Schema 结构化）"
            }
            if (uiState.aiRunMode != ApiProfile.AI_RUN_MODE_LOCAL_ONNX &&
                uiState.enableLocalOnnxPreScreen &&
                uiState.onnxPackages.isNotEmpty()
            ) {
                "ONNX 初筛 → $base"
            } else base
        }
        val heroTitle = when (uiState.aiRunMode) {
            ApiProfile.AI_RUN_MODE_DECISION -> ApiProfile.shortBadgeFor(uiState.decisionProvider)
            ApiProfile.AI_RUN_MODE_TWO_STAGE -> "${ApiProfile.shortBadgeFor(uiState.decisionProvider)} → ${ApiProfile.shortBadgeFor(uiState.provider)}"
            ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> when (uiState.localOfflineEngine) {
                ApiProfile.LOCAL_ENGINE_MNN -> "本地 MNN 视觉大模型"
                ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN -> "离线两步 · ONNX → MNN"
                else -> "本地 ONNX 离线引擎"
            }
            else -> ApiProfile.shortBadgeFor(uiState.provider)
        }
        val isEn = strings.isEnglish
        val heroSubtitle = when (uiState.aiRunMode) {
            ApiProfile.AI_RUN_MODE_DECISION -> uiState.decisionModelName.ifBlank { ApiProfile.defaultModelFor(uiState.decisionProvider) }
            ApiProfile.AI_RUN_MODE_TWO_STAGE -> "${uiState.decisionModelName.ifBlank { ApiProfile.defaultModelFor(uiState.decisionProvider) }} → ${uiState.modelName.ifBlank { ApiProfile.defaultModelFor(uiState.provider) }}"
            ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> when (uiState.localOfflineEngine) {
                ApiProfile.LOCAL_ENGINE_MNN -> activeMnnPkg?.let { "${it.name} (${it.sizeDisplayText})" }
                    ?: if (isEn) "No local MNN vision model downloaded" else "尚未下载本地 MNN 视觉大模型"
                ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN -> {
                    val o = activeOnnxPkg?.name ?: if (isEn) "No ONNX" else "未装 ONNX"
                    val m = activeMnnPkg?.name ?: if (isEn) "No MNN" else "未装 MNN"
                    "$o → $m"
                }
                else -> activeOnnxPkg?.let { "${it.name} (${it.tagCount} ${if (isEn) "tags" else "标签"})" }
                    ?: if (isEn) "No local ONNX model installed" else "尚未导入或下载本地 ONNX 模型"
            }
            else -> uiState.modelName.ifBlank { ApiProfile.defaultModelFor(uiState.provider) }
        }
        val isProfileReady = when (uiState.aiRunMode) {
            ApiProfile.AI_RUN_MODE_DECISION -> uiState.decisionApiKey.isNotBlank()
            ApiProfile.AI_RUN_MODE_TWO_STAGE -> uiState.decisionApiKey.isNotBlank() && uiState.apiKey.isNotBlank()
            ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> when (uiState.localOfflineEngine) {
                ApiProfile.LOCAL_ENGINE_MNN -> activeMnnPkg != null && (uiState.mnnDeviceCapability?.nativeLibraryLoaded != false)
                ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN -> activeOnnxPkg != null && activeMnnPkg != null && (uiState.mnnDeviceCapability?.nativeLibraryLoaded != false)
                else -> activeOnnxPkg != null
            }
            else -> uiState.apiKey.isNotBlank()
        }
        val readyBadgeText = when (uiState.aiRunMode) {
            ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> if (isProfileReady) (if (isEn) "Offline Ready" else "离线就绪") else (if (isEn) "Get Model" else "待下载模型")
            ApiProfile.AI_RUN_MODE_TWO_STAGE -> if (isProfileReady) (if (isEn) "Dual Ready" else "双模型就绪") else (if (isEn) "Keys Needed" else "待补齐 Key")
            else -> if (isProfileReady) (if (isEn) "Key Ready" else "已配置 Key") else (if (isEn) "No Key" else "未填 Key")
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(mainScrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 2026 配置状态总览卡片
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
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
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = heroTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = heroSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (isProfileReady) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            }
                        ) {
                            Text(
                                text = readyBadgeText,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                                color = if (isProfileReady) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = effectiveModeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = if (uiState.sourceMode == "alist") {
                                    if (isEn) "Source: Local + AList" else "图源：本地 + AList"
                                } else {
                                    if (isEn) "Source: Local Storage" else "图源：本地存储"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            SettingsGroupLabel(strings.groupSourceAndModels)
            // 数据源配置 (AList / 本地)
            SettingsSection(
                title = strings.sectionPhotoSource,
                description = strings.sectionPhotoSourceDesc,
                icon = Icons.Default.Storage,
                externalExpandSignal = sourceExpandSignal
            ) {
                // Data Source Selection（可并存：本地始终可用，AList 按开关启用）
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEn) "Local Storage" else "本地存储",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (isEn) "Automatically scans on-device photos & videos (always enabled)"
                                else "自动扫描设备上的图片和视频（始终可用）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = true,
                            onCheckedChange = null,
                            enabled = false
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEn) "AList Cloud Drive" else "AList 网盘",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (uiState.sourceMode == "alist") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (isEn) "Connect remote AList drive alongside local storage"
                                else "连接远程 AList 服务读取文件（可与本地同时使用）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.sourceMode == "alist",
                            onCheckedChange = { enabled ->
                                viewModel.updateSourceMode(if (enabled) "alist" else "local")
                            }
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // AList Configuration (Visible if AList selected or expanded)
                // If sourceMode is 'alist', we show config by default or keep it expandable?
                // Better to show it if AList is active, or allow expanding for setup.
                val isAlistActive = uiState.sourceMode == "alist"
                var isAlistExpanded by remember(isAlistActive) { mutableStateOf(isAlistActive) }
                
                Card(
                    colors = CardDefaults.outlinedCardColors(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Header / Toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isAlistExpanded = !isAlistExpanded }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.CloudQueue,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "AList 网盘",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Icon(
                                if (isAlistExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (isAlistExpanded) "收起" else "展开"
                            )
                        }
                        
                        // Expanded Content
                        AnimatedVisibility(visible = isAlistExpanded) {
                            val isEnAlist = strings.isEnglish
                            Column(
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                            ) {
                                OutlinedTextField(
                                    value = uiState.alistUrl,
                                    onValueChange = { viewModel.updateAlistUrl(it) },
                                    label = { Text(if (isEnAlist) "AList Server URL" else "AList 地址") },
                                    placeholder = { Text("http://alist:5244") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = uiState.alistUsername,
                                    onValueChange = { viewModel.updateAlistUsername(it) },
                                    label = { Text(if (isEnAlist) "Username" else "用户名") },
                                    placeholder = { Text("admin") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = uiState.alistPassword,
                                    onValueChange = { viewModel.updateAlistPassword(it) },
                                    label = { Text(if (isEnAlist) "Password" else "密码") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = uiState.alistToken,
                                    onValueChange = { viewModel.updateAlistToken(it) },
                                    label = {
                                        Text(
                                            if (isEnAlist) "Token (optional; auto-refreshed on login)"
                                            else "Token（可选；已填账号密码时登录会自动刷新）"
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation()
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                
                                // 登录按钮
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.align(Alignment.CenterEnd),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SaveStateDot(isSaving = uiState.isSaving)
                                        Button(
                                            onClick = { viewModel.loginAlist() },
                                            enabled = !uiState.isSaving && uiState.alistUrl.isNotEmpty()
                                        ) {
                                            Text(if (isEnAlist) "Login / Test Connection" else "登录 / 检查连接")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(12.dp))

            // v3.0.2: 本机相册自动云同步至 AList（支持机型目录隔离、自定义备份路径与同步空间占用展示；随照片来源开关联动）
            val isAlistSyncReady = uiState.sourceMode == "alist" && uiState.alistUrl.isNotBlank()
            AlistAutoSyncCard(
                alistConfigured = isAlistSyncReady,
                config = alistSyncConfig,
                runtimeState = alistSyncState,
                isEnglish = strings.isEnglish,
                onOpenConfigSheet = { showAlistSyncSheet = true },
                onSyncNow = { viewModel.triggerAlistSyncNow() },
                onStopSync = { viewModel.stopAlistSync() },
                onToggleEnabled = { enabled ->
                    if (!isAlistSyncReady && enabled) {
                        viewModel.triggerAlistSyncNow()
                    } else {
                        viewModel.updateAlistSyncConfig { it.copy(enabled = enabled) }
                    }
                }
            )
            
            Spacer(modifier = Modifier.height(16.dp))
            
            // AI 模型配置（按运行策略上下文动态扁平呈现，彻底消除多重嵌套卡片）
            val aiSectionDescription = remember(
                strings.isEnglish,
                uiState.aiRunMode,
                uiState.provider,
                uiState.modelName,
                uiState.decisionProvider,
                uiState.decisionModelName,
                uiState.localOfflineEngine,
                activeOnnxPkg,
                activeMnnPkg
            ) {
                val en = strings.isEnglish
                when (uiState.aiRunMode) {
                    ApiProfile.AI_RUN_MODE_DECISION ->
                        "${if (en) "Decision Fast" else "决策极速"} · ${uiState.decisionModelName.ifBlank { ApiProfile.defaultModelFor(uiState.decisionProvider) }}"
                    ApiProfile.AI_RUN_MODE_TWO_STAGE ->
                        if (en) "Two-Stage · Decision + VLM" else "智能两步 · 决策与大模型协同"
                    ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> when (uiState.localOfflineEngine) {
                        ApiProfile.LOCAL_ENGINE_MNN ->
                            "${if (en) "Local MNN" else "本地 MNN"} · ${activeMnnPkg?.name ?: if (en) "No VLM installed" else "暂未安装视觉模型"}"
                        ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN ->
                            "${if (en) "Offline Two-Stage" else "离线两步"} · ${activeOnnxPkg?.name ?: "ONNX"} → ${activeMnnPkg?.name ?: "MNN"}"
                        else ->
                            "${if (en) "Local ONNX" else "本地 ONNX"} · ${activeOnnxPkg?.name ?: if (en) "No model installed" else "暂未安装模型"}"
                    }
                    else ->
                        "${if (en) "Cloud VLM" else "大模型精标"} · ${uiState.modelName.ifBlank { ApiProfile.defaultModelFor(uiState.provider) }}"
                }
            }
            SettingsSection(
                title = strings.sectionAiModels,
                description = aiSectionDescription,
                icon = Icons.Default.Memory,
                externalExpandSignal = aiExpandSignal
            ) {
                var twoStageSelectedTab by rememberSaveable { mutableIntStateOf(0) }

                // 1. 运行策略四选一
                AiRunModeGridSelector(
                    selectedMode = uiState.aiRunMode,
                    onSelectMode = { viewModel.updateAiRunMode(it) }
                )

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.padding(vertical = 14.dp)
                )

                // 2. 上下文感知配置面板：仅展示当前运行策略所需的模型配置，不堆叠多余卡片
                AnimatedContent(
                    targetState = uiState.aiRunMode,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "ai_run_mode_panel"
                ) { runMode ->
                    when (runMode) {
                        ApiProfile.AI_RUN_MODE_LLM -> {
                            val enAi = strings.isEnglish
                            FlatModelConfigPanel(
                                slotTitle = if (enAi) "Vision LLM Profile" else "大模型配置",
                                slotHint = if (enAi) "Generates detailed subject subcategories, rich tags and natural captions with structured schema output."
                                else "生成作品/角色子分类、多语言标签与画面描述，支持 Schema 强结构化输出。",
                                accentColor = MaterialTheme.colorScheme.primary,
                                allowedProviders = ApiProfile.GENERATIVE_PROVIDERS,
                                profiles = llmProfiles,
                                activeProfileId = uiState.activeProfileId,
                                provider = uiState.provider,
                                baseUrl = uiState.modelBaseUrl,
                                apiKey = uiState.apiKey,
                                modelName = uiState.modelName,
                                models = uiState.models,
                                isSaving = uiState.isSaving,
                                isTesting = uiState.isTestingConnection,
                                probe = uiState.connectionProbe,
                                onSelectProfile = { viewModel.selectProfile(it) },
                                onAddProfile = { name, p -> viewModel.addProfile(ApiProfile.createForProvider(p, name)) },
                                onDeleteProfile = { viewModel.deleteProfile(it) },
                                onProviderChanged = { viewModel.updateProvider(it) },
                                onBaseUrlChanged = { viewModel.updateModelBaseUrl(it) },
                                onApiKeyChanged = { viewModel.updateApiKey(it) },
                                onModelNameChanged = { viewModel.updateModelName(it) },
                                onFetchModels = { viewModel.fetchModels() },
                                onTestConnection = { viewModel.testAiConnection() },
                                extraContent = {
                                    CollapsibleAdvancedPromptRow(
                                        customPrompt = uiState.customPrompt,
                                        onCustomPromptChanged = { viewModel.updateCustomPrompt(it) },
                                        promptBuilderContent = {
                                            PromptBuilder(onPromptGenerated = { viewModel.updateCustomPrompt(it) })
                                        }
                                    )
                                }
                            )
                        }

                        ApiProfile.AI_RUN_MODE_DECISION -> {
                            val enAi = strings.isEnglish
                            FlatModelConfigPanel(
                                slotTitle = if (enAi) "Decision Model Profile" else "决策模型配置",
                                slotHint = if (enAi) "Single-step primary category + up to 128 candidate tags + 6-tier calibrated NSFW (no captions)."
                                else "单步输出主分类 + 最多 128 项候选标签 + 6 档校准 NSFW，不生成描述。",
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                allowedProviders = ApiProfile.CLOUD_DECISION_PROVIDERS,
                                profiles = decisionProfiles,
                                activeProfileId = uiState.decisionProfileId,
                                provider = uiState.decisionProvider,
                                baseUrl = uiState.decisionBaseUrl,
                                apiKey = uiState.decisionApiKey,
                                modelName = uiState.decisionModelName,
                                models = uiState.decisionModels,
                                isSaving = uiState.isSaving,
                                isTesting = uiState.isTestingDecisionConnection,
                                probe = uiState.decisionConnectionProbe,
                                onSelectProfile = { viewModel.selectDecisionProfile(it) },
                                onAddProfile = { name, p -> viewModel.addProfile(ApiProfile.createForProvider(p, name)) },
                                onDeleteProfile = { viewModel.deleteProfile(it) },
                                onProviderChanged = { viewModel.updateDecisionProvider(it) },
                                onBaseUrlChanged = { viewModel.updateDecisionBaseUrl(it) },
                                onApiKeyChanged = { viewModel.updateDecisionApiKey(it) },
                                onModelNameChanged = { viewModel.updateDecisionModelName(it) },
                                onFetchModels = { viewModel.fetchDecisionModels() },
                                onTestConnection = { viewModel.testDecisionConnection() },
                                extraContent = {
                                    Decision2PowerStrip(
                                        provider = uiState.decisionProvider,
                                        currentModel = uiState.decisionModelName,
                                        onSelectModel = { viewModel.updateDecisionModelName(it) },
                                        onOpenDecisionStudio = { showDecisionStudioSheet = true }
                                    )
                                }
                            )
                        }

                        ApiProfile.AI_RUN_MODE_TWO_STAGE -> {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                TwoStageStrategySelectorCard(
                                    selectedStrategy = uiState.twoStageStrategy,
                                    isOfflineMode = false,
                                    onSelectStrategy = { viewModel.updateTwoStageStrategy(it) }
                                )
                                TwoStageSegmentSwitcher(
                                    selectedStage = twoStageSelectedTab,
                                    decisionReady = uiState.decisionApiKey.isNotBlank(),
                                    llmReady = uiState.apiKey.isNotBlank(),
                                    onSelectStage = { twoStageSelectedTab = it }
                                )

                                if (twoStageSelectedTab == 0) {
                                    val enTwo = strings.isEnglish
                                    FlatModelConfigPanel(
                                        slotTitle = if (enTwo) "Stage 1 · Decision Model" else "Stage 1 · 决策模型",
                                        slotHint = if (enTwo) "Sets reliable primary categories, up to 128 tags & calibrated NSFW, or fast-routes routine photos."
                                        else "定主分类框架与 6 档校准 NSFW（最多 128 组标签），或在分流模式下直出常规图。",
                                        accentColor = MaterialTheme.colorScheme.tertiary,
                                        allowedProviders = ApiProfile.CLOUD_DECISION_PROVIDERS,
                                        profiles = decisionProfiles,
                                        activeProfileId = uiState.decisionProfileId,
                                        provider = uiState.decisionProvider,
                                        baseUrl = uiState.decisionBaseUrl,
                                        apiKey = uiState.decisionApiKey,
                                        modelName = uiState.decisionModelName,
                                        models = uiState.decisionModels,
                                        isSaving = uiState.isSaving,
                                        isTesting = uiState.isTestingDecisionConnection,
                                        probe = uiState.decisionConnectionProbe,
                                        onSelectProfile = { viewModel.selectDecisionProfile(it) },
                                        onAddProfile = { name, p -> viewModel.addProfile(ApiProfile.createForProvider(p, name)) },
                                        onDeleteProfile = { viewModel.deleteProfile(it) },
                                        onProviderChanged = { viewModel.updateDecisionProvider(it) },
                                        onBaseUrlChanged = { viewModel.updateDecisionBaseUrl(it) },
                                        onApiKeyChanged = { viewModel.updateDecisionApiKey(it) },
                                        onModelNameChanged = { viewModel.updateDecisionModelName(it) },
                                        onFetchModels = { viewModel.fetchDecisionModels() },
                                        onTestConnection = { viewModel.testDecisionConnection() },
                                        extraContent = {
                                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Decision2PowerStrip(
                                                    provider = uiState.decisionProvider,
                                                    currentModel = uiState.decisionModelName,
                                                    onSelectModel = { viewModel.updateDecisionModelName(it) },
                                                    onOpenDecisionStudio = { showDecisionStudioSheet = true }
                                                )
                                                TwoStageDetailCategoryPicker(
                                                    selectedCategories = uiState.detailCategories,
                                                    onToggleCategory = { viewModel.toggleDetailCategory(it) }
                                                )
                                            }
                                        }
                                    )
                                } else {
                                    val enTwo = strings.isEnglish
                                    FlatModelConfigPanel(
                                        slotTitle = if (enTwo) "Stage 2 · Vision LLM" else "Stage 2 · 视觉大模型",
                                        slotHint = if (enTwo) "Refines specific characters/works, detailed tags & natural captions guided by Stage 1."
                                        else "承接 Stage 1 框架进一步提取细分作品/角色子分类、精细标签与自然描述。",
                                        accentColor = MaterialTheme.colorScheme.primary,
                                        allowedProviders = ApiProfile.GENERATIVE_PROVIDERS,
                                        profiles = llmProfiles,
                                        activeProfileId = uiState.activeProfileId,
                                        provider = uiState.provider,
                                        baseUrl = uiState.modelBaseUrl,
                                        apiKey = uiState.apiKey,
                                        modelName = uiState.modelName,
                                        models = uiState.models,
                                        isSaving = uiState.isSaving,
                                        isTesting = uiState.isTestingConnection,
                                        probe = uiState.connectionProbe,
                                        onSelectProfile = { viewModel.selectProfile(it) },
                                        onAddProfile = { name, p -> viewModel.addProfile(ApiProfile.createForProvider(p, name)) },
                                        onDeleteProfile = { viewModel.deleteProfile(it) },
                                        onProviderChanged = { viewModel.updateProvider(it) },
                                        onBaseUrlChanged = { viewModel.updateModelBaseUrl(it) },
                                        onApiKeyChanged = { viewModel.updateApiKey(it) },
                                        onModelNameChanged = { viewModel.updateModelName(it) },
                                        onFetchModels = { viewModel.fetchModels() },
                                        onTestConnection = { viewModel.testAiConnection() },
                                        extraContent = {
                                            CollapsibleAdvancedPromptRow(
                                                customPrompt = uiState.customPrompt,
                                                onCustomPromptChanged = { viewModel.updateCustomPrompt(it) },
                                                promptBuilderContent = {
                                                    PromptBuilder(onPromptGenerated = { viewModel.updateCustomPrompt(it) })
                                                }
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        else -> {
                            LocalOfflineWorkspacePanel(
                                selectedEngine = uiState.localOfflineEngine,
                                onSelectEngine = { viewModel.updateLocalOfflineEngine(it) },
                                onnxPackages = uiState.onnxPackages,
                                activeOnnxPackageId = uiState.activeOnnxPackageId,
                                isImportingOnnx = uiState.isImportingOnnx,
                                isTestingOnnx = uiState.isTestingConnection,
                                onnxDownloadProgress = uiState.onnxDownloadProgress,
                                tagRules = uiState.onnxTagRules,
                                onOpenStoreForTab = { tab ->
                                    modelStoreInitialTab = tab
                                    showOnnxStoreSheet = true
                                },
                                onImportOnnxLocal = { onnxModelPicker.launch(arrayOf("*/*")) },
                                onOpenTagRules = { showOnnxTagRulesSheet = true },
                                onPauseOnnxDownload = { viewModel.cancelOnnxDownload() },
                                onSelectOnnxPackage = { viewModel.selectOnnxPackage(it) },
                                onInspectOnnxLabel = { pkgId ->
                                    viewModel.openOnnxLabelTableInspector(pkgId)
                                },
                                onVerifyOnnxPackage = { viewModel.verifyOnnxPackage(it) },
                                onDeleteOnnxPackage = { viewModel.deleteOnnxPackage(it) },
                                mnnPackages = uiState.mnnPackages,
                                activeMnnPackageId = uiState.activeMnnPackageId,
                                mnnBackend = uiState.mnnBackend,
                                mnnImageSize = uiState.thumbSize.coerceIn(336, 512),
                                mnnDeviceCapability = uiState.mnnDeviceCapability,
                                isImportingMnn = uiState.isImportingMnn,
                                isTestingMnn = uiState.isTestingMnn,
                                mnnDownloadProgress = uiState.mnnDownloadProgress,
                                onImportMnnZip = { mnnModelPicker.launch(arrayOf("application/zip", "*/*")) },
                                onPauseMnnDownload = { viewModel.cancelMnnDownload() },
                                onSelectMnnPackage = { viewModel.selectMnnPackage(it) },
                                onVerifyMnnPackage = { viewModel.verifyMnnPackage(it) },
                                onDeleteMnnPackage = { viewModel.deleteMnnPackage(it) },
                                onUpdateMnnBackend = { viewModel.updateMnnBackend(it) },
                                onUpdateMnnImageSize = { viewModel.updateMnnImageSize(it) },
                                customPrompt = uiState.customPrompt,
                                onCustomPromptChanged = { viewModel.updateCustomPrompt(it) },
                                detailCategories = uiState.detailCategories,
                                onToggleDetailCategory = { viewModel.toggleDetailCategory(it) },
                                twoStageStrategy = uiState.twoStageStrategy,
                                onSelectTwoStageStrategy = { viewModel.updateTwoStageStrategy(it) },
                                promptBuilderContent = {
                                    PromptBuilder(onPromptGenerated = { viewModel.updateCustomPrompt(it) })
                                }
                            )
                        }
                    }
                }

                // 2.5 独立共享标签体系与 AI 中文化入口（大模型 / 决策模型 / 两步分流 / 本地 ONNX 全模式互通）
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    onClick = { showOnnxTagRulesSheet = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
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
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Translate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "标签体系与语言",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = uiState.onnxTagRules.summaryForRunMode(
                                    aiRunMode = uiState.aiRunMode,
                                    activeOnnxTagCount = activeOnnxPkg?.tagCount ?: 0,
                                    localOfflineEngine = uiState.localOfflineEngine
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "词表",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // 2.6 本地 ONNX 防上云防火墙入口（重要文件与隐私图片先分出，绝不上传至在线云端模型）
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    onClick = { showCloudGuardSheet = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (cloudGuardConfig.enabled) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    border = BorderStroke(
                        1.dp,
                        if (cloudGuardConfig.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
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
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (cloudGuardConfig.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = if (cloudGuardConfig.enabled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEn) "Local Cloud-Upload Guard" else "本地防上云防火墙",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (cloudGuardConfig.enabled) {
                                    val docTxt = when (cloudGuardConfig.safeDocAction) {
                                        com.example.albumassistant.data.service.CloudGuardAction.PRIVACY_VAULT -> "重要文件→隐私相册"
                                        com.example.albumassistant.data.service.CloudGuardAction.MOVE_TO_ALBUM -> "重要文件→独立相册"
                                        com.example.albumassistant.data.service.CloudGuardAction.SKIP_ONLY -> "重要文件→仅拦截"
                                    }
                                    val nsfwTxt = when (cloudGuardConfig.safeNsfwAction) {
                                        com.example.albumassistant.data.service.CloudGuardAction.PRIVACY_VAULT -> "隐私图→隐私相册"
                                        com.example.albumassistant.data.service.CloudGuardAction.MOVE_TO_ALBUM -> "隐私图→独立相册"
                                        com.example.albumassistant.data.service.CloudGuardAction.SKIP_ONLY -> "隐私图→仅拦截"
                                    }
                                    "已开启：$docTxt / $nsfwTxt"
                                } else {
                                    "未开启：本地 ONNX 先分流重要文件与隐私图，不上云识别"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (cloudGuardConfig.enabled) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = if (cloudGuardConfig.enabled) "已开启" else "配置",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (cloudGuardConfig.enabled) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // 3. 云端模式底部的单行紧凑 ONNX 初筛开关（默认收起，开启或下载中才展开）
                if (uiState.aiRunMode != ApiProfile.AI_RUN_MODE_LOCAL_ONNX) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                    LocalOnnxPreScreenStrip(
                        enabled = uiState.enableLocalOnnxPreScreen,
                        activePackage = activeOnnxPkg,
                        downloadProgress = uiState.onnxDownloadProgress,
                        onToggleEnabled = { viewModel.updateEnableLocalOnnxPreScreen(it) }
                    ) {
                        LocalOnnxModelsPanel(
                            packages = uiState.onnxPackages,
                            activePackageId = uiState.activeOnnxPackageId,
                            isImporting = uiState.isImportingOnnx,
                            isTesting = uiState.isTestingConnection,
                            downloadProgress = uiState.onnxDownloadProgress,
                            tagRules = uiState.onnxTagRules,
                            showHeader = false,
                            onOpenStore = {
                                modelStoreInitialTab = 0
                                showOnnxStoreSheet = true
                            },
                            onImportLocal = { onnxModelPicker.launch(arrayOf("*/*")) },
                            onOpenTagRules = { showOnnxTagRulesSheet = true },
                            onPauseDownload = { viewModel.cancelOnnxDownload() },
                            onSelectPackage = { viewModel.selectOnnxPackage(it) },
                            onAttachLabel = { pkgId ->
                                viewModel.openOnnxLabelTableInspector(pkgId)
                            },
                            onVerifyPackage = { viewModel.verifyOnnxPackage(it) },
                            onDeletePackage = { viewModel.deleteOnnxPackage(it) }
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            SettingsGroupLabel(strings.groupAiAndDisplay)
            // 分类设置
            SettingsSection(
                title = strings.sectionOrgRules,
                description = strings.sectionOrgRulesDesc,
                icon = Icons.Default.Tune
            ) {
                // 任务模式选择
                Text(
                    text = if (isEn) "Task Mode" else "任务模式",
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TaskModeChip(
                        text = if (isEn) "Full Process" else "完整处理",
                        selected = uiState.taskMode == "full",
                        onClick = { viewModel.updateTaskMode("full") }
                    )
                    TaskModeChip(
                        text = if (isEn) "Tag Only" else "仅打标签",
                        selected = uiState.taskMode == "tag_only",
                        onClick = { viewModel.updateTaskMode("tag_only") }
                    )
                    TaskModeChip(
                        text = if (isEn) "Organize Only" else "仅整理",
                        selected = uiState.taskMode == "organize",
                        onClick = { viewModel.updateTaskMode("organize") }
                    )
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // 子类深度
                SettingsSlider(
                    label = if (isEn) "Category Depth (excluding root)" else "分类目录层数（不含输出根目录）",
                    value = uiState.subcategoryDepth.toFloat(),
                    valueRange = 1f..3f,
                    steps = 1,
                    onValueChange = { viewModel.updateSubcategoryDepth(it.toInt()) },
                    valueLabel = if (isEn) "Up to ${uiState.subcategoryDepth}" else "最多 ${uiState.subcategoryDepth} 层"
                )
                Text(
                    if (isEn) "Depth 1: Output/Genshin; Depth 2: Output/Genshin/HuTao. Applies to new tasks."
                    else "1 层：输出目录/原神；2 层：输出目录/原神/胡桃。修改后对新建任务生效。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(16.dp))

                Spacer(modifier = Modifier.height(16.dp))
                SettingsSlider(
                    label = if (isEn) "Batch Size" else "批量大小",
                    value = uiState.batchSize.toFloat(),
                    valueRange = 1f..64f,
                    steps = 62,
                    onValueChange = { viewModel.updateBatchSize(it.toInt()) },
                    valueLabel = "${uiState.batchSize}"
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // 并发数
                SettingsSlider(
                    label = if (isEn) "Concurrency" else "并发数",
                    value = uiState.concurrency.toFloat(),
                    valueRange = 1f..60f,
                    steps = 58,
                    onValueChange = { viewModel.updateConcurrency(it.toInt()) },
                    valueLabel = "${uiState.concurrency}"
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // AI 识图分辨率（统一控制云端与本地模型采样边长，消除重复入口）
                val effectiveMnnPx = uiState.thumbSize.coerceIn(336, 512)
                SettingsSlider(
                    label = if (isEn) "AI Vision Input Resolution" else "AI 识图分辨率",
                    value = uiState.thumbSize.toFloat(),
                    valueRange = 256f..1536f,
                    steps = 0,
                    onValueChange = { viewModel.updateThumbSize(it.toInt()) },
                    valueLabel = "${uiState.thumbSize}px"
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        384 to (if (isEn) "384 Fast" else "384 极速"),
                        448 to (if (isEn) "448 Balanced" else "448 均衡"),
                        512 to (if (isEn) "512 Clear" else "512 清晰"),
                        768 to (if (isEn) "768 Std" else "768 标准"),
                        1024 to (if (isEn) "1024 HD" else "1024 高清")
                    ).forEach { (px, label) ->
                        val active = kotlin.math.abs(uiState.thumbSize - px) <= 16
                        Surface(
                            onClick = { viewModel.updateThumbSize(px) },
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isEn) "Shared by cloud & local MNN models (on-device MNN caps at ≤512px, active: ${effectiveMnnPx}px)"
                    else "统一用于云端模型与本地 MNN（MNN 端侧自动限制在 ≤512px，当前生效 ${effectiveMnnPx}px）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // 超时时间
                SettingsSlider(
                    label = if (isEn) "Timeout" else "超时时间",
                    value = uiState.timeoutSeconds.toFloat(),
                    valueRange = 10f..600f,
                    steps = 0,
                    onValueChange = { viewModel.updateTimeoutSeconds(it.toInt()) },
                    valueLabel = "${uiState.timeoutSeconds}s"
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // 重试次数
                SettingsSlider(
                    label = if (isEn) "Max Retries" else "重试次数",
                    value = uiState.maxRetries.toFloat(),
                    valueRange = 0f..5f,
                    steps = 4,
                    onValueChange = { viewModel.updateMaxRetries(it.toInt()) },
                    valueLabel = "${uiState.maxRetries}"
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // 跳过已处理
                SettingsSwitch(
                    label = if (isEn) "Skip Already Processed Photos" else "跳过已处理图片",
                    checked = uiState.skipProcessed,
                    onCheckedChange = { viewModel.updateSkipProcessed(it) }
                )

                Spacer(modifier = Modifier.height(12.dp))

                // 跨批次分类规范化卡片（解决 1000+ 张分批漂移：游戏/二次元/胡桃 -> 游戏/原神/胡桃）
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SettingsSwitch(
                            label = if (isEn) "Auto Cross-Batch Taxonomy Normalization" else "自动跨批次分类规范化",
                            checked = uiState.enableTaxonomyNormalization,
                            onCheckedChange = { viewModel.updateEnableTaxonomyNormalization(it) }
                        )
                        Text(
                            text = if (isEn) "Tags all batches first using a live shared vocabulary, then merges split category paths via rules + AI judge before organizing folders."
                            else "多批次任务（如 1000 张分批）先全量打标并共享实时词表，再用确定性规则 + 决策/大模型归并分裂目录（如将「游戏/二次元/胡桃」归并到「游戏/原神/胡桃」），最后统一整理文件夹。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { viewModel.runDatabaseTaxonomyNormalization() },
                            enabled = !uiState.isNormalizingTaxonomy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (uiState.isNormalizingTaxonomy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (isEn) "Normalizing taxonomy..." else "正在规范化全库分类...")
                            } else {
                                Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isEn) "Normalize Library Categories Now" else "一键规范化全库已有分类")
                            }
                        }
                        uiState.lastNormalizationSummary?.let { summary ->
                            if (summary.sampleMerges.isNotEmpty()) {
                                Text(
                                    text = "最近归并示例（共 ${summary.mergedRuleCount} 组，${summary.updatedImages} 张图）：\n" +
                                        summary.sampleMerges.joinToString("\n") { "• $it" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                SettingsSwitch(
                    label = if (isEn) "Phantom Tank Detection (Beta)" else "启用幻影坦克检测（Beta）",
                    checked = uiState.enablePhantomTankDetection,
                    onCheckedChange = { viewModel.updateEnablePhantomTankDetection(it) }
                )
                Text(
                    text = if (isEn) "Beta note: increases memory usage on large batches. Off by default."
                    else "Beta 提示：大批量处理时会显著增加内存占用，建议按小批次运行。默认关闭。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (isEn) "Phantom Tank Primary Layer" else "幻影坦克分类来源",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TaskModeChip(
                        text = if (isEn) "Light Layer" else "白底优先",
                        selected = uiState.renamePhantomTagSource != "black",
                        onClick = { viewModel.updateRenamePhantomTagSource("white") }
                    )
                    TaskModeChip(
                        text = if (isEn) "Dark Layer" else "黑底优先",
                        selected = uiState.renamePhantomTagSource == "black",
                        onClick = { viewModel.updateRenamePhantomTagSource("black") }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                val isEnVideoCfg = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                SettingsSlider(
                    label = if (isEnVideoCfg) "GIF Sample Rate (fps)" else "GIF 抽帧频率 (fps)",
                    value = uiState.gifSampleFps,
                    valueRange = 0.5f..12f,
                    steps = 22,
                    onValueChange = { v ->
                        val snapped = (kotlin.math.round(v * 2f) / 2f).coerceIn(0.5f, 12f)
                        viewModel.updateGifSampleFps(snapped)
                    },
                    valueLabel = String.format("%.1f", uiState.gifSampleFps),
                    isInteger = false
                )

                Spacer(modifier = Modifier.height(14.dp))

                // 视频抽帧策略与抽帧数（透明展示抽取几帧、抽在哪几个百分比位置）
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isEnVideoCfg) "Video Keyframe Sampling" else "视频 AI 抽帧设置",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isEnVideoCfg) {
                                    "${uiState.videoSampleFrames} frames"
                                } else {
                                    "${uiState.videoSampleFrames} 帧拼图"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Text(
                            text = if (isEnVideoCfg) "Frames per video" else "抽帧数量",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(1, 2, 3, 4, 6).forEach { count ->
                                val label = when (count) {
                                    4 -> if (isEnVideoCfg) "4 (2×2)" else "4帧 (推荐)"
                                    6 -> if (isEnVideoCfg) "6 (2×3)" else "6帧 (精细)"
                                    else -> if (isEnVideoCfg) "${count}f" else "${count}帧"
                                }
                                TaskModeChip(
                                    text = label,
                                    selected = uiState.videoSampleFrames == count,
                                    onClick = { viewModel.updateVideoSampleFrames(count) }
                                )
                            }
                        }

                        Text(
                            text = if (isEnVideoCfg) "Sampling positions" else "抽帧位置策略",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                com.example.albumassistant.data.service.VideoMediaHelper.STRATEGY_UNIFORM,
                                com.example.albumassistant.data.service.VideoMediaHelper.STRATEGY_HEAD_MID_TAIL,
                                com.example.albumassistant.data.service.VideoMediaHelper.STRATEGY_DENSE_CENTER
                            ).forEach { strategy ->
                                TaskModeChip(
                                    text = com.example.albumassistant.data.service.VideoMediaHelper.strategyDisplayName(strategy, isEnVideoCfg),
                                    selected = uiState.videoSampleStrategy == strategy,
                                    onClick = { viewModel.updateVideoSampleStrategy(strategy) }
                                )
                            }
                        }

                        Text(
                            text = com.example.albumassistant.data.service.VideoMediaHelper.describeSamplingRule(
                                frameCount = uiState.videoSampleFrames,
                                strategy = uiState.videoSampleStrategy,
                                isEnglish = isEnVideoCfg
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                
                // 输出相册根目录
                var outputRootDraft by remember(uiState.albumsRoot) { mutableStateOf(uiState.albumsRoot) }
                OutlinedTextField(
                    value = outputRootDraft,
                    onValueChange = { outputRootDraft = it },
                    label = { Text(if (isEnVideoCfg) "Output Folder" else "输出目录") },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(if (isEnVideoCfg) "Leave blank to use current folder" else "留空使用当前目录") },
                    singleLine = true,
                    supportingText = {
                        Text(
                            if (isEnVideoCfg) "AList: blank organizes under current folder; entering a name creates a subfolder there."
                            else "AList：留空直接在当前目录下分类；填写“分类测试”则使用当前目录下的同名子目录。以开始任务时所在目录为准。"
                        )
                    }
                )
                
                Spacer(modifier = Modifier.height(12.dp))
                
                TextButton(onClick = { viewModel.applyAlbumsRoot(outputRootDraft) }, enabled = !uiState.isSaving && outputRootDraft != uiState.albumsRoot) {
                    Text(if (isEnVideoCfg) "Save Output Folder" else "保存输出目录")
                }
                Text(
                    if (isEnVideoCfg) "Saved: ${uiState.albumsRoot.ifBlank { "Current folder" }}"
                    else "已保存：${uiState.albumsRoot.ifBlank { "使用当前目录" }}",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            val isEnRename = strings.isEnglish
            SettingsSection(
                title = if (isEnRename) "File Naming" else "文件命名",
                description = if (isEnRename) "Local rename rules & field order" else "本地图片重命名规则与字段顺序",
                icon = Icons.Default.Edit
            ) {
                Column {
                        SettingsSwitch(
                            label = if (isEnRename) "Enable Rule-Based Renaming" else "启用规则重命名",
                            checked = uiState.enableRenameByRules,
                            onCheckedChange = { viewModel.updateEnableRenameByRules(it) }
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val allRenameKeys = listOf("category", "subcategory", "tags", "resolution", "nsfw", "time")
                        val keyToLabel = if (isEnRename) {
                            mapOf(
                                "category" to "Category",
                                "subcategory" to "Subcategory",
                                "tags" to "Tags",
                                "resolution" to "Resolution",
                                "nsfw" to "NSFW",
                                "time" to "Time"
                            )
                        } else {
                            mapOf(
                                "category" to "分类",
                                "subcategory" to "子分类",
                                "tags" to "标签",
                                "resolution" to "分辨率",
                                "nsfw" to "分级",
                                "time" to "时间"
                            )
                        }
                        fun isKeyEnabled(key: String): Boolean = when (key) {
                            "category" -> uiState.renameIncludeCategory
                            "subcategory" -> uiState.renameIncludeSubcategory
                            "tags" -> uiState.renameIncludeTags
                            "resolution" -> uiState.renameIncludeResolution
                            "nsfw" -> uiState.renameIncludeNsfw
                            "time" -> uiState.renameIncludeTime
                            else -> false
                        }

                        fun updateKeyEnabled(key: String, enabled: Boolean) {
                            when (key) {
                                "category" -> viewModel.updateRenameIncludeCategory(enabled)
                                "subcategory" -> viewModel.updateRenameIncludeSubcategory(enabled)
                                "tags" -> viewModel.updateRenameIncludeTags(enabled)
                                "resolution" -> viewModel.updateRenameIncludeResolution(enabled)
                                "nsfw" -> viewModel.updateRenameIncludeNsfw(enabled)
                                "time" -> viewModel.updateRenameIncludeTime(enabled)
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (isEnRename) "Included Fields & Order" else "包含字段与顺序",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        val orderItems = remember(uiState.renameOrder) { mutableStateListOf<String>().apply { addAll((uiState.renameOrder + allRenameKeys).distinct().filter { it in allRenameKeys }) } }
                        androidx.compose.runtime.LaunchedEffect(uiState.renameOrder) {
                            val merged = (uiState.renameOrder + allRenameKeys).distinct().filter { it in allRenameKeys }
                            orderItems.clear()
                            orderItems.addAll(merged)
                            if (merged != uiState.renameOrder) {
                                viewModel.updateRenameOrder(merged)
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            orderItems.forEachIndexed { index, key ->
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Switch(
                                                checked = isKeyEnabled(key),
                                                onCheckedChange = { updateKeyEnabled(key, it) }
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "${index + 1}. ${keyToLabel[key] ?: key}",
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            TextButton(
                                                onClick = {
                                                    if (index > 0) {
                                                        val tmp = orderItems[index - 1]
                                                        orderItems[index - 1] = orderItems[index]
                                                        orderItems[index] = tmp
                                                        viewModel.updateRenameOrder(orderItems.toList())
                                                    }
                                                },
                                                enabled = index > 0
                                            ) { Text(if (isEnRename) "Up" else "上移") }
                                            TextButton(
                                                onClick = {
                                                    if (index < orderItems.lastIndex) {
                                                        val tmp = orderItems[index + 1]
                                                        orderItems[index + 1] = orderItems[index]
                                                        orderItems[index] = tmp
                                                        viewModel.updateRenameOrder(orderItems.toList())
                                                    }
                                                },
                                                enabled = index < orderItems.lastIndex
                                            ) { Text(if (isEnRename) "Down" else "下移") }
                                        }
                                    }
                                }
                            }
                        }

                        if (uiState.renameIncludeSubcategory) {
                            Spacer(modifier = Modifier.height(8.dp))
                            SettingsSlider(
                                label = if (isEnRename) "Subcategory Levels" else "子分类层级数",
                                value = uiState.renameSubcategoryLevels.toFloat(),
                                valueRange = 1f..3f,
                                onValueChange = { viewModel.updateRenameSubcategoryLevels(it.toInt()) },
                                valueLabel = if (isEnRename) "${uiState.renameSubcategoryLevels}" else "${uiState.renameSubcategoryLevels} 层",
                                steps = 1
                            )
                        }
                        if (uiState.renameIncludeTags) {
                            Spacer(modifier = Modifier.height(8.dp))
                            SettingsSlider(
                                label = if (isEnRename) "Max Tags in Filename" else "标签数量上限",
                                value = uiState.renameTagsMaxCount.toFloat(),
                                valueRange = 1f..12f,
                                onValueChange = { viewModel.updateRenameTagsMaxCount(it.toInt()) },
                                valueLabel = if (isEnRename) "${uiState.renameTagsMaxCount}" else "${uiState.renameTagsMaxCount} 个",
                                steps = 10
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (isEnRename) {
                                "Applied when enabled:\n• Copy mode: renames copied file only\n• Move mode: renames moved target file\n• Tag-only mode: renames in place when enabled\n• Conflicts auto-append _1/_2 to avoid overwrites"
                            } else {
                                "启用后即参与重命名：\n• 复制模式：只重命名复制后的新文件，源文件不改\n• 移动模式：移动后的目标文件按规则命名\n• 仅打标签：启用重命名时同样会执行整理+命名\n• 幻影坦克：分类/重命名均按上面的“白底优先 / 黑底优先”取值\n• 同名处理：本地自动追加 _1/_2… 防覆盖"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val enabledKeys = orderItems.filter { isKeyEnabled(it) }
                        val subcategorySamples = listOf("二次元", "少女", "泳装")
                        val tagSamples = listOf("泳装", "白丝", "海边", "夜景", "逆光", "近景")
                        val sampleParts = enabledKeys.mapNotNull { key ->
                            when (key) {
                                "category" -> "动漫"
                                "subcategory" -> subcategorySamples
                                    .take(uiState.renameSubcategoryLevels)
                                    .joinToString("-")
                                    .ifBlank { null }
                                "tags" -> tagSamples
                                    .take(uiState.renameTagsMaxCount)
                                    .joinToString("+")
                                    .ifBlank { null }
                                "resolution" -> "1920x1080"
                                "nsfw" -> "ns12"
                                "time" -> "20260219_141530"
                                else -> null
                            }
                        }

                        Text(
                            text = "命名示例：${sampleParts.joinToString("_").ifBlank { "原文件名" }}.jpg",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                        )
                    }
                }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            val activeThemePalette = com.example.albumassistant.ui.theme.AppThemePalette.fromKey(uiState.themePalette)
            val themeModeSummary = com.example.albumassistant.ui.theme.ThemeModeHelper.modeDisplayName(
                uiState.viewerBackground,
                isEnglish = strings.isEnglish
            )
            SettingsSection(
                title = strings.sectionDisplay,
                description = "${activeThemePalette.label} · $themeModeSummary · ${if (strings.isEnglish) "Language & Poster" else "多语言与画报"}",
                icon = Icons.Default.Palette,
                externalExpandSignal = appearanceExpandSignal
            ) {
                // 主题明暗（含跟随系统/时间）+ 多语言 + 多样主题配色选择器
                ThemeAppearanceSelector(
                    viewerBackground = uiState.viewerBackground,
                    selectedPaletteKey = uiState.themePalette,
                    selectedLanguage = uiState.appLanguage,
                    onSelectBackground = { viewModel.updateViewerBackground(it) },
                    onSelectPalette = { viewModel.updateThemePalette(it) },
                    onSelectLanguage = { viewModel.updateAppLanguage(it) }
                )

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.padding(vertical = 14.dp)
                )

                // NSFW 模糊
                SettingsSwitch(
                    label = strings.blurNsfwLabel,
                    checked = uiState.blurNsfw,
                    onCheckedChange = { viewModel.updateBlurNsfw(it) }
                )
                
                AnimatedVisibility(visible = uiState.blurNsfw) {
                    Column {
                        Spacer(modifier = Modifier.height(16.dp))
                        SettingsSlider(
                            label = if (isEn) "Blur Threshold" else "模糊阈值",
                            value = uiState.nsfwThreshold,
                            valueRange = 0f..1f,
                            onValueChange = { viewModel.updateNsfwThreshold(it) },
                            valueLabel = String.format("%.2f", uiState.nsfwThreshold),
                            steps = 19 // 0.05 steps
                        )
                        Text(
                            text = if (isEn) "Photos with NSFW score above this value will be blurred" else "NSFW 分数高于此值的图片将被模糊",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(14.dp))

                // 隐私空间入口
                Surface(
                    onClick = onOpenPrivacyVault,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = if (isEn) "Privacy Vault" else "隐私空间",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = if (isEn) "Move sensitive photos to private storage, hidden from other apps" else "将敏感图片移至私有目录，外部相册与三方应用不可见",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f)
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.VisibilityOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 搜索页画报
                SettingsSwitch(
                    label = strings.searchPosterLabel,
                    checked = uiState.enableSearchPoster,
                    onCheckedChange = { viewModel.updateEnableSearchPoster(it) }
                )
                
                AnimatedVisibility(visible = uiState.enableSearchPoster) {
                    Column {
                        // 随机轮播
                        SettingsSwitch(
                            label = strings.slideshowLabel,
                            checked = uiState.enableSlideshow,
                            onCheckedChange = { viewModel.updateEnableSlideshow(it) }
                        )
                        
                         AnimatedVisibility(visible = uiState.enableSlideshow) {
                            Column {
                                Spacer(modifier = Modifier.height(8.dp))
                                SettingsSlider(
                                    label = if (isEn) "Slideshow Interval (sec)" else "轮播间隔 (秒)",
                                    value = uiState.slideshowInterval / 1000f,
                                    valueRange = 3f..60f,
                                    onValueChange = { viewModel.updateSlideshowInterval((it * 1000).toLong()) },
                                    valueLabel = String.format("%.0f", uiState.slideshowInterval / 1000f)
                                )
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        // 画报隐藏 NSFW
                        SettingsSwitch(
                            label = strings.posterHideNsfwLabel,
                            checked = uiState.posterHideNsfw,
                            onCheckedChange = { viewModel.updatePosterHideNsfw(it) }
                        )

                        // 画报是否包含 AList 远程图库
                        SettingsSwitch(
                            label = strings.posterIncludeAlistLabel,
                            checked = uiState.posterIncludeAlist,
                            onCheckedChange = { viewModel.updatePosterIncludeAlist(it) }
                        )
                    }
                }
            }
            

            
            Spacer(modifier = Modifier.height(16.dp))
            
            SettingsGroupLabel(strings.groupDataAndSystem)
            // 存储、清理与备份（v2.0 深度打磨）
            SettingsSection(
                title = strings.sectionStorageBackup,
                description = strings.sectionStorageBackupDesc,
                icon = Icons.Default.Storage,
                externalExpandSignal = storageExpandSignal
            ) {
                val dateTag = remember {
                    java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.getDefault()).format(java.util.Date())
                }
                StorageAndBackupSectionContent(
                    uiState = uiState,
                    onRefreshStorage = { viewModel.refreshStorageHealth() },
                    onRunGranularCleanup = { viewModel.runGranularCleanup(it) },
                    onUpdateCoilCacheLimitMb = { viewModel.updateCoilCacheLimitMb(it) },
                    onUpdateAutoCleanTemp = { viewModel.updateAutoCleanTempEnabled(it) },
                    onUpdateBackupFormat = { viewModel.updateBackupFormat(it) },
                    onUpdateBackupLocalPath = { viewModel.updateBackupLocalPath(it) },
                    onUpdateBackupIncludeTagRules = { viewModel.updateBackupIncludeTagRules(it) },
                    onUpdateBackupIncludeCustomSkills = { viewModel.updateBackupIncludeCustomSkills(it) },
                    onUpdateBackupIncludeAppConfig = { viewModel.updateBackupIncludeAppConfig(it) },
                    onUpdateBackupSanitizeSecrets = { viewModel.updateBackupSanitizeSecrets(it) },
                    onUpdateBackupImportMergeMode = { viewModel.updateBackupImportMergeMode(it) },
                    onExportBackupLocal = { viewModel.exportDbBackupToLocal() },
                    onImportBackupLocal = { viewModel.importDbBackupFromLocal() },
                    onPickSafExportBackup = {
                        backupExportSaf.launch("album_assistant_v2_backup_$dateTag.json")
                    },
                    onPickSafImportBackup = {
                        backupImportSaf.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
                    },
                    onPickSafExportCsv = {
                        csvExportSaf.launch("album_assistant_catalog_$dateTag.csv")
                    },
                    onPickSafExportMarkdown = {
                        mdExportSaf.launch("album_assistant_report_$dateTag.md")
                    },
                    onUpdateWebDavUrl = { viewModel.updateWebDavUrl(it) },
                    onUpdateWebDavUsername = { viewModel.updateWebDavUsername(it) },
                    onUpdateWebDavPassword = { viewModel.updateWebDavPassword(it) },
                    onUpdateWebDavRemotePath = { viewModel.updateWebDavRemotePath(it) },
                    onUploadWebDav = { viewModel.uploadDbBackupToWebDav() },
                    onDownloadWebDav = { viewModel.downloadDbBackupFromWebDav() },
                    onResetOrganizedStatus = { viewModel.resetOrganizedStatus() },
                    onClearAllResults = { autoBackup -> viewModel.clearAllResults(autoBackupFirst = autoBackup) }
                )
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            // 系统与权限诊断
            SettingsSection(
                title = strings.sectionSystem,
                description = strings.sectionSystemDesc,
                icon = Icons.Default.Settings
            ) {
                SystemDiagnosticsCard(
                    rootEnabled = uiState.rootEnabled,
                    onRootEnabledChange = { viewModel.updateRootEnabled(it) }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "${if (isEn) "AI Album Assistant" else "AI 相册助手"} · v${com.example.albumassistant.BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Text(
                    text = "Copyright © 2026 arikacips",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(104.dp))
        }
    }

    if (showUsageGuide) {
        val aiReadyForGuide = uiState.apiKey.isNotBlank() ||
            uiState.decisionApiKey.isNotBlank() ||
            uiState.onnxPackages.isNotEmpty() ||
            uiState.mnnPackages.isNotEmpty()
        val aiStatusForGuide = when {
            uiState.aiRunMode == ApiProfile.AI_RUN_MODE_LOCAL_ONNX && (uiState.onnxPackages.isNotEmpty() || uiState.mnnPackages.isNotEmpty()) ->
                "本地离线已就绪（ONNX ${uiState.onnxPackages.size} · MNN ${uiState.mnnPackages.size}）"
            uiState.apiKey.isNotBlank() ->
                "云端已配置：${ApiProfile.shortBadgeFor(uiState.provider)} · ${uiState.modelName.ifBlank { ApiProfile.defaultModelFor(uiState.provider) }}"
            uiState.decisionApiKey.isNotBlank() ->
                "已配置决策模型：${ApiProfile.shortBadgeFor(uiState.decisionProvider)}"
            else -> "尚未配置云端 Key 或离线模型"
        }
        val storageSummaryForGuide = uiState.storageHealth?.let { snap ->
            "当前共占 ${com.example.albumassistant.data.service.StorageMaintenanceService.formatBytes(snap.totalAppBytes)} · 可释缓存 ${com.example.albumassistant.data.service.StorageMaintenanceService.formatBytes(snap.reclaimableCacheBytes)}"
        }
        UsageGuideDialog(
            status = GuideStatusSnapshot(
                hasStoragePermission = hasStoragePermission,
                alistConfigured = uiState.alistUrl.isNotBlank(),
                aiReady = aiReadyForGuide,
                aiStatusSummary = aiStatusForGuide,
                labeledImageCount = uiState.storageHealth?.labeledImageCount ?: 0,
                storageSummary = storageSummaryForGuide
            ),
            onAction = { action ->
                when (action) {
                    GuideAction.REQUEST_STORAGE_PERMISSION -> onRequestStoragePermission()
                    GuideAction.OPEN_SETTINGS_SOURCE -> openSettingsTarget("source")
                    GuideAction.OPEN_SETTINGS_AI_CLOUD -> openSettingsTarget("ai")
                    GuideAction.OPEN_SETTINGS_AI_TWO_STAGE -> openSettingsTarget("ai_two_stage")
                    GuideAction.OPEN_SETTINGS_MODEL_STORE -> openSettingsTarget("model_store")
                    GuideAction.OPEN_GALLERY_TO_TAG -> onNavigateToGallery()
                    GuideAction.OPEN_TASKS_TAB -> onNavigateToTasks()
                    GuideAction.OPEN_ASSISTANT -> onOpenAssistant()
                    GuideAction.OPEN_SETTINGS_STORAGE -> openSettingsTarget("storage")
                }
            },
            onDismiss = { showUsageGuide = false }
        )
    }

    if (uiState.showNormalizationReport && uiState.lastNormalizationSummary != null) {
        TaxonomyNormalizationReportDialog(
            summary = uiState.lastNormalizationSummary!!,
            onDismiss = { viewModel.dismissNormalizationReport() }
        )
    }

    if (showCloudGuardSheet) {
        LocalCloudGuardBottomSheet(
            config = cloudGuardConfig,
            effectiveProtectedPath = viewModel.effectiveCloudGuardProtectedPath(),
            installedOnnxPackages = uiState.onnxPackages,
            downloadProgress = uiState.onnxDownloadProgress,
            scanProgress = cloudGuardScanProgress,
            lastScanSummary = cloudGuardLastSummary,
            onDismiss = { showCloudGuardSheet = false },
            onUpdateConfig = { transform -> viewModel.updateCloudGuardConfig(transform) },
            onDownloadSiglip2 = {
                viewModel.downloadCloudGuardPreset(
                    com.example.albumassistant.data.service.LocalOnnxClassifierService.PRESET_ID_SIGLIP2_BASE_224
                )
            },
            onDownloadFastNsfw = {
                viewModel.downloadCloudGuardPreset(
                    com.example.albumassistant.data.service.LocalOnnxClassifierService.PRESET_ID_NSFW_FAST
                )
            },
            onPauseDownload = { viewModel.cancelOnnxDownload() },
            onRunLocalSortNow = { viewModel.runLocalCloudGuardSortNow() },
            onCancelLocalSort = { viewModel.cancelLocalCloudGuardSort() }
        )
    }

    if (showDecisionStudioSheet) {
        val activeDecisionLabel = if (uiState.decisionApiKey.isNotBlank()) {
            "${ApiProfile.shortBadgeFor(uiState.decisionProvider)} / ${uiState.decisionModelName.ifBlank { ApiProfile.defaultModelFor(uiState.decisionProvider) }}"
        } else if (ApiProfile.isDecisionProvider(ApiProfile.resolveEffectiveProvider(uiState.provider, uiState.modelName, uiState.modelBaseUrl)) && uiState.apiKey.isNotBlank()) {
            "${ApiProfile.shortBadgeFor(uiState.provider)} / ${uiState.modelName}"
        } else null
        com.example.albumassistant.ui.components.DecisionStudioBottomSheet(
            runState = decisionStudioRunState,
            lastResult = decisionStudioLastResult,
            localCloudGuardEnabled = cloudGuardConfig.enabled,
            activeDecisionModelLabel = activeDecisionLabel,
            onDismiss = { showDecisionStudioSheet = false },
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

    if (showAlistSyncSheet) {
        AlistAutoSyncBottomSheet(
            alistConfigured = uiState.sourceMode == "alist" && uiState.alistUrl.isNotBlank(),
            alistServerUrl = uiState.alistUrl,
            config = alistSyncConfig,
            runtimeState = alistSyncState,
            localFolders = alistSyncLocalFolders,
            remoteMounts = alistSyncRemoteMounts,
            isLoadingMetadata = isLoadingAlistSyncMeta,
            isEnglish = strings.isEnglish,
            onDismiss = { showAlistSyncSheet = false },
            onRefreshMetadata = { viewModel.refreshAlistSyncMetadata() },
            onUpdateConfig = { transform -> viewModel.updateAlistSyncConfig(transform) },
            onSyncNow = { viewModel.triggerAlistSyncNow() },
            onStopSync = { viewModel.stopAlistSync() },
            onRetryFailed = { viewModel.retryFailedAlistUploads() },
            onMeasureRemoteUsage = { viewModel.measureAlistRemoteUsage() },
            onSyncBackFromCloud = { downloadMissing -> viewModel.triggerAlistSyncBack(downloadMissing) },
            onClearLedger = { viewModel.clearAlistSyncLedger() }
        )
    }

    if (showOnnxStoreSheet) {
        LocalModelStoreBottomSheet(
            initialTab = modelStoreInitialTab,
            useMirror = uiState.useOnnxMirror,
            onToggleMirror = { viewModel.updateUseOnnxMirror(it) },
            onnxDownloadProgress = uiState.onnxDownloadProgress,
            onnxPartialCacheBytes = uiState.onnxPartialCacheBytes,
            installedOnnxNames = uiState.onnxPackages.map { it.name }.toSet(),
            onDownloadOnnxPreset = { preset -> viewModel.downloadOnnxPreset(preset) },
            onPauseOnnxDownload = { viewModel.cancelOnnxDownload() },
            onClearOnnxPartialCache = { presetId -> viewModel.clearOnnxPartialCache(presetId) },
            mnnDeviceCapability = uiState.mnnDeviceCapability,
            mnnDownloadProgress = uiState.mnnDownloadProgress,
            mnnPartialCacheBytes = uiState.mnnPartialCacheBytes,
            installedMnnNames = uiState.mnnPackages.map { it.name }.toSet(),
            onDownloadMnnPreset = { preset -> viewModel.downloadMnnPreset(preset) },
            onPauseMnnDownload = { viewModel.cancelMnnDownload() },
            onClearMnnPartialCache = { presetId -> viewModel.clearMnnPartialCache(presetId) },
            onDismiss = { showOnnxStoreSheet = false }
        )
    }

    if (showOnnxTagRulesSheet) {
        val generativeProfiles = remember(uiState.apiProfiles) {
            uiState.apiProfiles.filter { ApiProfile.isGenerativeProvider(it.safeProvider) }
        }
        val activeOnnxPkgForSheet = remember(uiState.onnxPackages, uiState.activeOnnxPackageId) {
            uiState.onnxPackages.find { it.id == uiState.activeOnnxPackageId } ?: uiState.onnxPackages.firstOrNull()
        }
        OnnxTagRulesBottomSheet(
            rules = uiState.onnxTagRules,
            aiRunMode = uiState.aiRunMode,
            activeOnnxPackageName = activeOnnxPkgForSheet?.name,
            activeOnnxTagCount = activeOnnxPkgForSheet?.tagCount ?: 0,
            generativeProfiles = generativeProfiles,
            selectedToolProfileId = uiState.selectedTagToolProfileId,
            fallbackLlmSummary = uiState.modelName.ifBlank { ApiProfile.defaultModelFor(uiState.provider) },
            hasFallbackLlmKey = uiState.apiKey.isNotBlank(),
            isGeneratingVocab = uiState.isGeneratingTagVocab,
            isLaunchingTransform = uiState.isTranslatingDbTags,
            lastVocabMessage = uiState.lastTagVocabMessage,
            onSelectToolProfile = { viewModel.selectTagToolProfile(it) },
            onOpenActiveOnnxLabelTable = activeOnnxPkgForSheet?.let { pkg ->
                { viewModel.openOnnxLabelTableInspector(pkg.id) }
            },
            onRulesChanged = { viewModel.updateOnnxTagRules(it) },
            onGenerateVocabWithAi = { viewModel.generateTagVocabularyWithAi(it) },
            onStartLibraryTagTransform = { mode ->
                showOnnxTagRulesSheet = false
                viewModel.startLibraryTagTransformTask(mode)
            },
            onDismiss = { showOnnxTagRulesSheet = false }
        )
    }

    val inspectingPkg = uiState.inspectingLabelPackageId?.let { id ->
        uiState.onnxPackages.find { it.id == id }
    }
    if (inspectingPkg != null) {
        OnnxLabelTableBottomSheet(
            pkg = inspectingPkg,
            labels = uiState.inspectingPackageLabels,
            isLoadingLabels = uiState.isLoadingPackageLabels,
            rules = uiState.onnxTagRules,
            onToggleTagInSharedPool = { viewModel.toggleTagInSharedPool(it) },
            onOpenTagSystem = { showOnnxTagRulesSheet = true },
            onImportLabelFile = {
                pendingLabelAttachPkgId = inspectingPkg.id
                viewModel.dismissOnnxLabelTableInspector()
                onnxLabelPicker.launch(arrayOf("*/*"))
            },
            onDismiss = { viewModel.dismissOnnxLabelTableInspector() }
        )
    }
}

@Composable
private fun SettingsGroupLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 12.dp))
}

@Composable
private fun SettingsSection(
    title: String,
    icon: ImageVector,
    description: String = "",
    externalExpandSignal: Int = 0,
    content: @Composable () -> Unit
) {
    var expanded by androidx.compose.runtime.saveable.rememberSaveable(title) { mutableStateOf(false) }
    LaunchedEffect(externalExpandSignal) {
        if (externalExpandSignal > 0) {
            expanded = true
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (description.isNotEmpty()) {
                        Text(description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        modifier = Modifier.padding(bottom = 14.dp)
                    )
                    content()
                }
            }
        }
    }
}

/**
 * 设置开关
 */
@Composable
private fun SettingsSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

/**
 * 设置滑块 (点击数值可直接输入)
 */
@Composable
private fun SettingsSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    valueLabel: String,
    steps: Int = 0,
    isInteger: Boolean = true
) {
    var showInputDialog by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            // 可点击的数值标签
            Surface(
                onClick = { 
                    inputText = valueLabel.replace(Regex("[^0-9.]"), "")
                    showInputDialog = true 
                },
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Text(
                    text = valueLabel,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier.fillMaxWidth()
        )
    }
    
    // 直接输入对话框
    if (showInputDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showInputDialog = false },
            title = { Text(label) },
            text = {
                Column {
                    Text(
                        text = "范围: ${valueRange.start.let { if (isInteger) it.toInt().toString() else String.format("%.2f", it) }} ~ ${valueRange.endInclusive.let { if (isInteger) it.toInt().toString() else String.format("%.2f", it) }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        label = { Text("输入数值") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        val parsed = inputText.toFloatOrNull()
                        if (parsed != null) {
                            val clamped = parsed.coerceIn(valueRange)
                            onValueChange(clamped)
                        }
                        showInputDialog = false
                    }
                ) {
                    Text("确定")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showInputDialog = false }
                ) {
                    Text("取消")
                }
            }
        )
    }
}

/**
 * 任务模式选择芯片
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptBuilder(
    onPromptGenerated: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    
    // 预设选项
    val categories = listOf("动漫", "游戏", "漫画", "插画", "摄影", "壁纸", "梗图", "截图", "文档", "美食", "自然", "人物")
    val subCategoryRefs = listOf("作品名", "角色名")
    val tagPreferences = listOf("角色名", "画风", "内容描述", "系列名")
    
    // 选中的状态
    val selectedCategories = remember { mutableStateListOf<String>().apply { addAll(categories) } }
    val selectedSubRefs = remember { mutableStateListOf<String>().apply { addAll(subCategoryRefs) } }
    val selectedTags = remember { mutableStateListOf<String>().apply { addAll(tagPreferences) } }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "可视化提示词生成器",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            if (expanded) {
                Spacer(modifier = Modifier.height(16.dp))
                
                // 主类别列表
                Text("主类别列表", style = MaterialTheme.typography.labelLarge)
                Text(
                    "点击预设或输入自定义类别",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                
                // 自定义类别输入
                var customCategoryInput by remember { mutableStateOf("") }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customCategoryInput,
                        onValueChange = { customCategoryInput = it },
                        label = { Text("添加自定义类别") },
                        placeholder = { Text("输入类别名按回车添加") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions.Default.copy(),
                        trailingIcon = {
                            if (customCategoryInput.isNotEmpty()) {
                                IconButton(onClick = {
                                    if (customCategoryInput.isNotEmpty() && customCategoryInput !in selectedCategories) {
                                        selectedCategories.add(customCategoryInput)
                                        customCategoryInput = ""
                                    }
                                }) {
                                    Icon(Icons.Default.Add, "添加")
                                }
                            }
                        }
                    )
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 预设类别
                    categories.forEach { category ->
                        FilterChip(
                            selected = category in selectedCategories,
                            onClick = {
                                if (category in selectedCategories) selectedCategories.remove(category)
                                else selectedCategories.add(category)
                            },
                            label = { Text(category) }
                        )
                    }
                    // 用户自定义类别 (不在预设中的)
                    selectedCategories.filter { it !in categories }.forEach { custom ->
                        FilterChip(
                            selected = true,
                            onClick = { selectedCategories.remove(custom) },
                            label = { Text(custom) },
                            trailingIcon = { Icon(Icons.Default.Close, "移除", modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                // 子类别参考
                Text("子类别参考", style = MaterialTheme.typography.labelLarge)
                
                // 自定义子类别输入
                var customSubInput by remember { mutableStateOf("") }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customSubInput,
                        onValueChange = { customSubInput = it },
                        label = { Text("添加自定义子类别") },
                        placeholder = { Text("如：角色名、场景等") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        trailingIcon = {
                            if (customSubInput.isNotEmpty()) {
                                IconButton(onClick = {
                                    if (customSubInput.isNotEmpty() && customSubInput !in selectedSubRefs) {
                                        selectedSubRefs.add(customSubInput)
                                        customSubInput = ""
                                    }
                                }) {
                                    Icon(Icons.Default.Add, "添加")
                                }
                            }
                        }
                    )
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    subCategoryRefs.forEach { item ->
                        FilterChip(
                            selected = item in selectedSubRefs,
                            onClick = {
                                if (item in selectedSubRefs) selectedSubRefs.remove(item)
                                else selectedSubRefs.add(item)
                            },
                            label = { Text(item) }
                        )
                    }
                    selectedSubRefs.filter { it !in subCategoryRefs }.forEach { custom ->
                        FilterChip(
                            selected = true,
                            onClick = { selectedSubRefs.remove(custom) },
                            label = { Text(custom) },
                            trailingIcon = { Icon(Icons.Default.Close, "移除", modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(8.dp))

                // 标签偏好
                Text("标签偏好", style = MaterialTheme.typography.labelLarge)
                
                // 自定义标签输入
                var customTagInput by remember { mutableStateOf("") }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customTagInput,
                        onValueChange = { customTagInput = it },
                        label = { Text("添加自定义标签类型") },
                        placeholder = { Text("如：情绪、动作等") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        trailingIcon = {
                            if (customTagInput.isNotEmpty()) {
                                IconButton(onClick = {
                                    if (customTagInput.isNotEmpty() && customTagInput !in selectedTags) {
                                        selectedTags.add(customTagInput)
                                        customTagInput = ""
                                    }
                                }) {
                                    Icon(Icons.Default.Add, "添加")
                                }
                            }
                        }
                    )
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tagPreferences.forEach { tag ->
                        FilterChip(
                            selected = tag in selectedTags,
                            onClick = {
                                if (tag in selectedTags) selectedTags.remove(tag)
                                else selectedTags.add(tag)
                            },
                            label = { Text(tag) }
                        )
                    }
                    selectedTags.filter { it !in tagPreferences }.forEach { custom ->
                        FilterChip(
                            selected = true,
                            onClick = { selectedTags.remove(custom) },
                            label = { Text(custom) },
                            trailingIcon = { Icon(Icons.Default.Close, "移除", modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                Button(
                    onClick = {
                        val prompt = buildPrompt(selectedCategories, selectedSubRefs, selectedTags)
                        onPromptGenerated(prompt)
                        expanded = false
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.AutoFixHigh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("生成并应用提示词")
                }
            }
        }
    }
}

private fun buildPrompt(
    categories: List<String>,
    subRefs: List<String>,
    tags: List<String>
): String {
    val categoryList = categories.joinToString("、")
    val subRefList = subRefs.joinToString("、")
    val tagList = tags.joinToString("、")
    
    return """
You are an expert image classifier.

For EACH image, provide a JSON object:

1. **category** - Main category in {language}: $categoryList
2. **subcategory** - Specific content name (e.g. $subRefList). {subcategory_depth} levels deep.
3. **tags** - accurate tags (e.g. $tagList).
4. **description** - Brief description in {language}.
5. **nsfw** - NSFW rating from 0.00 to 1.00. Be PRECISE, use varied decimal values:
   - 0.00-0.10: Completely safe, no skin, normal clothing
   - 0.11-0.25: Slightly suggestive (cute pose, slight cleavage)  
   - 0.26-0.40: Mildly suggestive (swimsuit, short skirt, exposed midriff)
   - 0.41-0.55: Moderately revealing (lingerie visible, provocative pose)
   - 0.56-0.70: Significantly revealing (underwear only, very provocative)
   - 0.71-0.85: Explicit partial nudity
   - 0.86-0.95: Explicit full content
   - 0.96-1.00: Extreme explicit content

   IMPORTANT: Use the FULL range (0.00-1.00), not just round numbers!

Respond ONLY with the JSON array.
""".trimIndent()
}

/**
 * 任务模式选择芯片
 */
@Composable
private fun TaskModeChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SystemDiagnosticsCard(
    rootEnabled: Boolean = false,
    onRootEnabledChange: (Boolean) -> Unit = {}
) {
    var hasRoot by remember { mutableStateOf(false) }
    var hasStoragePermission by remember { mutableStateOf(false) }
    var checkCount by remember { mutableStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    
    // 启动权限请求Intent
    val intentLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
         // 返回后刷新
         checkCount++
    }

    LaunchedEffect(checkCount, rootEnabled) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.example.albumassistant.data.utils.RootUtils.clearCache()
            hasRoot = com.example.albumassistant.data.utils.RootUtils.hasRootPermission()
        }
        // Check storage permission
        hasStoragePermission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            android.os.Environment.isExternalStorageManager()
        } else {
             androidx.core.content.ContextCompat.checkSelfPermission(
                context, 
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            val isEnSys = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isEnSys) "System & Permissions" else "系统与权限", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(16.dp))
            
            // Root 开关
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(if (isEnSys) "Root Access" else "Root 权限", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (!rootEnabled) (if (isEnSys) "Disabled" else "已关闭")
                        else if (hasRoot) (if (isEnSys) "Granted" else "已获取")
                        else (if (isEnSys) "Root not detected" else "未检测到 Root"), 
                        style = MaterialTheme.typography.bodySmall,
                        color = if (rootEnabled && hasRoot) MaterialTheme.colorScheme.primary 
                                else if (rootEnabled) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = rootEnabled,
                    onCheckedChange = { 
                        onRootEnabledChange(it)
                        checkCount++
                    }
                )
            }
            
            // Root 说明
            Text(
                text = if (isEnSys) {
                    "ℹ️ Root is only needed for restricted folders like Android/data or Android/obb. Leave off for normal albums."
                } else {
                    "ℹ️ Root 仅用于读取 Android/data、Android/obb 等受限目录中的图片。\n如果不需要浏览这些目录，无需开启此选项。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            
            // 存储权限状态
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(if (isEnSys) "Storage Permission" else "存储权限", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (hasStoragePermission) (if (isEnSys) "Granted" else "已授予") else (if (isEnSys) "Not Granted" else "未授予"), 
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasStoragePermission) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                if (!hasStoragePermission) {
                    TextButton(onClick = {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                            try {
                                val intent = android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                                intent.addCategory("android.intent.category.DEFAULT")
                                intent.data = android.net.Uri.parse(String.format("package:%s", context.packageName))
                                intentLauncher.launch(intent)
                            } catch (e: Exception) {
                                val intent = android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                intentLauncher.launch(intent)
                            }
                        }
                    }) {
                        Text(if (isEnSys) "Grant" else "授权")
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            androidx.compose.material3.HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))
            
            var diagnosticsExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
            TextButton(onClick = { diagnosticsExpanded = !diagnosticsExpanded }) {
                Text(
                    if (diagnosticsExpanded) (if (isEnSys) "Hide File Diagnostics" else "收起文件访问诊断")
                    else (if (isEnSys) "File Access Diagnostics" else "文件访问诊断")
                )
            }
            AnimatedVisibility(visible = diagnosticsExpanded) {
                Column {
            Spacer(modifier = Modifier.height(8.dp))
            
            var debugPath by remember { mutableStateOf("/storage/emulated/0") }
            var debugResult by remember { mutableStateOf("") }
            
            OutlinedTextField(
                value = debugPath,
                onValueChange = { debugPath = it },
                label = { Text(if (isEnSys) "Test Path" else "测试路径") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            
            Button(
                onClick = { 
                    checkCount++ // Refresh status too
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            val javaFile = java.io.File(debugPath)
                            val javaList = javaFile.listFiles()?.map { it.name } ?: emptyList()
                            val rootList = if (hasRoot) com.example.albumassistant.data.utils.RootUtils.listFiles(debugPath) else emptyList()
                            
                            val sb = StringBuilder()
                            sb.append("Java File API: ${if (javaFile.exists()) "Exists" else "Not Found"}, Dir: ${javaFile.isDirectory}\n")
                            sb.append("Java List: ${javaList.size} items\n")
                            if (javaList.isNotEmpty()) sb.append(" -> ${javaList.take(3).joinToString()}\n")
                            
                            if (hasRoot) {
                                sb.append("Root Shell: ${rootList.size} items\n")
                                if (rootList.isNotEmpty()) sb.append(" -> ${rootList.take(3).joinToString()}\n")
                            }
                            debugResult = sb.toString()
                        } catch (e: Exception) {
                            debugResult = "Error: ${e.message}"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isEnSys) "Run Read Test" else "读取测试")
            }
            
            if (debugResult.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = debugResult,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(8.dp),
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            androidx.compose.material3.HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))

                }
            }
            Text(if (isEnSys) "App Launcher Icon" else "启动图标样式", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (isEnSys) "Pick the home-screen app icon style. Launchers may take a moment to refresh."
                else "选择桌面上显示的应用图标。部分桌面可能需要片刻更新。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))

            val pm = context.packageManager
            val defaultAlias = "${context.packageName}.MainActivityDefault"
            val iconAliases = listOf(
                (if (isEnSys) "Default" else "默认图标") to "${context.packageName}.MainActivityDefault",
                (if (isEnSys) "Round" else "圆角图标") to "${context.packageName}.MainActivityRound",
                (if (isEnSys) "Minimal" else "极简图标") to "${context.packageName}.MainActivityMono"
            )

            fun isAliasEnabled(aliasClassName: String): Boolean {
                val state = pm.getComponentEnabledSetting(ComponentName(context.packageName, aliasClassName))
                return when (state) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
                    else -> aliasClassName == defaultAlias
                }
            }

            var activeAlias by remember {
                mutableStateOf(iconAliases.firstOrNull { isAliasEnabled(it.second) }?.second ?: defaultAlias)
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                iconAliases.forEach { (label, aliasName) ->
                    FilterChip(
                        selected = activeAlias == aliasName,
                        onClick = {
                            try {
                                iconAliases.forEach { (_, target) ->
                                    pm.setComponentEnabledSetting(
                                        ComponentName(context.packageName, target),
                                        if (target == aliasName) {
                                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                                        } else {
                                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                                        },
                                        PackageManager.DONT_KILL_APP
                                    )
                                }
                                activeAlias = aliasName
                                Toast.makeText(context, "已切换为$label（桌面可能延迟刷新）", Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                Toast.makeText(context, "切换失败: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiProfileSelector(
    profiles: List<ApiProfile>,
    activeProfileId: String?,
    onProfileSelected: (String) -> Unit,
    onAddProfile: (String, String) -> Unit,
    onDeleteProfile: (String) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "配置组",
                style = MaterialTheme.typography.titleMedium
            )
            IconButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, "添加配置")
            }
        }
        
        if (profiles.isEmpty()) {
            Text(
                text = "点击 + 添加配置组",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                profiles.forEach { profile ->
                    FilterChip(
                        selected = profile.id == activeProfileId,
                        onClick = { onProfileSelected(profile.id) },
                        label = { Text(profile.safeName) },
                        trailingIcon = if (profiles.size > 1 && profile.id == activeProfileId) {
                            {
                                Icon(
                                    Icons.Default.Delete,
                                    "删除",
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { onDeleteProfile(profile.id) }
                                )
                            }
                        } else null
                    )
                }
            }
        }
    }
    
    if (showAddDialog) {
        AddProfileDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { name, selectedProvider ->
                onAddProfile(name, selectedProvider)
                showAddDialog = false
            }
        )
    }
}

@Composable
fun AddProfileDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit // name, provider
) {
    var name by remember { mutableStateOf("") }
    var selectedProvider by remember { mutableStateOf(ApiProfile.PROVIDER_OPENAI) }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加模型协议配置") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("配置名称（可留空使用默认名）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "选择协议类型",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                ApiProfile.ALL_PROVIDERS.forEach { p ->
                    val isSelected = selectedProvider == p
                    Surface(
                        onClick = { selectedProvider = p },
                        shape = MaterialTheme.shapes.small,
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedProvider = p }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ApiProfile.displayNameFor(p),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = ApiProfile.subtitleFor(p),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(name.trim(), selectedProvider)
                }
            ) {
                Text("添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderSelector(
    provider: String,
    onProviderSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    
    Column {
        Text(
            text = "接口协议类型",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = ApiProfile.displayNameFor(provider),
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(Icons.Default.ExpandMore, null)
            }
            
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                Text(
                    text = "生成式多模态（结构化 Schema 输出）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
                ApiProfile.GENERATIVE_PROVIDERS.forEach { p ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(ApiProfile.displayNameFor(p), fontWeight = FontWeight.Medium)
                                Text(
                                    ApiProfile.subtitleFor(p),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = {
                            onProviderSelected(p)
                            expanded = false
                        }
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = "决策型零输出（极速分类 · 不输出描述）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
                ApiProfile.DECISION_PROVIDERS.forEach { p ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(ApiProfile.displayNameFor(p), fontWeight = FontWeight.Medium)
                                Text(
                                    ApiProfile.subtitleFor(p),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = {
                            onProviderSelected(p)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SaveStateDot(isSaving: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(
                    if (isSaving) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                )
        )
        Text(
            text = if (isSaving) "保存中" else "已保存",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Decision2PowerStrip(
    provider: String,
    currentModel: String,
    onSelectModel: (String) -> Unit,
    onOpenDecisionStudio: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val effectiveProvider = ApiProfile.resolveEffectiveProvider(provider, currentModel, "")
        if (effectiveProvider == ApiProfile.PROVIDER_GEMINI_DECISIONS) {
            Text(
                text = "Google 决策模型快选",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ApiProfile.GEMINI_DECISIONS_PRESET_MODELS.forEach { preset ->
                    val selected = currentModel.equals(preset, ignoreCase = true)
                    Surface(
                        onClick = { onSelectModel(preset) },
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            0.8.dp,
                            if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        )
                    ) {
                        Text(
                            text = if (preset == "gemini-decision-2") "gemini-decision-2（推荐）" else preset,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
        Surface(
            onClick = onOpenDecisionStudio,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(17.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "决策模型工坊（选大片 / 找废片 / 自定义筛图）",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "0 输出 Token 单次并行打分，极速挑壁纸、清废片、按自然语言分桶",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "打开",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
