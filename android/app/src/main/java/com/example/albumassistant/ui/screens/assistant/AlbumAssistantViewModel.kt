package com.example.albumassistant.ui.screens.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.albumassistant.data.service.AgentChatMessage
import com.example.albumassistant.data.service.AgentChatSession
import com.example.albumassistant.data.service.AgentEngineOption
import com.example.albumassistant.data.service.AgentToolCall
import com.example.albumassistant.data.service.AlbumChatSessionStore
import com.example.albumassistant.data.service.AlbumSkill
import com.example.albumassistant.data.service.AlbumSkillStore
import com.example.albumassistant.data.service.AlbumToolCallEngine
import com.example.albumassistant.data.service.AlbumToolRegistry
import com.example.albumassistant.data.service.PendingActionPlan
import com.example.albumassistant.data.service.PlanExecutionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class AlbumAssistantUiState(
    val skills: List<AlbumSkill> = emptyList(),
    val engines: List<AgentEngineOption> = emptyList(),
    val selectedEngineId: String? = null,
    val activeSessionId: String = UUID.randomUUID().toString().take(12),
    val sessions: List<AgentChatSession> = emptyList(),
    val messages: List<AgentChatMessage> = emptyList(),
    val isThinking: Boolean = false,
    val thinkingStatus: String = "正在分析指令并调度相册工具…",
    val thinkingStartedAtMs: Long = 0L,
    val editingMessage: AgentChatMessage? = null,
    val showTokenStatsDialog: Boolean = false,
    val showCreateSkillDialog: Boolean = false,
    val showHistorySheet: Boolean = false,
    val showSkillsSheet: Boolean = false,
    val snackbarMessage: String? = null
) {
    val activeEngine: AgentEngineOption?
        get() = engines.find { it.id == selectedEngineId } ?: engines.firstOrNull()

    val activeSessionTitle: String
        get() = sessions.find { it.id == activeSessionId }?.title
            ?.takeIf { it.isNotBlank() && it != "新对话" }
            ?: "AI 相册助手"

    val sessionPromptTokens: Int
        get() = messages.sumOf { it.promptTokens.coerceAtLeast(0) }

    val sessionCompletionTokens: Int
        get() = messages.sumOf { it.completionTokens.coerceAtLeast(0) }

    val sessionTotalTokens: Int
        get() = messages.sumOf { it.effectiveTotalTokens }

    val assistantReplyCount: Int
        get() = messages.count { !it.isUser && !it.isError }

    val averageDurationMs: Long
        get() {
            val timed = messages.filter { !it.isUser && it.durationMs > 0L }
            return if (timed.isEmpty()) 0L else timed.sumOf { it.durationMs } / timed.size
        }

    val followUpSuggestions: List<String>
        get() {
            if (messages.isEmpty() || isThinking) return emptyList()
            val lastAi = messages.lastOrNull { !it.isUser } ?: return emptyList()
            if (lastAi.isError) return listOf("换个方式重试上一条", "改用本地统计工具看看相册概览")
            val tools = lastAi.toolSteps.map { it.toolName }.toSet()
            return when {
                AlbumToolRegistry.TOOL_FIND_DUPLICATES in tools -> listOf(
                    "帮我按文件夹汇总重复图片",
                    "还有哪些截图或文档可以清理？",
                    "查看应用存储与缓存体检"
                )
                AlbumToolRegistry.TOOL_GET_OVERVIEW in tools -> listOf(
                    "找出未打标图片最多的目录",
                    "检查是否存在重复或分裂的分类",
                    "用 MD5 扫描完全相同的重复图"
                )
                AlbumToolRegistry.TOOL_LIST_FOLDERS in tools -> listOf(
                    "给未打标最多的目录生成批量打标计划",
                    "统计当前相册的标签 Top 10",
                    "检查相册里的重复照片"
                )
                AlbumToolRegistry.TOOL_SEARCH_IMAGES in tools -> listOf(
                    "把上面搜到的图统一加上「精选」标签",
                    "换一个条件再帮我挑几张风景图",
                    "把这些图片生成整理归档计划"
                )
                AlbumToolRegistry.TOOL_ANALYZE_FOLDER_STORAGE in tools -> listOf(
                    "把占用最高的文件夹批量转成 JXL 释放空间",
                    "把占用最高的文件夹批量转成 AVIF（先保留原图）",
                    "扫描相册里 MD5 完全相同的重复图"
                )
                AlbumToolRegistry.TOOL_NAVIGATE_TO_ALBUM in tools -> listOf(
                    "顺便看看这个文件夹占了多少空间",
                    "帮我给这个目录生成批量打标计划",
                    "再帮我找其他图片"
                )
                AlbumToolRegistry.TOOL_NORMALIZE_TAXONOMY in tools -> listOf(
                    "生成正式规范化计划等我确认",
                    "统计所有高频中文标签分布",
                    "检查本地和网盘的未整理目录"
                )
                else -> listOf(
                    "列出未整理最多的目录",
                    "扫描重复图片并统计空间",
                    "给我一份相册库全景报告"
                )
            }
        }
}

@HiltViewModel
class AlbumAssistantViewModel @Inject constructor(
    private val skillStore: AlbumSkillStore,
    private val sessionStore: AlbumChatSessionStore,
    private val toolCallEngine: AlbumToolCallEngine,
    private val toolRegistry: AlbumToolRegistry
) : ViewModel() {

    private val _uiState = MutableStateFlow(AlbumAssistantUiState())
    val uiState: StateFlow<AlbumAssistantUiState> = _uiState.asStateFlow()

    private var activeTurnJob: Job? = null

    init {
        refreshState(restoreLatestSession = true)
    }

    fun refreshState(restoreLatestSession: Boolean = false) {
        viewModelScope.launch {
            val skills = kotlinx.coroutines.withContext(Dispatchers.IO) { skillStore.listAllSkills() }
            val engines = toolCallEngine.listAvailableEngines()
            val sessions = kotlinx.coroutines.withContext(Dispatchers.IO) { sessionStore.listSessions() }
            _uiState.update { state ->
                val keptEngine = state.selectedEngineId?.takeIf { id -> engines.any { it.id == id } }
                    ?: engines.firstOrNull()?.id
                val shouldRestore = restoreLatestSession && state.messages.isEmpty() && sessions.isNotEmpty()
                val latest = if (shouldRestore) sessions.first() else null
                state.copy(
                    skills = skills,
                    engines = engines,
                    selectedEngineId = keptEngine,
                    sessions = sessions,
                    activeSessionId = latest?.id ?: state.activeSessionId,
                    messages = latest?.messages ?: state.messages
                )
            }
        }
    }

    fun refreshEnginesAndSkills() {
        viewModelScope.launch {
            val skills = kotlinx.coroutines.withContext(Dispatchers.IO) { skillStore.listAllSkills() }
            val engines = toolCallEngine.listAvailableEngines()
            _uiState.update { state ->
                val keptEngine = state.selectedEngineId?.takeIf { id -> engines.any { it.id == id } }
                    ?: engines.firstOrNull()?.id
                state.copy(
                    skills = skills,
                    engines = engines,
                    selectedEngineId = keptEngine
                )
            }
        }
    }

    fun selectEngine(engineId: String) {
        _uiState.update { it.copy(selectedEngineId = engineId) }
    }

    fun openCreateSkillDialog() {
        _uiState.update { it.copy(showCreateSkillDialog = true, showSkillsSheet = false) }
    }

    fun dismissCreateSkillDialog() {
        _uiState.update { it.copy(showCreateSkillDialog = false) }
    }

    fun openHistorySheet() {
        viewModelScope.launch(Dispatchers.IO) {
            val sessions = sessionStore.listSessions()
            _uiState.update { it.copy(sessions = sessions, showHistorySheet = true) }
        }
    }

    fun dismissHistorySheet() {
        _uiState.update { it.copy(showHistorySheet = false) }
    }

    fun openSkillsSheet() {
        _uiState.update { it.copy(showSkillsSheet = true) }
    }

    fun dismissSkillsSheet() {
        _uiState.update { it.copy(showSkillsSheet = false) }
    }

    /**
     * 开始新对话（当前对话已持久化在历史记录中，不会丢失，同时回到干净的技能首页）
     */
    fun startNewSession() {
        stopThinking(silent = true)
        _uiState.update {
            it.copy(
                activeSessionId = UUID.randomUUID().toString().take(12),
                messages = emptyList(),
                isThinking = false,
                showHistorySheet = false,
                showSkillsSheet = false
            )
        }
    }

    fun switchToSession(session: AgentChatSession) {
        stopThinking(silent = true)
        _uiState.update {
            it.copy(
                activeSessionId = session.id,
                messages = session.messages,
                isThinking = false,
                showHistorySheet = false
            )
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val remaining = sessionStore.deleteSession(sessionId)
            _uiState.update { state ->
                val deletedActive = state.activeSessionId == sessionId
                state.copy(
                    sessions = remaining,
                    activeSessionId = if (deletedActive) UUID.randomUUID().toString().take(12) else state.activeSessionId,
                    messages = if (deletedActive) emptyList() else state.messages,
                    snackbarMessage = "已删除该条历史对话"
                )
            }
        }
    }

    fun createCustomSkill(title: String, subtitle: String, promptTemplate: String) {
        if (title.isBlank() || promptTemplate.isBlank()) {
            _uiState.update { it.copy(snackbarMessage = "请填写技能名称和自动化指令") }
            return
        }
        skillStore.saveCustomSkill(title, subtitle, promptTemplate)
        _uiState.update {
            it.copy(
                skills = skillStore.listAllSkills(),
                showCreateSkillDialog = false,
                snackbarMessage = "已保存自定义技能「${title.trim()}」"
            )
        }
    }

    fun deleteCustomSkill(skillId: String) {
        skillStore.deleteCustomSkill(skillId)
        _uiState.update {
            it.copy(
                skills = skillStore.listAllSkills(),
                snackbarMessage = "已删除自定义技能"
            )
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showNotice(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun openTokenStatsDialog() {
        _uiState.update { it.copy(showTokenStatsDialog = true) }
    }

    fun dismissTokenStatsDialog() {
        _uiState.update { it.copy(showTokenStatsDialog = false) }
    }

    fun startEditingMessage(message: AgentChatMessage) {
        if (_uiState.value.isThinking || !message.isUser) return
        _uiState.update { it.copy(editingMessage = message) }
    }

    fun dismissEditingMessage() {
        _uiState.update { it.copy(editingMessage = null) }
    }

    fun confirmEditAndResend(messageId: String, newPrompt: String) {
        val clean = newPrompt.trim()
        if (clean.isEmpty() || _uiState.value.isThinking) return
        val currentMsgs = _uiState.value.messages
        val idx = currentMsgs.indexOfFirst { it.id == messageId }
        if (idx < 0) return
        _uiState.update { it.copy(messages = currentMsgs.take(idx), editingMessage = null) }
        sendUserMessage(clean)
    }

    fun deleteMessage(messageId: String) {
        if (_uiState.value.isThinking) return
        _uiState.update { state ->
            state.copy(
                messages = state.messages.filterNot { it.id == messageId },
                snackbarMessage = "已删除该条消息"
            )
        }
        if (_uiState.value.messages.isNotEmpty()) {
            persistCurrentSession()
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val updated = sessionStore.renameSession(sessionId, clean)
            _uiState.update { it.copy(sessions = updated, snackbarMessage = "已重命名为「$clean」") }
        }
    }

    fun exportSessionMarkdown(session: AgentChatSession? = null): String {
        val target = session ?: run {
            val s = _uiState.value
            val existing = s.sessions.find { it.id == s.activeSessionId }
            AgentChatSession(
                id = s.activeSessionId,
                title = existing?.title ?: AlbumChatSessionStore.deriveSessionTitle(s.messages),
                updatedAt = System.currentTimeMillis(),
                messages = s.messages,
                isCustomTitle = existing?.isCustomTitle == true
            )
        }
        return AlbumChatSessionStore.exportSessionToMarkdown(target)
    }

    fun regenerateMessage(messageId: String) {
        if (_uiState.value.isThinking) return
        val all = _uiState.value.messages
        val targetIdx = all.indexOfFirst { it.id == messageId }
        if (targetIdx < 0) return
        val target = all[targetIdx]
        if (target.isUser) return

        val precedingUserIdx = (targetIdx - 1 downTo 0).firstOrNull { all[it].isUser } ?: return
        val precedingUser = all[precedingUserIdx]
        val promptToRun = target.requestPrompt?.takeIf { it.isNotBlank() }
            ?: precedingUser.requestPrompt?.takeIf { it.isNotBlank() }
            ?: precedingUser.text.trim()
        if (promptToRun.isEmpty()) return

        // 保留到触发该回复的用户消息，截断该旧回复及后续轮次并重新生成
        val keptMessages = all.take(precedingUserIdx + 1)
        val historyBeforeUser = all.take(precedingUserIdx)
        val startedAt = System.currentTimeMillis()
        _uiState.update {
            it.copy(
                messages = keptMessages,
                isThinking = true,
                thinkingStatus = "正在重新生成回复…",
                thinkingStartedAtMs = startedAt
            )
        }
        launchAssistantTurn(
            promptText = promptToRun,
            historySnapshot = historyBeforeUser,
            startedAtMs = startedAt
        )
    }

    fun runSkill(skill: AlbumSkill) {
        _uiState.update { it.copy(showSkillsSheet = false) }
        sendUserMessage(
            userText = skill.promptTemplate,
            displayUserBubble = "运行技能 · ${skill.title}"
        )
    }

    /**
     * 零 API Key 也能立刻体验的本地即时工具（直接调用 L1 只读工具，秒出结果）
     */
    fun runInstantLocalTool(toolName: String, displayUserLabel: String, argsJson: String = "{}") {
        if (_uiState.value.isThinking) return
        _uiState.update { it.copy(showSkillsSheet = false) }
        val startedAt = System.currentTimeMillis()
        activeTurnJob = viewModelScope.launch {
            val userMsg = AgentChatMessage(
                isUser = true,
                text = displayUserLabel,
                requestPrompt = displayUserLabel
            )
            _uiState.update {
                it.copy(
                    messages = it.messages + userMsg,
                    isThinking = true,
                    thinkingStatus = "正在执行本地即时工具…",
                    thinkingStartedAtMs = startedAt
                )
            }
            persistCurrentSession()
            try {
                val out = toolRegistry.invokeTool(
                    AgentToolCall(id = "local_instant", name = toolName, argumentsJson = argsJson)
                )
                val assistantMsg = AgentChatMessage(
                    isUser = false,
                    text = out.record.summary,
                    toolSteps = listOf(out.record),
                    previewImagePaths = out.record.previewImagePaths,
                    navigationActions = out.record.navigationActions,
                    pendingPlan = out.pendingPlan,
                    engineLabel = "本地即时工具",
                    isError = !out.record.ok,
                    durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
                    requestPrompt = displayUserLabel
                )
                _uiState.update { it.copy(messages = it.messages + assistantMsg, isThinking = false) }
                persistCurrentSession()
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isThinking = false) }
                throw e
            } finally {
                activeTurnJob = null
            }
        }
    }

    fun sendUserMessage(userText: String, displayUserBubble: String = userText) {
        val trimmed = userText.trim()
        if (trimmed.isEmpty() || _uiState.value.isThinking) return

        val historySnapshot = _uiState.value.messages
        val startedAt = System.currentTimeMillis()
        val userMsg = AgentChatMessage(
            isUser = true,
            text = displayUserBubble.trim(),
            requestPrompt = trimmed
        )
        _uiState.update {
            it.copy(
                messages = it.messages + userMsg,
                isThinking = true,
                thinkingStatus = "正在分析指令并调度相册工具…",
                thinkingStartedAtMs = startedAt
            )
        }
        persistCurrentSession()
        launchAssistantTurn(
            promptText = trimmed,
            historySnapshot = historySnapshot,
            startedAtMs = startedAt
        )
    }

    private fun launchAssistantTurn(
        promptText: String,
        historySnapshot: List<AgentChatMessage>,
        startedAtMs: Long
    ) {
        activeTurnJob = viewModelScope.launch {
            try {
                val result = toolCallEngine.runConversationTurn(
                    userMessage = promptText,
                    history = historySnapshot,
                    selectedEngineId = _uiState.value.selectedEngineId,
                    onProgress = { status ->
                        _uiState.update { it.copy(thinkingStatus = status) }
                    }
                )
                val replyMsg = if (result.isSuccess) {
                    val r = result.getOrThrow()
                    AgentChatMessage(
                        isUser = false,
                        text = r.replyText,
                        toolSteps = r.toolSteps,
                        previewImagePaths = r.previewImagePaths,
                        navigationActions = r.navigationActions,
                        pendingPlan = r.pendingPlan,
                        engineLabel = r.engineLabel,
                        reasoningText = r.reasoningText,
                        promptTokens = r.promptTokens,
                        completionTokens = r.completionTokens,
                        totalTokens = r.totalTokens,
                        durationMs = r.durationMs,
                        requestPrompt = promptText
                    )
                } else {
                    AgentChatMessage(
                        isUser = false,
                        text = result.exceptionOrNull()?.message ?: "助手调用失败，请检查模型配置后重试",
                        engineLabel = _uiState.value.activeEngine?.label,
                        isError = true,
                        durationMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1L),
                        requestPrompt = promptText
                    )
                }
                _uiState.update { it.copy(messages = it.messages + replyMsg, isThinking = false) }
                persistCurrentSession()
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isThinking = false) }
                throw e
            } finally {
                activeTurnJob = null
            }
        }
    }

    fun stopThinking(silent: Boolean = false) {
        val wasThinking = _uiState.value.isThinking || activeTurnJob != null
        activeTurnJob?.cancel()
        activeTurnJob = null
        _uiState.update {
            it.copy(
                isThinking = false,
                snackbarMessage = if (wasThinking && !silent) "已停止当前生成" else it.snackbarMessage
            )
        }
    }

    fun updatePendingPlan(messageId: String, updatedPlan: PendingActionPlan) {
        updatePlanState(messageId) { updatedPlan }
        _uiState.update { it.copy(snackbarMessage = "已更新执行计划细节，可点击确认执行") }
        persistCurrentSession()
    }

    fun confirmActionPlan(messageId: String, plan: PendingActionPlan) {
        if (plan.state != PlanExecutionState.PENDING) return
        updatePlanState(messageId) { plan.copy(state = PlanExecutionState.EXECUTING) }

        viewModelScope.launch {
            val result = toolRegistry.executeConfirmedPlan(plan)
            if (result.isSuccess) {
                val (receipt, spawnedTaskId) = result.getOrThrow()
                updatePlanState(messageId) {
                    it.copy(
                        state = PlanExecutionState.EXECUTED,
                        executionReceipt = receipt,
                        spawnedTaskId = spawnedTaskId
                    )
                }
                _uiState.update { it.copy(snackbarMessage = receipt) }
            } else {
                val err = result.exceptionOrNull()?.message ?: "执行失败"
                updatePlanState(messageId) {
                    it.copy(
                        state = PlanExecutionState.FAILED,
                        executionReceipt = "执行失败：$err"
                    )
                }
                _uiState.update { it.copy(snackbarMessage = "执行失败：$err") }
            }
            persistCurrentSession()
        }
    }

    fun cancelActionPlan(messageId: String) {
        updatePlanState(messageId) {
            it.copy(
                state = PlanExecutionState.CANCELLED,
                executionReceipt = "已取消，未对相册或文件做出任何更改"
            )
        }
        persistCurrentSession()
    }

    private fun updatePlanState(messageId: String, transform: (PendingActionPlan) -> PendingActionPlan) {
        _uiState.update { state ->
            state.copy(
                messages = state.messages.map { msg ->
                    if (msg.id == messageId && msg.pendingPlan != null) {
                        msg.copy(pendingPlan = transform(msg.pendingPlan))
                    } else msg
                }
            )
        }
    }

    fun flushSessionOnExit() {
        persistCurrentSession()
    }

    private fun persistCurrentSession() {
        val snapshot = _uiState.value
        if (snapshot.messages.isEmpty()) return
        val session = AgentChatSession(
            id = snapshot.activeSessionId,
            updatedAt = System.currentTimeMillis(),
            messages = snapshot.messages
        )
        val savedList = sessionStore.saveSessionNonCancellable(session)
        _uiState.update { it.copy(sessions = savedList) }
    }

    override fun onCleared() {
        persistCurrentSession()
        activeTurnJob?.cancel()
        super.onCleared()
    }
}
