package com.example.albumassistant.data.model

import java.util.UUID

/**
 * API 配置组
 * 每组包含一个 AI 服务的完整配置
 */
data class ApiProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",              // 显示名称，如 "Gemini Flash"
    val provider: String = "openai", // "openai" | "openai_responses" | "gemini" | "anthropic" | "openai_decisions" | "gemini_decisions" | "typesafe_jev"
    val baseUrl: String = "",      // Endpoint Base URL
    val apiKey: String = "",
    val modelName: String = ""
) {
    /** Gson 可能将 non-null 字段反序列化为 null，安全访问 */
    val safeName: String get() = name ?: "未命名"
    val safeProvider: String get() = provider ?: PROVIDER_OPENAI
    val safeBaseUrl: String get() = baseUrl ?: ""
    val safeApiKey: String get() = apiKey ?: ""
    val safeModelName: String get() = modelName ?: ""

    companion object {
        const val PROVIDER_OPENAI = "openai"
        const val PROVIDER_OPENAI_RESPONSES = "openai_responses"
        const val PROVIDER_OPENAI_DECISIONS = "openai_decisions"
        const val PROVIDER_GEMINI = "gemini"
        const val PROVIDER_ANTHROPIC = "anthropic"
        const val PROVIDER_GEMINI_DECISIONS = "gemini_decisions"
        const val PROVIDER_TYPESAFE_JEV = "typesafe_jev"
        const val PROVIDER_LOCAL_ONNX = "local_onnx"
        const val PROVIDER_LOCAL_MNN = "local_mnn"

        const val AI_RUN_MODE_LLM = "llm"
        const val AI_RUN_MODE_DECISION = "decision"
        const val AI_RUN_MODE_TWO_STAGE = "two_stage"
        const val AI_RUN_MODE_LOCAL_ONNX = "local_onnx"

        const val LOCAL_ENGINE_ONNX = "onnx"
        const val LOCAL_ENGINE_MNN = "mnn"
        const val LOCAL_ENGINE_ONNX_THEN_MNN = "onnx_then_mnn"

        val GENERATIVE_PROVIDERS = listOf(
            PROVIDER_OPENAI,
            PROVIDER_OPENAI_RESPONSES,
            PROVIDER_GEMINI,
            PROVIDER_ANTHROPIC
        )

        val CLOUD_DECISION_PROVIDERS = listOf(
            PROVIDER_GEMINI_DECISIONS,
            PROVIDER_TYPESAFE_JEV,
            PROVIDER_OPENAI_DECISIONS
        )

        val DECISION_PROVIDERS = listOf(
            PROVIDER_TYPESAFE_JEV,
            PROVIDER_GEMINI_DECISIONS,
            PROVIDER_OPENAI_DECISIONS,
            PROVIDER_LOCAL_ONNX
        )

        val ALL_PROVIDERS = listOf(
            PROVIDER_OPENAI,
            PROVIDER_OPENAI_RESPONSES,
            PROVIDER_GEMINI,
            PROVIDER_ANTHROPIC,
            PROVIDER_TYPESAFE_JEV,
            PROVIDER_GEMINI_DECISIONS,
            PROVIDER_OPENAI_DECISIONS,
            PROVIDER_LOCAL_ONNX,
            PROVIDER_LOCAL_MNN
        )

        val DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com"
        val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
        val DEFAULT_ANTHROPIC_BASE_URL = "https://api.anthropic.com"
        val DEFAULT_JEV_BASE_URL = "https://api.typesafe.ai/v1"

        val DEFAULT_OPENAI_MODEL = "gpt-4o"
        val DEFAULT_OPENAI_RESPONSES_MODEL = "gpt-5.4-mini"
        val DEFAULT_OPENAI_DECISIONS_MODEL = "gpt-6-luna"
        val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
        val DEFAULT_ANTHROPIC_MODEL = "claude-sonnet-4-5"
        val DEFAULT_GEMINI_DECISIONS_MODEL = "gemini-decision-2"
        val GEMINI_DECISIONS_PRESET_MODELS = listOf("gemini-decision-2", "gemini-decision-1")
        val DEFAULT_JEV_MODEL = "jev-latest"

        fun isDecisionProvider(provider: String?): Boolean {
            return provider == PROVIDER_GEMINI_DECISIONS ||
                provider == PROVIDER_TYPESAFE_JEV ||
                provider == PROVIDER_OPENAI_DECISIONS
        }

        fun isGenerativeProvider(provider: String?): Boolean {
            return provider in GENERATIVE_PROVIDERS
        }

        fun isLocalOnnxProvider(provider: String?): Boolean {
            return provider == PROVIDER_LOCAL_ONNX
        }

        fun isLocalMnnProvider(provider: String?): Boolean {
            return provider == PROVIDER_LOCAL_MNN
        }

        fun isLocalOfflineProvider(provider: String?): Boolean {
            return provider == PROVIDER_LOCAL_ONNX || provider == PROVIDER_LOCAL_MNN
        }

        fun isLightweightNoDescriptionProvider(provider: String?): Boolean {
            return isDecisionProvider(provider) || isLocalOnnxProvider(provider)
        }

        /**
         * 智能识别决策类模型/端点：
         * 当用户在 OpenAI 协议下配置了 jev-latest、typesafe/jev-*、gemini-decision-1、gpt-6-luna-decisions
         * 或地址包含 /systemone / /decisions 时，自动推断其真实决策协议，避免误发到 /chat/completions 报错。
         */
        fun inferDecisionProviderOverride(
            provider: String?,
            modelName: String?,
            baseUrl: String?
        ): String? {
            if (isDecisionProvider(provider)) return null
            val p = provider?.trim()?.lowercase().orEmpty()
            if (p != PROVIDER_OPENAI && p != PROVIDER_OPENAI_RESPONSES && p != PROVIDER_GEMINI && p.isNotEmpty()) {
                return null
            }
            val m = modelName?.trim()?.lowercase().orEmpty()
            val u = baseUrl?.trim()?.lowercase().orEmpty()
            if (m.isEmpty() && !u.contains("/systemone") && !u.contains("/decisions")) return null

            // 明确的端点路径优先
            if (u.endsWith("/systemone") || u.contains("/systemone?")) return PROVIDER_TYPESAFE_JEV
            if (u.endsWith("/v1beta/decisions") || u.contains("/v1beta/decisions?")) return PROVIDER_GEMINI_DECISIONS
            if (u.endsWith("/decisions") || u.contains("/decisions?")) {
                return if (u.contains("googleapis.com")) PROVIDER_GEMINI_DECISIONS else PROVIDER_OPENAI_DECISIONS
            }

            // 模型名特征识别
            if (m == "jev" || m.startsWith("jev-") || m.contains("/jev") || m.contains("systemone")) {
                return PROVIDER_TYPESAFE_JEV
            }
            if (m.contains("gemini-decision")) {
                return PROVIDER_GEMINI_DECISIONS
            }
            if (m.contains("luna-decision") || m.endsWith("-decisions") || m.endsWith("/decisions")) {
                return PROVIDER_OPENAI_DECISIONS
            }
            return null
        }

        fun resolveEffectiveProvider(
            provider: String?,
            modelName: String?,
            baseUrl: String?
        ): String {
            return inferDecisionProviderOverride(provider, modelName, baseUrl)
                ?: provider?.ifBlank { PROVIDER_OPENAI }
                ?: PROVIDER_OPENAI
        }

        fun defaultBaseUrlFor(provider: String): String = when (provider) {
            PROVIDER_GEMINI, PROVIDER_GEMINI_DECISIONS -> DEFAULT_GEMINI_BASE_URL
            PROVIDER_ANTHROPIC -> DEFAULT_ANTHROPIC_BASE_URL
            PROVIDER_TYPESAFE_JEV -> DEFAULT_JEV_BASE_URL
            PROVIDER_LOCAL_ONNX -> "local://onnx"
            PROVIDER_LOCAL_MNN -> "local://mnn"
            else -> DEFAULT_OPENAI_BASE_URL
        }

        fun defaultModelFor(provider: String): String = when (provider) {
            PROVIDER_OPENAI_RESPONSES -> DEFAULT_OPENAI_RESPONSES_MODEL
            PROVIDER_OPENAI_DECISIONS -> DEFAULT_OPENAI_DECISIONS_MODEL
            PROVIDER_GEMINI -> DEFAULT_GEMINI_MODEL
            PROVIDER_ANTHROPIC -> DEFAULT_ANTHROPIC_MODEL
            PROVIDER_GEMINI_DECISIONS -> DEFAULT_GEMINI_DECISIONS_MODEL
            PROVIDER_TYPESAFE_JEV -> DEFAULT_JEV_MODEL
            PROVIDER_LOCAL_ONNX -> "local-onnx"
            PROVIDER_LOCAL_MNN -> "local-mnn"
            else -> DEFAULT_OPENAI_MODEL
        }

        fun displayNameFor(provider: String): String = when (provider) {
            PROVIDER_OPENAI -> "OpenAI Chat Completions"
            PROVIDER_OPENAI_RESPONSES -> "OpenAI Responses API"
            PROVIDER_OPENAI_DECISIONS -> "OpenAI Decisions API"
            PROVIDER_GEMINI -> "Google Gemini Native"
            PROVIDER_ANTHROPIC -> "Anthropic Claude Messages"
            PROVIDER_GEMINI_DECISIONS -> "Google Gemini Decisions API"
            PROVIDER_TYPESAFE_JEV -> "TypeSafe Jev (System One)"
            PROVIDER_LOCAL_ONNX -> "本地 ONNX 离线模型"
            PROVIDER_LOCAL_MNN -> "本地 MNN 视觉大模型"
            else -> provider
        }

        fun shortBadgeFor(provider: String): String = when (provider) {
            PROVIDER_OPENAI -> "OpenAI Chat"
            PROVIDER_OPENAI_RESPONSES -> "Responses"
            PROVIDER_OPENAI_DECISIONS -> "OAI Decisions"
            PROVIDER_GEMINI -> "Gemini"
            PROVIDER_ANTHROPIC -> "Claude"
            PROVIDER_GEMINI_DECISIONS -> "Gemini Decisions"
            PROVIDER_TYPESAFE_JEV -> "TypeSafe Jev"
            PROVIDER_LOCAL_ONNX -> "本地 ONNX"
            PROVIDER_LOCAL_MNN -> "本地 MNN"
            else -> provider
        }

        fun subtitleFor(provider: String): String = when (provider) {
            PROVIDER_OPENAI -> "/v1/chat/completions · Structured Outputs（兼容 GPT / DeepSeek / Qwen / OpenRouter）"
            PROVIDER_OPENAI_RESPONSES -> "/v1/responses · 2026 新一代多模态结构化输出协议"
            PROVIDER_OPENAI_DECISIONS -> "/v1/decisions · 零输出决策协议（gpt-6-luna 及支持 Decisions 的网关）"
            PROVIDER_GEMINI -> "/v1beta/generateContent · 原生 response_schema 强约束多模态协议"
            PROVIDER_ANTHROPIC -> "/v1/messages · 原生 Tool Schema 结构化协议（Claude 系列）"
            PROVIDER_GEMINI_DECISIONS -> "/v1beta/decisions · 0 输出 Token 校准决策（gemini-decision-2 / decision-1，支持智能选片与自定义筛图）"
            PROVIDER_TYPESAFE_JEV -> "/v1/systemone · System One 决策协议（jev-latest，支持官服与中转网关）"
            PROVIDER_LOCAL_ONNX -> "使用本地 ONNX Runtime 模型离线推理（支持 WD14 / Camie v2 / PixAI 模型包）"
            PROVIDER_LOCAL_MNN -> "使用阿里 MNN 引擎运行本地视觉大模型（Qwen3.5-0.8B/2B/4B · Qwen3-VL · LFM2-VL）"
            else -> ""
        }

        /**
         * 创建默认的 OpenAI 兼容配置
         */
        fun createOpenAI(name: String = "OpenAI", baseUrl: String = DEFAULT_OPENAI_BASE_URL): ApiProfile {
            return ApiProfile(
                name = name,
                provider = PROVIDER_OPENAI,
                baseUrl = baseUrl,
                modelName = DEFAULT_OPENAI_MODEL
            )
        }
        
        /**
         * 创建默认的 Gemini 配置
         */
        fun createGemini(name: String = "Gemini"): ApiProfile {
            return ApiProfile(
                name = name,
                provider = PROVIDER_GEMINI,
                baseUrl = DEFAULT_GEMINI_BASE_URL,
                modelName = DEFAULT_GEMINI_MODEL
            )
        }

        fun createForProvider(provider: String, customName: String = ""): ApiProfile {
            val defaultName = when (provider) {
                PROVIDER_OPENAI_RESPONSES -> "OpenAI Responses"
                PROVIDER_OPENAI_DECISIONS -> "OpenAI Decisions"
                PROVIDER_GEMINI -> "Gemini"
                PROVIDER_ANTHROPIC -> "Claude"
                PROVIDER_GEMINI_DECISIONS -> "Gemini Decisions"
                PROVIDER_TYPESAFE_JEV -> "TypeSafe Jev"
                PROVIDER_LOCAL_ONNX -> "本地 ONNX"
                else -> "OpenAI"
            }
            return ApiProfile(
                name = customName.ifBlank { defaultName },
                provider = provider,
                baseUrl = defaultBaseUrlFor(provider),
                modelName = defaultModelFor(provider)
            )
        }
    }
}
