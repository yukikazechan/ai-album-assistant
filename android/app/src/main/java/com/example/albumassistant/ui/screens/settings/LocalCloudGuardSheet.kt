package com.example.albumassistant.ui.screens.settings

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.albumassistant.data.service.CloudGuardAction
import com.example.albumassistant.data.service.CloudGuardEdgePolicy
import com.example.albumassistant.data.service.CloudGuardScanProgress
import com.example.albumassistant.data.service.CloudGuardScanScope
import com.example.albumassistant.data.service.CloudGuardTriggerType
import com.example.albumassistant.data.service.GuardAuditLogEntry
import com.example.albumassistant.data.service.GuardCandidatePreview
import com.example.albumassistant.data.service.GuardCommitSummary
import com.example.albumassistant.data.service.GuardDiagnosticResult
import com.example.albumassistant.data.service.GuardPreviewScanResult
import com.example.albumassistant.data.service.LocalCloudGuardConfig
import com.example.albumassistant.data.service.LocalOnnxClassifierService
import com.example.albumassistant.data.service.MnnVlmPackage
import com.example.albumassistant.data.service.OnnxDownloadProgress
import com.example.albumassistant.data.service.OnnxModelPackage
import com.example.albumassistant.data.service.Siglip2ZeroShotEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 统一「上云前本地预筛与安全安检」配置及透明审核弹窗（v3.1.0）：
 * - Tab 0（配置与引擎）：合并「安全防上云拦截」与「常规图本地省流预筛」，手动双路选引擎（ONNX / MNN / 仅规则 / 关闭）、
 *   统一收口隐私相册、边缘疑似双方案自由选（进隐私相册+撤回 vs MNN 二次复核）、6 子类开关与三态缓存/豁免管理；
 * - Tab 1（先扫后审与诊断）：只读扫描出带分值与对照场景的可视化审核队列（勾选移入隐私相册 / 标为误判永久放行）+ 单图打分诊断器；
 * - Tab 2（拦截日志与撤回）：查看最近 200 条拦截明细，支持单条或整批一键撤销并永久豁免。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LocalCloudGuardBottomSheet(
    config: LocalCloudGuardConfig,
    installedOnnxPackages: List<OnnxModelPackage>,
    installedMnnPackages: List<MnnVlmPackage>,
    downloadProgress: OnnxDownloadProgress?,
    scanProgress: CloudGuardScanProgress,
    previewResult: GuardPreviewScanResult?,
    lastCommitSummary: GuardCommitSummary?,
    diagnosticResult: GuardDiagnosticResult?,
    isDiagnosing: Boolean,
    auditLogs: List<GuardAuditLogEntry>,
    safeCacheCount: Int,
    exemptCount: Int,
    initialTab: Int = 0,
    // 合并「常规图本地省流预筛」开关（来自原 enableLocalOnnxPreScreen，仅设置页传入非空回调时展示）
    enableCostSavePreScreen: Boolean = false,
    onToggleCostSavePreScreen: ((Boolean) -> Unit)? = null,
    onDismiss: () -> Unit,
    onUpdateConfig: ((LocalCloudGuardConfig) -> LocalCloudGuardConfig) -> Unit,
    onDownloadPreset: (String) -> Unit,
    onPauseDownload: () -> Unit,
    onRunPreviewScan: (CloudGuardScanScope) -> Unit,
    onCancelScan: () -> Unit,
    onCommitReview: (toProtect: List<GuardCandidatePreview>, toExempt: List<GuardCandidatePreview>) -> Unit,
    onDiagnoseImageBytes: (displayName: String, bytes: ByteArray) -> Unit,
    onUndoAuditEntry: (String) -> Unit,
    onUndoAuditBatch: (String) -> Unit,
    onClearSafeCache: () -> Unit,
    onClearExemptions: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current

    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var customKeywordsDraft by remember(config.customDocKeywords) {
        mutableStateOf(config.safeCustomDocKeywords.joinToString("，"))
    }
    var selectedScope by remember { mutableStateOf(CloudGuardScanScope.UNSCREENED_ONLY) }
    var reviewFilter by remember { mutableIntStateOf(0) } // 0=全部 1=重要文件 2=隐私 3=边缘疑似

    var selectedCandidatePaths by remember(previewResult) {
        mutableStateOf(
            previewResult?.candidates.orEmpty()
                .filter { it.selectedByDefault }
                .map { it.path }
                .toSet()
        )
    }

    val singleImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    ?: uri.lastPathSegment?.substringAfterLast('/')
                    ?: "sample.jpg"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null && bytes.isNotEmpty()) {
                    onDiagnoseImageBytes(name, bytes)
                }
            }
        }
    }

    val hasSiglip2 = remember(installedOnnxPackages) { installedOnnxPackages.any { it.isSiglip2 } }
    val hasNsfwFast = remember(installedOnnxPackages) { installedOnnxPackages.any { it.isNsfwFast } }
    val docOnnxOptions = remember(installedOnnxPackages) { installedOnnxPackages.filter { !it.isNsfwFast } }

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
            // 标题栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "上云前本地预筛与安全安检",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "手动选本地引擎，先审后进隐私相册，已筛安全图 0ms 缓存不重算",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
            }

            // 顶部三分页胶囊
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabs = listOf(
                    0 to "配置与引擎",
                    1 to if (previewResult != null && previewResult.candidates.isNotEmpty()) "审核队列 (${previewResult.candidates.size})" else "先扫后审与诊断",
                    2 to if (auditLogs.isNotEmpty()) "日志与撤回 (${auditLogs.count { !it.undone }})" else "日志与撤回"
                )
                tabs.forEach { (idx, label) ->
                    val sel = activeTab == idx
                    Surface(
                        onClick = { activeTab = idx },
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // 下载进度条（如有）
            if (downloadProgress != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${downloadProgress.stageText} ${downloadProgress.sizeSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = onPauseDownload,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("暂停", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        val frac = downloadProgress.fraction
                        if (frac != null) {
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            when (activeTab) {
                // =========================================================
                // Tab 0：配置与手动双路引擎选择
                // =========================================================
                0 -> {
                    // 1. 统一前置两大总开关（安全防上云 + 可选常规图省流预筛）
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(
                                        text = "① 上云前安全防上云拦截",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "发往在线模型前先本地拦截重要文件与隐私图；已通过审核的安全图与豁免图 0ms 直接放行不重算",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = config.enabled,
                                    onCheckedChange = { checked -> onUpdateConfig { it.copy(enabled = checked) } }
                                )
                            }

                            if (onToggleCostSavePreScreen != null) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                        Text(
                                            text = "② 常规图本地省流预筛（可选）",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "普通高置信照片直接由本地 ONNX 打标落库省云端 Token，仅疑难图继续上云",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = enableCostSavePreScreen,
                                        onCheckedChange = onToggleCostSavePreScreen
                                    )
                                }
                            }
                        }
                    }

                    // 2. 手动双路引擎选择（彻底解决「缺少手动选择引擎」）
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Memory, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "手动选择本地识别引擎",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            // 2A. 重要文件引擎选择器
                            Text(
                                text = "重要文件识别引擎",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                GuardOptionChip(
                                    label = "自动优选",
                                    selected = config.safeDocEngineSpec == LocalCloudGuardConfig.ENGINE_AUTO,
                                    onClick = { onUpdateConfig { it.copy(preferredDocPkgId = LocalCloudGuardConfig.ENGINE_AUTO) } }
                                )
                                docOnnxOptions.forEach { pkg ->
                                    val spec = "${LocalCloudGuardConfig.PREFIX_ONNX}${pkg.id}"
                                    GuardOptionChip(
                                        label = "ONNX:${pkg.name}",
                                        selected = config.safeDocEngineSpec == spec || config.safeDocEngineSpec == pkg.id,
                                        onClick = { onUpdateConfig { it.copy(preferredDocPkgId = spec) } }
                                    )
                                }
                                installedMnnPackages.forEach { mnn ->
                                    val spec = "${LocalCloudGuardConfig.PREFIX_MNN}${mnn.id}"
                                    GuardOptionChip(
                                        label = "MNN:${mnn.name}",
                                        selected = config.safeDocEngineSpec == spec,
                                        onClick = { onUpdateConfig { it.copy(preferredDocPkgId = spec) } }
                                    )
                                }
                                GuardOptionChip(
                                    label = "仅文件名规则",
                                    selected = config.safeDocEngineSpec == LocalCloudGuardConfig.ENGINE_RULES_ONLY,
                                    onClick = { onUpdateConfig { it.copy(preferredDocPkgId = LocalCloudGuardConfig.ENGINE_RULES_ONLY) } }
                                )
                                GuardOptionChip(
                                    label = "关闭",
                                    selected = config.safeDocEngineSpec == LocalCloudGuardConfig.ENGINE_DISABLED,
                                    onClick = { onUpdateConfig { it.copy(preferredDocPkgId = LocalCloudGuardConfig.ENGINE_DISABLED) } }
                                )
                            }
                            if (!hasSiglip2) {
                                OutlinedButton(
                                    onClick = { onDownloadPreset(LocalOnnxClassifierService.PRESET_ID_SIGLIP2_BASE_224) },
                                    enabled = downloadProgress == null,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Download, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("下载推荐重要文件引擎 SigLIP 2 (~365MB)", style = MaterialTheme.typography.labelSmall)
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                            // 2B. 隐私敏感引擎选择器
                            Text(
                                text = "隐私敏感识别引擎（与隐私工作台同步）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                GuardOptionChip(
                                    label = "自动优选",
                                    selected = config.safeNsfwEngineSpec == LocalCloudGuardConfig.ENGINE_AUTO,
                                    onClick = { onUpdateConfig { it.copy(preferredNsfwPkgId = LocalCloudGuardConfig.ENGINE_AUTO) } }
                                )
                                installedOnnxPackages.forEach { pkg ->
                                    val spec = "${LocalCloudGuardConfig.PREFIX_ONNX}${pkg.id}"
                                    GuardOptionChip(
                                        label = "ONNX:${pkg.name}",
                                        selected = config.safeNsfwEngineSpec == spec || config.safeNsfwEngineSpec == pkg.id,
                                        onClick = { onUpdateConfig { it.copy(preferredNsfwPkgId = spec) } }
                                    )
                                }
                                installedMnnPackages.forEach { mnn ->
                                    val spec = "${LocalCloudGuardConfig.PREFIX_MNN}${mnn.id}"
                                    GuardOptionChip(
                                        label = "MNN:${mnn.name}",
                                        selected = config.safeNsfwEngineSpec == spec,
                                        onClick = { onUpdateConfig { it.copy(preferredNsfwPkgId = spec) } }
                                    )
                                }
                                GuardOptionChip(
                                    label = "仅已有评分",
                                    selected = config.safeNsfwEngineSpec == LocalCloudGuardConfig.ENGINE_RULES_ONLY,
                                    onClick = { onUpdateConfig { it.copy(preferredNsfwPkgId = LocalCloudGuardConfig.ENGINE_RULES_ONLY) } }
                                )
                                GuardOptionChip(
                                    label = "关闭",
                                    selected = config.safeNsfwEngineSpec == LocalCloudGuardConfig.ENGINE_DISABLED,
                                    onClick = { onUpdateConfig { it.copy(preferredNsfwPkgId = LocalCloudGuardConfig.ENGINE_DISABLED) } }
                                )
                            }
                            if (!hasNsfwFast) {
                                OutlinedButton(
                                    onClick = { onDownloadPreset(LocalOnnxClassifierService.PRESET_ID_NSFW_FAST) },
                                    enabled = downloadProgress == null,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Download, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("下载极速隐私首筛 Falconsai ViT (~83MB)", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    // 3. 边缘疑似图处理方案（双方案自由选）
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "边缘疑似图处理方案",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "当分数刚过阈值处于中间地带时，可自由选择先入隐私相册并保留一键撤回，或交由本机 MNN 视觉大模型自动读图复核。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                GuardOptionChip(
                                    label = "直接进隐私相册（可撤回）",
                                    selected = config.safeEdgePolicy == CloudGuardEdgePolicy.DIRECT_VAULT_WITH_UNDO,
                                    onClick = { onUpdateConfig { it.copy(edgePolicy = CloudGuardEdgePolicy.DIRECT_VAULT_WITH_UNDO.key) } }
                                )
                                GuardOptionChip(
                                    label = "本机 MNN 大模型二次复核",
                                    selected = config.safeEdgePolicy == CloudGuardEdgePolicy.MNN_SECOND_CHECK,
                                    onClick = { onUpdateConfig { it.copy(edgePolicy = CloudGuardEdgePolicy.MNN_SECOND_CHECK.key) } }
                                )
                            }
                            if (config.safeEdgePolicy == CloudGuardEdgePolicy.MNN_SECOND_CHECK) {
                                if (installedMnnPackages.isEmpty()) {
                                    Text(
                                        text = "当前尚未安装本地 MNN 视觉模型（可在「设置 → AI 识别与模型 → 本地离线」下载），未安装时将自动回退为直接进隐私相册并留痕撤回。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    Text(
                                        text = "复核所用 MNN 模型：",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        installedMnnPackages.forEach { mnn ->
                                            val chosen = (config.mnnEdgeVerifyPkgId == mnn.id) ||
                                                (config.mnnEdgeVerifyPkgId.isNullOrBlank() && installedMnnPackages.first().id == mnn.id)
                                            GuardOptionChip(
                                                label = mnn.name,
                                                selected = chosen,
                                                onClick = { onUpdateConfig { it.copy(mnnEdgeVerifyPkgId = mnn.id) } }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. 重要文件细分子类 + 精准度门控 + 统一隐私相册去向
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("重要文件与证件拦截", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "默认仅开启 5 类核心证件/机密，日常购物/转账截图类默认关闭防误伤",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = config.detectImportantDocs,
                                    onCheckedChange = { v -> onUpdateConfig { it.copy(detectImportantDocs = v) } }
                                )
                            }
                            if (config.detectImportantDocs) {
                                Text("去向（统一收口隐私相册）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    GuardOptionChip(
                                        label = "移入隐私相册（重要文件组）",
                                        selected = config.safeDocAction == CloudGuardAction.PRIVACY_VAULT,
                                        onClick = { onUpdateConfig { it.copy(importantDocAction = CloudGuardAction.PRIVACY_VAULT.key) } }
                                    )
                                    GuardOptionChip(
                                        label = "仅本地阻断不上云",
                                        selected = config.safeDocAction == CloudGuardAction.SKIP_ONLY,
                                        onClick = { onUpdateConfig { it.copy(importantDocAction = CloudGuardAction.SKIP_ONLY.key) } }
                                    )
                                }
                                Text("启用检测子类（点按开关）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val enabledCats = config.safeEnabledDocCategories
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Siglip2ZeroShotEngine.ALL_DOC_CATEGORIES.forEach { (catKey, label) ->
                                        val active = catKey in enabledCats
                                        GuardOptionChip(
                                            label = label,
                                            selected = active,
                                            onClick = {
                                                onUpdateConfig { cur ->
                                                    val curSet = cur.safeEnabledDocCategories.toMutableSet()
                                                    if (active) curSet.remove(catKey) else curSet.add(catKey)
                                                    cur.copy(enabledDocCategories = curSet.toList())
                                                }
                                            }
                                        )
                                    }
                                }
                                Text(
                                    text = "识别阈值 ${(config.docSensitivity * 100).roundToInt()}% · 日常场景防误伤强度",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(
                                        Triple("保守防误伤 (36%)", 0.36f, 0.02f),
                                        Triple("均衡推荐 (28%)", 0.28f, -0.06f),
                                        Triple("严格防漏 (20%)", 0.20f, -0.14f)
                                    ).forEach { (label, thresh, margin) ->
                                        GuardOptionChip(
                                            label = label,
                                            selected = kotlin.math.abs(config.docSensitivity - thresh) < 0.03f,
                                            onClick = { onUpdateConfig { it.copy(docSensitivity = thresh, docMinMargin = margin) } }
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("启用文件名证件关键词兜底", style = MaterialTheme.typography.bodySmall)
                                    Switch(
                                        checked = config.enableFilenameRules,
                                        onCheckedChange = { v -> onUpdateConfig { it.copy(enableFilenameRules = v) } }
                                    )
                                }
                                OutlinedTextField(
                                    value = customKeywordsDraft,
                                    onValueChange = { text ->
                                        customKeywordsDraft = text
                                        val parsed = text.split(",", "，", "、", "\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                                        onUpdateConfig { it.copy(customDocKeywords = parsed) }
                                    },
                                    label = { Text("自定义重要文件关键词（逗号分隔）") },
                                    placeholder = { Text("如：营业执照，房产证，体检报告") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // 5. 隐私图片拦截（与隐私工作台共享阈值与白名单）
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("隐私 / 敏感图片拦截", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text("与隐私空间共享阈值与永久豁免名单", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(
                                    checked = config.detectPrivacyNsfw,
                                    onCheckedChange = { v -> onUpdateConfig { it.copy(detectPrivacyNsfw = v) } }
                                )
                            }
                            if (config.detectPrivacyNsfw) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    GuardOptionChip(
                                        label = "移入隐私相册（隐私图片组）",
                                        selected = config.safeNsfwAction == CloudGuardAction.PRIVACY_VAULT,
                                        onClick = { onUpdateConfig { it.copy(privacyNsfwAction = CloudGuardAction.PRIVACY_VAULT.key) } }
                                    )
                                    GuardOptionChip(
                                        label = "仅本地阻断不上云",
                                        selected = config.safeNsfwAction == CloudGuardAction.SKIP_ONLY,
                                        onClick = { onUpdateConfig { it.copy(privacyNsfwAction = CloudGuardAction.SKIP_ONLY.key) } }
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("敏感拦截阈值", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${(config.nsfwThreshold * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                }
                                Slider(
                                    value = config.nsfwThreshold,
                                    onValueChange = { v -> onUpdateConfig { it.copy(nsfwThreshold = v) } },
                                    valueRange = 0.30f..0.92f
                                )
                            }
                        }
                    }

                    // 6. 去重指纹缓存与永久豁免管理
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.VerifiedUser, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                                Text("去重缓存与误判豁免（绝不重复筛选）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                text = "已过筛安全图缓存：$safeCacheCount 张（规则不变时开启自动 0ms 直接放行）\n用户永久豁免白名单：$exemptCount 张（误判撤回后永久不再拦截）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onClearSafeCache,
                                    enabled = safeCacheCount > 0,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text("清空安全缓存", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onClearExemptions,
                                    enabled = exemptCount > 0,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text("清空豁免名单", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                // =========================================================
                // Tab 1：先扫后审可视化审核队列 + 单图快速打分诊断器
                // =========================================================
                1 -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("本地只读安检（先看分值依据，确认后再移入）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                CloudGuardScanScope.entries.forEach { sc ->
                                    GuardOptionChip(
                                        label = sc.displayLabel,
                                        selected = selectedScope == sc,
                                        onClick = { selectedScope = sc }
                                    )
                                }
                            }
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
                                        text = "${scanProgress.stageText}（命中 重要${scanProgress.matchedDocs} / 隐私${scanProgress.matchedNsfw}）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2
                                    )
                                    TextButton(onClick = onCancelScan) {
                                        Text("停止", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                if (frac != null) LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            } else {
                                Button(
                                    onClick = { onRunPreviewScan(selectedScope) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("开始扫描预览（不直接移动文件）")
                                }
                            }
                        }
                    }

                    // 最近提交结果提示
                    lastCommitSummary?.let { cs ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
                        ) {
                            Text(
                                text = "已执行：移入隐私相册 ${cs.movedToVaultCount} 张 · 仅阻断 ${cs.skippedOnlyCount} 张 · 标为误判永久豁免 ${cs.markedExemptCount} 张",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth().padding(12.dp)
                            )
                        }
                    }

                    // 审核队列卡片列表
                    if (previewResult != null) {
                        val allCands = previewResult.candidates
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "本次扫描 ${previewResult.scannedCount} 张（跳过已过筛安全图 ${previewResult.skippedCachedSafeCount} 张 · 跳过豁免 ${previewResult.skippedExemptCount} 张）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "使用引擎：${previewResult.usedModelsSummary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (allCands.isEmpty()) {
                                    Text(
                                        text = previewResult.warningMessage ?: "未检出需要拦截的重要文件或隐私图片，全部安全放行！",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.tertiary,
                                        fontWeight = FontWeight.Medium
                                    )
                                } else {
                                    val filtered = when (reviewFilter) {
                                        1 -> allCands.filter { it.verdict.triggerType == CloudGuardTriggerType.IMPORTANT_DOC || it.verdict.triggerType == CloudGuardTriggerType.BOTH }
                                        2 -> allCands.filter { it.verdict.triggerType == CloudGuardTriggerType.PRIVACY_NSFW || it.verdict.triggerType == CloudGuardTriggerType.BOTH }
                                        3 -> allCands.filter { it.verdict.isEdgeCase }
                                        else -> allCands
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        GuardOptionChip("全部 ${allCands.size}", reviewFilter == 0) { reviewFilter = 0 }
                                        GuardOptionChip("重要文件 ${allCands.count { it.verdict.triggerType == CloudGuardTriggerType.IMPORTANT_DOC || it.verdict.triggerType == CloudGuardTriggerType.BOTH }}", reviewFilter == 1) { reviewFilter = 1 }
                                        GuardOptionChip("隐私 ${allCands.count { it.verdict.triggerType == CloudGuardTriggerType.PRIVACY_NSFW || it.verdict.triggerType == CloudGuardTriggerType.BOTH }}", reviewFilter == 2) { reviewFilter = 2 }
                                        GuardOptionChip("边缘疑似 ${allCands.count { it.verdict.isEdgeCase }}", reviewFilter == 3) { reviewFilter = 3 }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(
                                            onClick = { selectedCandidatePaths = filtered.map { it.path }.toSet() },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) { Text("全选当前", style = MaterialTheme.typography.labelSmall) }
                                        TextButton(
                                            onClick = { selectedCandidatePaths = emptySet() },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) { Text("全不选", style = MaterialTheme.typography.labelSmall) }
                                    }
                                    filtered.take(60).forEach { cand ->
                                        val checked = cand.path in selectedCandidatePaths
                                        val ev = cand.verdict.evidence
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
                                            else MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(
                                                0.8.dp,
                                                if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                            ),
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                selectedCandidatePaths = if (checked) selectedCandidatePaths - cand.path else selectedCandidatePaths + cand.path
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                AsyncImage(
                                                    model = ImageRequest.Builder(context).data(cand.path).size(160).crossfade(false).build(),
                                                    contentDescription = cand.name,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
                                                )
                                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Text(
                                                            text = cand.name,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        )
                                                        if (cand.verdict.isEdgeCase) {
                                                            Text(
                                                                text = "边缘疑似",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.error
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = ev.conciseSummary(),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 3,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Checkbox(
                                                    checked = checked,
                                                    onCheckedChange = { c ->
                                                        selectedCandidatePaths = if (c) selectedCandidatePaths + cand.path else selectedCandidatePaths - cand.path
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    if (filtered.size > 60) {
                                        Text("当前仅预览前 60 张（全部勾选提交将生效于全部 ${selectedCandidatePaths.size} 张）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    val toProtect = allCands.filter { it.path in selectedCandidatePaths }
                                    val toExempt = allCands.filter { it.path !in selectedCandidatePaths }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { onCommitReview(toProtect, toExempt) },
                                            enabled = toProtect.isNotEmpty() || toExempt.isNotEmpty(),
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Default.Lock, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                if (toExempt.isNotEmpty()) "确认移入 ${toProtect.size} 张（其余 ${toExempt.size} 张豁免）"
                                                else "确认移入隐私相册 (${toProtect.size} 张)",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 单图快速试跑诊断器
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.BugReport, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                                Text("单图打分诊断器（调阈值神器）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                text = "任选 1 张日常图或证件图，实时打印双路引擎耗时、各探针原始分值、对照日常场景分与是否拦截。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { singleImagePicker.launch("image/*") },
                                enabled = !isDiagnosing,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(if (isDiagnosing) "正在用本地引擎测算..." else "选择 1 张图片实测打分")
                            }
                            diagnosticResult?.let { diag ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${diag.fileName}（${diag.elapsedMs}ms）",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = if (diag.verdict.shouldIntercept) "结论：命中拦截 -> ${diag.verdict.reason}"
                                            else if (diag.marginSuppressed) "结论：已放行（日常对照分压倒文档探针，已自动抑制误报）"
                                            else "结论：安全放行（未触及阈值）",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (diag.verdict.shouldIntercept) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "引擎：重要文件=${diag.docEngineUsed} | 隐私=${diag.nsfwEngineUsed}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "隐私分：${(diag.nsfwScore * 100).roundToInt()}%（阈值 ${(config.nsfwThreshold * 100).roundToInt()}%）" +
                                                if (diag.bestNonDocLabel.isNotBlank()) " | 日常对照最高：${diag.bestNonDocLabel} ${(diag.bestNonDocScore * 100).roundToInt()}%" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (diag.docProbeScores.isNotEmpty()) {
                                            Text(
                                                text = "重要文件探针分值：" + diag.docProbeScores.entries.take(5)
                                                    .joinToString(" · ") { (k, v) -> "$k ${(v * 100).roundToInt()}%" },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // =========================================================
                // Tab 2：拦截审计日志与按单张/整批一键撤回
                // =========================================================
                2 -> {
                    if (auditLogs.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
                                Text("暂无本地拦截记录", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "后续无论手动安检还是云端前自动拦截，都会在这里留下完整引擎与分值依据并支持一键撤回。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
                        val grouped = remember(auditLogs) { auditLogs.groupBy { it.batchId.ifBlank { it.id } } }
                        grouped.entries.take(15).forEach { (batchId, items) ->
                            val activeCount = items.count { !it.undone }
                            val first = items.first()
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${first.batchLabel.ifBlank { "本地拦截批次" }} · ${items.size} 张",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = fmt.format(Date(first.timestampMs)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (activeCount > 0) {
                                            FilledTonalButton(
                                                onClick = { onUndoAuditBatch(batchId) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Icon(Icons.Default.Restore, null, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("整批撤回 ($activeCount)", style = MaterialTheme.typography.labelSmall)
                                            }
                                        } else {
                                            Text("已全部撤回", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                        }
                                    }
                                    items.take(8).forEach { log ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = log.fileName,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = log.evidence.conciseSummary(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (log.undone) {
                                                Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                                            } else {
                                                TextButton(
                                                    onClick = { onUndoAuditEntry(log.id) },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                                ) {
                                                    Text("撤回豁免", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                    }
                                    if (items.size > 8) {
                                        Text("其余 ${items.size - 8} 张可使用上方「整批撤回」统一处理", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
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
private fun GuardOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
