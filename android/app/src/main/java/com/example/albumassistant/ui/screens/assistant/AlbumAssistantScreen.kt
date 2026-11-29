package com.example.albumassistant.ui.screens.assistant

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Token
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.example.albumassistant.data.service.AgentChatMessage
import com.example.albumassistant.data.service.AgentChatSession
import com.example.albumassistant.data.service.AgentToolExecutionRecord
import com.example.albumassistant.data.service.AlbumChatSessionStore
import com.example.albumassistant.data.service.AlbumSkill
import com.example.albumassistant.data.service.AlbumToolRegistry
import com.example.albumassistant.data.service.AlbumToolRiskLevel
import com.example.albumassistant.data.service.PendingActionPlan
import com.example.albumassistant.data.service.PlanExecutionState
import com.example.albumassistant.ui.components.MarkdownMessageText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * v2.0 AI 相册助手与 Skills 自动化中心：
 * - 零基础一键 Skills 技能卡片（支持用户自然语言自建私有技能）
 * - 跨协议 Function Calling（OpenAI / Responses / Gemini / Claude / 本地 MNN 离线推理）
 * - 实时工具调用时间轴 + 横向相册缩略图预览 + 高危操作预览确认执行卡
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AlbumAssistantScreen(
    onBack: () -> Unit,
    onOpenImageViewer: (String) -> Unit,
    onOpenTasksTab: () -> Unit,
    onNavigateToGalleryPath: (String, String?) -> Unit = { _, _ -> },
    onNavigateToSearch: (String) -> Unit = {},
    viewModel: AlbumAssistantViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var inputText by remember { mutableStateOf("") }
    var showEngineMenu by remember { mutableStateOf(false) }
    var renamingSession by remember { mutableStateOf<AgentChatSession?>(null) }
    var inspectingPlanEntry by remember { mutableStateOf<Pair<String, PendingActionPlan>?>(null) }

    val shareText: (String, String) -> Unit = { subject, body ->
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
            }
            context.startActivity(Intent.createChooser(intent, subject))
        }.onFailure {
            clipboard.setText(AnnotatedString(body))
            viewModel.showNotice("已复制到剪贴板")
        }
    }

    val showScrollToBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total >= 3 && lastVisible < total - 2
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshEnginesAndSkills()
    }

    com.example.albumassistant.ui.components.TransientSnackbarEffect(
        message = uiState.snackbarMessage,
        onConsumed = { viewModel.clearSnackbar() },
        hostState = snackbarHostState
    )

    LaunchedEffect(uiState.messages.size, uiState.isThinking) {
        if (uiState.messages.isNotEmpty()) {
            val targetIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            listState.animateScrollToItem(targetIdx)
        }
    }

    val handleExit: () -> Unit = {
        viewModel.flushSessionOnExit()
        viewModel.stopThinking(silent = true)
        onBack()
    }

    androidx.activity.compose.BackHandler {
        when {
            renamingSession != null -> renamingSession = null
            uiState.editingMessage != null -> viewModel.dismissEditingMessage()
            uiState.showTokenStatsDialog -> viewModel.dismissTokenStatsDialog()
            uiState.showHistorySheet -> viewModel.dismissHistorySheet()
            uiState.showSkillsSheet -> viewModel.dismissSkillsSheet()
            uiState.showCreateSkillDialog -> viewModel.dismissCreateSkillDialog()
            else -> handleExit()
        }
    }

    Scaffold(
        snackbarHost = {
            com.example.albumassistant.ui.components.CompactToastSnackbarHost(
                hostState = snackbarHostState,
                bottomPadding = 8.dp
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                modifier = Modifier.background(MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = handleExit) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val isEnAgent = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                            Text(
                                text = if (isEnAgent) "AI Album Assistant" else "AI 相册助手",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (uiState.sessionTotalTokens > 0) {
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                                        .clickable { viewModel.openTokenStatsDialog() }
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Token,
                                        contentDescription = "Token 统计",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = "${AlbumChatSessionStore.formatTokenCount(uiState.sessionTotalTokens)} tok",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = uiState.engines.isNotEmpty()) { showEngineMenu = true }
                                    .padding(vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = uiState.activeEngine?.label ?: "仅本地即时工具（未配置对话模型）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (uiState.engines.size > 1) {
                                    Icon(
                                        Icons.Default.KeyboardArrowDown,
                                        contentDescription = "切换模型",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showEngineMenu,
                                onDismissRequest = { showEngineMenu = false }
                            ) {
                                uiState.engines.forEach { eng ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = eng.label,
                                                fontWeight = if (eng.id == uiState.activeEngine?.id) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (eng.id == uiState.activeEngine?.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        onClick = {
                                            showEngineMenu = false
                                            viewModel.selectEngine(eng.id)
                                        }
                                    )
                                }
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.openHistorySheet() }) {
                        Icon(Icons.Default.History, contentDescription = "历史对话")
                    }
                    if (uiState.messages.isNotEmpty()) {
                        IconButton(onClick = { viewModel.openTokenStatsDialog() }) {
                            Icon(Icons.Default.Insights, contentDescription = "会话统计与导出")
                        }
                        IconButton(onClick = { viewModel.startNewSession() }) {
                            Icon(Icons.Default.Add, contentDescription = "新对话")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        },
        bottomBar = {
            // 全面屏贴底无缝容器：navigationBarsPadding + imePadding 放在内层，彻底消除手势条上方的阴影断层白条
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .navigationBarsPadding()
                ) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            // 对话中随时呼出「技能与本地工具」抽屉，无需清屏
                            Surface(
                                onClick = { viewModel.openSkillsSheet() },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = "技能与工具",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            androidx.compose.material3.TextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                modifier = Modifier.weight(1f),
                                placeholder = {
                                    val isEnInput = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                                    Text(
                                        text = if (isEnInput) "Ask AI to locate photos, convert to JXL/AVIF, or organize…"
                                        else "输入指令，如：查重复图、找图跳路径或转 JXL",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                    )
                                },
                                colors = androidx.compose.material3.TextFieldDefaults.colors(
                                    focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                    unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                    disabledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                                    disabledIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                                ),
                                textStyle = MaterialTheme.typography.bodyMedium,
                                maxLines = 4
                            )
                            if (uiState.isThinking) {
                                Surface(
                                    onClick = { viewModel.stopThinking() },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Default.Stop,
                                            contentDescription = "停止",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    onClick = {
                                        val t = inputText.trim()
                                        if (t.isNotEmpty()) {
                                            inputText = ""
                                            viewModel.sendUserMessage(t)
                                        }
                                    },
                                    shape = CircleShape,
                                    color = if (inputText.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.Send,
                                            contentDescription = "发送",
                                            tint = if (inputText.isNotBlank()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        if (uiState.messages.isEmpty()) {
            val isEnBody = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isEnBody) "Smart Album Skills · Tool Automation" else "相册智能 Skills · 工具调用自动化",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (isEnBody) {
                                        "14 built-in safe tools: search photos, jump to folders, analyze storage & convert to JXL/AVIF. Every write plan opens an editable confirmation card first."
                                    } else {
                                        "内置 14 大安全工具：支持查图/路径直达跳转/大文件夹空间分析；改标签、归档与转 JXL/AVIF 前必先弹出可微调确认卡。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 零 API Key 也可秒用的本地即时诊断快捷胶囊
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (isEnBody) "Instant Offline Tools (No API Key Needed)" else "本地即时工具（免模型直接运行）",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            InstantToolChip(if (isEnBody) "Library Overview" else "全库统计概览") {
                                viewModel.runInstantLocalTool(AlbumToolRegistry.TOOL_GET_OVERVIEW, if (isEnBody) "Local Tool · Library Overview" else "本地工具 · 统计相册全库概览")
                            }
                            InstantToolChip(if (isEnBody) "Scan Unlabeled Folders" else "扫描待标目录") {
                                viewModel.runInstantLocalTool(AlbumToolRegistry.TOOL_LIST_FOLDERS, if (isEnBody) "Local Tool · Scan Folders" else "本地工具 · 列出待处理相册目录")
                            }
                            InstantToolChip(if (isEnBody) "Find MD5 Duplicates" else "MD5 查重复图") {
                                viewModel.runInstantLocalTool(AlbumToolRegistry.TOOL_FIND_DUPLICATES, if (isEnBody) "Local Tool · Find MD5 Duplicates" else "本地工具 · 查找重复图片 (MD5)")
                            }
                            InstantToolChip(if (isEnBody) "Preview Split Taxonomy" else "预览分类分裂") {
                                viewModel.runInstantLocalTool(
                                    AlbumToolRegistry.TOOL_NORMALIZE_TAXONOMY,
                                    if (isEnBody) "Local Tool · Preview Taxonomy Normalization" else "本地工具 · 预览全库分类规范化",
                                    """{"dry_run":true}"""
                                )
                            }
                            InstantToolChip(if (isEnBody) "Storage Health Check" else "存储空间体检") {
                                viewModel.runInstantLocalTool(
                                    AlbumToolRegistry.TOOL_INSPECT_STORAGE,
                                    if (isEnBody) "Local Tool · Storage Health Check" else "本地工具 · 体检应用存储与脏数据"
                                )
                            }
                            InstantToolChip(if (isEnBody) "Folder Size & JXL/AVIF Est." else "目录体积与转码评估") {
                                viewModel.runInstantLocalTool(
                                    AlbumToolRegistry.TOOL_ANALYZE_FOLDER_STORAGE,
                                    if (isEnBody) "Local Tool · Folder Size & JXL/AVIF Savings" else "本地工具 · 分析文件夹占用与 JXL/AVIF 省空间"
                                )
                            }
                        }
                    }
                }

                // Skills 技能卡片区（内置 + 自定义）
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEnBody) "Quick Organizing Skills (${uiState.skills.size})" else "快捷整理指令 (${uiState.skills.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        TextButton(onClick = { viewModel.openCreateSkillDialog() }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(if (isEnBody) "New Skill" else "存为快捷指令", maxLines = 1, softWrap = false)
                        }
                    }
                }

                items(uiState.skills, key = { it.id }) { skill ->
                    SkillPresetCard(
                        skill = skill,
                        onRun = { viewModel.runSkill(skill) },
                        onDelete = if (!skill.isBuiltIn) {
                            { viewModel.deleteCustomSkill(skill.id) }
                        } else null
                    )
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(uiState.messages, key = { it.id }) { msg ->
                        AssistantMessageItem(
                            message = msg,
                            isBusy = uiState.isThinking,
                            onOpenImageViewer = onOpenImageViewer,
                            onNavigateAction = { action ->
                                when (action.actionType) {
                                    "image" -> if (action.targetPath.isNotBlank()) onOpenImageViewer(action.targetPath)
                                    "search" -> onNavigateToSearch(action.searchQuery.orEmpty())
                                    else -> if (action.targetPath.isNotBlank()) {
                                        onNavigateToGalleryPath(action.targetPath, action.highlightImageName)
                                    }
                                }
                            },
                            onConfirmPlan = { plan -> viewModel.confirmActionPlan(msg.id, plan) },
                            onInspectPlan = { plan -> inspectingPlanEntry = msg.id to plan },
                            onCancelPlan = { viewModel.cancelActionPlan(msg.id) },
                            onOpenTasksTab = onOpenTasksTab,
                            onCopy = {
                                clipboard.setText(AnnotatedString(msg.text))
                                viewModel.showNotice("已复制内容")
                            },
                            onRegenerate = { viewModel.regenerateMessage(msg.id) },
                            onEditUserMessage = { viewModel.startEditingMessage(msg) },
                            onShare = { shareText("AI 相册助手回复", msg.text) },
                            onDelete = { viewModel.deleteMessage(msg.id) },
                            onOpenTokenStats = { viewModel.openTokenStatsDialog() }
                        )
                    }

                    if (!uiState.isThinking && uiState.followUpSuggestions.isNotEmpty()) {
                        item(key = "follow_up_suggestions") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "快捷追问",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 2.dp)
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(uiState.followUpSuggestions) { suggestion ->
                                        Surface(
                                            onClick = { viewModel.sendUserMessage(suggestion) },
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            border = BorderStroke(
                                                1.dp,
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                            )
                                        ) {
                                            Text(
                                                text = suggestion,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.isThinking) {
                        item(key = "thinking_indicator") {
                            LiveThinkingCard(
                                statusText = uiState.thinkingStatus,
                                startedAtMs = uiState.thinkingStartedAtMs,
                                onStop = { viewModel.stopThinking() }
                            )
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }

                // 向上翻看长对话时，右下角浮现一键回到底部按钮
                AnimatedVisibility(
                    visible = showScrollToBottom,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 12.dp)
                ) {
                    Surface(
                        onClick = {
                            scope.launch {
                                val target = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                listState.animateScrollToItem(target)
                            }
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 4.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = "回到底部",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (uiState.showHistorySheet) {
        AssistantHistoryBottomSheet(
            sessions = uiState.sessions,
            activeSessionId = uiState.activeSessionId,
            onNewSession = { viewModel.startNewSession() },
            onSelectSession = { viewModel.switchToSession(it) },
            onRenameSession = { renamingSession = it },
            onExportSession = { session ->
                shareText(session.title, viewModel.exportSessionMarkdown(session))
            },
            onDeleteSession = { viewModel.deleteSession(it) },
            onDismiss = { viewModel.dismissHistorySheet() }
        )
    }

    if (uiState.showSkillsSheet) {
        AssistantSkillsBottomSheet(
            skills = uiState.skills,
            onRunInstantTool = { toolName, label, args ->
                viewModel.runInstantLocalTool(toolName, label, args)
            },
            onRunSkill = { viewModel.runSkill(it) },
            onCreateSkill = { viewModel.openCreateSkillDialog() },
            onDismiss = { viewModel.dismissSkillsSheet() }
        )
    }

    if (uiState.showCreateSkillDialog) {
        CreateCustomSkillDialog(
            onDismiss = { viewModel.dismissCreateSkillDialog() },
            onSave = { title, sub, prompt -> viewModel.createCustomSkill(title, sub, prompt) }
        )
    }

    uiState.editingMessage?.let { editing ->
        EditUserMessageDialog(
            initialText = editing.requestPrompt ?: editing.text,
            onDismiss = { viewModel.dismissEditingMessage() },
            onConfirm = { newText -> viewModel.confirmEditAndResend(editing.id, newText) }
        )
    }

    renamingSession?.let { targetSession ->
        RenameSessionDialog(
            initialTitle = targetSession.title,
            onDismiss = { renamingSession = null },
            onConfirm = { newTitle ->
                viewModel.renameSession(targetSession.id, newTitle)
                renamingSession = null
            }
        )
    }

    if (uiState.showTokenStatsDialog) {
        SessionTokenStatsDialog(
            uiState = uiState,
            onCopyMarkdown = {
                clipboard.setText(AnnotatedString(viewModel.exportSessionMarkdown()))
                viewModel.dismissTokenStatsDialog()
                viewModel.showNotice("已复制完整 Markdown 对话")
            },
            onShareMarkdown = {
                viewModel.dismissTokenStatsDialog()
                shareText(uiState.activeSessionTitle, viewModel.exportSessionMarkdown())
            },
            onDismiss = { viewModel.dismissTokenStatsDialog() }
        )
    }

    inspectingPlanEntry?.let { (messageId, targetPlan) ->
        com.example.albumassistant.ui.components.PendingActionPlanDetailSheet(
            plan = targetPlan,
            onDismiss = { inspectingPlanEntry = null },
            onSaveTweaks = { edited ->
                viewModel.updatePendingPlan(messageId, edited)
                inspectingPlanEntry = null
            },
            onConfirmAndExecute = { edited ->
                inspectingPlanEntry = null
                viewModel.confirmActionPlan(messageId, edited)
            }
        )
    }
}

@Composable
private fun LiveThinkingCard(
    statusText: String,
    startedAtMs: Long,
    onStop: () -> Unit
) {
    var elapsedMs by remember(startedAtMs) { mutableLongStateOf(0L) }
    LaunchedEffect(startedAtMs) {
        val base = if (startedAtMs > 0L) startedAtMs else System.currentTimeMillis()
        while (true) {
            elapsedMs = (System.currentTimeMillis() - base).coerceAtLeast(0L)
            delay(200L)
        }
    }
    val elapsedLabel = String.format(java.util.Locale.US, "%.1fs", elapsedMs / 1000.0)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "已耗时 $elapsedLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = onStop,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "停止",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun InstantToolChip(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun SkillPresetCard(
    skill: AlbumSkill,
    onRun: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val (displayTitle, displaySubtitle, displayBadge) = if (isEn && skill.isBuiltIn) {
        when (skill.id) {
            "skill_messy_cleanup" -> Triple("Messy Folder Audit & Plan", "Scan unlabeled folders and generate tagging & archiving plans", "Rec.")
            "skill_tag_health" -> Triple("Tag Health & Localization", "Check split categories & English tags with one-tap cleanup", "Tags")
            "skill_dedup_screenshots" -> Triple("Duplicates & Screenshots", "Find MD5 duplicates, temporary screenshots & QR codes", "Space")
            "skill_smart_curate" -> Triple("Smart Highlights Curation", "Pick top safe anime, photography & landscape highlights", "Curate")
            "skill_album_overview" -> Triple("Library Insights Report", "Category shares, top tags, NSFW count & next steps", "Report")
            "skill_locate_and_jump" -> Triple("Find Photo & Jump to Folder", "Describe a photo or folder name to locate and jump directly", "Jump")
            "skill_compress_jxl_avif" -> Triple("Shrink Albums: JXL / AVIF", "Find largest folders, estimate savings & batch convert", "Shrink")
            else -> Triple(skill.title, skill.subtitle, skill.badge)
        }
    } else {
        Triple(skill.title, skill.subtitle, skill.badge)
    }
    val icon: ImageVector = when (skill.iconKey) {
        "cleanup" -> Icons.Default.CleaningServices
        "tag" -> Icons.Default.Translate
        "dedup" -> Icons.Default.FilterNone
        "curate" -> Icons.Default.PhotoLibrary
        "insight" -> Icons.Default.Insights
        else -> Icons.Default.AutoFixHigh
    }
    Surface(
        onClick = onRun,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (skill.isBuiltIn) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = displayBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (skill.isBuiltIn) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = displaySubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = if (isEn) "Delete skill" else "删除技能",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantMessageItem(
    message: AgentChatMessage,
    isBusy: Boolean,
    onOpenImageViewer: (String) -> Unit,
    onNavigateAction: (com.example.albumassistant.data.service.AgentNavigationAction) -> Unit = {},
    onConfirmPlan: (PendingActionPlan) -> Unit,
    onInspectPlan: (PendingActionPlan) -> Unit = {},
    onCancelPlan: () -> Unit,
    onOpenTasksTab: () -> Unit,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
    onEditUserMessage: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onOpenTokenStats: () -> Unit
) {
    if (message.isUser) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth(0.84f)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 2.dp)
            ) {
                CompactMsgActionChip(
                    icon = Icons.Default.ContentCopy,
                    label = "复制",
                    onClick = onCopy
                )
                if (!isBusy) {
                    CompactMsgActionChip(
                        icon = Icons.Default.Edit,
                        label = "编辑重发",
                        onClick = onEditUserMessage
                    )
                    CompactMsgActionChip(
                        icon = Icons.Default.DeleteOutline,
                        label = null,
                        contentDescription = "删除消息",
                        onClick = onDelete
                    )
                }
            }
        }
        return
    }

    var expandSteps by remember(message.id) { mutableStateOf(false) }
    var expandReasoning by remember(message.id) { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (message.isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (message.isError) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 顶部引擎、思考过程与工具执行摘要条
            if (!message.engineLabel.isNullOrBlank() || message.toolSteps.isNotEmpty() || !message.reasoningText.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = message.engineLabel ?: "AI 助手",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (message.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!message.reasoningText.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f))
                                .clickable { expandReasoning = !expandReasoning }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                Icons.Default.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "思考过程",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                maxLines = 1,
                                softWrap = false
                            )
                            Icon(
                                imageVector = if (expandReasoning) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                    if (message.toolSteps.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { expandSteps = !expandSteps }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "工具 ${message.toolSteps.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                            Icon(
                                imageVector = if (expandSteps) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 折叠式思考过程（支持 DeepSeek R1 / Gemini Thinking / Claude Thinking / Qwen3 <think>）
            if (expandReasoning && !message.reasoningText.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.28f))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "模型思考过程",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Text(
                            text = message.reasoningText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 展开的工具调用时间轴
            if (expandSteps && message.toolSteps.isNotEmpty()) {
                ToolExecutionTimeline(message.toolSteps)
            }

            // 正文回复（原生 Markdown 富文本渲染，支持标题/加粗/表格/代码块/列表/引用与长按选中复制）
            MarkdownMessageText(
                markdown = message.text,
                textColor = if (message.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth()
            )

            // 命中图片横滑预览条（点击直达全屏看图器）
            if (message.previewImagePaths.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(message.previewImagePaths) { path ->
                        val modelData: Any = if (path.startsWith("/")) java.io.File(path) else path
                        AsyncImage(
                            model = modelData,
                            contentDescription = path.substringAfterLast('/'),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { onOpenImageViewer(path) }
                        )
                    }
                }
            }

            // 直达路径/图片/搜索跳转胶囊按钮
            if (message.navigationActions.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(message.navigationActions) { action ->
                        Surface(
                            onClick = { onNavigateAction(action) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = when (action.actionType) {
                                        "image" -> Icons.Default.PhotoLibrary
                                        "search" -> Icons.Default.AutoAwesome
                                        else -> Icons.Default.FilterNone
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 待确认执行计划卡片（点击卡片或「微调详情」可自由勾选文件与微调细节参数）
            message.pendingPlan?.let { plan ->
                ActionPlanCard(
                    plan = plan,
                    onInspect = { onInspectPlan(plan) },
                    onConfirm = { onConfirmPlan(plan) },
                    onCancel = onCancelPlan,
                    onOpenTasksTab = onOpenTasksTab
                )
            }

            // 底部 Token / 耗时统计条 + 操作栏（复制 / 重新生成 / 分享 / 删除）
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            val metaParts = buildList {
                if (message.durationMs > 0L) {
                    add(String.format(java.util.Locale.US, "%.1fs", message.durationMs / 1000.0))
                }
                if (message.effectiveTotalTokens > 0) {
                    if (message.promptTokens > 0 || message.completionTokens > 0) {
                        add("↑${AlbumChatSessionStore.formatTokenCount(message.promptTokens)} ↓${AlbumChatSessionStore.formatTokenCount(message.completionTokens)}")
                    }
                    add("${AlbumChatSessionStore.formatTokenCount(message.effectiveTotalTokens)} tok")
                }
            }
            if (metaParts.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onOpenTokenStats() }
                        .padding(vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.Token,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompactMsgActionChip(
                    icon = Icons.Default.ContentCopy,
                    label = "复制",
                    onClick = onCopy
                )
                CompactMsgActionChip(
                    icon = Icons.Default.Refresh,
                    label = if (message.isError) "重试" else "重新生成",
                    enabled = !isBusy,
                    highlighted = message.isError,
                    onClick = onRegenerate
                )
                Spacer(modifier = Modifier.weight(1f))
                CompactMsgActionChip(
                    icon = Icons.Default.Share,
                    label = null,
                    contentDescription = "分享回复",
                    onClick = onShare
                )
                if (!isBusy) {
                    CompactMsgActionChip(
                        icon = Icons.Default.DeleteOutline,
                        label = null,
                        contentDescription = "删除消息",
                        onClick = onDelete
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactMsgActionChip(
    icon: ImageVector,
    label: String?,
    contentDescription: String? = label,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        highlighted -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f)
    }
    val fg = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        highlighted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (label != null) 9.dp else 7.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fg,
            modifier = Modifier.size(13.dp)
        )
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun ToolExecutionTimeline(steps: List<AgentToolExecutionRecord>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            steps.forEach { step ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (step.ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (step.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(14.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${step.displayName} (${step.durationMs}ms)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = step.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPlanCard(
    plan: PendingActionPlan,
    onInspect: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onOpenTasksTab: () -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val isHighRisk = plan.riskLevel == AlbumToolRiskLevel.FILE_OPERATION
    val canInspect = plan.state == PlanExecutionState.PENDING
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (canInspect) Modifier.clickable(onClick = onInspect) else Modifier),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.2.dp,
            when (plan.state) {
                PlanExecutionState.EXECUTED -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                PlanExecutionState.FAILED -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                else -> if (isHighRisk) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (isHighRisk) Icons.Default.WarningAmber else Icons.Default.AutoFixHigh,
                    contentDescription = null,
                    tint = if (isHighRisk) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = plan.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = if (isHighRisk) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = plan.riskLevel.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isHighRisk) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            Text(
                text = plan.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (plan.previewLines.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    plan.previewLines.forEach { line ->
                        Text(
                            text = "• $line",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            when (plan.state) {
                PlanExecutionState.PENDING -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.weight(0.85f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text(if (isEn) "Cancel" else "取消", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = onInspect,
                            modifier = Modifier.weight(1.05f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text(if (isEn) "Tweak" else "详情微调", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = onConfirm,
                            modifier = Modifier.weight(1.15f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text(if (isEn) "Run" else "确认执行", maxLines = 1, softWrap = false)
                        }
                    }
                }

                PlanExecutionState.EXECUTING -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("正在执行计划...", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }

                PlanExecutionState.EXECUTED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = plan.executionReceipt ?: "已执行完成",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (!plan.spawnedTaskId.isNullOrBlank()) {
                            TextButton(onClick = onOpenTasksTab) {
                                Text("去任务页", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                PlanExecutionState.CANCELLED -> {
                    Text(
                        text = plan.executionReceipt ?: "已取消",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                PlanExecutionState.FAILED -> {
                    Text(
                        text = plan.executionReceipt ?: "执行失败",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateCustomSkillDialog(
    onDismiss: () -> Unit,
    onSave: (title: String, subtitle: String, promptTemplate: String) -> Unit
) {
    val templates = remember {
        listOf(
            Triple(
                "微信截图分拣",
                "挑出聊天截图、二维码与文档",
                "帮我检索所有截图、二维码或文档类图片，汇总数量，并生成一个统一打上“临时截图”标签的计划等我确认。"
            ),
            Triple(
                "精选壁纸归档",
                "挑出高分风景与动漫壁纸",
                "帮我找出非敏感（nsfw<=0.2）的动漫插画与风景摄影佳作，展示前 12 张预览，并生成归档到 /AI相册整理/精选壁纸 的计划。"
            ),
            Triple(
                "重复图大扫除",
                "排查完全相同的重复照片",
                "帮我用 MD5 扫描相册中的重复图片分组，按冗余体积从大到小整理成表格并给出清理建议。"
            ),
            Triple(
                "未整理目录体检",
                "优先处理最杂乱的相册文件夹",
                "请列出本地与网盘中未打标或未整理图片最多的 5 个目录，给出分步整理方案，并为前 2 个目录生成批量打标计划。"
            )
        )
    }

    var title by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建常用快捷指令", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "把常对 AI 说的话存成一张卡片，以后点一下直接执行（支持查图、查重、批量改标签和生成整理计划）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "点下方示例快速填入，再按需微调：",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    templates.forEach { (tplTitle, tplSub, tplPrompt) ->
                        Surface(
                            onClick = {
                                title = tplTitle
                                subtitle = tplSub
                                prompt = tplPrompt
                            },
                            shape = CircleShape,
                            color = if (title == tplTitle) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ) {
                            Text(
                                text = tplTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (title == tplTitle) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("卡片名称") },
                    placeholder = { Text("如：微信截图分拣") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("点击后发给 AI 的话") },
                    placeholder = { Text("用大白话写想让 AI 帮你做的事即可") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val autoSub = subtitle.ifBlank { prompt.trim().replace("\n", " ").take(24) }
                    onSave(title, autoSub, prompt)
                },
                enabled = title.isNotBlank() && prompt.isNotBlank()
            ) {
                Text("保存卡片")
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
private fun AssistantHistoryBottomSheet(
    sessions: List<AgentChatSession>,
    activeSessionId: String,
    onNewSession: () -> Unit,
    onSelectSession: (AgentChatSession) -> Unit,
    onRenameSession: (AgentChatSession) -> Unit,
    onExportSession: (AgentChatSession) -> Unit,
    onDeleteSession: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateFmt = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("历史对话 (${sessions.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Button(
                    onClick = onNewSession,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新对话", maxLines = 1, softWrap = false)
                }
            }

            if (sessions.isEmpty()) {
                Text(
                    text = "暂无历史对话，发出指令或运行技能后会自动持久化保存，退出页面也不会丢失。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    items(sessions, key = { it.id }) { session ->
                        val active = session.id == activeSessionId
                        val tokSuffix = if (session.totalTokens > 0) {
                            " · ${AlbumChatSessionStore.formatTokenCount(session.totalTokens)} tok"
                        } else ""
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectSession(session) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = session.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${session.messages.size} 条消息$tokSuffix · ${dateFmt.format(java.util.Date(session.updatedAt))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .clickable { onRenameSession(session) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Edit,
                                            contentDescription = "重命名会话",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .clickable { onExportSession(session) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Share,
                                            contentDescription = "导出 Markdown",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .clickable { onDeleteSession(session.id) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "删除会话",
                                            tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                            modifier = Modifier.size(17.dp)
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

@Composable
private fun EditUserMessageDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var draft by remember(initialText) { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑并重新发送", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "修改后将从该条消息起重新向模型提问，并替换后续回复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(draft) },
                enabled = draft.isNotBlank()
            ) {
                Text("重新发送")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun RenameSessionDialog(
    initialTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名历史对话", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(36) },
                label = { Text("会话标题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title) },
                enabled = title.isNotBlank()
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun SessionTokenStatsDialog(
    uiState: AlbumAssistantUiState,
    onCopyMarkdown: () -> Unit,
    onShareMarkdown: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Token, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("本会话统计与导出", fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TokenStatRow("总计 Token", "${uiState.sessionTotalTokens}")
                        TokenStatRow("输入 Token (Prompt)", "${uiState.sessionPromptTokens}")
                        TokenStatRow("输出 Token (Completion)", "${uiState.sessionCompletionTokens}")
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        TokenStatRow("消息总数", "${uiState.messages.size} 条（有效回复 ${uiState.assistantReplyCount} 轮）")
                        if (uiState.averageDurationMs > 0L) {
                            TokenStatRow(
                                "平均耗时",
                                String.format(java.util.Locale.US, "%.1f 秒/轮", uiState.averageDurationMs / 1000.0)
                            )
                        }
                        TokenStatRow("当前引擎", uiState.activeEngine?.label ?: "本地即时工具")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCopyMarkdown,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("复制 MD", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = onShareMarkdown,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("导出分享", maxLines = 1, softWrap = false)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun TokenStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AssistantSkillsBottomSheet(
    skills: List<AlbumSkill>,
    onRunInstantTool: (toolName: String, label: String, argsJson: String) -> Unit,
    onRunSkill: (AlbumSkill) -> Unit,
    onCreateSkill: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(max = 520.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("快捷指令与本地工具", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onCreateSkill) {
                        Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("新建指令", maxLines = 1, softWrap = false)
                    }
                }
            }
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InstantToolChip("全库统计") {
                        onRunInstantTool(AlbumToolRegistry.TOOL_GET_OVERVIEW, "本地工具 · 统计相册全库概览", "{}")
                    }
                    InstantToolChip("待标目录") {
                        onRunInstantTool(AlbumToolRegistry.TOOL_LIST_FOLDERS, "本地工具 · 列出待处理相册目录", "{}")
                    }
                    InstantToolChip("查重复图") {
                        onRunInstantTool(AlbumToolRegistry.TOOL_FIND_DUPLICATES, "本地工具 · 查找重复图片 (MD5)", "{}")
                    }
                    InstantToolChip("分类预览") {
                        onRunInstantTool(AlbumToolRegistry.TOOL_NORMALIZE_TAXONOMY, "本地工具 · 预览全库分类规范化", """{"dry_run":true}""")
                    }
                    InstantToolChip("存储体检") {
                        onRunInstantTool(AlbumToolRegistry.TOOL_INSPECT_STORAGE, "本地工具 · 体检应用存储与脏数据", "{}")
                    }
                }
            }
            items(skills, key = { it.id }) { skill ->
                SkillPresetCard(
                    skill = skill,
                    onRun = { onRunSkill(skill) },
                    onDelete = null
                )
            }
            item { Spacer(Modifier.height(10.dp)) }
        }
    }
}
