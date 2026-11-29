package com.example.albumassistant.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.data.model.ApiProfile
import com.example.albumassistant.data.service.DecisionModelCodec
import com.example.albumassistant.data.service.LocalOnnxClassifierService
import com.example.albumassistant.data.service.OnnxModelPackage
import com.example.albumassistant.data.service.OnnxDownloadProgress
import com.example.albumassistant.data.service.OnnxModelPreset
import com.example.albumassistant.data.service.OnnxTagRulesConfig
import com.example.albumassistant.data.service.ProtocolProbeResult

/**
 * 顶部 2×2 AI 运行策略选择器：扁平高辨识度，等高对齐且绝不换行挤压
 */
@Composable
internal fun AiRunModeGridSelector(
    selectedMode: String,
    onSelectMode: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "运行策略",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "按需显示对应配置",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
        val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RunModeOptionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.AutoAwesome,
                title = if (isEn) "Cloud VLM" else "大模型精标",
                subtitle = if (isEn) "Subcats · Captions" else "子分类 · 描述",
                selected = selectedMode == ApiProfile.AI_RUN_MODE_LLM,
                onClick = { onSelectMode(ApiProfile.AI_RUN_MODE_LLM) }
            )
            RunModeOptionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Bolt,
                title = if (isEn) "Decision Fast" else "决策极速",
                subtitle = if (isEn) "Zero-Out · High RPS" else "0 输出 · 高并发",
                selected = selectedMode == ApiProfile.AI_RUN_MODE_DECISION,
                onClick = { onSelectMode(ApiProfile.AI_RUN_MODE_DECISION) }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RunModeOptionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Route,
                title = if (isEn) "Two-Stage" else "智能两步",
                subtitle = if (isEn) "Framework + Refine" else "协同 / 分流",
                selected = selectedMode == ApiProfile.AI_RUN_MODE_TWO_STAGE,
                onClick = { onSelectMode(ApiProfile.AI_RUN_MODE_TWO_STAGE) }
            )
            RunModeOptionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Memory,
                title = if (isEn) "On-Device" else "本地离线",
                subtitle = "ONNX / MNN",
                selected = selectedMode == ApiProfile.AI_RUN_MODE_LOCAL_ONNX,
                onClick = { onSelectMode(ApiProfile.AI_RUN_MODE_LOCAL_ONNX) }
            )
        }
    }
}

@Composable
private fun RunModeOptionCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 58.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 两步协同策略切换卡（同时服务「智能两步」与「离线两步」）：
 * - 框架+细分（推荐）：ONNX/决策先定大类框架+校准NSFW → 视觉模型携带先验细分角色/作品/描述
 * - 提细→规划：视觉模型先提炼画面具体内容 → 决策/ONNX按统一词表框架定大类归档
 * - 分流省流：常规图第一步直接归档，仅复杂类目进入第二步精标
 */
@Composable
internal fun TwoStageStrategySelectorCard(
    selectedStrategy: String,
    isOfflineMode: Boolean,
    onSelectStrategy: (String) -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val normalized = com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(selectedStrategy)
    val options = listOf(
        Triple(
            com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_COLLABORATIVE,
            if (isEn) "Framework+Detail" else "框架+细分",
            if (isOfflineMode) {
                if (isEn) "ONNX sets primary category & calibrated NSFW → MNN refines character/work/description"
                else "推荐：ONNX 先定稳定大类框架与校准 NSFW，再把框架传给 MNN 视觉模型专注细分角色/作品与中文描述"
            } else {
                if (isEn) "Decision model locks category framework & calibrated NSFW → VLM refines details & description"
                else "推荐：决策模型先定大类框架与校准 NSFW，再交给视觉大模型专注细分作品/角色与自然描述"
            }
        ),
        Triple(
            com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION,
            if (isEn) "VLM→Planner" else "提细→规划",
            if (isOfflineMode) {
                if (isEn) "MNN extracts concrete visual details first → ONNX anchors canonical tags & calibrated NSFW"
                else "反向协同：MNN 先看图提炼具体画面与描述，再由 ONNX 补全标准词表框架与校准 NSFW"
            } else {
                if (isEn) "VLM extracts rich concrete details first → Decision model plans unified taxonomy & NSFW"
                else "反向协同：视觉模型先提出画面具体角色与内容，再由决策模型统一规划归档分类与标准标签"
            }
        ),
        Triple(
            com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_ROUTING,
            if (isEn) "Fast Route" else "分流省流",
            if (isOfflineMode) {
                if (isEn) "Simple photos finish in ONNX instantly; only selected complex categories run MNN"
                else "省电加速：常规图 ONNX 秒出结果，仅命中下方细分类目时调用 MNN 精标融合"
            } else {
                if (isEn) "Simple photos settle in Decision model; only complex categories call VLM"
                else "极速省流：常规图决策一步归档，仅命中下方复杂类别时调用大模型精标融合"
            }
        )
    )
    val activeDesc = options.firstOrNull { it.first == normalized }?.third.orEmpty()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (isEn) "Two-Stage Collaboration Mode" else "两步协同方式",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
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
                    options.forEach { (key, label, _) ->
                        val active = normalized == key
                        Surface(
                            onClick = { onSelectStrategy(key) },
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            border = if (active) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else null
                        ) {
                            Text(
                                text = label,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp)
                            )
                        }
                    }
                }
            }
            Text(
                text = activeDesc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 「智能两步」模式下的双段切换条：避免把两张大模型/决策大卡片叠在同一屏
 */
@Composable
internal fun TwoStageSegmentSwitcher(
    selectedStage: Int,
    decisionReady: Boolean,
    llmReady: Boolean,
    onSelectStage: (Int) -> Unit
) {
    val isEnSeg = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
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
            TwoStageSegmentItem(
                modifier = Modifier.weight(1f),
                label = if (isEnSeg) "1 · Decision" else "1 · 决策模型",
                ready = decisionReady,
                selected = selectedStage == 0,
                onClick = { onSelectStage(0) }
            )
            TwoStageSegmentItem(
                modifier = Modifier.weight(1f),
                label = if (isEnSeg) "2 · Vision LLM" else "2 · 视觉大模型",
                ready = llmReady,
                selected = selectedStage == 1,
                onClick = { onSelectStage(1) }
            )
        }
    }
}

@Composable
private fun TwoStageSegmentItem(
    modifier: Modifier = Modifier,
    label: String,
    ready: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)) else null,
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        if (ready) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    )
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 扁平化独立模型配置面板（直接置于 SettingsSection 内部，消除多重嵌套卡片与宽度挤压）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FlatModelConfigPanel(
    slotTitle: String,
    slotHint: String,
    accentColor: Color,
    allowedProviders: List<String>,
    profiles: List<ApiProfile>,
    activeProfileId: String?,
    provider: String,
    baseUrl: String,
    apiKey: String,
    modelName: String,
    models: List<String>,
    isSaving: Boolean,
    isTesting: Boolean,
    probe: ProtocolProbeResult?,
    onSelectProfile: (String) -> Unit,
    onAddProfile: (String, String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onProviderChanged: (String) -> Unit,
    onBaseUrlChanged: (String) -> Unit,
    onApiKeyChanged: (String) -> Unit,
    onModelNameChanged: (String) -> Unit,
    onFetchModels: () -> Unit,
    onTestConnection: () -> Unit,
    extraContent: (@Composable () -> Unit)? = null
) {
    val isEnPanel = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    var showAddDialog by remember { mutableStateOf(false) }
    var showApiKey by remember { mutableStateOf(false) }
    var providerMenuOpen by remember { mutableStateOf(false) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    val fieldShape = RoundedCornerShape(12.dp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 标题行 + Key 就绪状态徽章
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(14.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Text(
                        text = slotTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val hasKey = apiKey.isNotBlank()
                Surface(
                    shape = CircleShape,
                    color = if (hasKey) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = if (hasKey) (if (isEnPanel) "Key Ready" else "已填 Key") else (if (isEnPanel) "No Key" else "待填 Key"),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (hasKey) MaterialTheme.colorScheme.onTertiaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = slotHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 紧凑配置组胶囊条 + 右侧固定「+ 新建」胶囊
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                profiles.forEach { profile ->
                    val isSel = profile.id == activeProfileId
                    Surface(
                        onClick = { onSelectProfile(profile.id) },
                        shape = CircleShape,
                        color = if (isSel) accentColor.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSel) accentColor.copy(alpha = 0.7f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = 11.dp,
                                end = if (profiles.size > 1 && isSel) 7.dp else 11.dp,
                                top = 6.dp,
                                bottom = 6.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = profile.safeName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSel) accentColor else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                            if (profiles.size > 1 && isSel) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = if (isEnPanel) "Delete profile" else "删除配置组",
                                    tint = accentColor.copy(alpha = 0.85f),
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .clickable { onDeleteProfile(profile.id) }
                                )
                            }
                        }
                    }
                }
            }
            Surface(
                onClick = { showAddDialog = true },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = if (isEnPanel) "New profile" else "新建配置组",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isEnPanel) "New" else "新建",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // 表单化协议下拉选择框（与下方 OutlinedTextField 视觉宽度/圆角完全统一）
        Box(modifier = Modifier.fillMaxWidth()) {
            Surface(
                onClick = { providerMenuOpen = true },
                modifier = Modifier.fillMaxWidth(),
                shape = fieldShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = if (isEnPanel) "API Protocol" else "接口协议",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = ApiProfile.displayNameFor(provider),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = if (isEnPanel) "Switch protocol" else "切换协议",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            DropdownMenu(
                expanded = providerMenuOpen,
                onDismissRequest = { providerMenuOpen = false }
            ) {
                allowedProviders.forEach { p ->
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
                            onProviderChanged(p)
                            providerMenuOpen = false
                        }
                    )
                }
            }
        }

        OutlinedTextField(
            value = baseUrl,
            onValueChange = onBaseUrlChanged,
            label = { Text(if (isEnPanel) "API Base URL" else "API 接口地址 (Base URL)") },
            placeholder = { Text(ApiProfile.defaultBaseUrlFor(provider)) },
            modifier = Modifier.fillMaxWidth(),
            shape = fieldShape,
            singleLine = true
        )

        OutlinedTextField(
            value = apiKey,
            onValueChange = onApiKeyChanged,
            label = { Text("API Key") },
            modifier = Modifier.fillMaxWidth(),
            shape = fieldShape,
            singleLine = true,
            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showApiKey = !showApiKey }) {
                    Icon(
                        imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (showApiKey) (if (isEnPanel) "Hide" else "隐藏") else (if (isEnPanel) "Show" else "显示")
                    )
                }
            }
        )

        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = modelName,
                onValueChange = onModelNameChanged,
                label = { Text(if (isEnPanel) "Model ID" else "模型标识 (Model ID)") },
                placeholder = { Text(ApiProfile.defaultModelFor(provider)) },
                modifier = Modifier.fillMaxWidth(),
                shape = fieldShape,
                singleLine = true,
                trailingIcon = {
                    if (models.isNotEmpty()) {
                        IconButton(onClick = { modelMenuOpen = true }) {
                            Icon(Icons.Default.ArrowDropDown, contentDescription = if (isEnPanel) "Pick model" else "选择模型")
                        }
                    }
                }
            )
            DropdownMenu(
                expanded = modelMenuOpen,
                onDismissRequest = { modelMenuOpen = false }
            ) {
                models.forEach { m ->
                    DropdownMenuItem(
                        text = { Text(m) },
                        onClick = {
                            onModelNameChanged(m)
                            modelMenuOpen = false
                        }
                    )
                }
            }
        }

        // 等宽双操作按钮（统一 42dp 高度、单行不截断）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onFetchModels,
                enabled = !isSaving && apiKey.isNotBlank(),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp),
                shape = fieldShape,
                contentPadding = PaddingValues(horizontal = 10.dp)
            ) {
                Text(
                    text = if (isEnPanel) "Fetch Models" else "获取模型列表",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onTestConnection,
                enabled = !isTesting && apiKey.isNotBlank(),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp),
                shape = fieldShape,
                contentPadding = PaddingValues(horizontal = 10.dp)
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isEnPanel) "Testing" else "检测中", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                } else {
                    Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(if (isEnPanel) "Test API" else "测试连接", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
            }
        }

        probe?.let { p ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = fieldShape,
                color = if (p.success) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (p.success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (p.success) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(17.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = p.summary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (p.success) MaterialTheme.colorScheme.onTertiaryContainer
                            else MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = "端点：${p.endpointUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!p.detail.isNullOrBlank()) {
                            Text(
                                text = p.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        extraContent?.invoke()
    }

    if (showAddDialog) {
        ScopedAddProfileDialog(
            dialogTitle = "新建${slotTitle}组",
            allowedProviders = allowedProviders,
            onDismiss = { showAddDialog = false },
            onConfirm = { name, selectedProvider ->
                onAddProfile(name, selectedProvider)
                showAddDialog = false
            }
        )
    }
}

/**
 * 折叠式高级提示词区（默认单行收起，消除大模型配置页的纵向膨胀）
 */
@Composable
internal fun CollapsibleAdvancedPromptRow(
    customPrompt: String,
    onCustomPromptChanged: (String) -> Unit,
    promptBuilderContent: @Composable () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val isCustomized = customPrompt.isNotBlank()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "高级 · 自定义提示词",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (isCustomized) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = if (isCustomized) "已自定义" else "内置默认",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isCustomized) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    promptBuilderContent()
                    OutlinedTextField(
                        value = customPrompt,
                        onValueChange = onCustomPromptChanged,
                        label = { Text("自定义提示词（可选）") },
                        placeholder = { Text("留空则使用内置智能提示词") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        minLines = 2,
                        maxLines = 5
                    )
                    if (isCustomized) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { onCustomPromptChanged("") }) {
                                Text("恢复内置默认提示词", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 「智能两步」模式下勾选送入大模型精标的复杂类别（紧凑胶囊，不浪费行高）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TwoStageDetailCategoryPicker(
    selectedCategories: Set<String>,
    onToggleCategory: (String) -> Unit
) {
    val allCategories = DecisionModelCodec.DEFAULT_CATEGORIES
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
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
                    text = "送入大模型精标的类别",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${selectedCategories.count { it in allCategories }} / ${allCategories.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = "勾选的类别由决策模型识别后转交大模型补全作品/角色与描述，其余直接快速归档。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                allCategories.forEach { cat ->
                    val selected = cat in selectedCategories
                    Surface(
                        onClick = { onToggleCategory(cat) },
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Text(
                            text = cat,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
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

/**
 * 扁平化本地 ONNX 开源模型管理面板（直接用于「本地 ONNX」策略，或在云端模式开启初筛时展开）
 */
@Composable
internal fun LocalOnnxModelsPanel(
    packages: List<OnnxModelPackage>,
    activePackageId: String?,
    isImporting: Boolean,
    isTesting: Boolean,
    downloadProgress: OnnxDownloadProgress?,
    tagRules: OnnxTagRulesConfig = OnnxTagRulesConfig(),
    showHeader: Boolean = true,
    onOpenStore: () -> Unit,
    onImportLocal: () -> Unit,
    onOpenTagRules: () -> Unit = {},
    onPauseDownload: () -> Unit,
    onSelectPackage: (String) -> Unit,
    onAttachLabel: (String) -> Unit,
    onVerifyPackage: (String) -> Unit,
    onDeletePackage: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showHeader) {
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
                            .background(MaterialTheme.colorScheme.tertiary)
                    )
                    Text(
                        text = "本地 ONNX 离线模型包",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "支持一键下载 WD14 / Camie v2 / PixAI 模型包或导入本地 .zip/.onnx，使用本地模型离线推理。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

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
                Text("一键下载模型", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = onImportLocal,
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
                    Text("导入中...", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                } else {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("本地导入", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
            }
        }

        // 注意：「标签体系与 AI 中文化」已提升至 AI 模型分组公共入口，所有 4 种运行策略均可见复用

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

        if (packages.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Text(
                    text = "暂未安装本地模型。点上方「一键下载模型」支持国内镜像与断点续传，也可本地导入 .zip/.onnx 模型包。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            packages.forEach { pkg ->
                val isSelected = (activePackageId ?: packages.first().id) == pkg.id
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
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = pkg.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                val compactTagCount = when {
                                    pkg.tagCount >= 1000 -> String.format(java.util.Locale.US, "%.1fK 词", pkg.tagCount / 1000f)
                                    pkg.tagCount > 0 -> "${pkg.tagCount} 词"
                                    else -> "未绑词表"
                                }
                                Text(
                                    text = "${pkg.inputWidth}px · ${pkg.sizeMbText} · $compactTagCount",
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CompactOnnxActionChip(
                                text = if (pkg.tagCount > 0) "原配词表" else "补全原配表",
                                tint = MaterialTheme.colorScheme.onSurface,
                                bgColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                onClick = { onAttachLabel(pkg.id) }
                            )
                            CompactOnnxActionChip(
                                text = "测试推理",
                                tint = MaterialTheme.colorScheme.primary,
                                bgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                enabled = !isTesting,
                                onClick = { onVerifyPackage(pkg.id) }
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Surface(
                                onClick = { onDeletePackage(pkg.id) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "删除模型",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "删除",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        maxLines = 1,
                                        softWrap = false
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
private fun CompactOnnxActionChip(
    text: String,
    tint: Color,
    bgColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = bgColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

/**
 * 云端模式底部的单行紧凑 ONNX 初筛开关：未开启时仅占一行，开启或下载中才展开模型包管理
 */
@Composable
internal fun LocalOnnxPreScreenStrip(
    enabled: Boolean,
    activePackage: OnnxModelPackage?,
    downloadProgress: OnnxDownloadProgress?,
    onToggleEnabled: (Boolean) -> Unit,
    expandedContent: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "使用本地模型预筛",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        downloadProgress != null -> downloadProgress.stageText
                        activePackage != null -> "当前：${activePackage.name} · 常规图端侧直出"
                        else -> "云端前离线过滤常规图，开启后可下载/导入模型"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggleEnabled
            )
        }

        AnimatedVisibility(visible = enabled || downloadProgress != null) {
            expandedContent()
        }
    }
}

@Composable
private fun ScopedAddProfileDialog(
    dialogTitle: String,
    allowedProviders: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var selectedProvider by remember { mutableStateOf(allowedProviders.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialogTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("配置名称（可留空使用默认名）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                allowedProviders.forEach { p ->
                    val selected = selectedProvider == p
                    Surface(
                        onClick = { selectedProvider = p },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = { selectedProvider = p })
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ApiProfile.displayNameFor(p), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(ApiProfile.subtitleFor(p), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim(), selectedProvider) }) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 精修版开源 ONNX 模型下载抽屉：
 * - 固定顶部栏 + 固定双段下载源切换（绝不裁切、绝不换行爆炸）
 * - 完整支持 HTTP Range 断点续传、自动重连、暂停保留缓存、一键清缓存
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun OnnxModelStoreBottomSheetV2(
    useMirror: Boolean,
    onToggleMirror: (Boolean) -> Unit,
    downloadProgress: OnnxDownloadProgress?,
    partialCacheBytes: Map<String, Long>,
    installedNames: Set<String>,
    onDownloadPreset: (OnnxModelPreset) -> Unit,
    onPauseDownload: () -> Unit,
    onClearPartialCache: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val presets = LocalOnnxClassifierService.BUILTIN_PRESETS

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
            // 1. 固定头部（绝不随列表滚出裁剪）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "开源 ONNX 模型下载",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = "支持断点续传与断网自动重连，切出页面后台继续下载",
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

            // 2. 固定双段式镜像切换条（严格单行不换行）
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
                    Surface(
                        onClick = { onToggleMirror(true) },
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        color = if (useMirror) MaterialTheme.colorScheme.surface else Color.Transparent,
                        border = if (useMirror) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)) else null
                    ) {
                        Text(
                            text = "国内镜像 (hf-mirror)",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (useMirror) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (useMirror) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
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
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (!useMirror) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (!useMirror) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // 3. 独立限高可滚动模型列表
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                presets.forEach { preset ->
                    val isDownloadingThis = downloadProgress?.presetId == preset.id
                    val isAnyDownloading = downloadProgress != null
                    val isInstalled = preset.name in installedNames
                    val cachedBytes = partialCacheBytes[preset.id] ?: 0L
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
                            // 第一行：模型名（单行左）+ 操作按钮（单行右），绝不互相挤压换行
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
                                    OutlinedButton(
                                        onClick = onPauseDownload,
                                        shape = CircleShape
                                    ) {
                                        Text("暂停", maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.error)
                                    }
                                } else {
                                    Button(
                                        onClick = { onDownloadPreset(preset) },
                                        enabled = !isAnyDownloading,
                                        shape = CircleShape
                                    ) {
                                        val btnText = when {
                                            hasCache -> "继续下载"
                                            isInstalled -> "重下"
                                            else -> "下载"
                                        }
                                        Text(btnText, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                                    }
                                }
                            }

                            // 第二行：独立标签行（FlowRow 自动排布，单个胶囊永不折断成两行）
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                                ) {
                                    Text(
                                        text = preset.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = preset.approxSizeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                if (isInstalled) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.tertiaryContainer
                                    ) {
                                        Text(
                                            text = "已安装",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                if (hasCache) {
                                    val mbText = String.format(java.util.Locale.US, "%.1f MB", cachedBytes / (1024.0 * 1024.0))
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = "断点已存 $mbText",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }

                            Text(
                                text = preset.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (hasCache) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(onClick = { onClearPartialCache(preset.id) }) {
                                        Text("清除断点缓存", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }

                            if (isDownloadingThis && downloadProgress != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = downloadProgress.stageText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (downloadProgress.downloadedBytes > 0L) {
                                            Text(
                                                text = downloadProgress.sizeSummary,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(start = 8.dp)
                                            )
                                        }
                                    }
                                    val frac = downloadProgress.fraction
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
                    }
                }
            }
        }
    }
}
