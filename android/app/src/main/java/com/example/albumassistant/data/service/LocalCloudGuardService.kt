package com.example.albumassistant.data.service

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.util.Log
import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

/**
 * 本地防上云防火墙拦截后对命中图片的处理方式：
 * - [PRIVACY_VAULT]：直接移入应用私有「隐私相册」（隐形沙箱隔离，三方 App 不可见，且绝不上传云端模型）
 * - [MOVE_TO_ALBUM]：单独移动至指定隔离相册目录（如 `Pictures/重要与隐私隔离/重要文件`，保留时间戳，后续自动排除在云端识别之外）
 * - [SKIP_ONLY]：不移动原文件，仅在本地打标并严格阻断上传到在线云端模型
 */
enum class CloudGuardAction(val key: String) {
    PRIVACY_VAULT("vault"),
    MOVE_TO_ALBUM("album"),
    SKIP_ONLY("skip");

    companion object {
        fun fromKey(raw: String?): CloudGuardAction =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: MOVE_TO_ALBUM
    }
}

enum class CloudGuardTriggerType(val key: String) {
    NONE("none"),
    IMPORTANT_DOC("important_doc"),
    PRIVACY_NSFW("privacy_nsfw"),
    BOTH("both")
}

/**
 * 本地防上云防火墙持久化配置（全字段 Gson 容错）。
 */
data class LocalCloudGuardConfig(
    @SerializedName("enabled") val enabled: Boolean = false,
    @SerializedName("detectImportantDocs") val detectImportantDocs: Boolean = true,
    @SerializedName("detectPrivacyNsfw") val detectPrivacyNsfw: Boolean = true,
    @SerializedName("importantDocAction") val importantDocAction: String = CloudGuardAction.MOVE_TO_ALBUM.key,
    @SerializedName("privacyNsfwAction") val privacyNsfwAction: String = CloudGuardAction.PRIVACY_VAULT.key,
    @SerializedName("protectedAlbumPath") val protectedAlbumPath: String = "",
    @SerializedName("docSensitivity") val docSensitivity: Float = 0.24f,
    @SerializedName("nsfwThreshold") val nsfwThreshold: Float = 0.65f,
    @SerializedName("customDocKeywords") val customDocKeywords: List<String> = emptyList(),
    @SerializedName("preferredDocPkgId") val preferredDocPkgId: String? = null,
    @SerializedName("preferredNsfwPkgId") val preferredNsfwPkgId: String? = null
) {
    val safeDocAction: CloudGuardAction get() = CloudGuardAction.fromKey(importantDocAction)
    val safeNsfwAction: CloudGuardAction get() = CloudGuardAction.fromKey(privacyNsfwAction)
    val safeCustomDocKeywords: List<String>
        get() = @Suppress("USELESS_ELVIS") ((customDocKeywords as List<String>?)?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty())

    fun sanitized(): LocalCloudGuardConfig = copy(
        importantDocAction = safeDocAction.key,
        privacyNsfwAction = safeNsfwAction.key,
        protectedAlbumPath = @Suppress("USELESS_ELVIS") (protectedAlbumPath as String?)?.trim().orEmpty(),
        docSensitivity = docSensitivity.coerceIn(0.12f, 0.55f),
        nsfwThreshold = nsfwThreshold.coerceIn(0.25f, 0.95f),
        customDocKeywords = safeCustomDocKeywords
    )
}

data class CloudGuardVerdict(
    val triggerType: CloudGuardTriggerType,
    val action: CloudGuardAction,
    val matchedLabels: List<String>,
    val docScore: Float,
    val nsfwScore: Float,
    val reason: String
) {
    val shouldIntercept: Boolean get() = triggerType != CloudGuardTriggerType.NONE
}

data class CloudGuardBatchOutcome(
    val passedImages: List<Pair<String, ByteArray>>,
    val interceptedResults: List<ClassificationResult>,
    val interceptedDocCount: Int,
    val interceptedNsfwCount: Int,
    val movedToVaultCount: Int,
    val movedToAlbumCount: Int
)

data class CloudGuardScanProgress(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val matchedDocs: Int = 0,
    val matchedNsfw: Int = 0,
    val stageText: String = ""
)

data class CloudGuardScanSummary(
    val scannedCount: Int,
    val importantDocCount: Int,
    val privacyNsfwCount: Int,
    val movedToVaultCount: Int,
    val movedToAlbumCount: Int,
    val skippedOnlyCount: Int,
    val protectedAlbumPath: String,
    val usedModelsSummary: String,
    val warningMessage: String? = null
)

/**
 * 本地 ONNX 防上云防火墙与重要文件/隐私图智能分流服务：
 * 1. 在任意在线云端识别任务（OpenAI / Gemini / Anthropic / Decisions）发出网络请求之前，先用本地 ONNX 拦截：
 *    - 重要文件/证件/银行卡/合同/病历/财务流水/密码（优先本地 SigLIP 2 多语言零样本 + 文件名/已有标签兜底）
 *    - 隐私/敏感图片（优先本地 Falconsai NSFW ViT-224，回退 WD14 / Camie / SigLIP 2 / 幻影坦克双层）
 * 2. 命中项严格禁止上传至任何在线云端模型，按用户策略自动移入「隐私相册」或「单独隔离相册」，并本地落库标记。
 * 3. 同时支持独立一键「全相册本地离线分拣」，不消耗任何云端 Token，先把重要文件与隐私图片分出来。
 */
@Singleton
class LocalCloudGuardService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val localFileService: LocalFileService,
    private val localOnnxService: LocalOnnxClassifierService,
    private val privacyVaultService: PrivacyVaultService
) {
    companion object {
        private const val TAG = "LocalCloudGuard"
        private const val PREFS_NAME = "local_cloud_guard_prefs"
        private const val KEY_CONFIG_JSON = "guard_config_json"
        const val DEFAULT_PROTECTED_ALBUM_NAME = "重要与隐私隔离"
        const val SUBDIR_IMPORTANT_DOCS = "重要文件"
        const val SUBDIR_PRIVACY_MEDIA = "隐私图片"
        const val TAG_INTERCEPTED = "本地防上云拦截"
        const val TAG_IMPORTANT_DOC = "重要文件"
        const val TAG_PRIVACY_INTERCEPT = "隐私保护"

        private val gson = Gson()

        /** 文件名兜底关键词（零成本瞬间防漏：哪怕未安装 SigLIP 2，明确命名的证件/病历/密码图也绝不误传云端） */
        private val FILENAME_DOC_KEYWORDS = listOf(
            "身份证", "护照", "驾驶证", "行驶证", "户口本", "银行卡", "信用卡", "社保卡", "医保卡",
            "病历", "化验单", "体检报告", "处方", "发票", "账单", "银行流水", "合同", "营业执照", "房产证",
            "密码", "密钥", "助记词", "验证码", "个人资料", "证件照",
            "idcard", "id_card", "passport", "driver_license", "bankcard", "bank_card",
            "credit_card", "medical_report", "invoice", "contract", "password", "seed_phrase", "secret_key"
        )

        /** 已有 ONNX/DB 标签中明确属于重要敏感文件的词 */
        private val TAG_DOC_KEYWORDS = setOf(
            "证件卡片", "身份证件", "银行卡", "合同证书", "医疗单据", "财务流水", "密码密钥", "票据账单",
            "身份证", "护照", "驾驶证", "合同", "发票", "病历", "体检报告", "重要文件"
        )

        fun defaultProtectedAlbumDirPath(): String {
            val pics = runCatching {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath
            }.getOrDefault("/storage/emulated/0/Pictures")
            return "$pics/$DEFAULT_PROTECTED_ALBUM_NAME"
        }

        /**
         * 判断路径是否已处于本地隔离相册目录内（用于后续云端扫描自动跳过，防止隔离后的重要文件被二次上传）。
         */
        fun isPathInsideProtectedAlbum(path: String?, protectedRoot: String?): Boolean {
            if (path.isNullOrBlank() || protectedRoot.isNullOrBlank()) return false
            val normPath = PrivacyVaultService.normalizeMatchPath(path)
            val normRoot = PrivacyVaultService.normalizeMatchPath(protectedRoot)
            if (normPath.isEmpty() || normRoot.isEmpty()) return false
            return normPath == normRoot || normPath.startsWith("$normRoot/")
        }

        /**
         * 为命中文件解析目标隔离相册路径（冲突自动加序号，绝不覆盖已有重要文件）。
         */
        fun resolveProtectedTargetFile(
            protectedRoot: String,
            triggerType: CloudGuardTriggerType,
            sourceFileName: String,
            existsCheck: (File) -> Boolean = { it.exists() }
        ): File {
            val subDir = when (triggerType) {
                CloudGuardTriggerType.PRIVACY_NSFW -> SUBDIR_PRIVACY_MEDIA
                CloudGuardTriggerType.IMPORTANT_DOC, CloudGuardTriggerType.BOTH -> SUBDIR_IMPORTANT_DOCS
                CloudGuardTriggerType.NONE -> SUBDIR_IMPORTANT_DOCS
            }
            val dir = File(protectedRoot, subDir)
            val safeName = sourceFileName.ifBlank { "protected_${System.currentTimeMillis()}.jpg" }
            var candidate = File(dir, safeName)
            if (!existsCheck(candidate)) return candidate
            val base = candidate.nameWithoutExtension
            val ext = candidate.extension
            var seq = 1
            while (existsCheck(candidate) && seq <= 999) {
                candidate = File(dir, if (ext.isNotEmpty()) "${base}_$seq.$ext" else "${base}_$seq")
                seq++
            }
            return candidate
        }

        /**
         * 纯函数核心裁决器（100% JVM 单元测试覆盖）：
         * 综合 SigLIP 2 重要文件探针分值、自定义关键词、文件名兜底词、已有标签，以及 NSFW 评分判定是否拦截与路由去向。
         */
        fun evaluateGuardVerdict(
            config: LocalCloudGuardConfig,
            fileName: String,
            docProbe: Siglip2ZeroShotEngine.ImportantDocProbeResult?,
            nsfwScore: Float?,
            existingTags: List<String> = emptyList(),
            existingCategory: String? = null
        ): CloudGuardVerdict {
            val cfg = config.sanitized()
            val matchedLabels = linkedSetOf<String>()

            // 1. 重要文件判定
            var docScore = docProbe?.maxDocScore ?: 0f
            var hitDoc = false
            if (cfg.detectImportantDocs) {
                if (docProbe != null && docProbe.maxDocScore >= cfg.docSensitivity && docProbe.matchedLabels.isNotEmpty()) {
                    hitDoc = true
                    matchedLabels.addAll(docProbe.matchedLabels)
                }
                val lowerName = fileName.lowercase(Locale.ROOT)
                val allDocNameHints = FILENAME_DOC_KEYWORDS + cfg.safeCustomDocKeywords.map { it.lowercase(Locale.ROOT) }
                val matchedNameKw = allDocNameHints.firstOrNull { it.length >= 2 && lowerName.contains(it) }
                if (matchedNameKw != null) {
                    hitDoc = true
                    docScore = maxOf(docScore, 0.92f)
                    matchedLabels.add("文件名:$matchedNameKw")
                }
                val tagHit = existingTags.firstOrNull { t ->
                    val clean = t.trim()
                    clean in TAG_DOC_KEYWORDS || cfg.safeCustomDocKeywords.any { it.equals(clean, ignoreCase = true) }
                }
                if (tagHit != null) {
                    hitDoc = true
                    docScore = maxOf(docScore, 0.85f)
                    matchedLabels.add(tagHit)
                }
                if (!hitDoc && existingCategory?.trim() == "重要文件") {
                    hitDoc = true
                    docScore = maxOf(docScore, 0.85f)
                    matchedLabels.add("重要文件")
                }
            }

            // 2. 隐私 / NSFW 判定
            val effNsfw = maxOf(nsfwScore ?: 0f, docProbe?.nsfwScore ?: 0f).coerceIn(0f, 1f)
            val hitNsfw = cfg.detectPrivacyNsfw && effNsfw >= cfg.nsfwThreshold
            if (hitNsfw) {
                matchedLabels.add("隐私敏感(${(effNsfw * 100).toInt()}%)")
            }

            val trigger = when {
                hitDoc && hitNsfw -> CloudGuardTriggerType.BOTH
                hitNsfw -> CloudGuardTriggerType.PRIVACY_NSFW
                hitDoc -> CloudGuardTriggerType.IMPORTANT_DOC
                else -> CloudGuardTriggerType.NONE
            }

            if (trigger == CloudGuardTriggerType.NONE) {
                return CloudGuardVerdict(
                    triggerType = CloudGuardTriggerType.NONE,
                    action = CloudGuardAction.SKIP_ONLY,
                    matchedLabels = emptyList(),
                    docScore = docScore,
                    nsfwScore = effNsfw,
                    reason = ""
                )
            }

            // 若同时命中重要文件与隐私图，优先采用更严格的隐私策略（若其一为隐私相册则进隐私相册）
            val action = when (trigger) {
                CloudGuardTriggerType.PRIVACY_NSFW -> cfg.safeNsfwAction
                CloudGuardTriggerType.IMPORTANT_DOC -> cfg.safeDocAction
                CloudGuardTriggerType.BOTH -> when {
                    cfg.safeNsfwAction == CloudGuardAction.PRIVACY_VAULT ||
                        cfg.safeDocAction == CloudGuardAction.PRIVACY_VAULT -> CloudGuardAction.PRIVACY_VAULT
                    cfg.safeDocAction == CloudGuardAction.MOVE_TO_ALBUM -> CloudGuardAction.MOVE_TO_ALBUM
                    else -> cfg.safeNsfwAction
                }
                CloudGuardTriggerType.NONE -> CloudGuardAction.SKIP_ONLY
            }

            val reason = when (trigger) {
                CloudGuardTriggerType.IMPORTANT_DOC ->
                    "本地 ONNX 识别为重要文件（${matchedLabels.take(3).joinToString("、")}），已阻断上云"
                CloudGuardTriggerType.PRIVACY_NSFW ->
                    "本地 ONNX 识别为隐私敏感图（${(effNsfw * 100).toInt()}%），已阻断上云"
                CloudGuardTriggerType.BOTH ->
                    "本地 ONNX 识别为重要隐私内容（${matchedLabels.take(3).joinToString("、")}），已阻断上云"
                CloudGuardTriggerType.NONE -> ""
            }

            return CloudGuardVerdict(
                triggerType = trigger,
                action = action,
                matchedLabels = matchedLabels.toList(),
                docScore = docScore,
                nsfwScore = effNsfw,
                reason = reason
            )
        }
    }

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val _configFlow = MutableStateFlow(loadConfigInternal())
    val configFlow: StateFlow<LocalCloudGuardConfig> = _configFlow.asStateFlow()

    private val _scanProgressFlow = MutableStateFlow(CloudGuardScanProgress())
    val scanProgressFlow: StateFlow<CloudGuardScanProgress> = _scanProgressFlow.asStateFlow()

    fun currentConfig(): LocalCloudGuardConfig = _configFlow.value

    fun effectiveProtectedAlbumPath(config: LocalCloudGuardConfig = _configFlow.value): String =
        config.protectedAlbumPath.trim().ifBlank { defaultProtectedAlbumDirPath() }

    private fun loadConfigInternal(): LocalCloudGuardConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null)
        if (raw.isNullOrBlank()) return LocalCloudGuardConfig()
        return runCatching {
            gson.fromJson(raw, LocalCloudGuardConfig::class.java)?.sanitized()
        }.getOrNull() ?: LocalCloudGuardConfig()
    }

    fun updateConfig(transform: (LocalCloudGuardConfig) -> LocalCloudGuardConfig): LocalCloudGuardConfig {
        val next = transform(_configFlow.value).sanitized()
        prefs.edit().putString(KEY_CONFIG_JSON, gson.toJson(next)).apply()
        _configFlow.value = next
        return next
    }

    /**
     * 在线云端识别前本地拦截门禁：
     * - 严格在发出任何在线 API 请求前运行；
     * - 命中项立即按策略移入隐私相册、转入隔离相册或本地标记跳过，绝不返回给云端批次。
     */
    suspend fun screenAndIsolateBeforeCloud(
        images: List<Pair<String, ByteArray>>,
        fileMap: Map<String, FileInfo>,
        aiBackground: String = "white",
        activeAppOnnxId: String? = null,
        tagRules: OnnxTagRulesConfig = OnnxTagRulesConfig(),
        forceRun: Boolean = false
    ): CloudGuardBatchOutcome = withContext(Dispatchers.IO) {
        val cfg = currentConfig()
        if (images.isEmpty() || (!forceRun && !cfg.enabled)) {
            return@withContext CloudGuardBatchOutcome(images, emptyList(), 0, 0, 0, 0)
        }
        if (!cfg.detectImportantDocs && !cfg.detectPrivacyNsfw) {
            return@withContext CloudGuardBatchOutcome(images, emptyList(), 0, 0, 0, 0)
        }

        val installed = localOnnxService.listPackages()
        val docPkg = if (cfg.detectImportantDocs) {
            LocalOnnxClassifierService.resolveBestDocGuardPackage(installed, cfg.preferredDocPkgId, activeAppOnnxId)
        } else null
        val nsfwPkg = if (cfg.detectPrivacyNsfw) {
            LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(installed, cfg.preferredNsfwPkgId, activeAppOnnxId)
        } else null

        // 1. 重要文件检测（优先 SigLIP 2 零样本，支持自定义关键词；无 SigLIP 2 时回退通用标签 ONNX）
        val docProbes: Map<String, Siglip2ZeroShotEngine.ImportantDocProbeResult> =
            if (cfg.detectImportantDocs && docPkg?.isSiglip2 == true) {
                localOnnxService.screenImportantDocsWithSiglip2(
                    packageId = docPkg.id,
                    images = images,
                    docThreshold = cfg.docSensitivity,
                    customDocKeywords = cfg.safeCustomDocKeywords,
                    aiBackground = aiBackground,
                    tagRules = tagRules
                )
            } else {
                emptyMap()
            }

        val fallbackDocTagsById = HashMap<String, Pair<String?, List<String>>>()
        if (cfg.detectImportantDocs && docPkg != null && !docPkg.isSiglip2) {
            runCatching {
                localOnnxService.classifyImages(
                    packageId = docPkg.id,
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

        // 2. 隐私敏感检测（优先 Falconsai NSFW ViT-224，若与已跑过的 SigLIP 2 同一包则直接复用不重复算）
        val nsfwScoresById = HashMap<String, Float>()
        if (cfg.detectPrivacyNsfw && nsfwPkg != null) {
            if (nsfwPkg.id == docPkg?.id && docProbes.isNotEmpty()) {
                docProbes.forEach { (id, probe) -> nsfwScoresById[id] = probe.nsfwScore }
            } else {
                runCatching {
                    localOnnxService.classifyImages(
                        packageId = nsfwPkg.id,
                        images = images,
                        aiBackground = aiBackground,
                        tagRules = tagRules
                    ).forEach { pred ->
                        pred.result.nsfw?.let { nsfwScoresById[pred.result.id] = it }
                    }
                }
            }
        }

        val passed = ArrayList<Pair<String, ByteArray>>(images.size)
        val intercepted = ArrayList<ClassificationResult>()
        var docCount = 0
        var nsfwCount = 0
        var vaultCount = 0
        var albumCount = 0
        val protectedRoot = effectiveProtectedAlbumPath(cfg)

        for (pair in images) {
            coroutineContext.ensureActive()
            val (id, _) = pair
            val file = fileMap[id]
            val existingRow = file?.path?.let { runCatching { database.imageResultDao().getResultByPath(it) }.getOrNull() }
            val fallbackTags = fallbackDocTagsById[id]?.second.orEmpty()
            val dbTags = existingRow?.tagsJson?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { gson.fromJson(raw, Array<String>::class.java)?.filterNotNull().orEmpty() }.getOrDefault(emptyList())
            }.orEmpty()
            val mergedTags = (fallbackTags + dbTags).distinct()
            val combinedNsfw = maxOf(
                nsfwScoresById[id] ?: 0f,
                existingRow?.nsfw ?: 0f
            ).takeIf { it > 0f }

            val verdict = evaluateGuardVerdict(
                config = cfg,
                fileName = file?.name.orEmpty(),
                docProbe = docProbes[id],
                nsfwScore = combinedNsfw,
                existingTags = mergedTags,
                existingCategory = fallbackDocTagsById[id]?.first ?: existingRow?.category
            )

            if (!verdict.shouldIntercept) {
                passed.add(pair)
                continue
            }

            if (verdict.triggerType == CloudGuardTriggerType.IMPORTANT_DOC || verdict.triggerType == CloudGuardTriggerType.BOTH) {
                docCount++
            }
            if (verdict.triggerType == CloudGuardTriggerType.PRIVACY_NSFW || verdict.triggerType == CloudGuardTriggerType.BOTH) {
                nsfwCount++
            }

            val isLocalFile = file != null && !file.path.startsWith("alist://") && File(file.path).isFile
            val actionSuffix = if (isLocalFile && file != null) {
                when (verdict.action) {
                    CloudGuardAction.PRIVACY_VAULT -> {
                        val moved = privacyVaultService.quarantineImage(
                            sourcePath = file.path,
                            nsfwScore = verdict.nsfwScore.coerceAtLeast(if (verdict.triggerType == CloudGuardTriggerType.IMPORTANT_DOC) 0.05f else 0.85f),
                            isManualAction = true
                        ).isSuccess
                        if (moved) {
                            vaultCount++
                            "已移入隐私相册"
                        } else {
                            "移入隐私相册失败，已阻断上云"
                        }
                    }
                    CloudGuardAction.MOVE_TO_ALBUM -> {
                        val movedDest = moveLocalFileToProtectedAlbum(
                            sourcePath = file.path,
                            protectedRoot = protectedRoot,
                            triggerType = verdict.triggerType,
                            verdict = verdict
                        )
                        if (movedDest != null) {
                            albumCount++
                            "已转入独立相册：${movedDest.parentFile?.name ?: DEFAULT_PROTECTED_ALBUM_NAME}"
                        } else {
                            "转入独立相册失败，已阻断上云"
                        }
                    }
                    CloudGuardAction.SKIP_ONLY -> "已保留原位并阻断上云"
                }
            } else {
                "云端路径已本地阻断，未上传至在线模型"
            }

            val category = when (verdict.triggerType) {
                CloudGuardTriggerType.IMPORTANT_DOC -> TAG_IMPORTANT_DOC
                CloudGuardTriggerType.PRIVACY_NSFW -> TAG_PRIVACY_INTERCEPT
                CloudGuardTriggerType.BOTH -> TAG_IMPORTANT_DOC
                CloudGuardTriggerType.NONE -> "其他"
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

            intercepted.add(
                ClassificationResult(
                    id = id,
                    category = category,
                    subcategory = if (verdict.action == CloudGuardAction.PRIVACY_VAULT) "隐私相册" else "本地隔离",
                    tags = tags,
                    description = "${verdict.reason}（$actionSuffix）",
                    confidence = maxOf(verdict.docScore, verdict.nsfwScore).coerceIn(0.6f, 0.99f),
                    nsfw = verdict.nsfwScore
                )
            )
            Log.i(TAG, "本地防上云拦截: ${file?.name ?: id} -> ${verdict.triggerType} / ${verdict.action} ($actionSuffix)")
        }

        CloudGuardBatchOutcome(
            passedImages = passed,
            interceptedResults = intercepted,
            interceptedDocCount = docCount,
            interceptedNsfwCount = nsfwCount,
            movedToVaultCount = vaultCount,
            movedToAlbumCount = albumCount
        )
    }

    /**
     * 一键离线扫描本地相册（或指定文件夹），用本地 ONNX 提前把重要文件与隐私图片分出到隐私相册或独立隔离相册，全程不上云。
     */
    suspend fun scanAndSortLocalPhotosNow(
        targetDirs: List<String> = emptyList(),
        activeAppOnnxId: String? = null,
        tagRules: OnnxTagRulesConfig = OnnxTagRulesConfig()
    ): CloudGuardScanSummary = withContext(Dispatchers.IO) {
        val cfg = currentConfig()
        val protectedRoot = effectiveProtectedAlbumPath(cfg)
        val installed = localOnnxService.listPackages()
        val docPkg = if (cfg.detectImportantDocs) {
            LocalOnnxClassifierService.resolveBestDocGuardPackage(installed, cfg.preferredDocPkgId, activeAppOnnxId)
        } else null
        val nsfwPkg = if (cfg.detectPrivacyNsfw) {
            LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(installed, cfg.preferredNsfwPkgId, activeAppOnnxId)
        } else null

        val usedModels = listOfNotNull(docPkg?.name, nsfwPkg?.name).distinct()
        val usedSummary = if (usedModels.isEmpty()) "仅文件名/已有标签规则（建议安装 SigLIP 2 / Falconsai）" else usedModels.joinToString(" + ")

        _scanProgressFlow.value = CloudGuardScanProgress(
            isRunning = true,
            stageText = "正在扫描本机相册..."
        )

        try {
            val lockedPaths = privacyVaultService.allVaultOriginalPaths()
            val allMedia = if (targetDirs.isEmpty()) {
                localFileService.queryAllMediaFlattened(
                    scopePrefix = "",
                    maxItems = 10_000,
                    excludedPaths = lockedPaths
                )
            } else {
                targetDirs.flatMap { dir ->
                    localFileService.queryAllMediaFlattened(
                        scopePrefix = dir,
                        maxItems = 5_000,
                        excludedPaths = lockedPaths
                    )
                }.distinctBy { it.path }
            }

            // 仅扫描非视频、非已在隐私空间、非已在隔离相册中的本地图片
            val candidates = allMedia.filter { entry ->
                !entry.isVideo &&
                    !isPathInsideProtectedAlbum(entry.path, protectedRoot) &&
                    File(entry.path).isFile
            }

            if (candidates.isEmpty()) {
                return@withContext CloudGuardScanSummary(
                    scannedCount = 0,
                    importantDocCount = 0,
                    privacyNsfwCount = 0,
                    movedToVaultCount = 0,
                    movedToAlbumCount = 0,
                    skippedOnlyCount = 0,
                    protectedAlbumPath = protectedRoot,
                    usedModelsSummary = usedSummary,
                    warningMessage = "未找到待扫描的本机图片"
                )
            }

            var processed = 0
            var docCount = 0
            var nsfwCount = 0
            var vaultCount = 0
            var albumCount = 0
            var skipOnlyCount = 0

            val chunkSize = 12
            for (batch in candidates.chunked(chunkSize)) {
                coroutineContext.ensureActive()
                _scanProgressFlow.value = CloudGuardScanProgress(
                    isRunning = true,
                    processed = processed,
                    total = candidates.size,
                    matchedDocs = docCount,
                    matchedNsfw = nsfwCount,
                    stageText = "本地 ONNX 正在分拣（$processed/${candidates.size}）..."
                )
                val pairs = ArrayList<Pair<String, ByteArray>>(batch.size)
                val fMap = HashMap<String, FileInfo>(batch.size)
                for (entry in batch) {
                    val f = File(entry.path)
                    val bytes = runCatching {
                        localFileService.generateThumbnail(entry.path, 512) ?: f.readBytes()
                    }.getOrNull() ?: continue
                    val id = entry.path
                    pairs.add(id to bytes)
                    fMap[id] = FileInfo(
                        path = entry.path,
                        name = entry.name,
                        size = entry.size,
                        modified = entry.modifiedMs,
                        isDirectory = false
                    )
                }

                if (pairs.isNotEmpty()) {
                    val outcome = screenAndIsolateBeforeCloud(
                        images = pairs,
                        fileMap = fMap,
                        aiBackground = "white",
                        activeAppOnnxId = activeAppOnnxId,
                        tagRules = tagRules,
                        forceRun = true
                    )
                    docCount += outcome.interceptedDocCount
                    nsfwCount += outcome.interceptedNsfwCount
                    vaultCount += outcome.movedToVaultCount
                    albumCount += outcome.movedToAlbumCount
                    val totalIntercepted = outcome.interceptedResults.size
                    val movedTotal = outcome.movedToVaultCount + outcome.movedToAlbumCount
                    skipOnlyCount += (totalIntercepted - movedTotal).coerceAtLeast(0)

                    // 对仅跳过未移动或移动后的条目落库本地标签
                    for (res in outcome.interceptedResults) {
                        if (cfg.safeDocAction == CloudGuardAction.SKIP_ONLY || cfg.safeNsfwAction == CloudGuardAction.SKIP_ONLY) {
                            val origFile = fMap[res.id] ?: continue
                            if (File(origFile.path).isFile) {
                                upsertLocalGuardRecord(origFile.path, origFile.size, res)
                            }
                        }
                    }
                }
                processed += batch.size
            }

            val warning = if (usedModels.isEmpty()) {
                "当前尚未安装 SigLIP 2 或 Falconsai 本地 ONNX 模型，仅按文件名与已有标签分拣"
            } else null

            CloudGuardScanSummary(
                scannedCount = processed,
                importantDocCount = docCount,
                privacyNsfwCount = nsfwCount,
                movedToVaultCount = vaultCount,
                movedToAlbumCount = albumCount,
                skippedOnlyCount = skipOnlyCount,
                protectedAlbumPath = protectedRoot,
                usedModelsSummary = usedSummary,
                warningMessage = warning
            )
        } finally {
            _scanProgressFlow.value = CloudGuardScanProgress(isRunning = false)
        }
    }

    private suspend fun moveLocalFileToProtectedAlbum(
        sourcePath: String,
        protectedRoot: String,
        triggerType: CloudGuardTriggerType,
        verdict: CloudGuardVerdict
    ): File? = withContext(Dispatchers.IO) {
        val srcFile = File(sourcePath)
        if (!srcFile.isFile) return@withContext null
        val origModified = srcFile.lastModified()
        val origSize = srcFile.length()
        val destFile = resolveProtectedTargetFile(protectedRoot, triggerType, srcFile.name)
        destFile.parentFile?.mkdirs()

        val moved = localFileService.moveFile(srcFile.absolutePath, destFile.absolutePath)
        if (!moved || !destFile.isFile) return@withContext null
        if (origModified > 0L) {
            runCatching { destFile.setLastModified(origModified) }
        }

        // 同步刷新系统 MediaStore（清理旧路径 + 登记新隔离相册路径）
        scanPathsAwait(listOf(srcFile.absolutePath, destFile.absolutePath))

        // 更新 Room 记录到新路径并标记已由本地防火墙隔离
        runCatching {
            val dao = database.imageResultDao()
            val oldRow = dao.getResultByPath(sourcePath)
            val tags = buildList {
                add(TAG_INTERCEPTED)
                if (triggerType == CloudGuardTriggerType.IMPORTANT_DOC || triggerType == CloudGuardTriggerType.BOTH) {
                    add(TAG_IMPORTANT_DOC)
                }
                if (triggerType == CloudGuardTriggerType.PRIVACY_NSFW || triggerType == CloudGuardTriggerType.BOTH) {
                    add(TAG_PRIVACY_INTERCEPT)
                }
                addAll(verdict.matchedLabels)
            }.distinct()
            val cat = if (triggerType == CloudGuardTriggerType.PRIVACY_NSFW) TAG_PRIVACY_INTERCEPT else TAG_IMPORTANT_DOC
            val sub = destFile.parentFile?.name ?: SUBDIR_IMPORTANT_DOCS
            if (oldRow != null) {
                dao.deleteByPaths(listOf(sourcePath))
            }
            dao.insert(
                ImageResultEntity(
                    id = oldRow?.id ?: UUID.randomUUID().toString(),
                    taskId = oldRow?.taskId,
                    imagePath = destFile.absolutePath,
                    status = "completed",
                    processedAt = System.currentTimeMillis().toString(),
                    category = cat,
                    subcategory = sub,
                    tagsJson = gson.toJson(tags),
                    description = verdict.reason,
                    confidence = maxOf(verdict.docScore, verdict.nsfwScore).coerceIn(0.6f, 0.99f),
                    nsfw = verdict.nsfwScore,
                    size = origSize,
                    md5 = oldRow?.md5,
                    organized = true
                )
            )
        }
        destFile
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

    private suspend fun scanPathsAwait(paths: List<String>) {
        if (paths.isEmpty()) return
        withTimeoutOrNull(2_500L) {
            suspendCancellableCoroutine<Unit> { cont ->
                var remaining = paths.size
                MediaScannerConnection.scanFile(
                    context,
                    paths.toTypedArray(),
                    null
                ) { _, _ ->
                    remaining--
                    if (remaining <= 0 && cont.isActive) {
                        cont.resume(Unit)
                    }
                }
            }
        }
    }
}
