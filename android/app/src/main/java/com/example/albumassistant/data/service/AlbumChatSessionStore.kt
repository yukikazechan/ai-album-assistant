package com.example.albumassistant.data.service

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 持久化对话会话实体（支持多会话保存、切换、恢复与删除）
 */
data class AgentChatSession(
    val id: String = UUID.randomUUID().toString().take(12),
    val title: String = "新对话",
    val updatedAt: Long = System.currentTimeMillis(),
    val messages: List<AgentChatMessage> = emptyList(),
    val isCustomTitle: Boolean = false
) {
    val totalPromptTokens: Int get() = messages.sumOf { it.promptTokens.coerceAtLeast(0) }
    val totalCompletionTokens: Int get() = messages.sumOf { it.completionTokens.coerceAtLeast(0) }
    val totalTokens: Int get() = messages.sumOf { it.effectiveTotalTokens }
}

/**
 * 顶层非泛型会话归档包装类：
 * 彻底摆脱 Gson `TypeToken<List<...>>` 在 R8 Full Mode 下的泛型签名擦除风险。
 */
data class AgentChatSessionArchive(
    val version: Int = 2,
    val sessions: List<AgentChatSession> = emptyList()
)

/**
 * AI 相册助手本地多会话持久化存储（写入 filesDir/assistant_chat_sessions.json，自动保留最近 30 条会话）。
 * - 使用具体类 + 数组兜底反序列化，Release R8 混淆下 100% 稳定；
 * - 写入采用应用级独立 CoroutineScope + 同步内存缓存，退出页面销毁 ViewModel 绝不中断落盘或丢失会话。
 */
@Singleton
class AlbumChatSessionStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "AlbumChatSessionStore"
        private const val FILE_NAME = "assistant_chat_sessions.json"
        private const val MAX_SESSIONS = 30
        private const val MAX_MESSAGES_PER_SESSION = 80

        internal fun deriveSessionTitle(messages: List<AgentChatMessage>, fallback: String = "新对话"): String {
            val firstUser = messages.firstOrNull { it.isUser && it.text.isNotBlank() }?.text?.trim()
                ?: return fallback
            val clean = firstUser
                .removePrefix("运行技能 · ")
                .removePrefix("本地工具 · ")
                .replace("\n", " ")
                .trim()
            return if (clean.length <= 20) clean else clean.take(20) + "…"
        }

        internal fun upsertSessions(
            existing: List<AgentChatSession>,
            updated: AgentChatSession,
            maxSessions: Int = MAX_SESSIONS
        ): List<AgentChatSession> {
            val trimmedMsgs = updated.messages.takeLast(MAX_MESSAGES_PER_SESSION)
            val prev = existing.find { it.id == updated.id }
            val resolvedIsCustom = updated.isCustomTitle || (prev?.isCustomTitle == true)
            val resolvedTitle = when {
                updated.isCustomTitle && updated.title.isNotBlank() -> updated.title.trim()
                prev?.isCustomTitle == true && prev.title.isNotBlank() -> prev.title.trim()
                else -> deriveSessionTitle(trimmedMsgs, updated.title.ifBlank { "新对话" })
            }
            val normalized = updated.copy(
                title = resolvedTitle,
                messages = trimmedMsgs,
                isCustomTitle = resolvedIsCustom
            )
            val merged = listOf(normalized) + existing.filterNot { it.id == normalized.id }
            return merged
                .filter { it.messages.isNotEmpty() }
                .sortedByDescending { it.updatedAt }
                .take(maxSessions)
        }

        fun formatTokenCount(tokens: Int): String = when {
            tokens >= 100_000 -> String.format(java.util.Locale.US, "%.1f万", tokens / 10_000.0)
            tokens >= 1_000 -> String.format(java.util.Locale.US, "%.1fk", tokens / 1_000.0)
            else -> tokens.toString()
        }

        fun exportSessionToMarkdown(session: AgentChatSession): String {
            val dateFmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
            val sb = StringBuilder()
            sb.append("# ").append(session.title.ifBlank { "AI 相册助手对话" }).append("\n\n")
            sb.append("- 更新时间：").append(dateFmt.format(java.util.Date(session.updatedAt))).append("\n")
            sb.append("- 消息条数：").append(session.messages.size).append("\n")
            if (session.totalTokens > 0) {
                sb.append("- 累计 Token：")
                    .append(session.totalTokens)
                    .append("（输入 ")
                    .append(session.totalPromptTokens)
                    .append(" / 输出 ")
                    .append(session.totalCompletionTokens)
                    .append("）\n")
            }
            sb.append("\n---\n\n")
            session.messages.forEach { msg ->
                val timeStr = dateFmt.format(java.util.Date(msg.timestampMs))
                if (msg.isUser) {
                    sb.append("## 我 · ").append(timeStr).append("\n\n")
                    sb.append(msg.text.trim()).append("\n\n")
                } else {
                    val engine = msg.engineLabel?.takeIf { it.isNotBlank() } ?: "AI 助手"
                    sb.append("## ").append(engine).append(" · ").append(timeStr).append("\n\n")
                    if (!msg.reasoningText.isNullOrBlank()) {
                        sb.append("> **思考过程**\n")
                        msg.reasoningText.trim().lines().forEach { line ->
                            sb.append("> ").append(line).append("\n")
                        }
                        sb.append("\n")
                    }
                    if (msg.toolSteps.isNotEmpty()) {
                        sb.append("**调用工具（").append(msg.toolSteps.size).append("）**\n")
                        msg.toolSteps.forEach { step ->
                            sb.append("- ").append(step.displayName)
                                .append(" (").append(step.durationMs).append("ms)：")
                                .append(step.summary.replace("\n", " "))
                                .append("\n")
                        }
                        sb.append("\n")
                    }
                    sb.append(msg.text.trim()).append("\n\n")
                    val metaParts = mutableListOf<String>()
                    if (msg.durationMs > 0L) {
                        metaParts.add(String.format(java.util.Locale.US, "耗时 %.1fs", msg.durationMs / 1000.0))
                    }
                    if (msg.effectiveTotalTokens > 0) {
                        metaParts.add("Token: ${msg.effectiveTotalTokens} (↑${msg.promptTokens} ↓${msg.completionTokens})")
                    }
                    if (metaParts.isNotEmpty()) {
                        sb.append("_").append(metaParts.joinToString(" · ")).append("_\n\n")
                    }
                }
            }
            return sb.toString().trim()
        }

        internal fun serializeSessions(gson: Gson, sessions: List<AgentChatSession>): String {
            return gson.toJson(AgentChatSessionArchive(version = 2, sessions = sessions))
        }

        internal fun deserializeSessions(gson: Gson, raw: String): List<AgentChatSession> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return emptyList()
            val parsed: List<AgentChatSession> = if (trimmed.startsWith("[")) {
                gson.fromJson(trimmed, Array<AgentChatSession>::class.java)?.toList().orEmpty()
            } else {
                gson.fromJson(trimmed, AgentChatSessionArchive::class.java)?.sessions.orEmpty()
            }
            return parsed.mapNotNull { sanitizeSession(it) }
                .filter { it.messages.isNotEmpty() }
                .sortedByDescending { it.updatedAt }
        }

        /**
         * 防御 Gson 反序列化时可能将缺失集合字段填为 null 导致的运行时 NPE。
         */
        private fun sanitizeSession(session: AgentChatSession?): AgentChatSession? {
            if (session == null) return null
            val rawMessages: List<AgentChatMessage>? = session.messages
            val safeMsgs = rawMessages.orEmpty().mapNotNull { msg ->
                val safeSteps: List<AgentToolExecutionRecord>? = msg.toolSteps
                val safePreviews: List<String>? = msg.previewImagePaths
                val safeNavActions: List<AgentNavigationAction>? = msg.navigationActions
                val safePlan = msg.pendingPlan?.let { p ->
                    val pLines: List<String>? = p.previewLines
                    val pImgs: List<String>? = p.previewImagePaths
                    val pRisk: AlbumToolRiskLevel? = p.riskLevel
                    val pState: PlanExecutionState? = p.state
                    p.copy(
                        riskLevel = pRisk ?: AlbumToolRiskLevel.METADATA_WRITE,
                        previewLines = pLines.orEmpty(),
                        previewImagePaths = pImgs.orEmpty(),
                        state = pState ?: PlanExecutionState.PENDING
                    )
                }
                msg.copy(
                    id = msg.id.ifBlank { UUID.randomUUID().toString() },
                    text = msg.text.orEmpty(),
                    toolSteps = safeSteps.orEmpty().map { step ->
                        val stepPreviews: List<String>? = step.previewImagePaths
                        val stepNavActions: List<AgentNavigationAction>? = step.navigationActions
                        step.copy(
                            previewImagePaths = stepPreviews.orEmpty(),
                            navigationActions = stepNavActions.orEmpty()
                        )
                    },
                    previewImagePaths = safePreviews.orEmpty(),
                    navigationActions = safeNavActions.orEmpty(),
                    pendingPlan = safePlan,
                    reasoningText = msg.reasoningText?.takeIf { it.isNotBlank() },
                    promptTokens = msg.promptTokens.coerceAtLeast(0),
                    completionTokens = msg.completionTokens.coerceAtLeast(0),
                    totalTokens = msg.totalTokens.coerceAtLeast(0),
                    durationMs = msg.durationMs.coerceAtLeast(0L),
                    requestPrompt = msg.requestPrompt?.takeIf { it.isNotBlank() }
                )
            }
            if (safeMsgs.isEmpty()) return null
            val safeId = session.id.ifBlank { UUID.randomUUID().toString().take(12) }
            val safeTitle = session.title.ifBlank { deriveSessionTitle(safeMsgs) }
            return session.copy(id = safeId, title = safeTitle, messages = safeMsgs)
        }
    }

    private val gson = Gson()
    private val lock = Any()
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var memoryCache: List<AgentChatSession>? = null

    private fun storeFile(): File = File(context.filesDir, FILE_NAME)

    fun listSessions(): List<AgentChatSession> = synchronized(lock) {
        memoryCache?.let { return it }
        val loaded = readFromDiskLocked()
        memoryCache = loaded
        loaded
    }

    fun saveSession(session: AgentChatSession): List<AgentChatSession> = synchronized(lock) {
        val current = memoryCache ?: readFromDiskLocked()
        if (session.messages.isEmpty()) return current
        val next = upsertSessions(current, session)
        memoryCache = next
        writeAtomicLocked(next)
        next
    }

    /**
     * 同步更新单例内存态并投递到独立 IO 作用域落盘：
     * 即使调用方 ViewModel 立即 onCleared（如用户点击返回回首页），本次会话依然 100% 完整落盘且重进即恢复。
     */
    fun saveSessionNonCancellable(session: AgentChatSession): List<AgentChatSession> {
        val next = synchronized(lock) {
            val current = memoryCache ?: readFromDiskLocked()
            if (session.messages.isEmpty()) return current
            val updated = upsertSessions(current, session)
            memoryCache = updated
            updated
        }
        storeScope.launch {
            synchronized(lock) {
                writeAtomicLocked(memoryCache ?: next)
            }
        }
        return next
    }

    fun renameSession(sessionId: String, newTitle: String): List<AgentChatSession> = synchronized(lock) {
        val clean = newTitle.trim().take(36)
        if (clean.isEmpty()) return memoryCache ?: readFromDiskLocked()
        val current = memoryCache ?: readFromDiskLocked()
        val next = current.map { s ->
            if (s.id == sessionId) s.copy(title = clean, isCustomTitle = true) else s
        }
        memoryCache = next
        writeAtomicLocked(next)
        next
    }

    fun deleteSession(sessionId: String): List<AgentChatSession> = synchronized(lock) {
        val current = memoryCache ?: readFromDiskLocked()
        val next = current.filterNot { it.id == sessionId }
        memoryCache = next
        writeAtomicLocked(next)
        next
    }

    fun clearAllSessions() = synchronized(lock) {
        memoryCache = emptyList()
        runCatching { storeFile().delete() }
    }

    private fun readFromDiskLocked(): List<AgentChatSession> {
        val file = storeFile()
        if (!file.exists()) return emptyList()
        return runCatching {
            deserializeSessions(gson, file.readText(Charsets.UTF_8))
        }.onFailure {
            Log.w(TAG, "读取助手历史会话失败: ${it.message}")
        }.getOrDefault(emptyList())
    }

    private fun writeAtomicLocked(sessions: List<AgentChatSession>) {
        runCatching {
            val target = storeFile()
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(serializeSessions(gson, sessions), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            Log.w(TAG, "保存助手历史会话失败: ${it.message}")
        }
    }
}
