package com.example.albumassistant.data.service

import android.content.Context
import android.util.Log
import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * 本地防上云预筛命中后处置方式（v3.1.0 统一收口隐私相册，彻底移除外部双相册割裂）：
 * - [PRIVACY_VAULT]：统一移入应用沙箱「隐私相册」（内部按「隐私图片 / 重要文件 / 手动隐藏」分 Tab 管理，带判定依据与一键误判撤回豁免）
 * - [SKIP_ONLY]：不移动原文件，仅在本地落库阻断标记并严格阻止上传至在线云端模型
 */
enum class CloudGuardAction(val key: String) {
    PRIVACY_VAULT("vault"),
    SKIP_ONLY("skip");

    companion object {
        fun fromKey(raw: String?): CloudGuardAction = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "skip" -> SKIP_ONLY
            // 兼容旧版 "album"：v3.1.0 统一平滑迁移至「隐私相册」
            "vault", "album", null, "" -> PRIVACY_VAULT
            else -> PRIVACY_VAULT
        }
    }
}

enum class CloudGuardTriggerType(val key: String) {
    NONE("none"),
    IMPORTANT_DOC("important_doc"),
    PRIVACY_NSFW("privacy_nsfw"),
    BOTH("both")
}

/**
 * 边缘疑似图片（刚过阈值、置信度处于中间地带）的处理策略：
 * - [DIRECT_VAULT_WITH_UNDO]：直接移入隐私相册并附带完整判定依据，支持事后一键误判撤回并永久豁免；
 * - [MNN_SECOND_CHECK]：优先调用本机已安装的 MNN 视觉大模型进行本地二次读图确认（识别真实证件/隐私 vs 日常截图），确认后再移入。
 */
enum class CloudGuardEdgePolicy(val key: String) {
    DIRECT_VAULT_WITH_UNDO("direct_vault"),
    MNN_SECOND_CHECK("mnn_verify");

    companion object {
        fun fromKey(raw: String?): CloudGuardEdgePolicy =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: DIRECT_VAULT_WITH_UNDO
    }
}

enum class CloudGuardScanScope(val key: String, val displayLabel: String) {
    UNSCREENED_ONLY("unscreened", "仅未筛新图（推荐）"),
    RECENT_30_DAYS("recent_30d", "最近 30 天"),
    ALL_LOCAL("all", "全机重扫（含已过筛）")
}

/**
 * 统一「上云前本地预筛与拦截」持久化配置（全字段 Gson 容错）。
 * 引擎标识约定：
 * - `"auto"`：自动优选最佳已装本地模型
 * - `"onnx:<pkgId>"` 或直接 `<pkgId>`：显式指定某个已装 ONNX 模型包
 * - `"mnn:<pkgId>"`：显式指定某个已装 MNN 端侧视觉大模型
 * - `"rules_only"`：仅按文件名关键词与已有标签判定（零推理耗时）
 * - `"disabled"`：关闭该路检测
 */
data class LocalCloudGuardConfig(
    @SerializedName("enabled") val enabled: Boolean = false,
    @SerializedName("detectImportantDocs") val detectImportantDocs: Boolean = true,
    @SerializedName("detectPrivacyNsfw") val detectPrivacyNsfw: Boolean = true,
    @SerializedName("importantDocAction") val importantDocAction: String = CloudGuardAction.PRIVACY_VAULT.key,
    @SerializedName("privacyNsfwAction") val privacyNsfwAction: String = CloudGuardAction.PRIVACY_VAULT.key,
    @SerializedName("docSensitivity") val docSensitivity: Float = 0.28f,
    @SerializedName("docMinMargin") val docMinMargin: Float = -0.06f,
    @SerializedName("nsfwThreshold") val nsfwThreshold: Float = 0.65f,
    @SerializedName("customDocKeywords") val customDocKeywords: List<String> = emptyList(),
    @SerializedName("preferredDocPkgId") val preferredDocPkgId: String? = ENGINE_AUTO,
    @SerializedName("preferredNsfwPkgId") val preferredNsfwPkgId: String? = ENGINE_AUTO,
    @SerializedName("enabledDocCategories") val enabledDocCategories: List<String> = Siglip2ZeroShotEngine.DEFAULT_ENABLED_DOC_CATEGORIES.toList(),
    @SerializedName("enableFilenameRules") val enableFilenameRules: Boolean = true,
    @SerializedName("edgePolicy") val edgePolicy: String = CloudGuardEdgePolicy.DIRECT_VAULT_WITH_UNDO.key,
    @SerializedName("mnnEdgeVerifyPkgId") val mnnEdgeVerifyPkgId: String? = null
) {
    companion object {
        const val ENGINE_AUTO = "auto"
        const val ENGINE_RULES_ONLY = "rules_only"
        const val ENGINE_DISABLED = "disabled"
        const val PREFIX_ONNX = "onnx:"
        const val PREFIX_MNN = "mnn:"
    }

    val safeDocAction: CloudGuardAction get() = CloudGuardAction.fromKey(importantDocAction)
    val safeNsfwAction: CloudGuardAction get() = CloudGuardAction.fromKey(privacyNsfwAction)
    val safeEdgePolicy: CloudGuardEdgePolicy get() = CloudGuardEdgePolicy.fromKey(edgePolicy)

    val safeDocEngineSpec: String
        get() = @Suppress("USELESS_ELVIS") (preferredDocPkgId as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: ENGINE_AUTO

    val safeNsfwEngineSpec: String
        get() = @Suppress("USELESS_ELVIS") (preferredNsfwPkgId as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: ENGINE_AUTO

    val safeCustomDocKeywords: List<String>
        get() = @Suppress("USELESS_ELVIS") ((customDocKeywords as List<String>?)?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty())

    val safeEnabledDocCategories: Set<String>
        get() {
            val raw = @Suppress("USELESS_ELVIS") (enabledDocCategories as List<String>?)
            return if (raw == null) {
                Siglip2ZeroShotEngine.DEFAULT_ENABLED_DOC_CATEGORIES
            } else {
                raw.map { it.trim() }.filter { it.isNotEmpty() }.toSet() + Siglip2ZeroShotEngine.DOC_CAT_CUSTOM
            }
        }

    fun sanitized(): LocalCloudGuardConfig = copy(
        importantDocAction = safeDocAction.key,
        privacyNsfwAction = safeNsfwAction.key,
        docSensitivity = docSensitivity.coerceIn(0.14f, 0.60f),
        docMinMargin = docMinMargin.coerceIn(-0.20f, 0.25f),
        nsfwThreshold = nsfwThreshold.coerceIn(0.25f, 0.95f),
        customDocKeywords = safeCustomDocKeywords,
        preferredDocPkgId = safeDocEngineSpec,
        preferredNsfwPkgId = safeNsfwEngineSpec,
        enabledDocCategories = safeEnabledDocCategories.toList(),
        edgePolicy = safeEdgePolicy.key,
        mnnEdgeVerifyPkgId = mnnEdgeVerifyPkgId?.trim()?.takeIf { it.isNotEmpty() }
    )

    /**
     * 计算当前规则的确定性指纹签名：
     * 只要引擎、阈值、子类或关键词未变，已经过筛放行的安全图可直接 0ms 命中安全缓存不再重复跑推理；
     * 一旦调严规则、更换引擎或新增关键词，签名变更后自动增量复筛。
     */
    fun computeRuleSignature(resolvedDocEngine: String, resolvedNsfwEngine: String): String {
        val canonical = buildString {
            append("v310|")
            append("d=").append(detectImportantDocs).append('|')
            append("n=").append(detectPrivacyNsfw).append('|')
            append("de=").append(resolvedDocEngine).append('|')
            append("ne=").append(resolvedNsfwEngine).append('|')
            append("dt=").append((docSensitivity * 1000).toInt()).append('|')
            append("dm=").append((docMinMargin * 1000).toInt()).append('|')
            append("nt=").append((nsfwThreshold * 1000).toInt()).append('|')
            append("fn=").append(enableFilenameRules).append('|')
            append("ep=").append(safeEdgePolicy.key).append('|')
            append("mv=").append(mnnEdgeVerifyPkgId.orEmpty()).append('|')
            append("cats=").append(safeEnabledDocCategories.sorted().joinToString(",")).append('|')
            append("kw=").append(safeCustomDocKeywords.sorted().joinToString(","))
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}

/**
 * 透明可解释判定依据（持久化写入隐私相册 VaultEntry 与拦截审计日志，彻底消除黑盒感）。
 */
data class GuardAuditEvidence(
    @SerializedName("docEngine") val docEngine: String = "",
    @SerializedName("nsfwEngine") val nsfwEngine: String = "",
    @SerializedName("triggerType") val triggerType: String = CloudGuardTriggerType.NONE.key,
    @SerializedName("triggerChannel") val triggerChannel: String = "",
    @SerializedName("docScore") val docScore: Float = 0f,
    @SerializedName("rawDocScore") val rawDocScore: Float = 0f,
    @SerializedName("docThreshold") val docThreshold: Float = 0.28f,
    @SerializedName("matchedDocScores") val matchedDocScores: Map<String, Float> = emptyMap(),
    @SerializedName("bestNonDocLabel") val bestNonDocLabel: String = "",
    @SerializedName("bestNonDocScore") val bestNonDocScore: Float = 0f,
    @SerializedName("marginSuppressed") val marginSuppressed: Boolean = false,
    @SerializedName("nsfwScore") val nsfwScore: Float = 0f,
    @SerializedName("nsfwThreshold") val nsfwThreshold: Float = 0.65f,
    @SerializedName("matchedLabels") val matchedLabels: List<String> = emptyList(),
    @SerializedName("mnnVerificationSummary") val mnnVerificationSummary: String? = null,
    @SerializedName("isEdgeCase") val isEdgeCase: Boolean = false,
    @SerializedName("decidedAtMs") val decidedAtMs: Long = System.currentTimeMillis(),
    @SerializedName("batchId") val batchId: String = ""
) {
    fun conciseSummary(): String = buildString {
        val parts = mutableListOf<String>()
        if (docScore > 0f && (triggerType == CloudGuardTriggerType.IMPORTANT_DOC.key || triggerType == CloudGuardTriggerType.BOTH.key)) {
            val topLabel = matchedLabels.firstOrNull() ?: "重要文件"
            parts.add("$topLabel ${(docScore * 100).toInt()}% (阈值 ${(docThreshold * 100).toInt()}%)")
            if (bestNonDocLabel.isNotBlank() && bestNonDocScore > 0f) {
                parts.add("对照 $bestNonDocLabel ${(bestNonDocScore * 100).toInt()}%")
            }
        }
        if (nsfwScore > 0f && (triggerType == CloudGuardTriggerType.PRIVACY_NSFW.key || triggerType == CloudGuardTriggerType.BOTH.key)) {
            parts.add("隐私 ${(nsfwScore * 100).toInt()}% (阈值 ${(nsfwThreshold * 100).toInt()}%)")
        }
        if (!mnnVerificationSummary.isNullOrBlank()) {
            parts.add("MNN复核:$mnnVerificationSummary")
        }
        val eng = listOf(docEngine, nsfwEngine).filter { it.isNotBlank() && it != "未启用" }.distinct().joinToString("+")
        if (eng.isNotBlank()) append("[$eng] ")
        append(parts.joinToString(" | ").ifBlank { triggerChannel.ifBlank { "本地规则拦截" } })
    }
}

data class CloudGuardVerdict(
    val triggerType: CloudGuardTriggerType,
    val action: CloudGuardAction,
    val matchedLabels: List<String>,
    val docScore: Float,
    val nsfwScore: Float,
    val reason: String,
    val isEdgeCase: Boolean = false,
    val triggerChannel: String = "",
    val evidence: GuardAuditEvidence = GuardAuditEvidence()
) {
    val shouldIntercept: Boolean get() = triggerType != CloudGuardTriggerType.NONE
}

data class GuardCandidatePreview(
    val path: String,
    val name: String,
    val size: Long,
    val modifiedMs: Long,
    val verdict: CloudGuardVerdict,
    val selectedByDefault: Boolean = true
)

data class GuardPreviewScanResult(
    val scannedCount: Int,
    val skippedCachedSafeCount: Int,
    val skippedExemptCount: Int,
    val candidates: List<GuardCandidatePreview>,
    val usedModelsSummary: String,
    val warningMessage: String? = null
)

data class GuardCommitSummary(
    val movedToVaultCount: Int,
    val markedExemptCount: Int,
    val skippedOnlyCount: Int,
    val failedCount: Int,
    val batchId: String
)

data class GuardAuditLogEntry(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("batchId") val batchId: String = "",
    @SerializedName("batchLabel") val batchLabel: String = "",
    @SerializedName("timestampMs") val timestampMs: Long = System.currentTimeMillis(),
    @SerializedName("originalPath") val originalPath: String = "",
    @SerializedName("fileName") val fileName: String = "",
    @SerializedName("vaultEntryId") val vaultEntryId: String? = null,
    @SerializedName("actionTaken") val actionTaken: String = CloudGuardAction.PRIVACY_VAULT.key,
    @SerializedName("triggerType") val triggerType: String = CloudGuardTriggerType.NONE.key,
    @SerializedName("evidence") val evidence: GuardAuditEvidence = GuardAuditEvidence(),
    @SerializedName("undone") val undone: Boolean = false
)

data class GuardDiagnosticResult(
    val path: String,
    val fileName: String,
    val verdict: CloudGuardVerdict,
    val isCurrentlyExempt: Boolean,
    val isCachedSafe: Boolean,
    val docEngineUsed: String,
    val nsfwEngineUsed: String,
    val docProbeScores: Map<String, Float>,
    val bestNonDocLabel: String,
    val bestNonDocScore: Float,
    val marginSuppressed: Boolean,
    val nsfwScore: Float,
    val elapsedMs: Long
)

data class CloudGuardBatchOutcome(
    val passedImages: List<Pair<String, ByteArray>>,
    val interceptedResults: List<ClassificationResult>,
    val interceptedDocCount: Int,
    val interceptedNsfwCount: Int,
    val movedToVaultCount: Int,
    val skippedFromSafeCacheCount: Int = 0,
    val skippedFromExemptCount: Int = 0,
    val batchId: String = ""
)

data class CloudGuardScanProgress(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val matchedDocs: Int = 0,
    val matchedNsfw: Int = 0,
    val cachedSafeSkips: Int = 0,
    val stageText: String = ""
)

data class CloudGuardScanSummary(
    val scannedCount: Int,
    val importantDocCount: Int,
    val privacyNsfwCount: Int,
    val movedToVaultCount: Int,
    val skippedOnlyCount: Int,
    val usedModelsSummary: String,
    val batchId: String = "",
    val warningMessage: String? = null
)

private data class SafeFingerprintEntry(
    @SerializedName("s") val size: Long,
    @SerializedName("m") val modifiedMs: Long,
    @SerializedName("r") val ruleSig: String,
    @SerializedName("t") val checkedAtMs: Long
)

/**
 * 统一「上云前本地预筛与防上云拦截」服务（v3.1.0）：
 * 1. 支持手动双路选引擎（ONNX / MNN 视觉大模型 / 仅规则 / 关闭）与可选「边缘疑似 MNN 二次复核」；
 * 2. 统一收口至「隐私相册」（内部分隐私图片 / 重要文件 / 手动隐藏 Tab），彻底取消外部独立相册分裂；
 * 3. 三态确定性缓存（VERIFIED_SAFE 安全指纹 / USER_EXEMPT 永久豁免 / GUARD_INTERCEPTED），
 *    手动过筛后开启自动绝不重复推理，误判撤回永久豁免绝不二次抓回；
 * 4. 全链路可解释判定证据（GuardAuditEvidence）+ 先扫后审预览队列 + 单图打分诊断 + 按批次一键撤销。
 */
@Singleton
class LocalCloudGuardService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val localFileService: LocalFileService,
    private val localOnnxService: LocalOnnxClassifierService,
    private val localMnnVlmService: LocalMnnVlmService,
    private val privacyVaultService: PrivacyVaultService
) {
    companion object {
        private const val TAG = "LocalCloudGuard"
        private const val PREFS_NAME = "local_cloud_guard_prefs"
        private const val KEY_CONFIG_JSON = "guard_config_json"
        private const val SAFE_CACHE_FILE = "guard_safe_cache.json"
        private const val AUDIT_LOG_FILE = "guard_audit_log.json"
        private const val MAX_SAFE_CACHE_ENTRIES = 25_000
        private const val MAX_AUDIT_LOG_ENTRIES = 200

        const val TAG_INTERCEPTED = "本地防上云拦截"
        const val TAG_IMPORTANT_DOC = "重要文件"
        const val TAG_PRIVACY_INTERCEPT = "隐私保护"

        private val gson = Gson()

        /** 高精度文件名兜底关键词（去除易在系统截图/缓存中误触发的泛词，仅保留明确证件/病历/机密关键词） */
        private val FILENAME_DOC_KEYWORDS = listOf(
            "身份证", "护照", "驾驶证", "行驶证", "户口本", "银行卡", "信用卡", "社保卡", "医保卡",
            "病历", "化验单", "体检报告", "处方单", "发票", "银行流水", "合同", "营业执照", "房产证",
            "助记词", "私钥", "个人证件", "证件照",
            "idcard", "id_card", "passport", "driver_license", "bankcard", "bank_card",
            "credit_card", "medical_report", "seed_phrase", "secret_key"
        )

        /** 已有 ONNX/DB 标签中明确属于重要敏感文件的词 */
        private val TAG_DOC_KEYWORDS = setOf(
            "证件卡片", "身份证件", "银行卡", "合同证书", "医疗单据", "财务流水", "密码密钥",
            "身份证", "护照", "驾驶证", "合同", "病历", "体检报告", "重要文件"
        )

        fun parseGuardEvidence(json: String?): GuardAuditEvidence? {
            if (json.isNullOrBlank()) return null
            return runCatching { gson.fromJson(json, GuardAuditEvidence::class.java) }.getOrNull()
        }

        /** 解析重要文件本地引擎选择（纯函数，便于 JVM 单测） */
        fun resolveSelectedDocEngine(
            spec: String?,
            onnxPackages: List<OnnxModelPackage>,
            mnnPackages: List<MnnVlmPackage>,
            activeAppOnnxId: String?
        ): ResolvedGuardEngine {
            val clean = spec?.trim().orEmpty().ifBlank { LocalCloudGuardConfig.ENGINE_AUTO }
            return when {
                clean.equals(LocalCloudGuardConfig.ENGINE_DISABLED, ignoreCase = true) ->
                    ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
                clean.equals(LocalCloudGuardConfig.ENGINE_RULES_ONLY, ignoreCase = true) ->
                    ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅文件名与规则")
                clean.startsWith(LocalCloudGuardConfig.PREFIX_MNN, ignoreCase = true) -> {
                    val id = clean.substringAfter(':')
                    val mnn = mnnPackages.firstOrNull { it.id == id } ?: mnnPackages.firstOrNull()
                    if (mnn != null) ResolvedGuardEngine(EngineKind.MNN, "mnn:${mnn.id}", "MNN:${mnn.name}", mnnPkg = mnn)
                    else ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅文件名与规则(MNN未安装)")
                }
                clean.startsWith(LocalCloudGuardConfig.PREFIX_ONNX, ignoreCase = true) -> {
                    val id = clean.substringAfter(':')
                    val onnx = onnxPackages.firstOrNull { it.id == id && !it.isNsfwFast }
                        ?: LocalOnnxClassifierService.resolveBestDocGuardPackage(onnxPackages, null, activeAppOnnxId)
                    if (onnx != null) ResolvedGuardEngine(EngineKind.ONNX, "onnx:${onnx.id}", onnx.name, onnxPkg = onnx)
                    else ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅文件名与规则")
                }
                clean.equals(LocalCloudGuardConfig.ENGINE_AUTO, ignoreCase = true) -> {
                    val bestOnnx = LocalOnnxClassifierService.resolveBestDocGuardPackage(onnxPackages, null, activeAppOnnxId)
                    if (bestOnnx != null) {
                        ResolvedGuardEngine(EngineKind.ONNX, "onnx:${bestOnnx.id}", bestOnnx.name, onnxPkg = bestOnnx)
                    } else {
                        ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅文件名与规则")
                    }
                }
                else -> {
                    // 兼容直接存储裸 packageId
                    val onnx = onnxPackages.firstOrNull { it.id == clean && !it.isNsfwFast }
                    val mnn = mnnPackages.firstOrNull { it.id == clean }
                    when {
                        onnx != null -> ResolvedGuardEngine(EngineKind.ONNX, "onnx:${onnx.id}", onnx.name, onnxPkg = onnx)
                        mnn != null -> ResolvedGuardEngine(EngineKind.MNN, "mnn:${mnn.id}", "MNN:${mnn.name}", mnnPkg = mnn)
                        else -> {
                            val fallback = LocalOnnxClassifierService.resolveBestDocGuardPackage(onnxPackages, null, activeAppOnnxId)
                            if (fallback != null) ResolvedGuardEngine(EngineKind.ONNX, "onnx:${fallback.id}", fallback.name, onnxPkg = fallback)
                            else ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅文件名与规则")
                        }
                    }
                }
            }
        }

        /** 解析隐私敏感本地引擎选择（纯函数，便于 JVM 单测） */
        fun resolveSelectedNsfwEngine(
            spec: String?,
            onnxPackages: List<OnnxModelPackage>,
            mnnPackages: List<MnnVlmPackage>,
            activeAppOnnxId: String?
        ): ResolvedGuardEngine {
            val clean = spec?.trim().orEmpty().ifBlank { LocalCloudGuardConfig.ENGINE_AUTO }
            return when {
                clean.equals(LocalCloudGuardConfig.ENGINE_DISABLED, ignoreCase = true) ->
                    ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
                clean.equals(LocalCloudGuardConfig.ENGINE_RULES_ONLY, ignoreCase = true) ->
                    ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅已有评分")
                clean.startsWith(LocalCloudGuardConfig.PREFIX_MNN, ignoreCase = true) -> {
                    val id = clean.substringAfter(':')
                    val mnn = mnnPackages.firstOrNull { it.id == id } ?: mnnPackages.firstOrNull()
                    if (mnn != null) ResolvedGuardEngine(EngineKind.MNN, "mnn:${mnn.id}", "MNN:${mnn.name}", mnnPkg = mnn)
                    else ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅已有评分(MNN未安装)")
                }
                clean.startsWith(LocalCloudGuardConfig.PREFIX_ONNX, ignoreCase = true) -> {
                    val id = clean.substringAfter(':')
                    val onnx = onnxPackages.firstOrNull { it.id == id }
                        ?: LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(onnxPackages, null, activeAppOnnxId)
                    if (onnx != null) ResolvedGuardEngine(EngineKind.ONNX, "onnx:${onnx.id}", onnx.name, onnxPkg = onnx)
                    else ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅已有评分")
                }
                clean.equals(LocalCloudGuardConfig.ENGINE_AUTO, ignoreCase = true) -> {
                    val best = LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(onnxPackages, null, activeAppOnnxId)
                    if (best != null) ResolvedGuardEngine(EngineKind.ONNX, "onnx:${best.id}", best.name, onnxPkg = best)
                    else ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅已有评分")
                }
                else -> {
                    val onnx = onnxPackages.firstOrNull { it.id == clean }
                    val mnn = mnnPackages.firstOrNull { it.id == clean }
                    when {
                        onnx != null -> ResolvedGuardEngine(EngineKind.ONNX, "onnx:${onnx.id}", onnx.name, onnxPkg = onnx)
                        mnn != null -> ResolvedGuardEngine(EngineKind.MNN, "mnn:${mnn.id}", "MNN:${mnn.name}", mnnPkg = mnn)
                        else -> {
                            val fallback = LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(onnxPackages, null, activeAppOnnxId)
                            if (fallback != null) ResolvedGuardEngine(EngineKind.ONNX, "onnx:${fallback.id}", fallback.name, onnxPkg = fallback)
                            else ResolvedGuardEngine(EngineKind.RULES_ONLY, "rules_only", "仅已有评分")
                        }
                    }
                }
            }
        }

        /**
         * 纯函数核心裁决器（v3.1.0，100% JVM 单元测试覆盖）：
         * - 严格隔离专职 NSFW 引擎与 SigLIP 2 粗略 NSFW 分数（`hasDedicatedNsfwEngine == true` 时不再被 SigLIP 2 覆写）；
         * - 输出完整 [GuardAuditEvidence] 与边缘区间标记 `isEdgeCase`（供 MNN 二次复核或审核高亮）。
         */
        fun evaluateGuardVerdict(
            config: LocalCloudGuardConfig,
            fileName: String,
            docProbe: Siglip2ZeroShotEngine.ImportantDocProbeResult?,
            nsfwScore: Float?,
            existingTags: List<String> = emptyList(),
            existingCategory: String? = null,
            hasDedicatedNsfwEngine: Boolean = false,
            docEngineName: String = "",
            nsfwEngineName: String = "",
            mnnDirectResult: LocalMnnVlmService.MnnGuardVerificationResult? = null,
            batchId: String = ""
        ): CloudGuardVerdict {
            val cfg = config.sanitized()
            val matchedLabels = linkedSetOf<String>()
            val channels = linkedSetOf<String>()

            // 1. 重要文件判定
            var docScore = docProbe?.maxDocScore ?: 0f
            val rawDocScore = docProbe?.rawMaxDocScore ?: docScore
            var hitDoc = false
            var docEdge = false

            if (cfg.detectImportantDocs && cfg.safeDocEngineSpec != LocalCloudGuardConfig.ENGINE_DISABLED) {
                if (mnnDirectResult != null && mnnDirectResult.error == null) {
                    if (mnnDirectResult.isImportantDoc) {
                        hitDoc = true
                        docScore = maxOf(docScore, 0.90f)
                        matchedLabels.add(mnnDirectResult.docType.ifBlank { "重要文件" })
                        channels.add("MNN视觉大模型")
                    }
                } else if (docProbe != null && !docProbe.marginSuppressed && docProbe.maxDocScore >= cfg.docSensitivity && docProbe.matchedLabels.isNotEmpty()) {
                    hitDoc = true
                    matchedLabels.addAll(docProbe.matchedLabels)
                    channels.add("ONNX零样本")
                    if (docProbe.maxDocScore < (cfg.docSensitivity + 0.18f)) {
                        docEdge = true
                    }
                }

                if (cfg.enableFilenameRules) {
                    val lowerName = fileName.lowercase(Locale.ROOT)
                    val allDocNameHints = FILENAME_DOC_KEYWORDS + cfg.safeCustomDocKeywords.map { it.lowercase(Locale.ROOT) }
                    val matchedNameKw = allDocNameHints.firstOrNull { it.length >= 2 && lowerName.contains(it) }
                    if (matchedNameKw != null) {
                        hitDoc = true
                        docScore = maxOf(docScore, 0.92f)
                        matchedLabels.add("文件名:$matchedNameKw")
                        channels.add("文件名规则")
                        docEdge = false
                    }
                }

                val tagHit = existingTags.firstOrNull { t ->
                    val clean = t.trim()
                    clean in TAG_DOC_KEYWORDS || cfg.safeCustomDocKeywords.any { it.equals(clean, ignoreCase = true) }
                }
                if (tagHit != null) {
                    hitDoc = true
                    docScore = maxOf(docScore, 0.85f)
                    matchedLabels.add(tagHit)
                    channels.add("已有标签")
                }
                if (!hitDoc && existingCategory?.trim() == TAG_IMPORTANT_DOC) {
                    hitDoc = true
                    docScore = maxOf(docScore, 0.85f)
                    matchedLabels.add(TAG_IMPORTANT_DOC)
                    channels.add("已有分类")
                }
            }

            // 2. 隐私 / NSFW 判定（修复串扰：启用了专职 NSFW 引擎时绝不再被 SigLIP 2 粗略 NSFW 分数覆写）
            val effNsfw = when {
                mnnDirectResult != null && mnnDirectResult.error == null && nsfwEngineName.startsWith("MNN:") ->
                    if (mnnDirectResult.isPrivacyNsfw) 0.92f else 0.02f
                hasDedicatedNsfwEngine -> (nsfwScore ?: 0f).coerceIn(0f, 1f)
                else -> maxOf(nsfwScore ?: 0f, docProbe?.nsfwScore ?: 0f).coerceIn(0f, 1f)
            }
            val hitNsfw = cfg.detectPrivacyNsfw &&
                cfg.safeNsfwEngineSpec != LocalCloudGuardConfig.ENGINE_DISABLED &&
                effNsfw >= cfg.nsfwThreshold
            val nsfwEdge = hitNsfw && effNsfw < (cfg.nsfwThreshold + 0.15f)
            if (hitNsfw) {
                matchedLabels.add("隐私敏感(${(effNsfw * 100).toInt()}%)")
                channels.add(if (nsfwEngineName.startsWith("MNN:")) "MNN视觉大模型" else "隐私引擎")
            }

            val trigger = when {
                hitDoc && hitNsfw -> CloudGuardTriggerType.BOTH
                hitNsfw -> CloudGuardTriggerType.PRIVACY_NSFW
                hitDoc -> CloudGuardTriggerType.IMPORTANT_DOC
                else -> CloudGuardTriggerType.NONE
            }

            val isEdge = when (trigger) {
                CloudGuardTriggerType.IMPORTANT_DOC -> docEdge
                CloudGuardTriggerType.PRIVACY_NSFW -> nsfwEdge
                CloudGuardTriggerType.BOTH -> docEdge && nsfwEdge
                CloudGuardTriggerType.NONE -> false
            }

            val evidence = GuardAuditEvidence(
                docEngine = docEngineName,
                nsfwEngine = nsfwEngineName,
                triggerType = trigger.key,
                triggerChannel = channels.joinToString(" + "),
                docScore = docScore,
                rawDocScore = rawDocScore,
                docThreshold = cfg.docSensitivity,
                matchedDocScores = docProbe?.docLabelScores.orEmpty(),
                bestNonDocLabel = docProbe?.bestNonDocLabel.orEmpty(),
                bestNonDocScore = docProbe?.bestNonDocScore ?: 0f,
                marginSuppressed = docProbe?.marginSuppressed == true,
                nsfwScore = effNsfw,
                nsfwThreshold = cfg.nsfwThreshold,
                matchedLabels = matchedLabels.toList(),
                mnnVerificationSummary = mnnDirectResult?.reason?.takeIf { it.isNotBlank() },
                isEdgeCase = isEdge,
                decidedAtMs = System.currentTimeMillis(),
                batchId = batchId
            )

            if (trigger == CloudGuardTriggerType.NONE) {
                return CloudGuardVerdict(
                    triggerType = CloudGuardTriggerType.NONE,
                    action = CloudGuardAction.SKIP_ONLY,
                    matchedLabels = emptyList(),
                    docScore = docScore,
                    nsfwScore = effNsfw,
                    reason = "",
                    isEdgeCase = false,
                    triggerChannel = "",
                    evidence = evidence
                )
            }

            val action = when (trigger) {
                CloudGuardTriggerType.PRIVACY_NSFW -> cfg.safeNsfwAction
                CloudGuardTriggerType.IMPORTANT_DOC -> cfg.safeDocAction
                CloudGuardTriggerType.BOTH ->
                    if (cfg.safeNsfwAction == CloudGuardAction.PRIVACY_VAULT || cfg.safeDocAction == CloudGuardAction.PRIVACY_VAULT) {
                        CloudGuardAction.PRIVACY_VAULT
                    } else {
                        CloudGuardAction.SKIP_ONLY
                    }
                CloudGuardTriggerType.NONE -> CloudGuardAction.SKIP_ONLY
            }

            val reason = evidence.conciseSummary()
            return CloudGuardVerdict(
                triggerType = trigger,
                action = action,
                matchedLabels = matchedLabels.toList(),
                docScore = docScore,
                nsfwScore = effNsfw,
                reason = reason,
                isEdgeCase = isEdge,
                triggerChannel = evidence.triggerChannel,
                evidence = evidence
            )
        }
    }

    enum class EngineKind { ONNX, MNN, RULES_ONLY, DISABLED }

    data class ResolvedGuardEngine(
        val kind: EngineKind,
        val key: String,
        val displayName: String,
        val onnxPkg: OnnxModelPackage? = null,
        val mnnPkg: MnnVlmPackage? = null
    )

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val storageDir by lazy {
        File(context.filesDir, "local_cloud_guard").apply { mkdirs() }
    }
    private val safeCacheFile by lazy { File(storageDir, SAFE_CACHE_FILE) }
    private val auditLogFile by lazy { File(storageDir, AUDIT_LOG_FILE) }
    private val cacheLock = Any()
    private val auditLock = Any()

    private val _configFlow = MutableStateFlow(loadConfigInternal())
    val configFlow: StateFlow<LocalCloudGuardConfig> = _configFlow.asStateFlow()

    private val _scanProgressFlow = MutableStateFlow(CloudGuardScanProgress())
    val scanProgressFlow: StateFlow<CloudGuardScanProgress> = _scanProgressFlow.asStateFlow()

    private val _auditLogsFlow = MutableStateFlow(loadAuditLogsInternal())
    val auditLogsFlow: StateFlow<List<GuardAuditLogEntry>> = _auditLogsFlow.asStateFlow()

    private val _safeCacheCountFlow = MutableStateFlow(loadSafeCacheMapLocked().size)
    val safeCacheCountFlow: StateFlow<Int> = _safeCacheCountFlow.asStateFlow()

    fun currentConfig(): LocalCloudGuardConfig = _configFlow.value

    private fun loadConfigInternal(): LocalCloudGuardConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null)
        if (raw.isNullOrBlank()) return LocalCloudGuardConfig()
        return runCatching {
            gson.fromJson(raw, LocalCloudGuardConfig::class.java)?.sanitized()
        }.getOrNull() ?: LocalCloudGuardConfig()
    }

    fun updateConfig(transform: (LocalCloudGuardConfig) -> LocalCloudGuardConfig): LocalCloudGuardConfig {
        val prev = _configFlow.value
        val next = transform(prev).sanitized()
        prefs.edit().putString(KEY_CONFIG_JSON, gson.toJson(next)).apply()
        _configFlow.value = next

        // 与隐私工作台单向/双向对齐 NSFW 阈值与专职 NSFW 引擎，消除两套配置打架
        if (kotlin.math.abs(prev.nsfwThreshold - next.nsfwThreshold) > 0.005f ||
            prev.safeNsfwEngineSpec != next.safeNsfwEngineSpec
        ) {
            val onnxId = when {
                next.safeNsfwEngineSpec.startsWith(LocalCloudGuardConfig.PREFIX_ONNX) ->
                    next.safeNsfwEngineSpec.substringAfter(':')
                next.safeNsfwEngineSpec == LocalCloudGuardConfig.ENGINE_AUTO -> null
                else -> null
            }
            runCatching {
                privacyVaultService.updateConfig(
                    nsfwThreshold = next.nsfwThreshold,
                    preferredScreenerPkgId = onnxId
                )
            }
        }
        return next
    }

    // ==================== 三态缓存与审计日志持久化 ====================

    private fun loadSafeCacheMapLocked(): LinkedHashMap<String, SafeFingerprintEntry> {
        if (!safeCacheFile.isFile) return LinkedHashMap()
        return runCatching {
            val type = object : TypeToken<Map<String, SafeFingerprintEntry>>() {}.type
            val map: Map<String, SafeFingerprintEntry>? = gson.fromJson(safeCacheFile.readText(Charsets.UTF_8), type)
            LinkedHashMap(map.orEmpty())
        }.getOrDefault(LinkedHashMap())
    }

    private fun saveSafeCacheMapLocked(map: LinkedHashMap<String, SafeFingerprintEntry>) {
        val trimmed = if (map.size > MAX_SAFE_CACHE_ENTRIES) {
            val sorted = map.entries.sortedBy { it.value.checkedAtMs }.takeLast(MAX_SAFE_CACHE_ENTRIES)
            LinkedHashMap<String, SafeFingerprintEntry>(sorted.size).apply {
                sorted.forEach { put(it.key, it.value) }
            }
        } else map
        runCatching {
            val tmp = File(storageDir, "$SAFE_CACHE_FILE.tmp")
            tmp.writeText(gson.toJson(trimmed), Charsets.UTF_8)
            if (!tmp.renameTo(safeCacheFile)) {
                tmp.copyTo(safeCacheFile, overwrite = true)
                tmp.delete()
            }
        }
        _safeCacheCountFlow.value = trimmed.size
    }

    fun isVerifiedSafe(path: String, size: Long, modifiedMs: Long, ruleSig: String): Boolean {
        if (path.isBlank() || size <= 0L) return false
        val norm = PrivacyVaultService.normalizeMatchPath(path)
        synchronized(cacheLock) {
            val entry = loadSafeCacheMapLocked()[norm] ?: return false
            return entry.size == size && entry.modifiedMs == modifiedMs && entry.ruleSig == ruleSig
        }
    }

    fun recordVerifiedSafeBatch(items: List<Triple<String, Long, Long>>, ruleSig: String) {
        if (items.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(cacheLock) {
            val map = loadSafeCacheMapLocked()
            var dirty = false
            for ((path, size, mod) in items) {
                if (path.isBlank() || size <= 0L) continue
                val norm = PrivacyVaultService.normalizeMatchPath(path)
                val prev = map[norm]
                if (prev == null || prev.size != size || prev.modifiedMs != mod || prev.ruleSig != ruleSig) {
                    map[norm] = SafeFingerprintEntry(size, mod, ruleSig, now)
                    dirty = true
                }
            }
            if (dirty) saveSafeCacheMapLocked(map)
        }
    }

    fun clearSafeCache() {
        synchronized(cacheLock) {
            saveSafeCacheMapLocked(LinkedHashMap())
        }
    }

    fun getSafeCacheCount(): Int = _safeCacheCountFlow.value

    fun getUserExemptCount(): Int = privacyVaultService.getRestoredExemptCount()

    fun clearAllUserExemptions() {
        privacyVaultService.clearAllRestoredExemptions()
    }

    private fun loadAuditLogsInternal(): List<GuardAuditLogEntry> {
        if (!auditLogFile.isFile) return emptyList()
        return runCatching {
            val type = object : TypeToken<List<GuardAuditLogEntry>>() {}.type
            val list: List<GuardAuditLogEntry>? = gson.fromJson(auditLogFile.readText(Charsets.UTF_8), type)
            list.orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun appendAuditLogs(entries: List<GuardAuditLogEntry>) {
        if (entries.isEmpty()) return
        synchronized(auditLock) {
            val existing = loadAuditLogsInternal()
            val merged = (entries + existing).take(MAX_AUDIT_LOG_ENTRIES)
            saveAuditLogsLocked(merged)
        }
    }

    private fun saveAuditLogsLocked(logs: List<GuardAuditLogEntry>) {
        runCatching {
            val tmp = File(storageDir, "$AUDIT_LOG_FILE.tmp")
            tmp.writeText(gson.toJson(logs), Charsets.UTF_8)
            if (!tmp.renameTo(auditLogFile)) {
                tmp.copyTo(auditLogFile, overwrite = true)
                tmp.delete()
            }
        }
        _auditLogsFlow.value = logs
    }

    // ==================== 核心推理管线（被自动门禁 / 预览审核 / 单图诊断共用） ====================

    private suspend fun evaluateBatchInternal(
        cfg: LocalCloudGuardConfig,
        images: List<Pair<String, ByteArray>>,
        fileMap: Map<String, FileInfo>,
        docEngine: ResolvedGuardEngine,
        nsfwEngine: ResolvedGuardEngine,
        mnnEdgePkg: MnnVlmPackage?,
        aiBackground: String,
        tagRules: OnnxTagRulesConfig,
        batchId: String
    ): Map<String, CloudGuardVerdict> {
        if (images.isEmpty()) return emptyMap()

        // 1. 重要文件路推理
        val docProbes: Map<String, Siglip2ZeroShotEngine.ImportantDocProbeResult> =
            if (cfg.detectImportantDocs && docEngine.kind == EngineKind.ONNX && docEngine.onnxPkg?.isSiglip2 == true) {
                localOnnxService.screenImportantDocsWithSiglip2(
                    packageId = docEngine.onnxPkg.id,
                    images = images,
                    docThreshold = cfg.docSensitivity,
                    customDocKeywords = cfg.safeCustomDocKeywords,
                    aiBackground = aiBackground,
                    tagRules = tagRules,
                    enabledDocCategories = cfg.safeEnabledDocCategories,
                    minNonDocMargin = cfg.docMinMargin
                )
            } else {
                emptyMap()
            }

        val fallbackDocTagsById = HashMap<String, Pair<String?, List<String>>>()
        if (cfg.detectImportantDocs && docEngine.kind == EngineKind.ONNX && docEngine.onnxPkg != null && !docEngine.onnxPkg.isSiglip2) {
            runCatching {
                localOnnxService.classifyImages(
                    packageId = docEngine.onnxPkg.id,
                    images = images,
                    aiBackground = aiBackground,
                    tagRules = tagRules
                ).forEach { pred ->
                    if (pred.result.error == null) {
                        fallbackDocTagsById[pred.result.id] = pred.result.category to pred.result.tags
                    }
                }
            }
        }

        // 2. 隐私敏感路推理
        val nsfwScoresById = HashMap<String, Float>()
        val hasDedicatedNsfwEngine = cfg.detectPrivacyNsfw && nsfwEngine.kind == EngineKind.ONNX && nsfwEngine.onnxPkg != null &&
            (nsfwEngine.onnxPkg.id != docEngine.onnxPkg?.id || !nsfwEngine.onnxPkg.isSiglip2)
        if (cfg.detectPrivacyNsfw && nsfwEngine.kind == EngineKind.ONNX && nsfwEngine.onnxPkg != null) {
            if (nsfwEngine.onnxPkg.id == docEngine.onnxPkg?.id && docProbes.isNotEmpty()) {
                docProbes.forEach { (id, probe) -> nsfwScoresById[id] = probe.nsfwScore }
            } else {
                runCatching {
                    localOnnxService.classifyImages(
                        packageId = nsfwEngine.onnxPkg.id,
                        images = images,
                        aiBackground = aiBackground,
                        tagRules = tagRules
                    ).forEach { pred ->
                        pred.result.nsfw?.let { nsfwScoresById[pred.result.id] = it }
                    }
                }
            }
        }

        // 3. 若用户显式选择 MNN 作为某路主引擎，逐张跑 MNN
        val mnnDirectById = HashMap<String, LocalMnnVlmService.MnnGuardVerificationResult>()
        val primaryMnnPkg = when {
            cfg.detectImportantDocs && docEngine.kind == EngineKind.MNN -> docEngine.mnnPkg
            cfg.detectPrivacyNsfw && nsfwEngine.kind == EngineKind.MNN -> nsfwEngine.mnnPkg
            else -> null
        }
        if (primaryMnnPkg != null) {
            for ((id, bytes) in images) {
                coroutineContext.ensureActive()
                mnnDirectById[id] = localMnnVlmService.verifyCloudGuardImage(
                    packageId = primaryMnnPkg.id,
                    imageBytes = bytes,
                    detectDocs = cfg.detectImportantDocs && docEngine.kind == EngineKind.MNN,
                    detectNsfw = cfg.detectPrivacyNsfw && nsfwEngine.kind == EngineKind.MNN,
                    customDocKeywords = cfg.safeCustomDocKeywords,
                    aiBackground = aiBackground
                )
            }
        }

        val verdicts = LinkedHashMap<String, CloudGuardVerdict>(images.size)
        for ((id, bytes) in images) {
            coroutineContext.ensureActive()
            val file = fileMap[id]
            val existingRow = file?.path?.let { runCatching { database.imageResultDao().getResultByPath(it) }.getOrNull() }
            val fallbackTags = fallbackDocTagsById[id]?.second.orEmpty()
            val dbTags = existingRow?.tagsJson?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { gson.fromJson(raw, Array<String>::class.java)?.filterNotNull().orEmpty() }.getOrDefault(emptyList())
            }.orEmpty()
            val mergedTags = (fallbackTags + dbTags).distinct()
            val combinedNsfw = when {
                hasDedicatedNsfwEngine -> nsfwScoresById[id] ?: existingRow?.nsfw
                else -> maxOf(nsfwScoresById[id] ?: 0f, existingRow?.nsfw ?: 0f).takeIf { it > 0f }
            }

            var verdict = evaluateGuardVerdict(
                config = cfg,
                fileName = file?.name.orEmpty(),
                docProbe = docProbes[id],
                nsfwScore = combinedNsfw,
                existingTags = mergedTags,
                existingCategory = fallbackDocTagsById[id]?.first ?: existingRow?.category,
                hasDedicatedNsfwEngine = hasDedicatedNsfwEngine,
                docEngineName = docEngine.displayName,
                nsfwEngineName = nsfwEngine.displayName,
                mnnDirectResult = mnnDirectById[id],
                batchId = batchId
            )

            // 4. 可选：边缘疑似图由本机 MNN 视觉大模型自动二次复核（用户自由选择）
            if (verdict.shouldIntercept &&
                verdict.isEdgeCase &&
                cfg.safeEdgePolicy == CloudGuardEdgePolicy.MNN_SECOND_CHECK &&
                mnnEdgePkg != null &&
                primaryMnnPkg == null
            ) {
                val mnnRes = localMnnVlmService.verifyCloudGuardImage(
                    packageId = mnnEdgePkg.id,
                    imageBytes = bytes,
                    detectDocs = verdict.triggerType == CloudGuardTriggerType.IMPORTANT_DOC || verdict.triggerType == CloudGuardTriggerType.BOTH,
                    detectNsfw = verdict.triggerType == CloudGuardTriggerType.PRIVACY_NSFW || verdict.triggerType == CloudGuardTriggerType.BOTH,
                    customDocKeywords = cfg.safeCustomDocKeywords,
                    aiBackground = aiBackground
                )
                if (mnnRes.error == null) {
                    val keepDoc = mnnRes.isImportantDoc && cfg.detectImportantDocs
                    val keepNsfw = mnnRes.isPrivacyNsfw && cfg.detectPrivacyNsfw
                    if (!keepDoc && !keepNsfw) {
                        // MNN 确认是日常误报 -> 放行！
                        val clearedEvidence = verdict.evidence.copy(
                            triggerType = CloudGuardTriggerType.NONE.key,
                            mnnVerificationSummary = "已排除误报(${mnnRes.reason.ifBlank { "常规图" }})"
                        )
                        verdict = verdict.copy(
                            triggerType = CloudGuardTriggerType.NONE,
                            action = CloudGuardAction.SKIP_ONLY,
                            matchedLabels = emptyList(),
                            reason = "",
                            evidence = clearedEvidence
                        )
                    } else {
                        val confirmedTrigger = when {
                            keepDoc && keepNsfw -> CloudGuardTriggerType.BOTH
                            keepNsfw -> CloudGuardTriggerType.PRIVACY_NSFW
                            else -> CloudGuardTriggerType.IMPORTANT_DOC
                        }
                        val note = "${mnnRes.modelName}确认:${mnnRes.reason.ifBlank { mnnRes.docType.ifBlank { "敏感" } }}"
                        val updatedEv = verdict.evidence.copy(
                            triggerType = confirmedTrigger.key,
                            mnnVerificationSummary = note,
                            isEdgeCase = false
                        )
                        verdict = verdict.copy(
                            triggerType = confirmedTrigger,
                            isEdgeCase = false,
                            reason = updatedEv.conciseSummary(),
                            evidence = updatedEv
                        )
                    }
                }
            }

            verdicts[id] = verdict
        }
        return verdicts
    }

    /**
     * 在线云端识别前本地拦截门禁：
     * - 自动命中 `USER_EXEMPT` 永久豁免与 `VERIFIED_SAFE` 安全指纹缓存（手动过筛后开启自动 0ms 直接放行不重复算！）；
     * - 命中项统一移入隐私相册（带分组桶 + 判定依据 JSON）或仅阻断不上云，并写入可撤销审计日志。
     */
    suspend fun screenAndIsolateBeforeCloud(
        images: List<Pair<String, ByteArray>>,
        fileMap: Map<String, FileInfo>,
        aiBackground: String = "white",
        activeAppOnnxId: String? = null,
        tagRules: OnnxTagRulesConfig = OnnxTagRulesConfig(),
        forceRun: Boolean = false,
        batchLabel: String = "云端识别前自动拦截"
    ): CloudGuardBatchOutcome = withContext(Dispatchers.IO) {
        val cfg = currentConfig()
        if (images.isEmpty() || (!forceRun && !cfg.enabled)) {
            return@withContext CloudGuardBatchOutcome(images, emptyList(), 0, 0, 0)
        }
        if (!cfg.detectImportantDocs && !cfg.detectPrivacyNsfw) {
            return@withContext CloudGuardBatchOutcome(images, emptyList(), 0, 0, 0)
        }

        val onnxPackages = localOnnxService.listPackages()
        val mnnPackages = localMnnVlmService.listPackages()
        val docEngine = if (cfg.detectImportantDocs) {
            resolveSelectedDocEngine(cfg.safeDocEngineSpec, onnxPackages, mnnPackages, activeAppOnnxId)
        } else ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
        val nsfwEngine = if (cfg.detectPrivacyNsfw) {
            resolveSelectedNsfwEngine(cfg.safeNsfwEngineSpec, onnxPackages, mnnPackages, activeAppOnnxId)
        } else ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
        val mnnEdgePkg = if (cfg.safeEdgePolicy == CloudGuardEdgePolicy.MNN_SECOND_CHECK) {
            mnnPackages.firstOrNull { it.id == cfg.mnnEdgeVerifyPkgId } ?: mnnPackages.firstOrNull()
        } else null

        val ruleSig = cfg.computeRuleSignature(docEngine.key, nsfwEngine.key)
        val batchId = "guard_${System.currentTimeMillis()}"

        val passed = ArrayList<Pair<String, ByteArray>>(images.size)
        val needEvaluate = ArrayList<Pair<String, ByteArray>>(images.size)
        var skippedExempt = 0
        var skippedSafeCache = 0

        for (pair in images) {
            val file = fileMap[pair.first]
            val path = file?.path
            if (!path.isNullOrBlank() && !path.startsWith("alist://")) {
                if (privacyVaultService.isExemptFromAutoGuard(path, file.size)) {
                    skippedExempt++
                    passed.add(pair)
                    continue
                }
                if (!forceRun && isVerifiedSafe(path, file.size, file.modified, ruleSig)) {
                    skippedSafeCache++
                    passed.add(pair)
                    continue
                }
            }
            needEvaluate.add(pair)
        }

        if (needEvaluate.isEmpty()) {
            return@withContext CloudGuardBatchOutcome(
                passedImages = passed,
                interceptedResults = emptyList(),
                interceptedDocCount = 0,
                interceptedNsfwCount = 0,
                movedToVaultCount = 0,
                skippedFromSafeCacheCount = skippedSafeCache,
                skippedFromExemptCount = skippedExempt,
                batchId = batchId
            )
        }

        val verdicts = evaluateBatchInternal(
            cfg = cfg,
            images = needEvaluate,
            fileMap = fileMap,
            docEngine = docEngine,
            nsfwEngine = nsfwEngine,
            mnnEdgePkg = mnnEdgePkg,
            aiBackground = aiBackground,
            tagRules = tagRules,
            batchId = batchId
        )

        val intercepted = ArrayList<ClassificationResult>()
        val newlySafe = ArrayList<Triple<String, Long, Long>>()
        val auditEntries = ArrayList<GuardAuditLogEntry>()
        var docCount = 0
        var nsfwCount = 0
        var vaultCount = 0

        for (pair in needEvaluate) {
            coroutineContext.ensureActive()
            val id = pair.first
            val file = fileMap[id]
            val verdict = verdicts[id]
            if (verdict == null || !verdict.shouldIntercept) {
                passed.add(pair)
                if (file != null && !file.path.startsWith("alist://") && file.size > 0L) {
                    newlySafe.add(Triple(file.path, file.size, file.modified))
                }
                continue
            }

            if (verdict.triggerType == CloudGuardTriggerType.IMPORTANT_DOC || verdict.triggerType == CloudGuardTriggerType.BOTH) {
                docCount++
            }
            if (verdict.triggerType == CloudGuardTriggerType.PRIVACY_NSFW || verdict.triggerType == CloudGuardTriggerType.BOTH) {
                nsfwCount++
            }

            val category = when (verdict.triggerType) {
                CloudGuardTriggerType.PRIVACY_NSFW -> TAG_PRIVACY_INTERCEPT
                else -> TAG_IMPORTANT_DOC
            }
            val tags = buildList {
                add(TAG_INTERCEPTED)
                if (verdict.triggerType == CloudGuardTriggerType.IMPORTANT_DOC || verdict.triggerType == CloudGuardTriggerType.BOTH) {
                    add(TAG_IMPORTANT_DOC)
                }
                if (verdict.triggerType == CloudGuardTriggerType.PRIVACY_NSFW || verdict.triggerType == CloudGuardTriggerType.BOTH) {
                    add(TAG_PRIVACY_INTERCEPT)
                }
                addAll(verdict.matchedLabels)
            }.distinct().take(8)

            val bucket = when (verdict.triggerType) {
                CloudGuardTriggerType.PRIVACY_NSFW -> VaultBucket.PRIVACY_NSFW
                CloudGuardTriggerType.IMPORTANT_DOC, CloudGuardTriggerType.BOTH -> VaultBucket.IMPORTANT_DOC
                CloudGuardTriggerType.NONE -> VaultBucket.MANUAL
            }
            val evidenceJson = gson.toJson(verdict.evidence)

            val isLocalFile = file != null && !file.path.startsWith("alist://") && File(file.path).isFile
            var vaultEntryId: String? = null
            val actionSuffix = if (isLocalFile && file != null) {
                when (verdict.action) {
                    CloudGuardAction.PRIVACY_VAULT -> {
                        // 必须传 isManualAction = false，严格尊重隐私空间永久移出豁免！
                        val qRes = privacyVaultService.quarantineImage(
                            sourcePath = file.path,
                            nsfwScore = verdict.nsfwScore,
                            isManualAction = false,
                            vaultBucket = bucket,
                            guardEvidenceJson = evidenceJson,
                            categoryOverride = category,
                            tagsOverride = tags,
                            descriptionOverride = verdict.reason
                        )
                        if (qRes.isSuccess) {
                            vaultCount++
                            vaultEntryId = qRes.getOrNull()?.id
                            "已移入隐私相册(${if (bucket == VaultBucket.IMPORTANT_DOC) "重要文件" else "隐私图片"})"
                        } else {
                            "移入隐私相册失败，已阻断上云"
                        }
                    }
                    CloudGuardAction.SKIP_ONLY -> "已保留原位并阻断上云"
                }
            } else {
                "云端路径已本地阻断，未上传至在线模型"
            }

            if (file != null) {
                auditEntries.add(
                    GuardAuditLogEntry(
                        batchId = batchId,
                        batchLabel = batchLabel,
                        originalPath = file.path,
                        fileName = file.name,
                        vaultEntryId = vaultEntryId,
                        actionTaken = verdict.action.key,
                        triggerType = verdict.triggerType.key,
                        evidence = verdict.evidence
                    )
                )
            }

            intercepted.add(
                ClassificationResult(
                    id = id,
                    category = category,
                    subcategory = if (bucket == VaultBucket.IMPORTANT_DOC) "重要文件" else "隐私图片",
                    tags = tags,
                    description = "${verdict.reason}（$actionSuffix）",
                    confidence = maxOf(verdict.docScore, verdict.nsfwScore).coerceIn(0.6f, 0.99f),
                    nsfw = verdict.nsfwScore
                )
            )
            Log.i(TAG, "本地防上云拦截: ${file?.name ?: id} -> ${verdict.triggerType} / ${verdict.reason}")
        }

        recordVerifiedSafeBatch(newlySafe, ruleSig)
        appendAuditLogs(auditEntries)

        CloudGuardBatchOutcome(
            passedImages = passed,
            interceptedResults = intercepted,
            interceptedDocCount = docCount,
            interceptedNsfwCount = nsfwCount,
            movedToVaultCount = vaultCount,
            skippedFromSafeCacheCount = skippedSafeCache,
            skippedFromExemptCount = skippedExempt,
            batchId = batchId
        )
    }

    /**
     * 先扫后审：只读本地扫描相册并返回带完整分值与引擎依据的候选审核列表（绝不悄悄移动日常图！）；
     * 通过检测的常规安全图自动写入 `VERIFIED_SAFE` 指纹缓存，之后开启自动门禁时 0ms 直接放行不重复算！
     */
    suspend fun previewLocalPhotosForReview(
        scope: CloudGuardScanScope = CloudGuardScanScope.UNSCREENED_ONLY,
        targetDirs: List<String> = emptyList(),
        activeAppOnnxId: String? = null,
        tagRules: OnnxTagRulesConfig = OnnxTagRulesConfig()
    ): GuardPreviewScanResult = withContext(Dispatchers.IO) {
        val cfg = currentConfig()
        val onnxPackages = localOnnxService.listPackages()
        val mnnPackages = localMnnVlmService.listPackages()
        val docEngine = if (cfg.detectImportantDocs) {
            resolveSelectedDocEngine(cfg.safeDocEngineSpec, onnxPackages, mnnPackages, activeAppOnnxId)
        } else ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
        val nsfwEngine = if (cfg.detectPrivacyNsfw) {
            resolveSelectedNsfwEngine(cfg.safeNsfwEngineSpec, onnxPackages, mnnPackages, activeAppOnnxId)
        } else ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
        val mnnEdgePkg = if (cfg.safeEdgePolicy == CloudGuardEdgePolicy.MNN_SECOND_CHECK) {
            mnnPackages.firstOrNull { it.id == cfg.mnnEdgeVerifyPkgId } ?: mnnPackages.firstOrNull()
        } else null

        val ruleSig = cfg.computeRuleSignature(docEngine.key, nsfwEngine.key)
        val usedModels = listOf(docEngine.displayName, nsfwEngine.displayName)
            .filter { it.isNotBlank() && it != "未启用" }.distinct()
        val usedSummary = usedModels.joinToString(" + ").ifBlank { "未启用检测引擎" }
        val batchId = "preview_${System.currentTimeMillis()}"

        _scanProgressFlow.value = CloudGuardScanProgress(isRunning = true, stageText = "正在检索待安检本机图片...")
        try {
            val lockedPaths = privacyVaultService.allVaultOriginalPaths()
            val allMedia = if (targetDirs.isEmpty()) {
                localFileService.queryAllMediaFlattened(scopePrefix = "", maxItems = 10_000, excludedPaths = lockedPaths)
            } else {
                targetDirs.flatMap { dir ->
                    localFileService.queryAllMediaFlattened(scopePrefix = dir, maxItems = 5_000, excludedPaths = lockedPaths)
                }.distinctBy { it.path }
            }

            val cutoffMs = System.currentTimeMillis() - 30L * 24L * 3600L * 1000L
            var skippedExempt = 0
            var skippedSafeCache = 0
            val toScan = ArrayList<FlatMediaEntry>()

            for (entry in allMedia) {
                if (entry.isVideo || !File(entry.path).isFile) continue
                if (scope == CloudGuardScanScope.RECENT_30_DAYS && entry.modifiedMs in 1L until cutoffMs) continue
                if (privacyVaultService.isExemptFromAutoGuard(entry.path, entry.size)) {
                    skippedExempt++
                    continue
                }
                if (scope != CloudGuardScanScope.ALL_LOCAL && isVerifiedSafe(entry.path, entry.size, entry.modifiedMs, ruleSig)) {
                    skippedSafeCache++
                    continue
                }
                toScan.add(entry)
            }

            if (toScan.isEmpty()) {
                return@withContext GuardPreviewScanResult(
                    scannedCount = 0,
                    skippedCachedSafeCount = skippedSafeCache,
                    skippedExemptCount = skippedExempt,
                    candidates = emptyList(),
                    usedModelsSummary = usedSummary,
                    warningMessage = if (skippedSafeCache > 0) "全部图片已通过当前规则安检（跳过已缓存安全图 $skippedSafeCache 张）" else "未找到待扫描的本机图片"
                )
            }

            val needsVisualPixels =
                docEngine.kind == EngineKind.ONNX || docEngine.kind == EngineKind.MNN ||
                nsfwEngine.kind == EngineKind.ONNX || nsfwEngine.kind == EngineKind.MNN
            val batchChunkSize = if (needsVisualPixels) 12 else 64

            val matchedCandidates = ArrayList<GuardCandidatePreview>()
            var processed = 0
            var docCount = 0
            var nsfwCount = 0

            for (batch in toScan.chunked(batchChunkSize)) {
                coroutineContext.ensureActive()
                _scanProgressFlow.value = CloudGuardScanProgress(
                    isRunning = true,
                    processed = processed,
                    total = toScan.size,
                    matchedDocs = docCount,
                    matchedNsfw = nsfwCount,
                    cachedSafeSkips = skippedSafeCache,
                    stageText = "本地安检预览中（$processed/${toScan.size}）..."
                )
                val pairs = ArrayList<Pair<String, ByteArray>>(batch.size)
                val fMap = HashMap<String, FileInfo>(batch.size)
                for (entry in batch) {
                    val bytes = if (!needsVisualPixels) {
                        ByteArray(0)
                    } else {
                        val f = File(entry.path)
                        runCatching {
                            localFileService.generateThumbnail(entry.path, 512)
                                ?: if (f.length() in 1L..(8L * 1024L * 1024L)) f.readBytes() else ByteArray(0)
                        }.getOrDefault(ByteArray(0))
                    }
                    pairs.add(entry.path to bytes)
                    fMap[entry.path] = FileInfo(entry.path, entry.name, entry.size, entry.modifiedMs, false)
                }

                if (pairs.isNotEmpty()) {
                    val verdicts = evaluateBatchInternal(
                        cfg = cfg,
                        images = pairs,
                        fileMap = fMap,
                        docEngine = docEngine,
                        nsfwEngine = nsfwEngine,
                        mnnEdgePkg = mnnEdgePkg,
                        aiBackground = "white",
                        tagRules = tagRules,
                        batchId = batchId
                    )
                    val batchSafe = ArrayList<Triple<String, Long, Long>>()
                    for (entry in batch) {
                        val v = verdicts[entry.path]
                        if (v != null && v.shouldIntercept) {
                            if (v.triggerType == CloudGuardTriggerType.IMPORTANT_DOC || v.triggerType == CloudGuardTriggerType.BOTH) docCount++
                            if (v.triggerType == CloudGuardTriggerType.PRIVACY_NSFW || v.triggerType == CloudGuardTriggerType.BOTH) nsfwCount++
                            matchedCandidates.add(
                                GuardCandidatePreview(
                                    path = entry.path,
                                    name = entry.name,
                                    size = entry.size,
                                    modifiedMs = entry.modifiedMs,
                                    verdict = v,
                                    selectedByDefault = !v.isEdgeCase
                                )
                            )
                        } else if (entry.size > 0L) {
                            batchSafe.add(Triple(entry.path, entry.size, entry.modifiedMs))
                        }
                    }
                    // 边扫边落盘安全缓存：哪怕中途取消，已扫过的安全图也不会白算
                    recordVerifiedSafeBatch(batchSafe, ruleSig)
                }
                processed += batch.size
            }

            // 按最高命中分降序排列，最确定的排前面方便快速勾审
            matchedCandidates.sortByDescending { maxOf(it.verdict.docScore, it.verdict.nsfwScore) }

            GuardPreviewScanResult(
                scannedCount = processed,
                skippedCachedSafeCount = skippedSafeCache,
                skippedExemptCount = skippedExempt,
                candidates = matchedCandidates,
                usedModelsSummary = usedSummary
            )
        } finally {
            _scanProgressFlow.value = CloudGuardScanProgress(isRunning = false)
        }
    }

    /**
     * 提交用户在审核队列中的勾选结果：
     * - [toProtect]：移入隐私相册（或按策略仅标记阻断），写入完整判定依据与可撤销审计日志；
     * - [toExempt]：用户认定为日常误判的图片，写入统一永久豁免白名单，以后无论手动还是自动都不再抓！
     */
    suspend fun commitReviewedCandidates(
        toProtect: List<GuardCandidatePreview>,
        toExempt: List<GuardCandidatePreview>,
        batchLabel: String = "本地安检确认移入"
    ): GuardCommitSummary = withContext(Dispatchers.IO) {
        val batchId = "review_${System.currentTimeMillis()}"
        var movedToVault = 0
        var skippedOnly = 0
        var failed = 0
        val auditEntries = ArrayList<GuardAuditLogEntry>()

        for (cand in toProtect) {
            coroutineContext.ensureActive()
            val v = cand.verdict
            val bucket = when (v.triggerType) {
                CloudGuardTriggerType.PRIVACY_NSFW -> VaultBucket.PRIVACY_NSFW
                CloudGuardTriggerType.IMPORTANT_DOC, CloudGuardTriggerType.BOTH -> VaultBucket.IMPORTANT_DOC
                CloudGuardTriggerType.NONE -> VaultBucket.MANUAL
            }
            val category = if (bucket == VaultBucket.IMPORTANT_DOC) TAG_IMPORTANT_DOC else TAG_PRIVACY_INTERCEPT
            val tags = (listOf(TAG_INTERCEPTED, category) + v.matchedLabels).distinct().take(8)
            val evidenceWithBatch = v.evidence.copy(batchId = batchId)
            val evidenceJson = gson.toJson(evidenceWithBatch)

            if (v.action == CloudGuardAction.PRIVACY_VAULT) {
                val res = privacyVaultService.quarantineImage(
                    sourcePath = cand.path,
                    nsfwScore = v.nsfwScore,
                    isManualAction = true,
                    vaultBucket = bucket,
                    guardEvidenceJson = evidenceJson,
                    categoryOverride = category,
                    tagsOverride = tags,
                    descriptionOverride = v.reason
                )
                if (res.isSuccess) {
                    movedToVault++
                    auditEntries.add(
                        GuardAuditLogEntry(
                            batchId = batchId,
                            batchLabel = batchLabel,
                            originalPath = cand.path,
                            fileName = cand.name,
                            vaultEntryId = res.getOrNull()?.id,
                            actionTaken = CloudGuardAction.PRIVACY_VAULT.key,
                            triggerType = v.triggerType.key,
                            evidence = evidenceWithBatch
                        )
                    )
                } else {
                    failed++
                }
            } else {
                skippedOnly++
                upsertLocalGuardRecord(
                    path = cand.path,
                    size = cand.size,
                    res = ClassificationResult(
                        id = cand.path,
                        category = category,
                        subcategory = "仅阻断不上云",
                        tags = tags,
                        description = v.reason,
                        confidence = maxOf(v.docScore, v.nsfwScore).coerceIn(0.6f, 0.99f),
                        nsfw = v.nsfwScore
                    )
                )
                auditEntries.add(
                    GuardAuditLogEntry(
                        batchId = batchId,
                        batchLabel = batchLabel,
                        originalPath = cand.path,
                        fileName = cand.name,
                        vaultEntryId = null,
                        actionTaken = CloudGuardAction.SKIP_ONLY.key,
                        triggerType = v.triggerType.key,
                        evidence = evidenceWithBatch
                    )
                )
            }
        }

        var exemptCount = 0
        for (cand in toExempt) {
            privacyVaultService.markUserExempt(cand.path, cand.size)
            exemptCount++
        }

        appendAuditLogs(auditEntries)
        GuardCommitSummary(
            movedToVaultCount = movedToVault,
            markedExemptCount = exemptCount,
            skippedOnlyCount = skippedOnly,
            failedCount = failed,
            batchId = batchId
        )
    }

    /**
     * 单图快速试跑诊断器：选任意 1 张图片打印当前双路引擎的原始探针分值、最高对照场景分、是否被 Margin 抑制及最终裁决。
     */
    suspend fun diagnoseSingleImage(
        path: String,
        activeAppOnnxId: String? = null,
        tagRules: OnnxTagRulesConfig = OnnxTagRulesConfig()
    ): GuardDiagnosticResult? = withContext(Dispatchers.IO) {
        val f = File(path)
        if (!f.isFile) return@withContext null
        val t0 = System.currentTimeMillis()
        val cfg = currentConfig()
        val onnxPackages = localOnnxService.listPackages()
        val mnnPackages = localMnnVlmService.listPackages()
        val docEngine = if (cfg.detectImportantDocs) {
            resolveSelectedDocEngine(cfg.safeDocEngineSpec, onnxPackages, mnnPackages, activeAppOnnxId)
        } else ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
        val nsfwEngine = if (cfg.detectPrivacyNsfw) {
            resolveSelectedNsfwEngine(cfg.safeNsfwEngineSpec, onnxPackages, mnnPackages, activeAppOnnxId)
        } else ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
        val mnnEdgePkg = if (cfg.safeEdgePolicy == CloudGuardEdgePolicy.MNN_SECOND_CHECK) {
            mnnPackages.firstOrNull { it.id == cfg.mnnEdgeVerifyPkgId } ?: mnnPackages.firstOrNull()
        } else null

        val bytes = runCatching {
            localFileService.generateThumbnail(path, 512) ?: f.readBytes()
        }.getOrNull() ?: return@withContext null

        return@withContext diagnoseImageBytes(
            displayName = f.name,
            bytes = bytes,
            path = path,
            fileSize = f.length(),
            modifiedMs = f.lastModified(),
            activeAppOnnxId = activeAppOnnxId,
            tagRules = tagRules
        )
    }

    /** 兼容系统选择器 content:// URI 的单图字节诊断入口 */
    suspend fun diagnoseImageBytes(
        displayName: String,
        bytes: ByteArray,
        path: String = "",
        fileSize: Long = bytes.size.toLong(),
        modifiedMs: Long = 0L,
        activeAppOnnxId: String? = null,
        tagRules: OnnxTagRulesConfig = OnnxTagRulesConfig()
    ): GuardDiagnosticResult? = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) return@withContext null
        val t0 = System.currentTimeMillis()
        val cfg = currentConfig()
        val onnxPackages = localOnnxService.listPackages()
        val mnnPackages = localMnnVlmService.listPackages()
        val docEngine = if (cfg.detectImportantDocs) {
            resolveSelectedDocEngine(cfg.safeDocEngineSpec, onnxPackages, mnnPackages, activeAppOnnxId)
        } else ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
        val nsfwEngine = if (cfg.detectPrivacyNsfw) {
            resolveSelectedNsfwEngine(cfg.safeNsfwEngineSpec, onnxPackages, mnnPackages, activeAppOnnxId)
        } else ResolvedGuardEngine(EngineKind.DISABLED, "disabled", "未启用")
        val mnnEdgePkg = if (cfg.safeEdgePolicy == CloudGuardEdgePolicy.MNN_SECOND_CHECK) {
            mnnPackages.firstOrNull { it.id == cfg.mnnEdgeVerifyPkgId } ?: mnnPackages.firstOrNull()
        } else null

        val key = path.ifBlank { "diag://$displayName" }
        val info = FileInfo(key, displayName, fileSize, modifiedMs, false)
        val ruleSig = cfg.computeRuleSignature(docEngine.key, nsfwEngine.key)
        val verdict = evaluateBatchInternal(
            cfg = cfg,
            images = listOf(key to bytes),
            fileMap = mapOf(key to info),
            docEngine = docEngine,
            nsfwEngine = nsfwEngine,
            mnnEdgePkg = mnnEdgePkg,
            aiBackground = "white",
            tagRules = tagRules,
            batchId = "diag_${System.currentTimeMillis()}"
        )[key] ?: return@withContext null

        GuardDiagnosticResult(
            path = path,
            fileName = displayName,
            verdict = verdict,
            isCurrentlyExempt = path.isNotBlank() && privacyVaultService.isExemptFromAutoGuard(path, fileSize),
            isCachedSafe = path.isNotBlank() && isVerifiedSafe(path, fileSize, modifiedMs, ruleSig),
            docEngineUsed = docEngine.displayName,
            nsfwEngineUsed = nsfwEngine.displayName,
            docProbeScores = verdict.evidence.matchedDocScores,
            bestNonDocLabel = verdict.evidence.bestNonDocLabel,
            bestNonDocScore = verdict.evidence.bestNonDocScore,
            marginSuppressed = verdict.evidence.marginSuppressed,
            nsfwScore = verdict.nsfwScore,
            elapsedMs = System.currentTimeMillis() - t0
        )
    }

    /** 按单条审计记录撤回：从隐私相册还原回原路径并写入永久豁免白名单。 */
    suspend fun undoSingleAuditEntry(auditId: String): Boolean = withContext(Dispatchers.IO) {
        val target = _auditLogsFlow.value.firstOrNull { it.id == auditId } ?: return@withContext false
        if (target.undone) return@withContext true
        val restored = if (!target.vaultEntryId.isNullOrBlank()) {
            privacyVaultService.restoreImage(target.vaultEntryId).isSuccess
        } else {
            privacyVaultService.markUserExempt(target.originalPath)
            true
        }
        if (restored) {
            synchronized(auditLock) {
                val updated = loadAuditLogsInternal().map { if (it.id == auditId) it.copy(undone = true) else it }
                saveAuditLogsLocked(updated)
            }
        }
        restored
    }

    /** 按批次一键撤销整批误判移入：批量还原回原路径并永久豁免，彻底解除「误移焦虑」。 */
    suspend fun undoAuditBatch(batchId: String): Int = withContext(Dispatchers.IO) {
        if (batchId.isBlank()) return@withContext 0
        val targets = _auditLogsFlow.value.filter { it.batchId == batchId && !it.undone }
        var undoneCount = 0
        val undoneIds = HashSet<String>()
        for (item in targets) {
            val ok = if (!item.vaultEntryId.isNullOrBlank()) {
                privacyVaultService.restoreImage(item.vaultEntryId).isSuccess
            } else {
                privacyVaultService.markUserExempt(item.originalPath)
                true
            }
            if (ok) {
                undoneCount++
                undoneIds.add(item.id)
            }
        }
        if (undoneIds.isNotEmpty()) {
            synchronized(auditLock) {
                val updated = loadAuditLogsInternal().map { if (it.id in undoneIds) it.copy(undone = true) else it }
                saveAuditLogsLocked(updated)
            }
        }
        undoneCount
    }

    private suspend fun upsertLocalGuardRecord(path: String, size: Long, res: ClassificationResult) {
        runCatching {
            val dao = database.imageResultDao()
            val existing = dao.getResultByPath(path)
            val tagsJson = gson.toJson(res.tags)
            if (existing != null) {
                dao.updateMetadata(
                    path = path,
                    category = res.category ?: TAG_IMPORTANT_DOC,
                    subcategory = res.subcategory,
                    tagsJson = tagsJson,
                    nsfw = res.nsfw ?: 0f,
                    description = res.description
                )
            } else {
                dao.insert(
                    ImageResultEntity(
                        id = UUID.randomUUID().toString(),
                        taskId = null,
                        imagePath = path,
                        status = "completed",
                        processedAt = System.currentTimeMillis().toString(),
                        category = res.category ?: TAG_IMPORTANT_DOC,
                        subcategory = res.subcategory,
                        tagsJson = tagsJson,
                        description = res.description,
                        confidence = res.confidence,
                        nsfw = res.nsfw,
                        size = size,
                        md5 = null,
                        organized = false
                    )
                )
            }
        }
    }
}
