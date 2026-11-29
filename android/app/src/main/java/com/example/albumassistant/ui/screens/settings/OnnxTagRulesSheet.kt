package com.example.albumassistant.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.data.model.ApiProfile
import com.example.albumassistant.data.service.DecisionModelCodec
import com.example.albumassistant.data.service.OnnxCategoryRoute
import com.example.albumassistant.data.service.OnnxTagLocalization
import com.example.albumassistant.data.service.OnnxTagRulesConfig
import com.example.albumassistant.data.service.TaskManagerService

/**
 * 统一「标签体系与语言」抽屉（v1.3.4 零基础易用重构版）：
 * 顶部状态条一眼告知当前运行策略实际生效的是哪套词表；
 * 主体拆分为 3 个职责分明的分页，彻底告别「万词模型表 / 240词离线翻译字典 / 决策16~24词表」混杂：
 * - 分页 0「词表选择」：按当前模式展示正在生效的词表与单选卡片（Radio + 生效中），直接管理共享主分类与我的自定义词表；
 * - 分页 1「语言与转换」：明确区分「离线翻译字典（仅翻 240+ 常见词）」与「云端模型翻译」，支持全库可逆转换（进任务列表看明细）+ 新图默认语言；
 * - 分页 2「识别微调」：过滤水标签、识别灵敏度、单图上限、关键词自动归类与屏蔽词。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun OnnxTagRulesBottomSheet(
    rules: OnnxTagRulesConfig,
    aiRunMode: String = ApiProfile.AI_RUN_MODE_LLM,
    activeOnnxPackageName: String? = null,
    activeOnnxTagCount: Int = 0,
    initialTab: Int = 0,
    generativeProfiles: List<ApiProfile> = emptyList(),
    selectedToolProfileId: String? = null,
    fallbackLlmSummary: String = "",
    hasFallbackLlmKey: Boolean = false,
    isGeneratingVocab: Boolean = false,
    isLaunchingTransform: Boolean = false,
    lastVocabMessage: String? = null,
    onSelectToolProfile: (String) -> Unit = {},
    onOpenActiveOnnxLabelTable: (() -> Unit)? = null,
    onRulesChanged: (OnnxTagRulesConfig) -> Unit,
    onGenerateVocabWithAi: (String) -> Unit = {},
    onStartLibraryTagTransform: (targetMode: String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }

    var aiRequirement by remember { mutableStateOf("") }
    var newCategoryInput by remember { mutableStateOf("") }
    var newTagInput by remember { mutableStateOf("") }
    var showDecisionInOtherMode by remember { mutableStateOf(false) }
    var showAdvancedRoutes by remember { mutableStateOf(false) }
    var routeTrigger by remember { mutableStateOf("") }
    var routeCategory by remember { mutableStateOf("") }
    var routeSubcategory by remember { mutableStateOf("") }
    var blockInput by remember { mutableStateOf("") }

    val effectiveSelectedProfileId = remember(selectedToolProfileId, generativeProfiles, hasFallbackLlmKey) {
        when {
            selectedToolProfileId == TaskManagerService.TAG_TOOL_LOCAL_DICT_ID -> TaskManagerService.TAG_TOOL_LOCAL_DICT_ID
            !selectedToolProfileId.isNullOrBlank() && generativeProfiles.any { it.id == selectedToolProfileId } -> selectedToolProfileId
            generativeProfiles.any { it.safeApiKey.isNotBlank() } ->
                generativeProfiles.first { it.safeApiKey.isNotBlank() }.id
            hasFallbackLlmKey -> "__current_llm__"
            else -> TaskManagerService.TAG_TOOL_LOCAL_DICT_ID
        }
    }
    val selectedProfileHasKey = remember(effectiveSelectedProfileId, generativeProfiles, hasFallbackLlmKey) {
        when (effectiveSelectedProfileId) {
            TaskManagerService.TAG_TOOL_LOCAL_DICT_ID -> false
            "__current_llm__" -> hasFallbackLlmKey
            else -> generativeProfiles.find { it.id == effectiveSelectedProfileId }?.safeApiKey?.isNotBlank() == true
        }
    }
    val modelStatusBadge = remember(effectiveSelectedProfileId, selectedProfileHasKey) {
        when {
            effectiveSelectedProfileId == TaskManagerService.TAG_TOOL_LOCAL_DICT_ID -> "离线字典"
            selectedProfileHasKey -> "云端可用"
            else -> "未填 Key"
        }
    }

    val isDecisionMode = aiRunMode == ApiProfile.AI_RUN_MODE_DECISION ||
        aiRunMode == ApiProfile.AI_RUN_MODE_TWO_STAGE
    val isOnnxMode = aiRunMode == ApiProfile.AI_RUN_MODE_LOCAL_ONNX

    val activeModeTitle = remember(aiRunMode) {
        when (aiRunMode) {
            ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> "本地离线"
            ApiProfile.AI_RUN_MODE_DECISION -> "决策极速"
            ApiProfile.AI_RUN_MODE_TWO_STAGE -> "智能两步"
            else -> "大模型精标"
        }
    }
    val activeStatusSummary = remember(rules, aiRunMode, activeOnnxPackageName, activeOnnxTagCount) {
        rules.summaryForRunMode(aiRunMode, activeOnnxTagCount)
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
            // 1. 固定头部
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
                            imageVector = Icons.Default.Translate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "标签体系与语言",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "当前模式：$activeModeTitle · $activeStatusSummary",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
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

            // 2. 顶部 3 分页清晰切换（词表选择 / 语言与转换 / 识别微调）
            SegmentedThreeChoice(
                options = listOf(
                    "0" to "词表选择",
                    "1" to "语言与转换",
                    "2" to "识别微调"
                ),
                selectedKey = selectedTab.toString(),
                onSelect = { selectedTab = it.toIntOrNull() ?: 0 }
            )

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // 3. 分页主体内容
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 530.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (selectedTab) {
                    0 -> {
                        // ==================== 分页 1：词表选择 ====================
                        if (isOnnxMode) {
                            // 本地 ONNX 模式：直白说明当前用的是模型自带万词表，不是 16 项决策表
                            ActiveVocabHighlightCard(
                                title = "当前识图词表：模型自带全量表",
                                subtitle = if (!activeOnnxPackageName.isNullOrBlank()) {
                                    "$activeOnnxPackageName（共 ${activeOnnxTagCount.takeIf { it > 0 } ?: 0} 词）· 与决策 16 项无关"
                                } else {
                                    "请先在上方安装 WD14 / Camie / PixAI 模型包，识图时自动使用其全量词表"
                                },
                                actionLabel = if (onOpenActiveOnnxLabelTable != null && !activeOnnxPackageName.isNullOrBlank()) {
                                    "浏览模型全量词表"
                                } else null,
                                onActionClick = {
                                    onDismiss()
                                    onOpenActiveOnnxLabelTable?.invoke()
                                }
                            )
                        } else if (isDecisionMode) {
                            // 决策模式 / 智能两步：用 3 张带 Radio + 生效中 徽章的单选卡片彻底讲清！
                            DecisionVocabSelectorSection(
                                rules = rules,
                                onSelectSource = { src ->
                                    onRulesChanged(rules.copy(decisionTagSource = src))
                                }
                            )
                        } else {
                            // 大模型精标模式
                            ActiveVocabHighlightCard(
                                title = "当前识图方式：大模型自由打标",
                                subtitle = "大模型按画面自由输出标签，并优先采用下方「共享主分类」与「我的自定义词表」",
                                actionLabel = null,
                                onActionClick = {}
                            )
                        }

                        // 我的自定义词表管理（手动添加 + AI 生成 + 删除）
                        CustomTagPoolCard(
                            rules = rules,
                            newTagInput = newTagInput,
                            onNewTagInputChange = { newTagInput = it },
                            aiRequirement = aiRequirement,
                            onAiRequirementChange = { aiRequirement = it },
                            selectedProfileHasKey = selectedProfileHasKey,
                            isGeneratingVocab = isGeneratingVocab,
                            lastVocabMessage = lastVocabMessage,
                            isActiveForDecision = isDecisionMode && rules.safeDecisionTagSource == OnnxTagRulesConfig.DECISION_TAGS_CUSTOM,
                            helperNote = when {
                                isDecisionMode -> "勾选上方「我的自定义词表」即生效，也可从 ONNX 模型标签表点「+ 词表」挑入"
                                isOnnxMode -> "供切换至「决策模型 / 大模型」时直接复用（不会覆盖 ONNX 万词表）"
                                else -> "大模型打标时优先参考这些词，切换决策模式也可直接启用"
                            },
                            onJumpToModelPicker = { selectedTab = 1 },
                            onGenerateVocabWithAi = onGenerateVocabWithAi,
                            onRulesChanged = onRulesChanged
                        )

                        // 共享主分类管理
                        SharedCategoriesCard(
                            rules = rules,
                            newCategoryInput = newCategoryInput,
                            onNewCategoryInputChange = { newCategoryInput = it },
                            onRulesChanged = onRulesChanged
                        )

                        // 非决策模式下，将「决策候选词表」低干扰折叠在最底端，避免误以为 ONNX 只认 16 个词
                        if (!isDecisionMode) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showDecisionInOtherMode = !showDecisionInOtherMode }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "其他模式预配：决策模型候选词表",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = "仅在切换至「决策极速 / 智能两步」时生效（最高 128 组）",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = if (showDecisionInOtherMode) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    AnimatedVisibility(visible = showDecisionInOtherMode) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                                        ) {
                                            DecisionVocabSelectorSection(
                                                rules = rules,
                                                onSelectSource = { src ->
                                                    onRulesChanged(rules.copy(decisionTagSource = src))
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        // ==================== 分页 2：语言与转换 ====================
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SectionTitleRow(
                                    title = "翻译模型（复用已保存配置）",
                                    trailing = modelStatusBadge
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    generativeProfiles.forEach { profile ->
                                        val selected = effectiveSelectedProfileId == profile.id
                                        val modelShort = profile.safeModelName.ifBlank { ApiProfile.defaultModelFor(profile.safeProvider) }
                                        val subtitle = if (profile.safeApiKey.isNotBlank()) modelShort else "$modelShort · 未填Key"
                                        ModelChoiceChip(
                                            title = profile.safeName.ifBlank { ApiProfile.shortBadgeFor(profile.safeProvider) },
                                            subtitle = subtitle,
                                            selected = selected,
                                            onClick = { onSelectToolProfile(profile.id) }
                                        )
                                    }
                                    if (generativeProfiles.isEmpty() && fallbackLlmSummary.isNotBlank()) {
                                        ModelChoiceChip(
                                            title = "当前大模型",
                                            subtitle = fallbackLlmSummary,
                                            selected = effectiveSelectedProfileId == "__current_llm__",
                                            onClick = { onSelectToolProfile("__current_llm__") }
                                        )
                                    }
                                    ModelChoiceChip(
                                        title = "离线翻译字典",
                                        subtitle = "仅译 240+ 常见词",
                                        selected = effectiveSelectedProfileId == TaskManagerService.TAG_TOOL_LOCAL_DICT_ID,
                                        onClick = { onSelectToolProfile(TaskManagerService.TAG_TOOL_LOCAL_DICT_ID) }
                                    )
                                }

                                Text(
                                    text = "说明：「离线翻译字典」只负责把 240+ 常见英文词翻成中文（不是识图词表）；要翻译 WD14 里的生僻角色/作品词，请选择上面的云端模型。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                                SectionTitleRow(
                                    title = "全库历史标签转换",
                                    trailing = "任务页看明细 · 可还原"
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Button(
                                        onClick = { onStartLibraryTagTransform(TaskManagerService.TAG_TRANSFORM_ZH) },
                                        enabled = !isLaunchingTransform,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Text("转中文", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                                    }
                                    OutlinedButton(
                                        onClick = { onStartLibraryTagTransform(TaskManagerService.TAG_TRANSFORM_BILINGUAL) },
                                        enabled = !isLaunchingTransform,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Text("转双语", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                                    }
                                    OutlinedButton(
                                        onClick = { onStartLibraryTagTransform(TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN) },
                                        enabled = !isLaunchingTransform,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("还原原词", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }

                        // 新图识别默认输出语言（与上方历史转换职责分离）
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SectionTitleRow(
                                    title = "新图识别默认语言",
                                    trailing = "仅本地 ONNX 生效"
                                )
                                SegmentedThreeChoice(
                                    options = listOf(
                                        OnnxTagRulesConfig.LANG_ZH to "输出中文",
                                        OnnxTagRulesConfig.LANG_BILINGUAL to "输出双语",
                                        OnnxTagRulesConfig.LANG_EN to "输出英文"
                                    ),
                                    selectedKey = rules.safeLanguageMode,
                                    onSelect = { onRulesChanged(rules.copy(languageMode = it)) }
                                )
                                Text(
                                    text = "仅决定之后新扫描图片写入的标签语言；已扫描的图片可随时用上方按钮无损互转。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (rules.customAliases.isNotEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "AI 翻译离线缓存：${rules.customAliases.size} 条（下次免重复翻译）",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    TextButton(
                                        onClick = { onRulesChanged(rules.copy(customAliases = emptyMap())) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("清除", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        // ==================== 分页 3：识别微调 ====================
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                SectionTitleRow(title = "本地 ONNX 识别过滤与数量", trailing = "ONNX 生效")
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "过滤低价值水标签",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "隐藏 no humans / 1girl / solo 等构图词",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Switch(
                                        checked = rules.filterNoiseTags,
                                        onCheckedChange = { onRulesChanged(rules.copy(filterNoiseTags = it)) }
                                    )
                                }
                                val sensKey = when {
                                    rules.safeGeneralThreshold <= 0.31f -> "loose"
                                    rules.safeGeneralThreshold >= 0.44f -> "strict"
                                    else -> "balanced"
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "识别灵敏度",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    SegmentedThreeChoice(
                                        options = listOf(
                                            "loose" to "宽松",
                                            "balanced" to "均衡(推荐)",
                                            "strict" to "严格"
                                        ),
                                        selectedKey = sensKey,
                                        onSelect = { k ->
                                            val (gt, ct) = when (k) {
                                                "loose" -> 0.28f to 0.58f
                                                "strict" -> 0.48f to 0.72f
                                                else -> 0.36f to 0.65f
                                            }
                                            onRulesChanged(rules.copy(generalThreshold = gt, characterThreshold = ct))
                                        }
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "单图标签上限",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(6, 8, 12, 14).forEach { count ->
                                            val active = rules.safeMaxTags == count
                                            Surface(
                                                onClick = { onRulesChanged(rules.copy(maxTags = count)) },
                                                shape = CircleShape,
                                                color = if (active) MaterialTheme.colorScheme.primaryContainer
                                                else MaterialTheme.colorScheme.surface,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (active) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                                )
                                            ) {
                                                Text(
                                                    text = "$count",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (active) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 进阶规则：按标签自动归类 + 屏蔽词
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showAdvancedRoutes = !showAdvancedRoutes }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "关键词自动归类与屏蔽词（归类 ${rules.categoryRoutes.size} · 屏蔽 ${rules.blockedTags.size}）",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = if (showAdvancedRoutes) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AnimatedVisibility(visible = showAdvancedRoutes) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = routeTrigger,
                                                onValueChange = { routeTrigger = it },
                                                placeholder = { Text("命中词", maxLines = 1) },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(10.dp),
                                                singleLine = true
                                            )
                                            OutlinedTextField(
                                                value = routeCategory,
                                                onValueChange = { routeCategory = it },
                                                placeholder = { Text("主分类", maxLines = 1) },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(10.dp),
                                                singleLine = true
                                            )
                                            OutlinedTextField(
                                                value = routeSubcategory,
                                                onValueChange = { routeSubcategory = it },
                                                placeholder = { Text("子分类", maxLines = 1) },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(10.dp),
                                                singleLine = true
                                            )
                                        }
                                        Button(
                                            onClick = {
                                                val trig = routeTrigger.trim()
                                                val cat = routeCategory.trim()
                                                val sub = routeSubcategory.trim().takeIf { it.isNotEmpty() }
                                                if (trig.isNotEmpty() && cat.isNotEmpty()) {
                                                    val filtered = rules.categoryRoutes.filterNot {
                                                        OnnxTagLocalization.normalizeKey(it.triggerTag) ==
                                                            OnnxTagLocalization.normalizeKey(trig)
                                                    }
                                                    onRulesChanged(
                                                        rules.copy(
                                                            categoryRoutes = filtered + OnnxCategoryRoute(trig, cat, sub)
                                                        )
                                                    )
                                                    routeTrigger = ""
                                                    routeCategory = ""
                                                    routeSubcategory = ""
                                                }
                                            },
                                            enabled = routeTrigger.isNotBlank() && routeCategory.isNotBlank(),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(36.dp),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp)
                                        ) {
                                            Text("添加自动归类", style = MaterialTheme.typography.labelMedium)
                                        }
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            OnnxTagLocalization.QUICK_ROUTE_SUGGESTIONS.forEach { sample ->
                                                val added = rules.categoryRoutes.any {
                                                    OnnxTagLocalization.normalizeKey(it.triggerTag) ==
                                                        OnnxTagLocalization.normalizeKey(sample.triggerTag)
                                                }
                                                if (!added) {
                                                    Surface(
                                                        onClick = {
                                                            onRulesChanged(rules.copy(categoryRoutes = rules.categoryRoutes + sample))
                                                        },
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.surface,
                                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                                    ) {
                                                        Text(
                                                            text = "+ ${sample.triggerTag}→${sample.targetCategory}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        rules.categoryRoutes.forEach { route ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = buildString {
                                                        append("${route.triggerTag} → ${route.targetCategory}")
                                                        if (!route.targetSubcategory.isNullOrBlank()) append("/${route.targetSubcategory}")
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                IconButton(
                                                    onClick = {
                                                        onRulesChanged(rules.copy(categoryRoutes = rules.categoryRoutes - route))
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Delete,
                                                        contentDescription = "删除",
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }

                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = blockInput,
                                                onValueChange = { blockInput = it },
                                                placeholder = { Text("输入要永久屏蔽的标签", maxLines = 1) },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(10.dp),
                                                singleLine = true
                                            )
                                            OutlinedButton(
                                                onClick = {
                                                    val clean = blockInput.trim()
                                                    if (clean.isNotEmpty()) {
                                                        val exists = rules.blockedTags.any {
                                                            OnnxTagLocalization.normalizeKey(it) == OnnxTagLocalization.normalizeKey(clean)
                                                        }
                                                        if (!exists) {
                                                            onRulesChanged(rules.copy(blockedTags = rules.blockedTags + clean))
                                                        }
                                                        blockInput = ""
                                                    }
                                                },
                                                enabled = blockInput.isNotBlank(),
                                                shape = CircleShape,
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                            ) {
                                                Text("屏蔽", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                        if (rules.blockedTags.isNotEmpty()) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                rules.blockedTags.forEach { tag ->
                                                    RemovableRulePill(
                                                        text = tag,
                                                        onRemove = {
                                                            onRulesChanged(rules.copy(blockedTags = rules.blockedTags - tag))
                                                        }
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
        }
    }
}

@Composable
private fun ActiveVocabHighlightCard(
    title: String,
    subtitle: String,
    actionLabel: String?,
    onActionClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                ActiveBadgePill("生效中")
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!actionLabel.isNullOrBlank()) {
                OutlinedButton(
                    onClick = onActionClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(actionLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DecisionVocabSelectorSection(
    rules: OnnxTagRulesConfig,
    onSelectSource: (String) -> Unit
) {
    val presetPreview = remember {
        DecisionModelCodec.PRESET_TAG_SPECS.mapNotNull { it.tagName.takeIf(String::isNotBlank) }
    }
    val customPool = remember(rules) { rules.effectiveTagPool() }
    val selectedKey = rules.safeDecisionTagSource

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitleRow(
            title = "决策模型打分词表（单选 1 套）",
            trailing = "最高 128 组"
        )
        Text(
            text = "决策接口每次仅对少量候选词逐项打分，无法加载 ONNX 万词全表；点选下方任一词表立即生效：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        VocabRadioOptionCard(
            title = "内置通用词表（16 项）",
            subtitle = "适合日常混合相册：人物、二次元、插画、摄影、截图、壁纸等",
            previewTags = presetPreview.take(8),
            extraCount = (presetPreview.size - 8).coerceAtLeast(0),
            selected = selectedKey == OnnxTagRulesConfig.DECISION_TAGS_PRESET,
            warningText = null,
            onClick = { onSelectSource(OnnxTagRulesConfig.DECISION_TAGS_PRESET) }
        )

        VocabRadioOptionCard(
            title = "WD14 高频精选（24 项）",
            subtitle = "精选 WD14 经典二次元服饰/发色/场景特征（无需下载模型即可用于决策）",
            previewTags = OnnxTagRulesConfig.ONNX_COMMON_DECISION_TAGS.take(8),
            extraCount = (OnnxTagRulesConfig.ONNX_COMMON_DECISION_TAGS.size - 8).coerceAtLeast(0),
            selected = selectedKey == OnnxTagRulesConfig.DECISION_TAGS_ONNX_COMMON,
            warningText = null,
            onClick = { onSelectSource(OnnxTagRulesConfig.DECISION_TAGS_ONNX_COMMON) }
        )

        VocabRadioOptionCard(
            title = "Camie 特色精选（24 项）",
            subtitle = "精选 Camie v2 画风技法、光效与新番高频特征（无需下载 789MB 模型即可用于决策）",
            previewTags = OnnxTagRulesConfig.CAMIE_COMMON_DECISION_TAGS.take(8),
            extraCount = (OnnxTagRulesConfig.CAMIE_COMMON_DECISION_TAGS.size - 8).coerceAtLeast(0),
            selected = selectedKey == OnnxTagRulesConfig.DECISION_TAGS_CAMIE_COMMON,
            warningText = null,
            onClick = { onSelectSource(OnnxTagRulesConfig.DECISION_TAGS_CAMIE_COMMON) }
        )

        VocabRadioOptionCard(
            title = "我的自定义词表（${customPool.size}/128 项）",
            subtitle = "支持手填、AI 生成，或从已安装的 WD14 / Camie 原配词表中自由挑词加入",
            previewTags = customPool.take(8),
            extraCount = (customPool.size - 8).coerceAtLeast(0),
            selected = selectedKey == OnnxTagRulesConfig.DECISION_TAGS_CUSTOM,
            warningText = if (customPool.isEmpty()) "当前词表为空，选中时将自动回退内置 16 项，请先在下方添加标签" else null,
            onClick = { onSelectSource(OnnxTagRulesConfig.DECISION_TAGS_CUSTOM) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VocabRadioOptionCard(
    title: String,
    subtitle: String,
    previewTags: List<String>,
    extraCount: Int,
    selected: Boolean,
    warningText: String?,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (selected) {
                    ActiveBadgePill("生效中")
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (previewTags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    previewTags.forEach { tag ->
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        ) {
                            Text(
                                text = "#$tag",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (extraCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = "+$extraCount",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            if (!warningText.isNullOrBlank()) {
                Text(
                    text = warningText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomTagPoolCard(
    rules: OnnxTagRulesConfig,
    newTagInput: String,
    onNewTagInputChange: (String) -> Unit,
    aiRequirement: String,
    onAiRequirementChange: (String) -> Unit,
    selectedProfileHasKey: Boolean,
    isGeneratingVocab: Boolean,
    lastVocabMessage: String?,
    isActiveForDecision: Boolean,
    helperNote: String,
    onJumpToModelPicker: () -> Unit,
    onGenerateVocabWithAi: (String) -> Unit,
    onRulesChanged: (OnnxTagRulesConfig) -> Unit
) {
    val tagPool = remember(rules) { rules.effectiveTagPool() }
    var showAiGen by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "我的自定义词表（${tagPool.size}/128）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isActiveForDecision && tagPool.isNotEmpty()) {
                        ActiveBadgePill("生效中")
                    }
                }
                if (tagPool.isNotEmpty()) {
                    Text(
                        text = "清空",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.clickable {
                            onRulesChanged(rules.copy(sharedTagPool = emptyList()))
                        }
                    )
                }
            }
            Text(
                text = helperNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newTagInput,
                    onValueChange = onNewTagInputChange,
                    placeholder = { Text("输入标签，逗号分隔可批量加", maxLines = 1) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                Button(
                    onClick = {
                        val added = newTagInput.split(',', '，', '、', ' ')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                        if (added.isNotEmpty()) {
                            val next = (tagPool + added).distinct().take(128)
                            onRulesChanged(
                                rules.copy(
                                    sharedTagPool = next,
                                    decisionTagSource = OnnxTagRulesConfig.DECISION_TAGS_CUSTOM
                                )
                            )
                            onNewTagInputChange("")
                        }
                    },
                    enabled = newTagInput.isNotBlank(),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("添加", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                }
            }

            if (tagPool.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tagPool.forEach { tag ->
                        RemovableRulePill(
                            text = "#$tag",
                            onRemove = {
                                onRulesChanged(rules.copy(sharedTagPool = tagPool - tag))
                            }
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAiGen = !showAiGen },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "用 AI 一键生成自定义词表",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Icon(
                    imageVector = if (showAiGen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = showAiGen) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!selectedProfileHasKey) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "请先在「语言与转换」页选定一个已填 Key 的云端模型",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onJumpToModelPicker,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Text("去选模型", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = aiRequirement,
                            onValueChange = onAiRequirementChange,
                            placeholder = { Text("如：二次元插画+风景壁纸", maxLines = 1) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true
                        )
                        Button(
                            onClick = { onGenerateVocabWithAi(aiRequirement) },
                            enabled = !isGeneratingVocab && selectedProfileHasKey,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            if (isGeneratingVocab) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text("生成", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "二次元插画" to "二次元插画与角色美图库，注重画风、服饰和氛围",
                            "日常相册" to "日常手机相册，含人像、宠物、美食、旅行与截图",
                            "壁纸素材" to "设计参考、壁纸与表情包素材"
                        ).forEach { (label, promptText) ->
                            Surface(
                                onClick = { onAiRequirementChange(promptText) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    if (!lastVocabMessage.isNullOrBlank()) {
                        Text(
                            text = lastVocabMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SharedCategoriesCard(
    rules: OnnxTagRulesConfig,
    newCategoryInput: String,
    onNewCategoryInputChange: (String) -> Unit,
    onRulesChanged: (OnnxTagRulesConfig) -> Unit
) {
    val currentCategories = remember(rules) { rules.effectiveCategories() }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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
                    text = "共享主分类（${currentCategories.size} 个 · 全模式通用）",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                if (!rules.sharedCategories.isNullOrEmpty()) {
                    Text(
                        text = "恢复默认",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable {
                            onRulesChanged(rules.copy(sharedCategories = null))
                        }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newCategoryInput,
                    onValueChange = onNewCategoryInputChange,
                    placeholder = { Text("输入分类名，逗号分隔可批量添加", maxLines = 1) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                Button(
                    onClick = {
                        val added = newCategoryInput.split(',', '，', '、', ' ')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() && it != "其他" }
                        if (added.isNotEmpty()) {
                            val next = (currentCategories + added).distinct().take(12)
                            onRulesChanged(rules.copy(sharedCategories = next))
                            onNewCategoryInputChange("")
                        }
                    },
                    enabled = newCategoryInput.isNotBlank(),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("添加", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                currentCategories.forEach { cat ->
                    RemovableRulePill(
                        text = cat,
                        onRemove = {
                            val remaining = currentCategories - cat
                            onRulesChanged(rules.copy(sharedCategories = remaining.takeIf { it.isNotEmpty() }))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveBadgePill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun SectionTitleRow(title: String, trailing: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = trailing,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ModelChoiceChip(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SegmentedThreeChoice(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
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
                    color = if (selected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RemovableRulePill(
    text: String,
    onRemove: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "删除",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .size(13.dp)
                    .clickable(onClick = onRemove)
            )
        }
    }
}
