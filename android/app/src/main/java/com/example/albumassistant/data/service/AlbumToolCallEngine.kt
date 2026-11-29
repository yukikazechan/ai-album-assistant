package com.example.albumassistant.data.service

import android.util.Log
import com.example.albumassistant.data.model.ApiProfile
import com.example.albumassistant.data.repository.ConfigRepository
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 纯 Kotlin 跨协议 Function Calling 编解码器（支持 JVM 单元测试）：
 * - OpenAI Chat Completions (`tools` + `tool_calls`)
 * - OpenAI Responses API (`tools` + `function_call`)
 * - Google Gemini Native (`functionDeclarations` + `functionCall`)
 * - Anthropic Claude Messages (`tools` + `tool_use`)
 * - 本地 MNN 视觉大模型（离线 ReAct JSON Tool Call 协议）
 */
object AgentProtocolCodec {

    data class TokenUsage(
        val promptTokens: Int = 0,
        val completionTokens: Int = 0,
        val totalTokens: Int = 0
    ) {
        val effectiveTotal: Int
            get() = if (totalTokens > 0) totalTokens else (promptTokens + completionTokens).coerceAtLeast(0)

        operator fun plus(other: TokenUsage): TokenUsage {
            val p = promptTokens + other.promptTokens
            val c = completionTokens + other.completionTokens
            val t = effectiveTotal + other.effectiveTotal
            return TokenUsage(promptTokens = p, completionTokens = c, totalTokens = maxOf(t, p + c))
        }
    }

    data class ModelTurnOutput(
        val assistantText: String = "",
        val toolCalls: List<AgentToolCall> = emptyList(),
        val rawAssistantPartsJson: String? = null,
        val reasoningText: String = "",
        val usage: TokenUsage = TokenUsage()
    )

    private val THINK_REGEX = Regex("(?is)<think>(.*?)</think>")
    private val CODE_FENCE_REGEX = Regex("(?is)```(?:json)?\\s*(.*?)\\s*```")

    internal fun splitThinkTags(raw: String): Pair<String, String> {
        if (raw.isBlank()) return "" to ""
        val thoughts = THINK_REGEX.findAll(raw)
            .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .toList()
        val cleaned = THINK_REGEX.replace(raw, "").trim()
        return cleaned to thoughts.joinToString("\n\n")
    }

    internal fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        var cjk = 0
        var other = 0
        for (ch in text) {
            if (ch.code >= 0x2E80) cjk++ else other++
        }
        return (cjk + (other + 3) / 4).coerceAtLeast(1)
    }

    fun buildParamSchema(spec: AlbumToolSpec, uppercaseTypes: Boolean = false): JsonObject {
        val props = JsonObject()
        val required = JsonArray()
        for (p in spec.params) {
            val pObj = JsonObject()
            val mappedType = if (uppercaseTypes) p.type.uppercase() else p.type.lowercase()
            pObj.addProperty("type", mappedType)
            pObj.addProperty("description", p.description)
            if (!p.enumValues.isNullOrEmpty()) {
                val arr = JsonArray()
                p.enumValues.forEach { arr.add(it) }
                pObj.add("enum", arr)
            }
            if (p.type.equals("array", ignoreCase = true)) {
                val items = JsonObject()
                items.addProperty("type", if (uppercaseTypes) (p.itemsType ?: "string").uppercase() else (p.itemsType ?: "string").lowercase())
                pObj.add("items", items)
            }
            props.add(p.name, pObj)
            if (p.required) required.add(p.name)
        }
        return JsonObject().apply {
            addProperty("type", if (uppercaseTypes) "OBJECT" else "object")
            add("properties", props)
            if (required.size() > 0) add("required", required)
        }
    }

    fun buildOpenAiChatTools(tools: List<AlbumToolSpec>): JsonArray {
        val arr = JsonArray()
        tools.forEach { spec ->
            val fn = JsonObject().apply {
                addProperty("name", spec.name)
                addProperty("description", spec.description)
                add("parameters", buildParamSchema(spec, uppercaseTypes = false))
            }
            arr.add(JsonObject().apply {
                addProperty("type", "function")
                add("function", fn)
            })
        }
        return arr
    }

    fun buildOpenAiResponsesTools(tools: List<AlbumToolSpec>): JsonArray {
        val arr = JsonArray()
        tools.forEach { spec ->
            arr.add(JsonObject().apply {
                addProperty("type", "function")
                addProperty("name", spec.name)
                addProperty("description", spec.description)
                add("parameters", buildParamSchema(spec, uppercaseTypes = false))
            })
        }
        return arr
    }

    fun buildGeminiFunctionDeclarations(tools: List<AlbumToolSpec>): JsonArray {
        val decls = JsonArray()
        tools.forEach { spec ->
            decls.add(JsonObject().apply {
                addProperty("name", spec.name)
                addProperty("description", spec.description)
                add("parameters", buildParamSchema(spec, uppercaseTypes = true))
            })
        }
        return JsonArray().apply {
            add(JsonObject().apply { add("functionDeclarations", decls) })
        }
    }

    fun buildAnthropicTools(tools: List<AlbumToolSpec>): JsonArray {
        val arr = JsonArray()
        tools.forEach { spec ->
            arr.add(JsonObject().apply {
                addProperty("name", spec.name)
                addProperty("description", spec.description)
                add("input_schema", buildParamSchema(spec, uppercaseTypes = false))
            })
        }
        return arr
    }

    @Suppress("DEPRECATION")
    private fun parseObj(raw: String): JsonObject? =
        runCatching { JsonParser().parse(raw).takeIf { it.isJsonObject }?.asJsonObject }.getOrNull()

    private fun JsonObject.optArray(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.optObj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.optStr(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.optInt(key: String): Int =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asInt ?: 0 }.getOrDefault(0).coerceAtLeast(0)

    private fun extractOpenAiUsage(root: JsonObject): TokenUsage {
        val u = root.optObj("usage") ?: return TokenUsage()
        val prompt = u.optInt("prompt_tokens").takeIf { it > 0 } ?: u.optInt("input_tokens")
        val completion = u.optInt("completion_tokens").takeIf { it > 0 } ?: u.optInt("output_tokens")
        val total = u.optInt("total_tokens").takeIf { it > 0 } ?: (prompt + completion)
        return TokenUsage(promptTokens = prompt, completionTokens = completion, totalTokens = total)
    }

    private fun extractContentText(contentEl: com.google.gson.JsonElement?): String {
        if (contentEl == null || contentEl.isJsonNull) return ""
        if (contentEl.isJsonPrimitive) return contentEl.asString.trim()
        if (contentEl.isJsonArray) {
            val sb = StringBuilder()
            for (part in contentEl.asJsonArray) {
                val obj = part?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val t = obj.optStr("text") ?: obj.optStr("content")
                if (!t.isNullOrBlank()) sb.append(t)
            }
            return sb.toString().trim()
        }
        return ""
    }

    fun parseOpenAiChatResponse(body: String): ModelTurnOutput {
        val root = parseObj(body) ?: return ModelTurnOutput()
        val usage = extractOpenAiUsage(root)
        val choices = root.optArray("choices") ?: return ModelTurnOutput(usage = usage)
        if (choices.size() == 0) return ModelTurnOutput(usage = usage)
        val firstChoice = choices[0]?.takeIf { it.isJsonObject }?.asJsonObject ?: return ModelTurnOutput(usage = usage)
        val msg = firstChoice.optObj("message") ?: return ModelTurnOutput(usage = usage)
        val rawText = extractContentText(msg.get("content"))
        val (cleanText, inlineThink) = splitThinkTags(rawText)
        val explicitReasoning = (msg.optStr("reasoning_content") ?: msg.optStr("reasoning") ?: "").trim()
        val mergedReasoning = listOf(explicitReasoning, inlineThink).filter { it.isNotBlank() }.joinToString("\n\n")
        val calls = mutableListOf<AgentToolCall>()
        val tcArr = msg.optArray("tool_calls")
        if (tcArr != null) {
            for (el in tcArr) {
                val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val id = obj.optStr("id") ?: "call_${UUID.randomUUID().toString().take(8)}"
                val fn = obj.optObj("function") ?: continue
                val name = fn.optStr("name") ?: continue
                val argsEl = fn.get("arguments")
                val argsStr = when {
                    argsEl == null || argsEl.isJsonNull -> "{}"
                    argsEl.isJsonPrimitive -> argsEl.asString.ifBlank { "{}" }
                    else -> argsEl.toString()
                }
                calls.add(AgentToolCall(id = id, name = name, argumentsJson = argsStr))
            }
        }
        return ModelTurnOutput(
            assistantText = cleanText,
            toolCalls = calls,
            rawAssistantPartsJson = tcArr?.takeIf { it.size() > 0 }?.toString(),
            reasoningText = mergedReasoning,
            usage = usage
        )
    }

    fun parseOpenAiResponsesOutput(body: String): ModelTurnOutput {
        val root = parseObj(body) ?: return ModelTurnOutput()
        val usage = extractOpenAiUsage(root)
        val textSb = StringBuilder()
        val reasoningSb = StringBuilder()
        val calls = mutableListOf<AgentToolCall>()
        val outputArr = root.optArray("output")
        if (outputArr != null) {
            for (el in outputArr) {
                val item = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                when (item.optStr("type")) {
                    "function_call" -> {
                        val callId = item.optStr("call_id")
                            ?: item.optStr("id")
                            ?: "call_${UUID.randomUUID().toString().take(8)}"
                        val name = item.optStr("name") ?: continue
                        val argsEl = item.get("arguments")
                        val args = when {
                            argsEl == null || argsEl.isJsonNull -> "{}"
                            argsEl.isJsonPrimitive -> argsEl.asString.ifBlank { "{}" }
                            else -> argsEl.toString()
                        }
                        calls.add(AgentToolCall(id = callId, name = name, argumentsJson = args))
                    }
                    "reasoning" -> {
                        val summary = item.optArray("summary") ?: item.optArray("content")
                        if (summary != null) {
                            for (p in summary) {
                                val po = p?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                                val t = po.optStr("text")
                                if (!t.isNullOrBlank()) {
                                    if (reasoningSb.isNotEmpty()) reasoningSb.append("\n")
                                    reasoningSb.append(t.trim())
                                }
                            }
                        }
                    }
                    "message" -> {
                        val content = item.optArray("content")
                        if (content != null) {
                            for (p in content) {
                                val po = p?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                                val t = po.optStr("text")
                                if (!t.isNullOrBlank()) textSb.append(t)
                            }
                        }
                    }
                }
            }
        }
        if (textSb.isEmpty()) {
            val direct = root.optStr("output_text")
            if (!direct.isNullOrBlank()) textSb.append(direct)
        }
        val (cleanText, inlineThink) = splitThinkTags(textSb.toString())
        val mergedReasoning = listOf(reasoningSb.toString().trim(), inlineThink)
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
        return ModelTurnOutput(
            assistantText = cleanText,
            toolCalls = calls,
            reasoningText = mergedReasoning,
            usage = usage
        )
    }

    fun parseGeminiResponse(body: String): ModelTurnOutput {
        val root = parseObj(body) ?: return ModelTurnOutput()
        val usageObj = root.optObj("usageMetadata")
        val usage = if (usageObj != null) {
            val prompt = usageObj.optInt("promptTokenCount")
            val candidatesTokens = usageObj.optInt("candidatesTokenCount")
            val thoughtsTokens = usageObj.optInt("thoughtsTokenCount")
            val completion = candidatesTokens + thoughtsTokens
            val total = usageObj.optInt("totalTokenCount").takeIf { it > 0 } ?: (prompt + completion)
            TokenUsage(promptTokens = prompt, completionTokens = completion, totalTokens = total)
        } else TokenUsage()
        val candidates = root.optArray("candidates") ?: return ModelTurnOutput(usage = usage)
        if (candidates.size() == 0) return ModelTurnOutput(usage = usage)
        val firstCandidate = candidates[0]?.takeIf { it.isJsonObject }?.asJsonObject ?: return ModelTurnOutput(usage = usage)
        val content = firstCandidate.optObj("content") ?: return ModelTurnOutput(usage = usage)
        val parts = content.optArray("parts") ?: return ModelTurnOutput(usage = usage)
        val textSb = StringBuilder()
        val reasoningSb = StringBuilder()
        val calls = mutableListOf<AgentToolCall>()
        for (el in parts) {
            val part = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            if (part.get("thought")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) {
                val t = part.optStr("text")
                if (!t.isNullOrBlank()) {
                    if (reasoningSb.isNotEmpty()) reasoningSb.append("\n")
                    reasoningSb.append(t.trim())
                }
                continue
            }
            val fnCall = part.optObj("functionCall")
            if (fnCall != null) {
                val name = fnCall.optStr("name") ?: continue
                val argsJson = fnCall.optObj("args")?.toString() ?: "{}"
                calls.add(AgentToolCall(id = "gem_${UUID.randomUUID().toString().take(8)}", name = name, argumentsJson = argsJson))
            } else {
                val t = part.optStr("text")
                if (!t.isNullOrBlank()) textSb.append(t)
            }
        }
        return ModelTurnOutput(
            assistantText = textSb.toString().trim(),
            toolCalls = calls,
            rawAssistantPartsJson = parts.toString(),
            reasoningText = reasoningSb.toString().trim(),
            usage = usage
        )
    }

    fun parseAnthropicResponse(body: String): ModelTurnOutput {
        val root = parseObj(body) ?: return ModelTurnOutput()
        val usageObj = root.optObj("usage")
        val usage = if (usageObj != null) {
            val input = usageObj.optInt("input_tokens")
            val output = usageObj.optInt("output_tokens")
            TokenUsage(promptTokens = input, completionTokens = output, totalTokens = input + output)
        } else TokenUsage()
        val blocks = root.optArray("content") ?: return ModelTurnOutput(usage = usage)
        val textSb = StringBuilder()
        val reasoningSb = StringBuilder()
        val calls = mutableListOf<AgentToolCall>()
        for (el in blocks) {
            val block = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            when (block.optStr("type")) {
                "thinking" -> {
                    val t = block.optStr("thinking") ?: block.optStr("text")
                    if (!t.isNullOrBlank()) {
                        if (reasoningSb.isNotEmpty()) reasoningSb.append("\n")
                        reasoningSb.append(t.trim())
                    }
                }
                "tool_use" -> {
                    val id = block.optStr("id") ?: "ant_${UUID.randomUUID().toString().take(8)}"
                    val name = block.optStr("name") ?: continue
                    val input = block.optObj("input")?.toString() ?: "{}"
                    calls.add(AgentToolCall(id = id, name = name, argumentsJson = input))
                }
                "text" -> {
                    val t = block.optStr("text")
                    if (!t.isNullOrBlank()) textSb.append(t)
                }
            }
        }
        return ModelTurnOutput(
            assistantText = textSb.toString().trim(),
            toolCalls = calls,
            rawAssistantPartsJson = blocks.toString(),
            reasoningText = reasoningSb.toString().trim(),
            usage = usage
        )
    }

    /**
     * 解析本地 MNN 模型的离线 JSON Tool Call 输出：
     * 格式：{"tool":"search_album_images","arguments":{"category":"动漫","limit":10}}
     * 若不含有效 tool 字段则视为最终中文自然语言回复。
     */
    @Suppress("DEPRECATION")
    fun parseLocalMnnToolOutput(rawText: String, allowedToolNames: Set<String>): ModelTurnOutput {
        val (withoutThink, reasoning) = splitThinkTags(rawText)
        val cleaned = withoutThink
            .replace("<eop>", "")
            .replace("<|im_end|>", "")
            .trim()
        val fenced = CODE_FENCE_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.trim()
        val candidate = fenced ?: cleaned
        val start = candidate.indexOf('{')
        val end = candidate.lastIndexOf('}')
        if (start >= 0 && end > start) {
            val jsonSub = candidate.substring(start, end + 1)
            val obj = runCatching { JsonParser().parse(jsonSub).takeIf { it.isJsonObject }?.asJsonObject }.getOrNull()
            if (obj != null) {
                val toolName = obj.get("tool")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                    ?: obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                if (!toolName.isNullOrBlank() && toolName in allowedToolNames) {
                    val argsEl = obj.get("arguments") ?: obj.get("args")
                    val argsJson = when {
                        argsEl == null || argsEl.isJsonNull -> "{}"
                        argsEl.isJsonObject -> argsEl.toString()
                        argsEl.isJsonPrimitive -> argsEl.asString
                        else -> "{}"
                    }
                    return ModelTurnOutput(
                        assistantText = "",
                        toolCalls = listOf(
                            AgentToolCall(
                                id = "mnn_${UUID.randomUUID().toString().take(8)}",
                                name = toolName,
                                argumentsJson = argsJson
                            )
                        ),
                        reasoningText = reasoning
                    )
                }
            }
        }
        return ModelTurnOutput(assistantText = cleaned, reasoningText = reasoning)
    }
}

/**
 * 可选对话引擎项（云端生成式模型配置组 或 本地已安装 MNN 模型）
 */
data class AgentEngineOption(
    val id: String,
    val label: String,
    val isLocalMnn: Boolean,
    val provider: String,
    val baseUrl: String = "",
    val apiKey: String = "",
    val modelName: String = "",
    val mnnPackageId: String? = null
)

/**
 * 跨协议 AI 相册 Agent 编排引擎：
 * - 统一管理多轮 Function Calling（最多 5 轮，防重复死循环）
 * - 支持 OpenAI Chat / OpenAI Responses / Gemini / Anthropic / 本地 MNN 离线推理
 * - 所有写/文件操作自动封装为 PendingActionPlan 返回给 UI 确认
 */
@Singleton
class AlbumToolCallEngine @Inject constructor(
    private val toolRegistry: AlbumToolRegistry,
    private val configRepository: ConfigRepository,
    private val localMnnVlmService: LocalMnnVlmService
) {
    companion object {
        private const val TAG = "AlbumToolCallEngine"
        private const val MAX_TURNS = 5

        private const val SYSTEM_PROMPT = """你是「AI 相册助手」的智能管家，拥有直接检索、统计、打标、整理、路径直达跳转与 JXL/AVIF 格式转换编辑的工具。
行为准则：
1. 回答关于用户相册的问题前，优先调用只读工具获取真实数据，严禁凭空编造图片数量或目录。
2. 当用户找不到某张图片、想打开某个相册文件夹或按条件搜索时，主动调用 navigate_to_album（可先配合 search_album_images / list_photo_folders），为用户提供可直接点击的「直达跳转」按钮。
3. 当用户提到空间占用大、想把某文件夹或图片转成 JXL / AVIF / WebP 压缩或裁剪旋转修图时，先用 analyze_folder_storage 核实空间并估算省空间大小，再调用 convert_folder_images 或 edit_image_transform 生成待确认计划卡。
4. 涉及改标签、打标、归档或转码修图等写操作时，生成「待确认执行计划卡」，用简洁中文说明方案并提醒用户点击「确认执行」。
5. 回复始终使用简体中文，结构清晰、通俗易懂。"""
    }

    data class AgentTurnResult(
        val replyText: String,
        val toolSteps: List<AgentToolExecutionRecord>,
        val previewImagePaths: List<String>,
        val navigationActions: List<AgentNavigationAction> = emptyList(),
        val pendingPlan: PendingActionPlan?,
        val engineLabel: String,
        val reasoningText: String? = null,
        val promptTokens: Int = 0,
        val completionTokens: Int = 0,
        val totalTokens: Int = 0,
        val durationMs: Long = 0L
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    suspend fun listAvailableEngines(): List<AgentEngineOption> = withContext(Dispatchers.IO) {
        val cfg = configRepository.loadConfig()
        val out = mutableListOf<AgentEngineOption>()
        // 1. 已配置 Key 的云端生成式大模型
        cfg.apiProfiles
            .filter { ApiProfile.isGenerativeProvider(it.safeProvider) && it.safeApiKey.isNotBlank() }
            .forEach { p ->
                val model = p.safeModelName.ifBlank { ApiProfile.defaultModelFor(p.safeProvider) }
                out.add(
                    AgentEngineOption(
                        id = "profile:${p.id}",
                        label = "${ApiProfile.shortBadgeFor(p.safeProvider)} · $model",
                        isLocalMnn = false,
                        provider = p.safeProvider,
                        baseUrl = p.safeBaseUrl.ifBlank { ApiProfile.defaultBaseUrlFor(p.safeProvider) },
                        apiKey = p.safeApiKey,
                        modelName = model
                    )
                )
            }
        // 兜底主槽位 Key
        if (out.isEmpty() && ApiProfile.isGenerativeProvider(cfg.provider) && cfg.apiKey.isNotBlank()) {
            val model = cfg.modelName.ifBlank { ApiProfile.defaultModelFor(cfg.provider) }
            out.add(
                AgentEngineOption(
                    id = "primary_llm",
                    label = "${ApiProfile.shortBadgeFor(cfg.provider)} · $model",
                    isLocalMnn = false,
                    provider = cfg.provider,
                    baseUrl = cfg.modelBaseUrl.ifBlank { ApiProfile.defaultBaseUrlFor(cfg.provider) },
                    apiKey = cfg.apiKey,
                    modelName = model
                )
            )
        }
        // 2. 已安装的本地 MNN 模型（支持离线工具调用）
        val mnnPkgs = runCatching { localMnnVlmService.listPackages() }.getOrDefault(emptyList())
        mnnPkgs.forEach { pkg ->
            out.add(
                AgentEngineOption(
                    id = "mnn:${pkg.id}",
                    label = "本地 MNN · ${pkg.name}",
                    isLocalMnn = true,
                    provider = ApiProfile.PROVIDER_LOCAL_MNN,
                    modelName = pkg.name,
                    mnnPackageId = pkg.id
                )
            )
        }
        out
    }

    private fun toolDisplayName(toolName: String): String =
        AlbumToolRegistry.ALL_TOOLS.find { it.name == toolName }?.displayName ?: toolName

    suspend fun runConversationTurn(
        userMessage: String,
        history: List<AgentChatMessage>,
        selectedEngineId: String?,
        onProgress: (String) -> Unit = {}
    ): Result<AgentTurnResult> = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        try {
            val engines = listAvailableEngines()
            val engine = engines.find { it.id == selectedEngineId } ?: engines.firstOrNull()
                ?: error("请先在「设置 → AI 模型」配置一个云端大模型 API Key，或在「本地离线 → 视觉 MNN」下载本地视觉大模型")

            onProgress("正在连接 ${engine.modelName}…")
            val res = if (engine.isLocalMnn) {
                runLocalMnnLoop(engine, userMessage, history, startedAt, onProgress)
            } else {
                when (engine.provider) {
                    ApiProfile.PROVIDER_OPENAI_RESPONSES -> runOpenAiResponsesLoop(engine, userMessage, history, startedAt, onProgress)
                    ApiProfile.PROVIDER_GEMINI -> runGeminiLoop(engine, userMessage, history, startedAt, onProgress)
                    ApiProfile.PROVIDER_ANTHROPIC -> runAnthropicLoop(engine, userMessage, history, startedAt, onProgress)
                    else -> runOpenAiChatLoop(engine, userMessage, history, startedAt, onProgress)
                }
            }
            Result.success(res)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private suspend fun runOpenAiChatLoop(
        engine: AgentEngineOption,
        userMessage: String,
        history: List<AgentChatMessage>,
        startedAtMs: Long,
        onProgress: (String) -> Unit
    ): AgentTurnResult {
        val url = ClassificationEngine.resolveOpenAiChatUrl(engine.baseUrl)
        val toolsJson = AgentProtocolCodec.buildOpenAiChatTools(AlbumToolRegistry.ALL_TOOLS)
        val messages = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("role", "system")
                addProperty("content", SYSTEM_PROMPT)
            })
            history.takeLast(6).forEach { msg ->
                add(JsonObject().apply {
                    addProperty("role", if (msg.isUser) "user" else "assistant")
                    addProperty("content", msg.text.take(600))
                })
            }
            add(JsonObject().apply {
                addProperty("role", "user")
                addProperty("content", userMessage)
            })
        }

        val steps = mutableListOf<AgentToolExecutionRecord>()
        val previews = linkedSetOf<String>()
        var latestPlan: PendingActionPlan? = null
        val seenCallKeys = mutableSetOf<String>()
        var finalText = ""
        var totalUsage = AgentProtocolCodec.TokenUsage()
        val reasoningParts = mutableListOf<String>()

        for (turn in 1..MAX_TURNS) {
            onProgress(if (turn == 1) "正在思考并分析相册需求…" else "正在汇总工具结果（第 $turn 轮）…")
            val reqObj = JsonObject().apply {
                addProperty("model", engine.modelName)
                add("messages", messages)
                add("tools", toolsJson)
                addProperty("tool_choice", "auto")
                addProperty("temperature", 0.3)
            }
            val body = postJson(url, reqObj.toString(), mapOf("Authorization" to "Bearer ${engine.apiKey}"))
            val out = AgentProtocolCodec.parseOpenAiChatResponse(body)
            totalUsage += out.usage
            if (out.reasoningText.isNotBlank()) reasoningParts.add(out.reasoningText)
            if (out.toolCalls.isEmpty()) {
                finalText = out.assistantText
                break
            }

            // 将 assistant tool_calls 写回上下文（优先原样保留原始 tool_calls，兼容 Gemini 等代理附带的 thought_signature）
            @Suppress("DEPRECATION")
            val preservedToolCalls = out.rawAssistantPartsJson?.let { raw ->
                runCatching { JsonParser().parse(raw).takeIf { it.isJsonArray }?.asJsonArray }.getOrNull()
            }
            messages.add(JsonObject().apply {
                addProperty("role", "assistant")
                if (out.assistantText.isNotBlank()) {
                    addProperty("content", out.assistantText)
                } else {
                    add("content", com.google.gson.JsonNull.INSTANCE)
                }
                val tcArr = preservedToolCalls ?: JsonArray().apply {
                    out.toolCalls.forEach { tc ->
                        add(JsonObject().apply {
                            addProperty("id", tc.id)
                            addProperty("type", "function")
                            add("function", JsonObject().apply {
                                addProperty("name", tc.name)
                                addProperty("arguments", tc.argumentsJson)
                            })
                        })
                    }
                }
                add("tool_calls", tcArr)
            })

            var executedAnyNew = false
            for (tc in out.toolCalls) {
                val dedupKey = "${tc.name}:${tc.argumentsJson.trim()}"
                if (dedupKey in seenCallKeys) {
                    messages.add(JsonObject().apply {
                        addProperty("role", "tool")
                        addProperty("tool_call_id", tc.id)
                        addProperty("content", """{"ok":true,"note":"该工具已以相同参数执行过，请直接根据已有结果总结回复用户。"}""")
                    })
                    continue
                }
                seenCallKeys.add(dedupKey)
                executedAnyNew = true
                onProgress("正在调用工具：${toolDisplayName(tc.name)}…")
                val res = toolRegistry.invokeTool(tc)
                steps.add(res.record)
                previews.addAll(res.record.previewImagePaths)
                if (res.pendingPlan != null) latestPlan = res.pendingPlan
                messages.add(JsonObject().apply {
                    addProperty("role", "tool")
                    addProperty("tool_call_id", tc.id)
                    addProperty("content", res.llmResultJson)
                })
            }
            if (!executedAnyNew) {
                finalText = out.assistantText
                break
            }
        }
        return finalizeTurn(
            rawText = finalText,
            steps = steps,
            previews = previews.toList(),
            plan = latestPlan,
            engineLabel = engine.label,
            reasoningText = reasoningParts.joinToString("\n\n").ifBlank { null },
            usage = totalUsage,
            durationMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1L)
        )
    }

    private suspend fun runOpenAiResponsesLoop(
        engine: AgentEngineOption,
        userMessage: String,
        history: List<AgentChatMessage>,
        startedAtMs: Long,
        onProgress: (String) -> Unit
    ): AgentTurnResult {
        val url = ClassificationEngine.resolveOpenAiResponsesUrl(engine.baseUrl)
        val toolsJson = AgentProtocolCodec.buildOpenAiResponsesTools(AlbumToolRegistry.ALL_TOOLS)
        val input = JsonArray().apply {
            history.takeLast(6).forEach { msg ->
                add(JsonObject().apply {
                    addProperty("role", if (msg.isUser) "user" else "assistant")
                    addProperty("content", msg.text.take(600))
                })
            }
            add(JsonObject().apply {
                addProperty("role", "user")
                addProperty("content", userMessage)
            })
        }

        val steps = mutableListOf<AgentToolExecutionRecord>()
        val previews = linkedSetOf<String>()
        var latestPlan: PendingActionPlan? = null
        val seenCallKeys = mutableSetOf<String>()
        var finalText = ""
        var totalUsage = AgentProtocolCodec.TokenUsage()
        val reasoningParts = mutableListOf<String>()

        for (turn in 1..MAX_TURNS) {
            onProgress(if (turn == 1) "正在思考并分析相册需求…" else "正在汇总工具结果（第 $turn 轮）…")
            val reqObj = JsonObject().apply {
                addProperty("model", engine.modelName)
                addProperty("instructions", SYSTEM_PROMPT)
                add("input", input)
                add("tools", toolsJson)
            }
            val body = postJson(url, reqObj.toString(), mapOf("Authorization" to "Bearer ${engine.apiKey}"))
            val out = AgentProtocolCodec.parseOpenAiResponsesOutput(body)
            totalUsage += out.usage
            if (out.reasoningText.isNotBlank()) reasoningParts.add(out.reasoningText)
            if (out.toolCalls.isEmpty()) {
                finalText = out.assistantText
                break
            }
            var executedAny = false
            for (tc in out.toolCalls) {
                input.add(JsonObject().apply {
                    addProperty("type", "function_call")
                    addProperty("call_id", tc.id)
                    addProperty("name", tc.name)
                    addProperty("arguments", tc.argumentsJson)
                })
                val dedupKey = "${tc.name}:${tc.argumentsJson.trim()}"
                val outputStr = if (dedupKey in seenCallKeys) {
                    """{"ok":true,"note":"该调用已执行，请直接汇总回复。"}"""
                } else {
                    seenCallKeys.add(dedupKey)
                    executedAny = true
                    onProgress("正在调用工具：${toolDisplayName(tc.name)}…")
                    val res = toolRegistry.invokeTool(tc)
                    steps.add(res.record)
                    previews.addAll(res.record.previewImagePaths)
                    if (res.pendingPlan != null) latestPlan = res.pendingPlan
                    res.llmResultJson
                }
                input.add(JsonObject().apply {
                    addProperty("type", "function_call_output")
                    addProperty("call_id", tc.id)
                    addProperty("output", outputStr)
                })
            }
            if (!executedAny) {
                finalText = out.assistantText
                break
            }
        }
        return finalizeTurn(
            rawText = finalText,
            steps = steps,
            previews = previews.toList(),
            plan = latestPlan,
            engineLabel = engine.label,
            reasoningText = reasoningParts.joinToString("\n\n").ifBlank { null },
            usage = totalUsage,
            durationMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1L)
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun runGeminiLoop(
        engine: AgentEngineOption,
        userMessage: String,
        history: List<AgentChatMessage>,
        startedAtMs: Long,
        onProgress: (String) -> Unit
    ): AgentTurnResult {
        val base = engine.baseUrl.trimEnd('/')
        val cleanModel = engine.modelName.removePrefix("models/")
        val url = if (base.contains(":generateContent")) base else "$base/v1beta/models/$cleanModel:generateContent"
        val toolsJson = AgentProtocolCodec.buildGeminiFunctionDeclarations(AlbumToolRegistry.ALL_TOOLS)
        val contents = JsonArray().apply {
            history.takeLast(6).forEach { msg ->
                add(JsonObject().apply {
                    addProperty("role", if (msg.isUser) "user" else "model")
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", msg.text.take(600)) })
                    })
                })
            }
            add(JsonObject().apply {
                addProperty("role", "user")
                add("parts", JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", userMessage) })
                })
            })
        }

        val steps = mutableListOf<AgentToolExecutionRecord>()
        val previews = linkedSetOf<String>()
        var latestPlan: PendingActionPlan? = null
        val seenCallKeys = mutableSetOf<String>()
        var finalText = ""
        var totalUsage = AgentProtocolCodec.TokenUsage()
        val reasoningParts = mutableListOf<String>()

        for (turn in 1..MAX_TURNS) {
            onProgress(if (turn == 1) "正在思考并分析相册需求…" else "正在汇总工具结果（第 $turn 轮）…")
            val reqObj = JsonObject().apply {
                add("systemInstruction", JsonObject().apply {
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", SYSTEM_PROMPT) })
                    })
                })
                add("contents", contents)
                add("tools", toolsJson)
            }
            val body = postJson(url, reqObj.toString(), mapOf("x-goog-api-key" to engine.apiKey))
            val out = AgentProtocolCodec.parseGeminiResponse(body)
            totalUsage += out.usage
            if (out.reasoningText.isNotBlank()) reasoningParts.add(out.reasoningText)
            if (out.toolCalls.isEmpty()) {
                finalText = out.assistantText
                break
            }
            val modelParts = out.rawAssistantPartsJson?.let {
                runCatching { JsonParser().parse(it).asJsonArray }.getOrNull()
            } ?: JsonArray()
            contents.add(JsonObject().apply {
                addProperty("role", "model")
                add("parts", modelParts)
            })
            val respParts = JsonArray()
            var executedAny = false
            for (tc in out.toolCalls) {
                val dedupKey = "${tc.name}:${tc.argumentsJson.trim()}"
                val resJson = if (dedupKey in seenCallKeys) {
                    """{"ok":true,"note":"该工具已执行，请直接总结回复。"}"""
                } else {
                    seenCallKeys.add(dedupKey)
                    executedAny = true
                    onProgress("正在调用工具：${toolDisplayName(tc.name)}…")
                    val res = toolRegistry.invokeTool(tc)
                    steps.add(res.record)
                    previews.addAll(res.record.previewImagePaths)
                    if (res.pendingPlan != null) latestPlan = res.pendingPlan
                    res.llmResultJson
                }
                val respObj = runCatching { JsonParser().parse(resJson).asJsonObject }.getOrElse {
                    JsonObject().apply { addProperty("result", resJson) }
                }
                respParts.add(JsonObject().apply {
                    add("functionResponse", JsonObject().apply {
                        addProperty("name", tc.name)
                        add("response", respObj)
                    })
                })
            }
            contents.add(JsonObject().apply {
                addProperty("role", "user")
                add("parts", respParts)
            })
            if (!executedAny) {
                finalText = out.assistantText
                break
            }
        }
        return finalizeTurn(
            rawText = finalText,
            steps = steps,
            previews = previews.toList(),
            plan = latestPlan,
            engineLabel = engine.label,
            reasoningText = reasoningParts.joinToString("\n\n").ifBlank { null },
            usage = totalUsage,
            durationMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1L)
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun runAnthropicLoop(
        engine: AgentEngineOption,
        userMessage: String,
        history: List<AgentChatMessage>,
        startedAtMs: Long,
        onProgress: (String) -> Unit
    ): AgentTurnResult {
        val base = engine.baseUrl.trimEnd('/')
        val url = if (base.endsWith("/messages")) base else "$base/v1/messages"
        val toolsJson = AgentProtocolCodec.buildAnthropicTools(AlbumToolRegistry.ALL_TOOLS)
        val messages = JsonArray().apply {
            history.takeLast(6).forEach { msg ->
                add(JsonObject().apply {
                    addProperty("role", if (msg.isUser) "user" else "assistant")
                    addProperty("content", msg.text.take(600))
                })
            }
            add(JsonObject().apply {
                addProperty("role", "user")
                addProperty("content", userMessage)
            })
        }

        val steps = mutableListOf<AgentToolExecutionRecord>()
        val previews = linkedSetOf<String>()
        var latestPlan: PendingActionPlan? = null
        val seenCallKeys = mutableSetOf<String>()
        var finalText = ""
        var totalUsage = AgentProtocolCodec.TokenUsage()
        val reasoningParts = mutableListOf<String>()

        for (turn in 1..MAX_TURNS) {
            onProgress(if (turn == 1) "正在思考并分析相册需求…" else "正在汇总工具结果（第 $turn 轮）…")
            val reqObj = JsonObject().apply {
                addProperty("model", engine.modelName)
                addProperty("max_tokens", 1400)
                addProperty("system", SYSTEM_PROMPT)
                add("messages", messages)
                add("tools", toolsJson)
            }
            val body = postJson(
                url,
                reqObj.toString(),
                mapOf("x-api-key" to engine.apiKey, "anthropic-version" to "2023-06-01")
            )
            val out = AgentProtocolCodec.parseAnthropicResponse(body)
            totalUsage += out.usage
            if (out.reasoningText.isNotBlank()) reasoningParts.add(out.reasoningText)
            if (out.toolCalls.isEmpty()) {
                finalText = out.assistantText
                break
            }
            val assistantBlocks = out.rawAssistantPartsJson?.let {
                runCatching { JsonParser().parse(it).asJsonArray }.getOrNull()
            } ?: JsonArray()
            messages.add(JsonObject().apply {
                addProperty("role", "assistant")
                add("content", assistantBlocks)
            })
            val toolResults = JsonArray()
            var executedAny = false
            for (tc in out.toolCalls) {
                val dedupKey = "${tc.name}:${tc.argumentsJson.trim()}"
                val resJson = if (dedupKey in seenCallKeys) {
                    """{"ok":true,"note":"该工具已执行，请直接总结回复。"}"""
                } else {
                    seenCallKeys.add(dedupKey)
                    executedAny = true
                    onProgress("正在调用工具：${toolDisplayName(tc.name)}…")
                    val res = toolRegistry.invokeTool(tc)
                    steps.add(res.record)
                    previews.addAll(res.record.previewImagePaths)
                    if (res.pendingPlan != null) latestPlan = res.pendingPlan
                    res.llmResultJson
                }
                toolResults.add(JsonObject().apply {
                    addProperty("type", "tool_result")
                    addProperty("tool_use_id", tc.id)
                    addProperty("content", resJson)
                })
            }
            messages.add(JsonObject().apply {
                addProperty("role", "user")
                add("content", toolResults)
            })
            if (!executedAny) {
                finalText = out.assistantText
                break
            }
        }
        return finalizeTurn(
            rawText = finalText,
            steps = steps,
            previews = previews.toList(),
            plan = latestPlan,
            engineLabel = engine.label,
            reasoningText = reasoningParts.joinToString("\n\n").ifBlank { null },
            usage = totalUsage,
            durationMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1L)
        )
    }

    /**
     * 本地 MNN（如 Qwen3.5 / Gemma-4）纯离线 ReAct 工具调用循环（最多 3 轮，节省端侧算力）
     */
    private suspend fun runLocalMnnLoop(
        engine: AgentEngineOption,
        userMessage: String,
        history: List<AgentChatMessage>,
        startedAtMs: Long,
        onProgress: (String) -> Unit
    ): AgentTurnResult {
        val cfg = configRepository.loadConfig()
        val allowedNames = AlbumToolRegistry.ALL_TOOLS.map { it.name }.toSet()
        val toolCatalog = AlbumToolRegistry.ALL_TOOLS.joinToString("\n") { t ->
            val ps = t.params.joinToString(", ") { "${it.name}:${it.type}" }
            "- ${t.name}($ps): ${t.description.take(48)}"
        }
        val sys = """你是本地离线相册助手。需要查相册或生成计划时，仅输出一行 JSON：{"tool":"工具名","arguments":{...}}。若已有足够信息请直接用简洁中文回复用户。
可用工具：
$toolCatalog"""

        val scratch = StringBuilder()
        history.takeLast(2).forEach { msg ->
            scratch.append(if (msg.isUser) "用户：" else "助手：").append(msg.text.take(180)).append("\n")
        }
        scratch.append("用户：").append(userMessage).append("\n")

        val steps = mutableListOf<AgentToolExecutionRecord>()
        val previews = linkedSetOf<String>()
        var latestPlan: PendingActionPlan? = null
        val seenCallKeys = mutableSetOf<String>()
        var finalText = ""
        var totalUsage = AgentProtocolCodec.TokenUsage()
        val reasoningParts = mutableListOf<String>()

        for (turn in 1..3) {
            onProgress(if (turn == 1) "本地 MNN 推理中（离线）…" else "本地 MNN 汇总工具结果（第 $turn 轮）…")
            val promptSnapshot = scratch.toString()
            val raw = localMnnVlmService.completeTextPrompt(
                packageId = engine.mnnPackageId,
                systemPrompt = sys,
                userPrompt = promptSnapshot,
                backend = cfg.mnnBackend,
                maxNewTokens = 320
            ).getOrThrow()

            val inEst = AgentProtocolCodec.estimateTokens(sys) + AgentProtocolCodec.estimateTokens(promptSnapshot)
            val outEst = AgentProtocolCodec.estimateTokens(raw)
            totalUsage += AgentProtocolCodec.TokenUsage(inEst, outEst, inEst + outEst)

            val out = AgentProtocolCodec.parseLocalMnnToolOutput(raw, allowedNames)
            if (out.reasoningText.isNotBlank()) reasoningParts.add(out.reasoningText)
            if (out.toolCalls.isEmpty()) {
                finalText = out.assistantText
                break
            }
            val tc = out.toolCalls.first()
            val dedupKey = "${tc.name}:${tc.argumentsJson.trim()}"
            if (dedupKey in seenCallKeys) {
                finalText = out.assistantText
                break
            }
            seenCallKeys.add(dedupKey)
            onProgress("正在调用工具：${toolDisplayName(tc.name)}…")
            val res = toolRegistry.invokeTool(tc)
            steps.add(res.record)
            previews.addAll(res.record.previewImagePaths)
            if (res.pendingPlan != null) latestPlan = res.pendingPlan
            scratch.append("工具[${tc.name}]返回：").append(res.llmResultJson.take(900)).append("\n")
            scratch.append("请结合工具返回结果，用简洁中文回答用户（无需再重复调用）：\n")
        }
        return finalizeTurn(
            rawText = finalText,
            steps = steps,
            previews = previews.toList(),
            plan = latestPlan,
            engineLabel = engine.label,
            reasoningText = reasoningParts.joinToString("\n\n").ifBlank { null },
            usage = totalUsage,
            durationMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1L)
        )
    }

    private fun finalizeTurn(
        rawText: String,
        steps: List<AgentToolExecutionRecord>,
        previews: List<String>,
        plan: PendingActionPlan?,
        engineLabel: String,
        reasoningText: String? = null,
        usage: AgentProtocolCodec.TokenUsage = AgentProtocolCodec.TokenUsage(),
        durationMs: Long = 0L
    ): AgentTurnResult {
        val cleaned = rawText.trim().ifBlank {
            when {
                plan != null -> "已为你准备好「${plan.title}」，请核对下方预览摘要后点击「确认执行」。"
                steps.isNotEmpty() -> steps.joinToString("\n") { "• ${it.displayName}：${it.summary}" }
                else -> "已完成分析，但模型未返回文字说明，你可以换个说法再试一次。"
            }
        }
        val navActions = steps
            .flatMap { it.navigationActions }
            .distinctBy { "${it.actionType}|${it.targetPath}|${it.highlightImageName}|${it.searchQuery}" }
            .take(8)
        return AgentTurnResult(
            replyText = cleaned,
            toolSteps = steps,
            previewImagePaths = previews.take(12),
            navigationActions = navActions,
            pendingPlan = plan,
            engineLabel = engineLabel,
            reasoningText = reasoningText?.takeIf { it.isNotBlank() },
            promptTokens = usage.promptTokens,
            completionTokens = usage.completionTokens,
            totalTokens = usage.effectiveTotal,
            durationMs = durationMs
        )
    }

    private suspend fun postJson(url: String, jsonBody: String, headers: Map<String, String>): String =
        suspendCancellableCoroutine { cont ->
            val builder = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .post(jsonBody.toRequestBody("application/json".toMediaType()))
            headers.forEach { (k, v) -> builder.addHeader(k, v) }
            val call = client.newCall(builder.build())
            cont.invokeOnCancellation {
                runCatching { call.cancel() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val text = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            Log.e(TAG, "Agent HTTP ${resp.code}: ${text.take(300)}")
                            if (cont.isActive) {
                                cont.resumeWithException(
                                    IllegalStateException("API 请求失败 (${resp.code})：${text.take(180)}")
                                )
                            }
                            return
                        }
                        if (cont.isActive) {
                            cont.resume(text)
                        }
                    }
                }
            })
        }
}
