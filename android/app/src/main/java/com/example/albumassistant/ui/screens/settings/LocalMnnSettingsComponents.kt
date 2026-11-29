package com.example.albumassistant.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.data.model.ApiProfile
import com.example.albumassistant.data.service.DecisionModelCodec
import com.example.albumassistant.data.service.LocalMnnVlmService
import com.example.albumassistant.data.service.LocalOnnxClassifierService
import com.example.albumassistant.data.service.MnnDownloadProgress
import com.example.albumassistant.data.service.MnnVlmBridge
import com.example.albumassistant.data.service.MnnVlmPackage
import com.example.albumassistant.data.service.MnnVlmPreset
import com.example.albumassistant.data.service.OnnxDownloadProgress
import com.example.albumassistant.data.service.OnnxModelPackage
import com.example.albumassistant.data.service.OnnxModelPreset
import com.example.albumassistant.data.service.OnnxTagRulesConfig

/**
 * 本地离线统一工作区：在 2×2 顶部策略选「本地离线」后展示
 * 支持 3 种零门槛离线方案：
 * 1. 极速 ONNX（WD14 / Camie v2）
 * 2. 视觉大模型 MNN（Qwen3.5-0.8B/2B/4B · Qwen3-VL · LFM2-VL）
 * 3. 离线两步（ONNX 秒扫 + MNN 精标复杂类目）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalOfflineWorkspacePanel(
    selectedEngine: String,
    onSelectEngine: (String) -> Unit,
    // ONNX
    onnxPackages: List<OnnxModelPackage>,
    activeOnnxPackageId: String?,
    isImportingOnnx: Boolean,
    isTestingOnnx: Boolean,
    onnxDownloadProgress: OnnxDownloadProgress?,
    tagRules: OnnxTagRulesConfig,
    onOpenStoreForTab: (Int) -> Unit,
    onImportOnnxLocal: () -> Unit,
    onOpenTagRules: () -> Unit,
    onPauseOnnxDownload: () -> Unit,
    onSelectOnnxPackage: (String) -> Unit,
    onInspectOnnxLabel: (String) -> Unit,
    onVerifyOnnxPackage: (String) -> Unit,
    onDeleteOnnxPackage: (String) -> Unit,
    // MNN
    mnnPackages: List<MnnVlmPackage>,
    activeMnnPackageId: String?,
    mnnBackend: String,
    mnnImageSize: Int,
    mnnDeviceCapability: MnnVlmBridge.DeviceCapability?,
    isImportingMnn: Boolean,
    isTestingMnn: Boolean,
    mnnDownloadProgress: MnnDownloadProgress?,
    onImportMnnZip: () -> Unit,
    onPauseMnnDownload: () -> Unit,
    onSelectMnnPackage: (String) -> Unit,
    onVerifyMnnPackage: (String) -> Unit,
    onDeleteMnnPackage: (String) -> Unit,
    onUpdateMnnBackend: (String) -> Unit,
    onUpdateMnnImageSize: (Int) -> Unit,
    // Shared custom prompt & detail categories
    customPrompt: String,
    onCustomPromptChanged: (String) -> Unit,
    detailCategories: Set<String>,
    onToggleDetailCategory: (String) -> Unit,
    twoStageStrategy: String = com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_COLLABORATIVE,
    onSelectTwoStageStrategy: (String) -> Unit = {},
    promptBuilderContent: @Composable () -> Unit
) {
    val localCtx = androidx.compose.ui.platform.LocalContext.current
    val localLifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current
    var ignoringBatteryOpt by androidx.compose.runtime.remember {
        mutableStateOf(com.example.albumassistant.service.ClassificationService.isIgnoringBatteryOptimizations(localCtx))
    }
    androidx.compose.runtime.DisposableEffect(localLifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                ignoringBatteryOpt = com.example.albumassistant.service.ClassificationService.isIgnoringBatteryOptimizations(localCtx)
            }
        }
        localLifecycle.lifecycle.addObserver(obs)
        onDispose { localLifecycle.lifecycle.removeObserver(obs) }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!ignoringBatteryOpt) {
            Surface(
                onClick = {
                    com.example.albumassistant.service.ClassificationService.launchIgnoreBatteryOptimizations(localCtx)
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "后台防冻结保护未开启",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "允许忽略电池优化，切后台后本地模型持续推理不中断",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = "去开启",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
        // 顶部 3 段式离线引擎切换条
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val options = listOf(
                    ApiProfile.LOCAL_ENGINE_ONNX to "极速 ONNX",
                    ApiProfile.LOCAL_ENGINE_MNN to "视觉 MNN",
                    ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN to "离线两步"
                )
                options.forEach { (key, label) ->
                    val active = selectedEngine == key
                    Surface(
                        onClick = { onSelectEngine(key) },
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        color = if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
                        border = if (active) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                        } else null
                    ) {
                        Text(
                            text = label,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                        )
                    }
                }
            }
        }

        when (selectedEngine) {
            ApiProfile.LOCAL_ENGINE_MNN -> {
                LocalMnnVlmPanel(
                    packages = mnnPackages,
                    activePackageId = activeMnnPackageId,
                    backend = mnnBackend,
                    imageSize = mnnImageSize,
                    capability = mnnDeviceCapability,
                    isImporting = isImportingMnn,
                    isTesting = isTestingMnn,
                    downloadProgress = mnnDownloadProgress,
                    onOpenStore = { onOpenStoreForTab(1) },
                    onImportZip = onImportMnnZip,
                    onPauseDownload = onPauseMnnDownload,
                    onSelectPackage = onSelectMnnPackage,
                    onVerifyPackage = onVerifyMnnPackage,
                    onDeletePackage = onDeleteMnnPackage,
                    onUpdateBackend = onUpdateMnnBackend,
                    customPrompt = customPrompt,
                    onCustomPromptChanged = onCustomPromptChanged,
                    promptBuilderContent = promptBuilderContent
                )
            }

            ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN -> {
                LocalOfflineTwoStagePanel(
                    onnxPackages = onnxPackages,
                    activeOnnxPackageId = activeOnnxPackageId,
                    mnnPackages = mnnPackages,
                    activeMnnPackageId = activeMnnPackageId,
                    capability = mnnDeviceCapability,
                    detailCategories = detailCategories,
                    onToggleDetailCategory = onToggleDetailCategory,
                    twoStageStrategy = twoStageStrategy,
                    onSelectTwoStageStrategy = onSelectTwoStageStrategy,
                    onOpenOnnxStore = { onOpenStoreForTab(0) },
                    onOpenMnnStore = { onOpenStoreForTab(1) },
                    onSwitchToOnnxTab = { onSelectEngine(ApiProfile.LOCAL_ENGINE_ONNX) },
                    onSwitchToMnnTab = { onSelectEngine(ApiProfile.LOCAL_ENGINE_MNN) }
                )
            }

            else -> {
                LocalOnnxModelsPanel(
                    packages = onnxPackages,
                    activePackageId = activeOnnxPackageId,
                    isImporting = isImportingOnnx,
                    isTesting = isTestingOnnx,
                    downloadProgress = onnxDownloadProgress,
                    tagRules = tagRules,
                    showHeader = true,
                    onOpenStore = { onOpenStoreForTab(0) },
                    onImportLocal = onImportOnnxLocal,
                    onOpenTagRules = onOpenTagRules,
                    onPauseDownload = onPauseOnnxDownload,
                    onSelectPackage = onSelectOnnxPackage,
                    onAttachLabel = onInspectOnnxLabel,
                    onVerifyPackage = onVerifyOnnxPackage,
                    onDeletePackage = onDeleteOnnxPackage
                )
            }
        }
    }
}

/**
 * 本地 MNN 视觉大模型管理与运行配置面板
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalMnnVlmPanel(
    packages: List<MnnVlmPackage>,
    activePackageId: String?,
    backend: String,
    imageSize: Int,
    capability: MnnVlmBridge.DeviceCapability?,
    isImporting: Boolean,
    isTesting: Boolean,
    downloadProgress: MnnDownloadProgress?,
    onOpenStore: () -> Unit,
    onImportZip: () -> Unit,
    onPauseDownload: () -> Unit,
    onSelectPackage: (String) -> Unit,
    onVerifyPackage: (String) -> Unit,
    onDeletePackage: (String) -> Unit,
    onUpdateBackend: (String) -> Unit,
    customPrompt: String,
    onCustomPromptChanged: (String) -> Unit,
    promptBuilderContent: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(14.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
                Text(
                    text = "本地视觉大模型（阿里 MNN 引擎）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "离线运行 Google Gemma 4、通义 Qwen3.5 / Qwen3-VL、面壁 MiniCPM-V、Apple FastVLM 等 17 款开源多模态视觉模型，直接看懂画面、OCR 文字与中文描述。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 本机算力与内存适配提示条
        capability?.let { cap ->
            val ok = cap.nativeLibraryLoaded
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = if (ok) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (ok) Icons.Default.Memory else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (ok) {
                            String.format(
                                java.util.Locale.US,
                                "本机 %s · %.1f GB 内存 · %s",
                                cap.primaryAbi,
                                cap.totalRamGb,
                                cap.recommendedTierText
                            )
                        } else {
                            cap.unavailableReason ?: "当前设备架构暂不支持本地 MNN 推理（需 64 位 ARM 真机）"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ok) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 操作按钮行：官方一键下载 + 导入 ZIP
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onOpenStore,
                enabled = !isImporting,
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp)
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("下载官方模型", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = onImportZip,
                enabled = !isImporting && downloadProgress == null,
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp)
            ) {
                if (isImporting) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("解压中...", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                } else {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("导入 ZIP", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
            }
        }

        // 下载中进度条
        downloadProgress?.let { dl ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dl.stageText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (dl.downloadedBytes > 0L) {
                                Text(
                                    text = dl.sizeSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        TextButton(onClick = onPauseDownload) {
                            Text("暂停", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                        }
                    }
                    val frac = dl.fraction
                    if (frac != null) {
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                        )
                    }
                }
            }
        }

        // 已安装的 MNN 视觉大模型列表
        if (packages.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Text(
                    text = "暂未安装本地 MNN 视觉大模型。点上方「下载官方模型」支持魔搭国内直连与断点续传，推荐首选 Qwen3.5-2B-MNN（约 1.29 GB）或轻量版 Qwen3.5-0.8B-MNN（约 522 MB）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            packages.forEach { pkg ->
                val isSelected = (activePackageId ?: packages.first().id) == pkg.id
                val ramWarning = capability?.checkRamWarningFor(pkg.minRamGb)
                Surface(
                    onClick = { onSelectPackage(pkg.id) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Text(
                                    text = pkg.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${pkg.sizeDisplayText} · ${pkg.fileCount} 文件 · 建议 ≥${pkg.minRamGb}GB 内存",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isSelected) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        text = "当前",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        if (!ramWarning.isNullOrBlank()) {
                            Text(
                                text = ramWarning,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = { if (!isTesting) onVerifyPackage(pkg.id) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                            ) {
                                Text(
                                    text = if (isTesting) "推理自检中..." else "测试推理",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Surface(
                                onClick = { onDeletePackage(pkg.id) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                            ) {
                                Text(
                                    text = "删除",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 紧凑运行选项（后端 + 输入边长）
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "推理后端",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            LocalMnnVlmService.BACKEND_CPU to "CPU (推荐稳定)",
                            LocalMnnVlmService.BACKEND_OPENCL to "OpenCL GPU"
                        ).forEach { (key, label) ->
                            val active = backend == key
                            Surface(
                                onClick = { onUpdateBackend(key) },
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
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "采样分辨率",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "跟随「分类与整理」· 当前 ${imageSize.coerceIn(336, 512)}px（≤512px）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                Text(
                    text = "OpenCL GPU 已开启 Buffer 加速与核缓存；Qwen3.5 因线性注意力同步限制会自动走全大核 CPU，Gemma 4 / Qwen3-VL / MiniCPM-V / FastVLM 可直接受益于 GPU 加速。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 复用自定义提示词（对本地 MNN 同样生效）
        CollapsibleAdvancedPromptRow(
            customPrompt = customPrompt,
            onCustomPromptChanged = onCustomPromptChanged,
            promptBuilderContent = promptBuilderContent
        )
    }
}

/**
 * 离线两步工作区：ONNX 极速初筛 + 本地 MNN 视觉大模型精标
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalOfflineTwoStagePanel(
    onnxPackages: List<OnnxModelPackage>,
    activeOnnxPackageId: String?,
    mnnPackages: List<MnnVlmPackage>,
    activeMnnPackageId: String?,
    capability: MnnVlmBridge.DeviceCapability?,
    detailCategories: Set<String>,
    onToggleDetailCategory: (String) -> Unit,
    twoStageStrategy: String = com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_COLLABORATIVE,
    onSelectTwoStageStrategy: (String) -> Unit = {},
    onOpenOnnxStore: () -> Unit,
    onOpenMnnStore: () -> Unit,
    onSwitchToOnnxTab: () -> Unit,
    onSwitchToMnnTab: () -> Unit
) {
    val activeOnnx = onnxPackages.find { it.id == activeOnnxPackageId } ?: onnxPackages.firstOrNull()
    val activeMnn = mnnPackages.find { it.id == activeMnnPackageId } ?: mnnPackages.firstOrNull()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TwoStageStrategySelectorCard(
            selectedStrategy = twoStageStrategy,
            isOfflineMode = true,
            onSelectStrategy = onSelectTwoStageStrategy
        )

        // 第 1 步卡片：ONNX
        OfflineStageSummaryCard(
            stepBadge = if (twoStageStrategy == com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION) "规划框架" else "第 1 步",
            title = if (twoStageStrategy == com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_ROUTING) "极速初筛（ONNX）" else "框架与尺度校准（ONNX）",
            modelLabel = activeOnnx?.let { "${it.name} · ${it.tagCount} 标签" } ?: "尚未安装 ONNX 模型",
            isReady = activeOnnx != null,
            actionText = if (activeOnnx != null) "切换模型" else "去下载",
            onAction = if (activeOnnx != null) onSwitchToOnnxTab else onOpenOnnxStore
        )

        // 第 2 步卡片：MNN
        OfflineStageSummaryCard(
            stepBadge = if (twoStageStrategy == com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION) "第 1 步" else "第 2 步",
            title = "细分理解与描述（MNN 视觉模型）",
            modelLabel = activeMnn?.let { "${it.name} · ${it.sizeDisplayText}" } ?: "尚未安装 MNN 视觉大模型",
            isReady = activeMnn != null && (capability?.nativeLibraryLoaded != false),
            actionText = if (activeMnn != null) "切换/调参" else "去下载",
            onAction = if (activeMnn != null) onSwitchToMnnTab else onOpenMnnStore
        )

        // 仅在「分流省流(routing)」模式下需要勾选触发 MNN 精标的复杂类目
        if (twoStageStrategy == com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_ROUTING) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "命中以下分类时自动交由本地 MNN 精标：",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DecisionModelCodec.DEFAULT_CATEGORIES.forEach { cat ->
                            val selected = cat in detailCategories
                            Surface(
                                onClick = { onToggleDetailCategory(cat) },
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else null
                            ) {
                                Text(
                                    text = cat,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineStageSummaryCard(
    stepBadge: String,
    title: String,
    modelLabel: String,
    isReady: Boolean,
    actionText: String,
    onAction: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
        border = BorderStroke(
            1.dp,
            if (isReady) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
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
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isReady) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text(
                    text = stepBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = modelLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isReady) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onAction) {
                Text(actionText, maxLines = 1, softWrap = false)
            }
        }
    }
}

/**
 * 统一「本地模型商店」底部抽屉：
 * - Tab 0：极速打标 ONNX（WD14 / Camie v2）
 * - Tab 1：视觉大模型 MNN（官方 ModelScope 魔搭直连 + HF-Mirror + HuggingFace 多文件断点续传）
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun LocalModelStoreBottomSheet(
    initialTab: Int = 0,
    useMirror: Boolean,
    onToggleMirror: (Boolean) -> Unit,
    // ONNX
    onnxDownloadProgress: OnnxDownloadProgress?,
    onnxPartialCacheBytes: Map<String, Long>,
    installedOnnxNames: Set<String>,
    onDownloadOnnxPreset: (OnnxModelPreset) -> Unit,
    onPauseOnnxDownload: () -> Unit,
    onClearOnnxPartialCache: (String) -> Unit,
    // MNN
    mnnDeviceCapability: MnnVlmBridge.DeviceCapability?,
    mnnDownloadProgress: MnnDownloadProgress?,
    mnnPartialCacheBytes: Map<String, Long>,
    installedMnnNames: Set<String>,
    onDownloadMnnPreset: (MnnVlmPreset) -> Unit,
    onPauseMnnDownload: () -> Unit,
    onClearMnnPartialCache: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }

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
            // 1. 固定标题栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(
                        text = "本地模型商店",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = "官方直连下载，支持断点续传、断网自动重连与后台下载",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 2. 双大类切换：极速 ONNX | 视觉大模型 MNN
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        0 to "零样本 / 极速 ONNX",
                        1 to "视觉大模型 MNN (${LocalMnnVlmService.BUILTIN_PRESETS.size})"
                    ).forEach { (idx, title) ->
                        val active = selectedTab == idx
                        Surface(
                            onClick = { selectedTab = idx },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(11.dp),
                            color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent
                        ) {
                            Text(
                                text = title,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 3. 下载线路切换条
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val domesticLabel = if (selectedTab == 1) "国内直连 (魔搭/镜像)" else "国内镜像 (hf-mirror)"
                    Surface(
                        onClick = { onToggleMirror(true) },
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        color = if (useMirror) MaterialTheme.colorScheme.surface else Color.Transparent,
                        border = if (useMirror) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)) else null
                    ) {
                        Text(
                            text = domesticLabel,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (useMirror) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (useMirror) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 6.dp)
                        )
                    }
                    Surface(
                        onClick = { onToggleMirror(false) },
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        color = if (!useMirror) MaterialTheme.colorScheme.surface else Color.Transparent,
                        border = if (!useMirror) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)) else null
                    ) {
                        Text(
                            text = "HuggingFace 官方",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (!useMirror) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (!useMirror) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // 4. 独立限高可滚动模型列表
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 450.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (selectedTab == 0) {
                    LocalOnnxClassifierService.BUILTIN_PRESETS.forEach { preset ->
                        StoreOnnxPresetCard(
                            preset = preset,
                            downloadProgress = onnxDownloadProgress,
                            cachedBytes = onnxPartialCacheBytes[preset.id] ?: 0L,
                            isInstalled = preset.name in installedOnnxNames,
                            onDownload = { onDownloadOnnxPreset(preset) },
                            onPause = onPauseOnnxDownload,
                            onClearCache = { onClearOnnxPartialCache(preset.id) }
                        )
                    }
                } else {
                    mnnDeviceCapability?.let { cap ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = if (cap.nativeLibraryLoaded) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
                            } else {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.48f)
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (cap.nativeLibraryLoaded) Icons.Default.AutoAwesome else Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (cap.nativeLibraryLoaded) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (cap.nativeLibraryLoaded) {
                                        String.format(
                                            java.util.Locale.US,
                                            "本机总内存 %.1f GB（%s），%s",
                                            cap.totalRamGb,
                                            cap.primaryAbi,
                                            cap.recommendedTierText
                                        )
                                    } else {
                                        cap.unavailableReason ?: "当前设备架构暂不支持本地 MNN 运行"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (cap.nativeLibraryLoaded) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    var selectedMnnFamily by rememberSaveable { mutableStateOf("all") }
                    val familyFilters = listOf(
                        "all" to "全部 (${LocalMnnVlmService.BUILTIN_PRESETS.size})",
                        MnnVlmPreset.FAMILY_GEMMA to "Gemma 4",
                        MnnVlmPreset.FAMILY_QWEN to "Qwen 视觉",
                        MnnVlmPreset.FAMILY_MINICPM to "MiniCPM · 书生",
                        MnnVlmPreset.FAMILY_LITE to "极速轻量"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        familyFilters.forEach { (famKey, famLabel) ->
                            val active = selectedMnnFamily == famKey
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (active) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                    )
                                    .clickable { selectedMnnFamily = famKey }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = famLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    val filteredMnnPresets = if (selectedMnnFamily == "all") {
                        LocalMnnVlmService.BUILTIN_PRESETS
                    } else {
                        LocalMnnVlmService.BUILTIN_PRESETS.filter { it.family == selectedMnnFamily }
                    }
                    filteredMnnPresets.forEach { preset ->
                        StoreMnnPresetCard(
                            preset = preset,
                            capability = mnnDeviceCapability,
                            downloadProgress = mnnDownloadProgress,
                            cachedBytes = mnnPartialCacheBytes[preset.id] ?: 0L,
                            isInstalled = preset.name in installedMnnNames,
                            onDownload = { onDownloadMnnPreset(preset) },
                            onPause = onPauseMnnDownload,
                            onClearCache = { onClearMnnPartialCache(preset.id) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoreOnnxPresetCard(
    preset: OnnxModelPreset,
    downloadProgress: OnnxDownloadProgress?,
    cachedBytes: Long,
    isInstalled: Boolean,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onClearCache: () -> Unit
) {
    val isDownloadingThis = downloadProgress?.presetId == preset.id
    val isAnyDownloading = downloadProgress != null
    val hasCache = cachedBytes > 0L && !isDownloadingThis

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isDownloadingThis) 1.4.dp else 1.dp,
            color = if (isDownloadingThis) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = preset.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isDownloadingThis) {
                    OutlinedButton(onClick = onPause, shape = CircleShape) {
                        Text("暂停", maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Button(onClick = onDownload, enabled = !isAnyDownloading, shape = CircleShape) {
                        val btnText = when {
                            hasCache -> "继续下载"
                            isInstalled -> "重下"
                            else -> "下载"
                        }
                        Text(btnText, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StoreTagPill(preset.badge, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f), MaterialTheme.colorScheme.primary)
                StoreTagPill(preset.approxSizeText, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
                if (preset.isSiglip2) {
                    StoreTagPill(
                        text = "视觉塔仅 90MB",
                        bgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        textColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                if (isInstalled) {
                    StoreTagPill("已安装", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                }
                if (hasCache) {
                    val mbText = String.format(java.util.Locale.US, "%.1f MB", cachedBytes / (1024.0 * 1024.0))
                    StoreTagPill("断点已存 $mbText", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }

            Text(
                text = preset.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (hasCache) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onClearCache) {
                        Text("清除断点缓存", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (isDownloadingThis && downloadProgress != null) {
                StoreProgressBlock(
                    stageText = downloadProgress.stageText,
                    sizeSummary = if (downloadProgress.downloadedBytes > 0L) downloadProgress.sizeSummary else null,
                    fraction = downloadProgress.fraction
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoreMnnPresetCard(
    preset: MnnVlmPreset,
    capability: MnnVlmBridge.DeviceCapability?,
    downloadProgress: MnnDownloadProgress?,
    cachedBytes: Long,
    isInstalled: Boolean,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onClearCache: () -> Unit
) {
    val isDownloadingThis = downloadProgress?.presetId == preset.id
    val isAnyDownloading = downloadProgress != null
    val hasCache = cachedBytes > 0L && !isDownloadingThis
    val ramWarning = capability?.checkRamWarningFor(preset.minRamGb)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isDownloadingThis) 1.4.dp else 1.dp,
            color = if (isDownloadingThis) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = preset.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isDownloadingThis) {
                    OutlinedButton(onClick = onPause, shape = CircleShape) {
                        Text("暂停", maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Button(onClick = onDownload, enabled = !isAnyDownloading, shape = CircleShape) {
                        val btnText = when {
                            hasCache -> "继续下载"
                            isInstalled -> "重下"
                            else -> "下载"
                        }
                        Text(btnText, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StoreTagPill(preset.badge, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f), MaterialTheme.colorScheme.primary)
                StoreTagPill(preset.approxSizeText, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
                StoreTagPill(
                    "建议 ≥${preset.minRamGb}GB 内存",
                    if (ramWarning != null && capability.isArm64) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    if (ramWarning != null && capability.isArm64) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                StoreTagPill(
                    text = if (preset.openclWarning) "大核 CPU 优化" else "支持 OpenCL GPU",
                    bgColor = if (preset.openclWarning) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    textColor = if (preset.openclWarning) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSecondaryContainer
                )
                if (isInstalled) {
                    StoreTagPill("已安装", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                }
                if (hasCache) {
                    val mbText = String.format(java.util.Locale.US, "%.1f MB", cachedBytes / (1024.0 * 1024.0))
                    StoreTagPill("断点已存 $mbText", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }

            Text(
                text = preset.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (hasCache) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onClearCache) {
                        Text("清除断点缓存", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (isDownloadingThis && downloadProgress != null) {
                StoreProgressBlock(
                    stageText = downloadProgress.stageText,
                    sizeSummary = if (downloadProgress.downloadedBytes > 0L) downloadProgress.sizeSummary else null,
                    fraction = downloadProgress.fraction
                )
            }
        }
    }
}

@Composable
private fun StoreTagPill(text: String, bgColor: Color, textColor: Color) {
    Surface(shape = CircleShape, color = bgColor) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun StoreProgressBlock(
    stageText: String,
    sizeSummary: String?,
    fraction: Float?
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stageText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (!sizeSummary.isNullOrBlank()) {
                Text(
                    text = sizeSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )
        }
    }
}
