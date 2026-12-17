package com.example.albumassistant.data.service

import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.media.ExifInterface
import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.repository.ConfigRepository
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * 隐私隔离模式（双轨隐形沙箱机制）：
 * - [SEAMLESS_ISOLATION] 彻底隐藏（默认推荐）：移入 App 私有安全舱 + 物理删原文件 + 彻底抹除系统 MediaStore 与缩略图缓存，三方 App（微信/钉钉等）100% 查无此图；
 * - [DYNAMIC_CAMOUFLAGE] 占位替换：原图移入安全舱，原路径覆写一张无害占位图（幻影坦克则压平白底表图）并锁定原始时间戳，AI 相册助手首页与画报自身仍完全隐藏该条目。
 */
enum class VaultIsolationMode(val key: String) {
    SEAMLESS_ISOLATION("isolate"),
    DYNAMIC_CAMOUFLAGE("camouflage");

    companion object {
        fun fromKey(raw: String?): VaultIsolationMode =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: SEAMLESS_ISOLATION
    }
}

/**
 * 幻影坦克（双层显影透明图）隐私隐藏策略：
 * - [ANY_LAYER_NSFW] 任一层敏感即隐藏（默认推荐）；
 * - [HIDE_ALL] 全部幻影坦克强制隐藏；
 * - [COVER_ONLY] 仅表图敏感时隐藏；
 * - [IGNORE] 不自动隐藏幻影坦克。
 */
enum class PhantomTankHidePolicy(val key: String) {
    ANY_LAYER_NSFW("any_layer"),
    HIDE_ALL("hide_all"),
    COVER_ONLY("cover_only"),
    IGNORE("ignore");

    companion object {
        fun fromKey(raw: String?): PhantomTankHidePolicy =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: ANY_LAYER_NSFW
    }
}

enum class VaultBucket(val key: String) {
    PRIVACY_NSFW("privacy_nsfw"),
    IMPORTANT_DOC("important_doc"),
    MANUAL("manual");

    companion object {
        fun fromKey(raw: String?): VaultBucket =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: PRIVACY_NSFW
    }
}

data class VaultEntry(
    @SerializedName(value = "id", alternate = ["a"])
    val id: String,
    @SerializedName(value = "originalPath", alternate = ["b"])
    val originalPath: String,
    @SerializedName(value = "vaultFileName", alternate = ["c"])
    val vaultFileName: String,
    @SerializedName(value = "displayName", alternate = ["d"])
    val displayName: String,
    @SerializedName(value = "nsfwScore", alternate = ["e"])
    val nsfwScore: Float,
    @SerializedName(value = "quarantinedAtMs", alternate = ["f"])
    val quarantinedAtMs: Long,
    @SerializedName(value = "isolationMode", alternate = ["g"])
    val isolationMode: String = VaultIsolationMode.SEAMLESS_ISOLATION.key,
    @SerializedName(value = "tempUnfrozenUntilMs", alternate = ["h"])
    val tempUnfrozenUntilMs: Long = 0L,
    @SerializedName(value = "originalSize", alternate = ["i"])
    val originalSize: Long = 0L,
    @SerializedName(value = "originalModifiedMs", alternate = ["j"])
    val originalModifiedMs: Long = 0L,
    // v3.0.1 增量兼容字段：真实拍摄/创建时间 + AI 分析元数据快照（alternate 兼容历史 R8 混淆键名 a..p）
    @SerializedName(value = "originalDateTakenMs", alternate = ["k"])
    val originalDateTakenMs: Long = 0L,
    @SerializedName(value = "savedCategory", alternate = ["l"])
    val savedCategory: String? = null,
    @SerializedName(value = "savedSubcategory", alternate = ["m"])
    val savedSubcategory: String? = null,
    @SerializedName(value = "savedTags", alternate = ["n"])
    val savedTags: List<String> = emptyList(),
    @SerializedName(value = "savedDescription", alternate = ["o"])
    val savedDescription: String? = null,
    @SerializedName(value = "savedMd5", alternate = ["p"])
    val savedMd5: String? = null,
    // v3.1.0 统一收口字段：隐私相册内部分组桶（privacy_nsfw / important_doc / manual）+ 透明判定依据 JSON
    @SerializedName(value = "vaultBucket", alternate = ["q"])
    val vaultBucket: String? = null,
    @SerializedName(value = "guardEvidenceJson", alternate = ["r"])
    val guardEvidenceJson: String? = null
) {
    /** Gson 反射反序列化旧 JSON 缺失字段时会绕过默认参数写入 null，统一用此安全视图防 NPE */
    val safeSavedTags: List<String>
        get() = @Suppress("USELESS_ELVIS") ((savedTags as List<String>?)?.filterNotNull().orEmpty())

    /** 统一安全读取分组桶（兼容 v3.0.x 历史记录：按分类/标签或 nsfwScore 智能归类） */
    val effectiveBucket: VaultBucket
        get() {
            val raw = @Suppress("USELESS_ELVIS") (vaultBucket as String?)?.trim().orEmpty()
            if (raw.isNotEmpty()) return VaultBucket.fromKey(raw)
            val cat = savedCategory?.trim().orEmpty()
            if (cat == "重要文件" || safeSavedTags.any { it == "重要文件" || it == "证件卡片" }) {
                return VaultBucket.IMPORTANT_DOC
            }
            return if (nsfwScore >= 0.45f) VaultBucket.PRIVACY_NSFW else VaultBucket.MANUAL
        }

    /** 反序列化后清洗所有非空字段，彻底杜绝历史 JSON 缺字段引起的运行时 NPE */
    fun sanitized(): VaultEntry? {
        val safeId = @Suppress("USELESS_ELVIS") (id as String?)?.trim().orEmpty()
        val safeOriginalPath = @Suppress("USELESS_ELVIS") (originalPath as String?)?.trim().orEmpty()
        val safeVaultFileName = @Suppress("USELESS_ELVIS") (vaultFileName as String?)?.trim().orEmpty()
        if (safeId.isEmpty() || safeOriginalPath.isEmpty() || safeVaultFileName.isEmpty()) return null
        val safeDisplayName = @Suppress("USELESS_ELVIS") (displayName as String?)?.takeIf { it.isNotBlank() }
            ?: safeOriginalPath.substringAfterLast('/')
        val safeIsolation = @Suppress("USELESS_ELVIS") (isolationMode as String?)?.takeIf { it.isNotBlank() }
            ?: VaultIsolationMode.SEAMLESS_ISOLATION.key
        val safeBucket = @Suppress("USELESS_ELVIS") (vaultBucket as String?)?.trim()?.takeIf { it.isNotEmpty() }
        val safeEvidence = @Suppress("USELESS_ELVIS") (guardEvidenceJson as String?)?.trim()?.takeIf { it.isNotEmpty() }
        return copy(
            id = safeId,
            originalPath = safeOriginalPath,
            vaultFileName = safeVaultFileName,
            displayName = safeDisplayName,
            isolationMode = safeIsolation,
            savedTags = safeSavedTags,
            vaultBucket = safeBucket,
            guardEvidenceJson = safeEvidence
        )
    }

    fun isTemporarilyUnfrozen(nowMs: Long = System.currentTimeMillis()): Boolean =
        tempUnfrozenUntilMs > nowMs

    fun remainingUnfrozenSeconds(nowMs: Long = System.currentTimeMillis()): Int =
        if (tempUnfrozenUntilMs > nowMs) (((tempUnfrozenUntilMs - nowMs) + 999L) / 1000L).toInt() else 0

    fun effectiveOriginalTimestampMs(): Long =
        originalDateTakenMs.takeIf { it > 0L }
            ?: originalModifiedMs.takeIf { it > 0L }
            ?: quarantinedAtMs
}

data class PrivacyShieldConfig(
    val enabled: Boolean = false,
    val isolationMode: VaultIsolationMode = VaultIsolationMode.SEAMLESS_ISOLATION,
    val nsfwThreshold: Float = 0.75f,
    val followGalleryThreshold: Boolean = true,
    val watchNewMedia: Boolean = true,
    val defaultTempReleaseSec: Int = 60,
    val phantomTankPolicy: PhantomTankHidePolicy = PhantomTankHidePolicy.ANY_LAYER_NSFW,
    val preventScreenshots: Boolean = true,
    val preferredScreenerPkgId: String? = null
)

data class FastScreenLogEntry(
    val timestampMs: Long,
    val fileName: String,
    val modelName: String,
    val elapsedMs: Long,
    val score: Float?,
    val outcome: String
)

/**
 * NSFW 隐私空间服务（免 Root 私有隔离）：
 * - 原图移入 App 私有 `.nomedia` 目录 `filesDir/privacy_vault/items/`，支持「彻底隐藏」与「占位替换」即时切换；
 * - 零修改 Room 数据库版本号（严格保持 `version = 5`），清单与元数据快照以原子 JSON `vault_index.json` 独立持久化；
 * - v3.0.1 全面升级：三重时间戳保真（`DATE_TAKEN / DATE_MODIFIED / mtime`）、锁定路径 O(1) 隔离过滤、
 *   `MediaScanner` 同步等待广播、`IS_PENDING = 0` 防竞态新图首筛与可视首筛日志。
 */
@Singleton
class PrivacyVaultService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val configRepository: ConfigRepository,
    private val localOnnxClassifierService: LocalOnnxClassifierService
) {
    companion object {
        private const val TAG = "PrivacyVaultService"
        private const val PREFS_NAME = "privacy_shield_prefs"
        private const val KEY_ENABLED = "shield_enabled"
        private const val KEY_MODE = "shield_mode"
        private const val KEY_THRESHOLD = "shield_threshold"
        private const val KEY_FOLLOW_GALLERY_THRESHOLD = "shield_follow_gallery_threshold"
        private const val KEY_WATCH_NEW = "shield_watch_new_media"
        private const val KEY_TEMP_RELEASE_SEC = "shield_default_temp_sec"
        private const val KEY_PHANTOM_POLICY = "shield_phantom_policy"
        private const val KEY_PREVENT_SCREENSHOTS = "shield_prevent_screenshots"
        private const val KEY_SCREENER_PKG_ID = "shield_screener_pkg_id"
        private const val KEY_LAST_SCREENED_SEC = "shield_last_screened_sec"
        private const val KEY_RESTORED_DIRS = "shield_restored_dirs"
        private const val KEY_RESTORED_EXEMPT_PATHS = "shield_restored_exempt_paths"
        private const val KEY_SCREENED_FINGERPRINTS = "shield_screened_fingerprints"
        private const val MAX_RESTORED_EXEMPT_ENTRIES = 1000
        private const val MAX_SCREENED_FINGERPRINT_ENTRIES = 300
        private const val SELF_MUTATION_SUPPRESS_MS = 8_000L
        const val DEFAULT_TEMP_RELEASE_MS = 60_000L
        const val MIN_TEMP_RELEASE_SEC = 15
        const val MAX_TEMP_RELEASE_SEC = 900
        private const val MAX_SCREEN_LOG_ENTRIES = 20

        private val gson = Gson()
        private val entryListType = object : TypeToken<List<VaultEntry>>() {}.type
        private val stringListType = object : TypeToken<List<String>>() {}.type

        fun isInternalRecoveryDirName(name: String): Boolean {
            val lower = name.trim().lowercase(Locale.ROOT)
            return lower == "aialbumrecovered" || lower == "aialbumrestored"
        }

        /** 移出隐私空间后的永久豁免记录（同时记录路径与文件大小/MD5，防重扫描/移动/换路径后被自动抓回） */
        data class RestoredExemptRecord(
            @SerializedName("path") val path: String,
            @SerializedName("size") val size: Long = 0L,
            @SerializedName("md5") val md5: String? = null,
            @SerializedName("restoredAtMs") val restoredAtMs: Long = 0L
        )

        /** 统一路径归一化（兼容 `/sdcard/` 与 `/storage/self/primary/` 软链别名、大小写、尾部斜杠） */
        fun normalizeMatchPath(path: String?): String {
            val raw = path?.trim()?.replace('\\', '/')?.trimEnd('/') ?: return ""
            if (raw.isEmpty()) return ""
            val canonicalPrefix = when {
                raw.equals("/sdcard", ignoreCase = true) -> "/storage/emulated/0"
                raw.startsWith("/sdcard/", ignoreCase = true) -> "/storage/emulated/0/" + raw.substring("/sdcard/".length)
                raw.equals("/storage/self/primary", ignoreCase = true) -> "/storage/emulated/0"
                raw.startsWith("/storage/self/primary/", ignoreCase = true) ->
                    "/storage/emulated/0/" + raw.substring("/storage/self/primary/".length)
                else -> raw
            }
            return canonicalPrefix.lowercase(Locale.ROOT)
        }

        /**
         * 判断候选图片是否命中永久移出豁免（优先 O(1) 路径比对；仅在存在同体积指纹记录时才按需计算 MD5）。
         */
        fun isPathOrContentExempt(
            path: String,
            fileSize: Long,
            fileMd5Provider: () -> String?,
            records: Collection<RestoredExemptRecord>
        ): Boolean {
            if (records.isEmpty()) return false
            val normPath = normalizeMatchPath(path)
            if (normPath.isNotEmpty() && records.any { normalizeMatchPath(it.path) == normPath }) {
                return true
            }
            if (fileSize > 0L) {
                val sizeMatches = records.filter { it.size == fileSize && !it.md5.isNullOrBlank() }
                if (sizeMatches.isNotEmpty()) {
                    val actualMd5 = fileMd5Provider()?.trim()?.lowercase(Locale.ROOT)
                    if (!actualMd5.isNullOrEmpty() &&
                        sizeMatches.any { it.md5?.trim()?.lowercase(Locale.ROOT) == actualMd5 }
                    ) {
                        return true
                    }
                }
            }
            return false
        }

        /** 构造防重复首筛的文件指纹（path|size|mtime） */
        fun buildScreenFingerprint(path: String, size: Long, modifiedMs: Long): String =
            "${normalizeMatchPath(path)}|$size|$modifiedMs"

        /**
         * 纯 Kotlin 自动首筛跳过判定：
         * 1. 当前处于隐私空间安全舱（含临时显示/占位）
         * 2. 正处于本服务自身写盘/删除触发的 8 秒防自毁窗口内
         * 3. 曾由用户主动从隐私空间移出还原（永久路径 + 内容指纹豁免，除非用户再次手动移入）
         * 4. 同路径+体积+mtime 已完成过首筛（防止应用重启/冷启动反复对旧图重复触发）
         */
        fun shouldSkipAutoScreen(
            path: String,
            size: Long,
            modifiedMs: Long,
            vaultOriginalPaths: Set<String>,
            restoredExemptPaths: Set<String>,
            screenedFingerprints: Set<String>,
            selfMutatingUntilMs: Long?,
            nowMs: Long = System.currentTimeMillis(),
            restoredExemptRecords: Collection<RestoredExemptRecord> = emptyList(),
            fileMd5Provider: () -> String? = { null }
        ): Boolean {
            val lower = normalizeMatchPath(path)
            if (lower.isEmpty()) return true
            if (lower in vaultOriginalPaths || vaultOriginalPaths.any { normalizeMatchPath(it) == lower }) return true
            if (selfMutatingUntilMs != null && nowMs < selfMutatingUntilMs) return true
            if (lower in restoredExemptPaths || restoredExemptPaths.any { normalizeMatchPath(it) == lower }) return true
            if (isPathOrContentExempt(path, size, fileMd5Provider, restoredExemptRecords)) return true
            if (size > 0L && buildScreenFingerprint(lower, size, modifiedMs) in screenedFingerprints) return true
            return false
        }

        /**
         * 纯 Kotlin 扫描隐私空间私有目录中存在但未在 `vault_index.json` 登记的孤儿 `.vault` 原图文件（用于异常中断自愈找回）。
         */
        fun findOrphanVaultFiles(vaultDirFiles: List<File>, indexedFileNames: Set<String>): List<File> =
            vaultDirFiles.filter { f ->
                f.isFile &&
                    f.name.endsWith(".vault", ignoreCase = true) &&
                    f.length() > 0L &&
                    f.name !in indexedFileNames
            }

        /** 纯 Kotlin 清单序列化（便于 JVM 单测） */
        fun serializeEntries(entries: List<VaultEntry>): String =
            gson.toJson(entries.mapNotNull { it.sanitized() })

        /** 纯 Kotlin 清单反序列化（Array 类型防 R8 泛型擦除 + 全字段空安全自愈清洗，兼容 v3.0.0 历史索引） */
        fun parseEntries(json: String?): List<VaultEntry> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                gson.fromJson(json, Array<VaultEntry>::class.java)
                    ?.mapNotNull { it?.sanitized() }
                    .orEmpty()
            }.getOrDefault(emptyList())
        }

        /** 纯 Kotlin 查找已过期的临时解冻条目（到期自动二次隐藏） */
        fun findExpiredTempReleases(entries: List<VaultEntry>, nowMs: Long): List<VaultEntry> =
            entries.filter { it.tempUnfrozenUntilMs > 0L && it.tempUnfrozenUntilMs <= nowMs }

        /** 纯 Kotlin 计算当前应从正常相册/搜索画报中严格隐藏的路径集合（锁定中且未在临时显示期内） */
        fun computeActiveLockedPaths(entries: List<VaultEntry>, nowMs: Long = System.currentTimeMillis()): Set<String> =
            entries
                .filterNot { it.isTemporarilyUnfrozen(nowMs) }
                .map { it.originalPath.lowercase(Locale.ROOT) }
                .toSet()

        /**
         * 纯 Kotlin 自动隐藏判定（支持幻影坦克双层 NSFW 策略，便于 JVM 单测）：
         * 返回 `(shouldHide, effectiveScore)`。
         */
        fun evaluateAutoHideDecision(
            tags: List<String>,
            baseNsfw: Float?,
            threshold: Float,
            phantomPolicy: PhantomTankHidePolicy
        ): Pair<Boolean, Float> {
            val blackNsfw = tags.firstOrNull { it.startsWith("PT黑底NSFW:") }
                ?.substringAfter(':')?.trim()?.toFloatOrNull()
            val whiteNsfw = tags.firstOrNull { it.startsWith("PT白底NSFW:") }
                ?.substringAfter(':')?.trim()?.toFloatOrNull()
            val isPhantom = blackNsfw != null ||
                whiteNsfw != null ||
                tags.any { it.startsWith("PT模式:") || it == "幻影坦克" }

            if (!isPhantom) {
                val s = baseNsfw ?: 0f
                return (s >= threshold) to s
            }
            val maxLayer = maxOf(blackNsfw ?: 0f, whiteNsfw ?: 0f, baseNsfw ?: 0f)
            return when (phantomPolicy) {
                PhantomTankHidePolicy.HIDE_ALL -> true to maxOf(maxLayer, threshold)
                PhantomTankHidePolicy.ANY_LAYER_NSFW -> (maxLayer >= threshold) to maxLayer
                PhantomTankHidePolicy.COVER_ONLY -> {
                    val coverScore = whiteNsfw ?: baseNsfw ?: 0f
                    (coverScore >= threshold) to coverScore
                }
                PhantomTankHidePolicy.IGNORE -> false to 0f
            }
        }

        fun formatDurationZh(seconds: Int): String {
            val s = seconds.coerceAtLeast(1)
            return when {
                s < 60 -> "${s}秒"
                s % 60 == 0 -> "${s / 60}分钟"
                else -> "${s / 60}分${s % 60}秒"
            }
        }
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val screenMutex = Mutex()
    private val relockJobs = ConcurrentHashMap<String, Job>()
    private val recentObservedPaths = ConcurrentHashMap<String, Long>()
    private val inFlightScreenPaths = ConcurrentHashMap.newKeySet<String>()
    private val selfMutatingPaths = ConcurrentHashMap<String, Long>()
    @Volatile
    private var pendingInspectUri: Uri? = null
    @Volatile
    private var pendingInspectRequested = false
    private var inspectWorkerJob: Job? = null

    private val vaultRootDir: File
        get() = File(context.filesDir, "privacy_vault").apply {
            if (!exists()) mkdirs()
            val noMedia = File(this, ".nomedia")
            if (!noMedia.exists()) runCatching { noMedia.createNewFile() }
        }

    private val vaultItemsDir: File
        get() = File(vaultRootDir, "items").apply { if (!exists()) mkdirs() }

    private val indexFile: File
        get() = File(vaultRootDir, "vault_index.json")

    private val exemptFile: File
        get() = File(vaultRootDir, "vault_exempt.json")

    private val exemptLock = Any()

    private val _config = MutableStateFlow(readConfigFromPrefs())
    val configFlow: StateFlow<PrivacyShieldConfig> = _config.asStateFlow()

    private val _entries = MutableStateFlow<List<VaultEntry>>(emptyList())
    val entriesFlow: StateFlow<List<VaultEntry>> = _entries.asStateFlow()

    private val _recentScreenLogs = MutableStateFlow<List<FastScreenLogEntry>>(emptyList())
    val recentScreenLogsFlow: StateFlow<List<FastScreenLogEntry>> = _recentScreenLogs.asStateFlow()

    // 安全舱发生任何显隐/移出/占位变动时发射受影响路径，供 FileRepository / Coil 实时刷新
    private val _mutatedPathsFlow = MutableSharedFlow<Set<String>>(extraBufferCapacity = 32)
    val mutatedPathsFlow: SharedFlow<Set<String>> = _mutatedPathsFlow.asSharedFlow()

    private var mediaObserver: ContentObserver? = null

    init {
        // 同步预加载已有清单，保证首页首帧查询立即感知 activeLockedPaths()
        runCatching { _entries.value = loadEntriesInternal() }
        scope.launch {
            mutex.withLock { recoverOrphanedVaultFilesLocked() }
            enforceExpiredTemporaryReleases()
            syncMediaObserver()
        }
    }

    private fun readConfigFromPrefs(): PrivacyShieldConfig = PrivacyShieldConfig(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        isolationMode = VaultIsolationMode.fromKey(prefs.getString(KEY_MODE, VaultIsolationMode.SEAMLESS_ISOLATION.key)),
        nsfwThreshold = prefs.getFloat(KEY_THRESHOLD, 0.75f).coerceIn(0.10f, 0.98f),
        followGalleryThreshold = prefs.getBoolean(KEY_FOLLOW_GALLERY_THRESHOLD, true),
        watchNewMedia = prefs.getBoolean(KEY_WATCH_NEW, true),
        defaultTempReleaseSec = prefs.getInt(KEY_TEMP_RELEASE_SEC, 60).coerceIn(MIN_TEMP_RELEASE_SEC, MAX_TEMP_RELEASE_SEC),
        phantomTankPolicy = PhantomTankHidePolicy.fromKey(prefs.getString(KEY_PHANTOM_POLICY, PhantomTankHidePolicy.ANY_LAYER_NSFW.key)),
        preventScreenshots = prefs.getBoolean(KEY_PREVENT_SCREENSHOTS, true),
        preferredScreenerPkgId = prefs.getString(KEY_SCREENER_PKG_ID, null)?.takeIf { it.isNotBlank() }
    )

    fun currentConfig(): PrivacyShieldConfig = _config.value

    /**
     * 当前处于「锁定隐藏中（非临时显示中）」的原始路径集合（小写归一化）。
     * AI 相册助手首页与搜索画报统一过滤该集合，彻底杜绝占位替换图冲顶或切黑底不显影！
     */
    fun activeLockedPaths(nowMs: Long = System.currentTimeMillis()): Set<String> =
        computeActiveLockedPaths(_entries.value, nowMs)

    /** 安全舱清单中登记的全部原始路径集合（含临时显示中），供存储死链清理做白名单保护 */
    fun allVaultOriginalPaths(): Set<String> =
        _entries.value.map { normalizeMatchPath(it.originalPath) }.filter { it.isNotEmpty() }.toSet()

    /** 历史移出还原过的父目录集合，供本地相册补充扫描确保早期/非标准目录还原后 100% 可见 */
    fun restoredDirectories(): Set<String> =
        prefs.getStringSet(KEY_RESTORED_DIRS, emptySet()).orEmpty()

    private fun rememberRestoredDirectory(dirPath: String?) {
        val clean = dirPath?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return
        val existing = prefs.getStringSet(KEY_RESTORED_DIRS, emptySet()).orEmpty().toMutableSet()
        if (existing.add(clean)) {
            prefs.edit().putStringSet(KEY_RESTORED_DIRS, existing.take(48).toSet()).apply()
        }
    }

    suspend fun resolveEffectiveThreshold(): Float {
        val cfg = _config.value
        return if (cfg.followGalleryThreshold) {
            runCatching { configRepository.loadConfig().nsfwThreshold }.getOrDefault(cfg.nsfwThreshold)
                .coerceIn(0.10f, 0.98f)
        } else {
            cfg.nsfwThreshold.coerceIn(0.10f, 0.98f)
        }
    }

    fun updateConfig(
        enabled: Boolean = _config.value.enabled,
        isolationMode: VaultIsolationMode = _config.value.isolationMode,
        nsfwThreshold: Float = _config.value.nsfwThreshold,
        followGalleryThreshold: Boolean = _config.value.followGalleryThreshold,
        watchNewMedia: Boolean = _config.value.watchNewMedia,
        defaultTempReleaseSec: Int = _config.value.defaultTempReleaseSec,
        phantomTankPolicy: PhantomTankHidePolicy = _config.value.phantomTankPolicy,
        preventScreenshots: Boolean = _config.value.preventScreenshots,
        preferredScreenerPkgId: String? = _config.value.preferredScreenerPkgId
    ) {
        val next = PrivacyShieldConfig(
            enabled = enabled,
            isolationMode = isolationMode,
            nsfwThreshold = nsfwThreshold.coerceIn(0.10f, 0.98f),
            followGalleryThreshold = followGalleryThreshold,
            watchNewMedia = watchNewMedia,
            defaultTempReleaseSec = defaultTempReleaseSec.coerceIn(MIN_TEMP_RELEASE_SEC, MAX_TEMP_RELEASE_SEC),
            phantomTankPolicy = phantomTankPolicy,
            preventScreenshots = preventScreenshots,
            preferredScreenerPkgId = preferredScreenerPkgId?.takeIf { it.isNotBlank() }
        )
        prefs.edit()
            .putBoolean(KEY_ENABLED, next.enabled)
            .putString(KEY_MODE, next.isolationMode.key)
            .putFloat(KEY_THRESHOLD, next.nsfwThreshold)
            .putBoolean(KEY_FOLLOW_GALLERY_THRESHOLD, next.followGalleryThreshold)
            .putBoolean(KEY_WATCH_NEW, next.watchNewMedia)
            .putInt(KEY_TEMP_RELEASE_SEC, next.defaultTempReleaseSec)
            .putString(KEY_PHANTOM_POLICY, next.phantomTankPolicy.key)
            .putBoolean(KEY_PREVENT_SCREENSHOTS, next.preventScreenshots)
            .putString(KEY_SCREENER_PKG_ID, next.preferredScreenerPkgId ?: "")
            .apply()
        _config.value = next
        syncMediaObserver()
    }

    /**
     * 切换「彻底隐藏 / 占位替换」时立即同步迁移所有已锁定条目，并严格保留每张图的原始拍摄/修改时间。
     */
    suspend fun applyIsolationModeToExistingEntries(targetMode: VaultIsolationMode): Int = withContext(Dispatchers.IO) {
        updateConfig(isolationMode = targetMode)
        val mutated = mutableSetOf<String>()
        val count = mutex.withLock {
            val current = loadEntriesInternal().toMutableList()
            val now = System.currentTimeMillis()
            var updatedCount = 0
            for (i in current.indices) {
                val entry = current[i]
                if (entry.isTemporarilyUnfrozen(now)) {
                    current[i] = entry.copy(isolationMode = targetMode.key)
                    continue
                }
                val publicFile = File(entry.originalPath)
                val vaultFile = getVaultFile(entry)
                if (targetMode == VaultIsolationMode.DYNAMIC_CAMOUFLAGE) {
                    writeCamouflagePlaceholder(publicFile, vaultFile.takeIf { it.isFile })
                    val scannedUri = scanMediaFileAwait(publicFile.absolutePath)
                    applyOriginalTimestamps(
                        file = publicFile,
                        scannedUri = scannedUri,
                        dateTakenMs = entry.originalDateTakenMs,
                        modifiedMs = entry.originalModifiedMs
                    )
                } else {
                    purgePublicFileAndMediaStore(publicFile)
                }
                mutated.add(entry.originalPath)
                current[i] = entry.copy(isolationMode = targetMode.key)
                updatedCount++
            }
            if (current.isNotEmpty()) {
                saveEntriesInternal(current)
            }
            updatedCount
        }
        if (mutated.isNotEmpty()) {
            emitMutatedPaths(mutated)
        }
        count
    }

    fun getVaultFile(entry: VaultEntry): File = File(vaultItemsDir, entry.vaultFileName)

    fun findEntryByVaultPath(path: String): VaultEntry? {
        if (path.isBlank()) return null
        val fileName = File(path).name
        val list = _entries.value.ifEmpty { loadEntriesInternal() }
        return list.firstOrNull { entry ->
            getVaultFile(entry).absolutePath == path || entry.vaultFileName == fileName
        }
    }

    /**
     * 启动/停止对系统 MediaStore 新图写入的实时监听（ContentObserver 快速通道，防拍照/收图后立刻切微信打时间差）。
     */
    fun syncMediaObserver() {
        val cfg = _config.value
        val shouldWatch = cfg.enabled && cfg.watchNewMedia
        Handler(Looper.getMainLooper()).post {
            if (shouldWatch && mediaObserver == null) {
                if (prefs.getLong(KEY_LAST_SCREENED_SEC, 0L) <= 0L) {
                    prefs.edit().putLong(KEY_LAST_SCREENED_SEC, System.currentTimeMillis() / 1000L).apply()
                }
                val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean, uri: Uri?) {
                        super.onChange(selfChange, uri)
                        if (!_config.value.enabled || !_config.value.watchNewMedia) return
                        scheduleNewMediaInspection(uri)
                    }
                }
                runCatching {
                    context.contentResolver.registerContentObserver(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        true,
                        obs
                    )
                    mediaObserver = obs
                    Log.i(TAG, "Privacy Shield MediaStore ContentObserver registered")
                }
            } else if (!shouldWatch && mediaObserver != null) {
                runCatching {
                    context.contentResolver.unregisterContentObserver(mediaObserver!!)
                    mediaObserver = null
                    Log.i(TAG, "Privacy Shield MediaStore ContentObserver unregistered")
                }
            }
        }
    }

    private fun scheduleNewMediaInspection(changedUri: Uri?) {
        // 永不 cancel 正在进行中的扫图/移入协程！仅标记待查请求，由单个串行 Worker 合并防抖处理
        if (changedUri != null) {
            pendingInspectUri = changedUri
        }
        pendingInspectRequested = true
        if (inspectWorkerJob?.isActive == true) return
        inspectWorkerJob = scope.launch {
            while (pendingInspectRequested) {
                pendingInspectRequested = false
                val targetUri = pendingInspectUri
                pendingInspectUri = null
                // 防抖 320ms 等待相机/下载落盘完成（避免 IS_PENDING 期间空读）
                delay(320L)
                runCatching { inspectNewMediaStoreImages(targetUri) }
                    .onFailure { Log.w(TAG, "inspectNewMediaStoreImages failed", it) }
            }
        }
    }

    /**
     * App 回到前台时调用：补扫上次检查之后新增的已完成落盘（IS_PENDING=0）照片，兼顾退后台保底与零额外耗电。
     */
    suspend fun screenPendingNewImagesOnResume() {
        val cfg = _config.value
        if (!cfg.enabled || !cfg.watchNewMedia) return
        inspectNewMediaStoreImages(null)
    }

    private fun computeFileMd5(file: File): String? {
        if (!file.isFile) return null
        return runCatching {
            val digest = MessageDigest.getInstance("MD5")
            val buffer = ByteArray(64 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    digest.update(buffer, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    private fun readRestoredExemptRecordsLocked(): MutableList<RestoredExemptRecord> {
        val byPath = LinkedHashMap<String, RestoredExemptRecord>()
        if (exemptFile.isFile) {
            runCatching {
                val raw = exemptFile.readText(Charsets.UTF_8)
                gson.fromJson(raw, Array<RestoredExemptRecord>::class.java)?.forEach { rec ->
                    val norm = normalizeMatchPath(rec?.path)
                    if (norm.isNotEmpty()) {
                        byPath[norm] = rec.copy(
                            path = norm,
                            md5 = rec.md5?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
                        )
                    }
                }
            }
        }
        // 兼容迁移旧版 SharedPreferences 豁免路径，确保历史已移出图片不丢失豁免
        prefs.getStringSet(KEY_RESTORED_EXEMPT_PATHS, emptySet()).orEmpty().forEach { legacy ->
            val norm = normalizeMatchPath(legacy)
            if (norm.isNotEmpty() && norm !in byPath) {
                byPath[norm] = RestoredExemptRecord(path = norm)
            }
        }
        return byPath.values.toMutableList()
    }

    private fun saveRestoredExemptRecordsLocked(records: List<RestoredExemptRecord>) {
        val trimmed = records
            .filter { normalizeMatchPath(it.path).isNotEmpty() }
            .sortedBy { it.restoredAtMs }
            .takeLast(MAX_RESTORED_EXEMPT_ENTRIES)
        val tmp = File(vaultRootDir, "vault_exempt.json.tmp")
        tmp.writeText(gson.toJson(trimmed), Charsets.UTF_8)
        if (!tmp.renameTo(exemptFile)) {
            tmp.copyTo(exemptFile, overwrite = true)
            tmp.delete()
        }
        val pathSet = trimmed.map { normalizeMatchPath(it.path) }.filter { it.isNotEmpty() }.toSet()
        prefs.edit().putStringSet(KEY_RESTORED_EXEMPT_PATHS, pathSet).commit()
    }

    private fun readRestoredExemptRecords(): List<RestoredExemptRecord> =
        synchronized(exemptLock) { readRestoredExemptRecordsLocked() }

    private fun readRestoredExemptPaths(): Set<String> =
        readRestoredExemptRecords().map { normalizeMatchPath(it.path) }.filter { it.isNotEmpty() }.toSet()

    private fun addRestoredExemptRecord(vararg paths: String, size: Long = 0L, md5: String? = null) {
        val cleanPaths = paths.map { normalizeMatchPath(it) }.filter { it.isNotEmpty() }.distinct()
        if (cleanPaths.isEmpty()) return
        val cleanMd5 = md5?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val now = System.currentTimeMillis()
        synchronized(exemptLock) {
            val list = readRestoredExemptRecordsLocked()
            val byPath = LinkedHashMap<String, RestoredExemptRecord>()
            list.forEach { rec ->
                val norm = normalizeMatchPath(rec.path)
                if (norm.isNotEmpty()) byPath[norm] = rec
            }
            for (p in cleanPaths) {
                val prev = byPath[p]
                byPath[p] = RestoredExemptRecord(
                    path = p,
                    size = if (size > 0L) size else (prev?.size ?: 0L),
                    md5 = cleanMd5 ?: prev?.md5,
                    restoredAtMs = now
                )
            }
            saveRestoredExemptRecordsLocked(byPath.values.toList())
        }
    }

    private fun removeRestoredExemptRecord(path: String, size: Long = 0L, md5: String? = null) {
        val normPath = normalizeMatchPath(path)
        val normMd5 = md5?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        if (normPath.isEmpty() && normMd5 == null) return
        synchronized(exemptLock) {
            val list = readRestoredExemptRecordsLocked()
            val filtered = list.filterNot { rec ->
                val pathMatch = normPath.isNotEmpty() && normalizeMatchPath(rec.path) == normPath
                val contentMatch = normMd5 != null && size > 0L &&
                    rec.size == size && rec.md5?.trim()?.lowercase(Locale.ROOT) == normMd5
                pathMatch || contentMatch
            }
            if (filtered.size != list.size) {
                saveRestoredExemptRecordsLocked(filtered)
            }
        }
    }

    private fun isPathOrContentRestoredExempt(path: String, fileSize: Long = -1L): Boolean {
        val records = readRestoredExemptRecords()
        if (records.isEmpty()) return false
        val file = File(path)
        val actualSize = when {
            fileSize > 0L -> fileSize
            file.isFile -> file.length()
            else -> 0L
        }
        return isPathOrContentExempt(
            path = path,
            fileSize = actualSize,
            fileMd5Provider = { computeFileMd5(file) },
            records = records
        )
    }

    /** 供本地防上云防火墙共享查询：检查路径/内容是否已被用户标为「误判永久豁免」。 */
    fun isExemptFromAutoGuard(path: String, fileSize: Long = -1L): Boolean =
        isPathOrContentRestoredExempt(path, fileSize)

    /** 供审核队列「标记误判并永久放行」直接写入统一永久豁免白名单。 */
    fun markUserExempt(path: String, size: Long = 0L) {
        val file = File(path)
        val effSize = if (size > 0L) size else if (file.isFile) file.length() else 0L
        val md5 = if (file.isFile && effSize > 0L) computeFileMd5(file) else null
        addRestoredExemptRecord(path, size = effSize, md5 = md5)
    }

    /** 当前永久豁免白名单条数（供设置页展示与清理）。 */
    fun getRestoredExemptCount(): Int = readRestoredExemptRecords().size

    /** 清空全部永久豁免记录（用户主动重置时调用）。 */
    fun clearAllRestoredExemptions() {
        synchronized(exemptLock) {
            saveRestoredExemptRecordsLocked(emptyList())
        }
    }

    private fun readScreenedFingerprints(): Set<String> =
        prefs.getStringSet(KEY_SCREENED_FINGERPRINTS, emptySet()).orEmpty()

    private fun recordScreenedFingerprint(path: String, size: Long, modifiedMs: Long) {
        if (size <= 0L) return
        val fp = buildScreenFingerprint(path, size, modifiedMs)
        val existing = prefs.getStringSet(KEY_SCREENED_FINGERPRINTS, emptySet()).orEmpty()
        if (fp in existing) return
        val next = (existing.toList() + fp).takeLast(MAX_SCREENED_FINGERPRINT_ENTRIES).toSet()
        prefs.edit().putStringSet(KEY_SCREENED_FINGERPRINTS, next).apply()
    }

    private fun markSelfMutatingPath(path: String) {
        val lower = normalizeMatchPath(path)
        if (lower.isNotEmpty()) {
            selfMutatingPaths[lower] = System.currentTimeMillis() + SELF_MUTATION_SUPPRESS_MS
        }
    }

    private fun pruneExpiredSelfMutations(nowMs: Long = System.currentTimeMillis()) {
        selfMutatingPaths.entries.removeIf { it.value <= nowMs }
    }

    private fun appendScreenLog(entry: FastScreenLogEntry) {
        val next = (listOf(entry) + _recentScreenLogs.value).take(MAX_SCREEN_LOG_ENTRIES)
        _recentScreenLogs.value = next
    }

    /**
     * 精准增量检测新入库 MediaStore 的本地照片（过滤 IS_PENDING=1、防并发重入与重启重复筛查、自触发路径 8 秒静默）。
     */
    private suspend fun inspectNewMediaStoreImages(changedUri: Uri?) = screenMutex.withLock {
        val cfg = _config.value
        if (!cfg.enabled || !cfg.watchNewMedia) return@withLock
        pruneExpiredSelfMutations()

        val candidatePaths = LinkedHashSet<String>()
        val lastSec = prefs.getLong(KEY_LAST_SCREENED_SEC, (System.currentTimeMillis() / 1000L) - 30L)
        var maxSeenSec = lastSec

        // 1. 优先精确解析 onChange(uri) 指向的单张 MediaStore 记录
        if (changedUri != null && changedUri.toString().startsWith(MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString())) {
            runCatching {
                val cols = buildList {
                    add(MediaStore.Images.Media.DATA)
                    add(MediaStore.Images.Media.DATE_ADDED)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(MediaStore.Images.Media.IS_PENDING)
                }.toTypedArray()
                context.contentResolver.query(changedUri, cols, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val pending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val pIdx = c.getColumnIndex(MediaStore.Images.Media.IS_PENDING)
                            if (pIdx >= 0) c.getInt(pIdx) else 0
                        } else 0
                        if (pending == 0) {
                            val dIdx = c.getColumnIndex(MediaStore.Images.Media.DATA)
                            val tIdx = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                            val p = if (dIdx >= 0) c.getString(dIdx) else null
                            val sec = if (tIdx >= 0) c.getLong(tIdx) else 0L
                            if (!p.isNullOrBlank()) candidatePaths.add(p)
                            if (sec > maxSeenSec) maxSeenSec = sec
                        }
                    }
                }
            }
        }

        // 2. 增量拉取自上次游标以来的最新照片（最多 12 张，防止连拍或后台切回漏检）
        runCatching {
            val cols = arrayOf(MediaStore.Images.Media.DATA, MediaStore.Images.Media.DATE_ADDED)
            val sel = buildString {
                append("${MediaStore.Images.Media.DATE_ADDED} >= ?")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    append(" AND ${MediaStore.Images.Media.IS_PENDING} = 0")
                }
            }
            val args = arrayOf(lastSec.coerceAtLeast(0L).toString())
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                cols,
                sel,
                args,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val dIdx = c.getColumnIndex(MediaStore.Images.Media.DATA)
                val tIdx = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                var count = 0
                while (c.moveToNext() && count < 12) {
                    val p = if (dIdx >= 0) c.getString(dIdx) else null
                    val sec = if (tIdx >= 0) c.getLong(tIdx) else 0L
                    if (!p.isNullOrBlank()) {
                        candidatePaths.add(p)
                        count++
                    }
                    if (sec > maxSeenSec) maxSeenSec = sec
                }
            }
        }

        if (maxSeenSec > lastSec) {
            // 游标向前推进至 maxSeenSec + 1，避免同一秒照片在下次冷启动时被重复扫描
            prefs.edit().putLong(KEY_LAST_SCREENED_SEC, maxSeenSec + 1L).apply()
        }
        if (candidatePaths.isEmpty()) return@withLock

        for (path in candidatePaths) {
            screenSingleNewPhoto(path, cfg)
        }
    }

    private suspend fun screenSingleNewPhoto(latestPath: String, cfg: PrivacyShieldConfig) {
        val file = File(latestPath)
        if (!file.isFile) return
        val normKey = normalizeMatchPath(latestPath)
        val initialSize = file.length()
        val initialMtime = file.lastModified()
        val initialExemptRecords = readRestoredExemptRecords()
        if (shouldSkipAutoScreen(
                path = latestPath,
                size = initialSize,
                modifiedMs = initialMtime,
                vaultOriginalPaths = allVaultOriginalPaths(),
                restoredExemptPaths = initialExemptRecords.map { normalizeMatchPath(it.path) }.toSet(),
                screenedFingerprints = readScreenedFingerprints(),
                selfMutatingUntilMs = selfMutatingPaths[normKey],
                restoredExemptRecords = initialExemptRecords,
                fileMd5Provider = { computeFileMd5(file) }
            )
        ) {
            return
        }
        if (!inFlightScreenPaths.add(normKey)) return
        try {
            val now = System.currentTimeMillis()
            val lastSeen = recentObservedPaths[normKey] ?: 0L
            if (now - lastSeen < 12_000L) return

            // 确认文件已稳定写完（防 0 字节或半写入 JPEG 触发误判并错锁 12 秒）
            val len1 = file.length()
            if (len1 < 2048L) {
                delay(260L)
                if (!file.isFile || file.length() < 2048L) return
            } else {
                delay(120L)
                if (!file.isFile || file.length() != len1) {
                    delay(240L)
                    if (!file.isFile || file.length() < 2048L) return
                }
            }
            val finalSize = file.length()
            val finalMtime = file.lastModified()
            // 等待落盘后再二次复核跳过表，防止等待期间恰好被用户操作
            val finalExemptRecords = readRestoredExemptRecords()
            if (shouldSkipAutoScreen(
                    path = latestPath,
                    size = finalSize,
                    modifiedMs = finalMtime,
                    vaultOriginalPaths = allVaultOriginalPaths(),
                    restoredExemptPaths = finalExemptRecords.map { normalizeMatchPath(it.path) }.toSet(),
                    screenedFingerprints = readScreenedFingerprints(),
                    selfMutatingUntilMs = selfMutatingPaths[normKey],
                    restoredExemptRecords = finalExemptRecords,
                    fileMd5Provider = { computeFileMd5(file) }
                )
            ) {
                return
            }
            recentObservedPaths[normKey] = System.currentTimeMillis()

            val t0 = System.currentTimeMillis()
            val threshold = resolveEffectiveThreshold()

            // 1. 优先复用 Room 已有识别分与幻影坦克双层标签
            val existingRow = runCatching { database.imageResultDao().getResultByPath(latestPath) }.getOrNull()
            if (existingRow != null && existingRow.nsfw != null) {
                val rowTags = parseTagsJson(existingRow.tagsJson)
                val (shouldHide, effScore) = evaluateAutoHideDecision(rowTags, existingRow.nsfw, threshold, cfg.phantomTankPolicy)
                val elapsed = System.currentTimeMillis() - t0
                if (shouldHide) {
                    val qRes = quarantineImage(latestPath, effScore, isManualAction = false)
                    if (qRes.isSuccess) {
                        recordScreenedFingerprint(latestPath, finalSize, finalMtime)
                        appendScreenLog(FastScreenLogEntry(System.currentTimeMillis(), file.name, "已有分析记录", elapsed, effScore, "已自动隐藏"))
                    } else {
                        appendScreenLog(FastScreenLogEntry(System.currentTimeMillis(), file.name, "已有分析记录", elapsed, effScore, "移入失败已保留原图"))
                    }
                } else {
                    recordScreenedFingerprint(latestPath, finalSize, finalMtime)
                    appendScreenLog(FastScreenLogEntry(System.currentTimeMillis(), file.name, "已有分析记录", elapsed, effScore, "安全放行"))
                }
                return
            }

            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return
            val ext = file.extension.lowercase()
            val isPotentialPhantom = ext == "png" || ext == "webp" || ext == "gif" || ext == "avif" || ext == "jxl"
            val phantomDetected = if (isPotentialPhantom && cfg.phantomTankPolicy != PhantomTankHidePolicy.IGNORE) {
                runCatching { PhantomTankDetector.detect(bytes, isGif = ext == "gif").isPhantomTank }.getOrDefault(false)
            } else false

            if (phantomDetected && cfg.phantomTankPolicy == PhantomTankHidePolicy.HIDE_ALL) {
                val qRes = quarantineImage(latestPath, threshold, isManualAction = false)
                if (qRes.isSuccess) {
                    recordScreenedFingerprint(latestPath, finalSize, finalMtime)
                }
                appendScreenLog(
                    FastScreenLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        fileName = file.name,
                        modelName = "幻影坦克字节探测",
                        elapsedMs = System.currentTimeMillis() - t0,
                        score = threshold,
                        outcome = if (qRes.isSuccess) "幻影坦克强制隐藏" else "移入失败已保留原图"
                    )
                )
                return
            }

            // 2. 显式选择首筛模型：工作台选定 → 专职轻量 NSFW → 设置激活 ONNX → 任意已装 ONNX
            val allPackages = runCatching { localOnnxClassifierService.listPackages() }.getOrDefault(emptyList())
            val activeAppOnnxId = runCatching { configRepository.loadConfig().activeOnnxPackageId }.getOrNull()
            val screenerPkg = LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(
                packages = allPackages,
                preferredId = cfg.preferredScreenerPkgId,
                activeAppOnnxId = activeAppOnnxId
            )
            if (screenerPkg == null) {
                appendScreenLog(
                    FastScreenLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        fileName = file.name,
                        modelName = "未安装本地模型",
                        elapsedMs = System.currentTimeMillis() - t0,
                        score = null,
                        outcome = "未配置 ONNX 模型，已跳过"
                    )
                )
                return
            }

            val fastScore = runCatching {
                if (phantomDetected && ext != "gif") {
                    val blackBytes = PhantomTankDetector.composeStaticOnBackground(bytes, Color.BLACK)
                    val whiteBytes = PhantomTankDetector.composeStaticOnBackground(bytes, Color.WHITE)
                    val inputs = buildList {
                        if (blackBytes != null) add("$latestPath#pt_black" to blackBytes)
                        if (whiteBytes != null) add("$latestPath#pt_white" to whiteBytes)
                    }.ifEmpty { listOf(latestPath to bytes) }
                    val preds = localOnnxClassifierService.classifyImages(screenerPkg.id, inputs)
                    val bScore = if (blackBytes != null) preds.getOrNull(0)?.result?.nsfw ?: 0f else 0f
                    val wScore = when {
                        blackBytes != null && whiteBytes != null -> preds.getOrNull(1)?.result?.nsfw ?: 0f
                        whiteBytes != null -> preds.getOrNull(0)?.result?.nsfw ?: 0f
                        else -> 0f
                    }
                    when (cfg.phantomTankPolicy) {
                        PhantomTankHidePolicy.COVER_ONLY -> wScore
                        PhantomTankHidePolicy.IGNORE -> 0f
                        else -> maxOf(bScore, wScore)
                    }
                } else {
                    val preds = localOnnxClassifierService.classifyImages(
                        packageId = screenerPkg.id,
                        images = listOf(latestPath to bytes)
                    )
                    preds.firstOrNull()?.result?.nsfw
                }
            }.getOrNull()

            val elapsed = System.currentTimeMillis() - t0
            if (fastScore == null) {
                appendScreenLog(FastScreenLogEntry(System.currentTimeMillis(), file.name, screenerPkg.name, elapsed, null, "推理失败已跳过"))
                return
            }

            recordScreenedFingerprint(latestPath, finalSize, finalMtime)
            if (fastScore >= threshold) {
                Log.i(TAG, "Fast ONNX shield (${screenerPkg.name}) intercepted NSFW ($fastScore, ${elapsed}ms): ${file.name}")
                val qRes = quarantineImage(latestPath, fastScore, isManualAction = false)
                appendScreenLog(
                    FastScreenLogEntry(
                        System.currentTimeMillis(),
                        file.name,
                        screenerPkg.name,
                        elapsed,
                        fastScore,
                        if (qRes.isSuccess) "已自动隐藏" else "移入失败已保留原图"
                    )
                )
            } else {
                appendScreenLog(FastScreenLogEntry(System.currentTimeMillis(), file.name, screenerPkg.name, elapsed, fastScore, "安全放行"))
            }
        } finally {
            inFlightScreenPaths.remove(normKey)
        }
    }

    /**
     * AI 分类完成后自动回调：根据统一阈值与幻影坦克双层策略判断是否自动移入隐私空间。
     */
    suspend fun maybeAutoQuarantineAfterClassification(
        imagePath: String,
        nsfwScore: Float,
        tags: List<String> = emptyList()
    ): Boolean {
        val cfg = _config.value
        if (!cfg.enabled || imagePath.startsWith("alist://")) return false
        if (isPathOrContentRestoredExempt(imagePath)) return false
        val threshold = resolveEffectiveThreshold()
        val (shouldHide, effScore) = evaluateAutoHideDecision(tags, nsfwScore, threshold, cfg.phantomTankPolicy)
        if (!shouldHide) return false
        return quarantineImage(imagePath, effScore, isManualAction = false).isSuccess
    }

    /**
     * 将单张敏感图片移入 App 私有安全舱：
     * - 全程包裹 NonCancellable（绝不因协程取消导致“删了原图没写索引”丢图）
     * - 严格采用「复制到安全舱 -> 字节校验 -> 写前落盘 vault_index.json -> 标记防自毁窗 -> 再清理原图/写占位」事务顺序。
     */
    suspend fun quarantineImage(
        sourcePath: String,
        nsfwScore: Float,
        modeOverride: VaultIsolationMode? = null,
        isManualAction: Boolean = true,
        vaultBucket: VaultBucket? = null,
        guardEvidenceJson: String? = null,
        categoryOverride: String? = null,
        tagsOverride: List<String>? = null,
        descriptionOverride: String? = null
    ): Result<VaultEntry> = withContext(NonCancellable + Dispatchers.IO) {
        val res = mutex.withLock {
            runCatching {
                require(!sourcePath.startsWith("alist://")) { "仅支持隔离本机存储文件" }
                val srcFile = File(sourcePath)
                require(srcFile.exists() && srcFile.isFile) { "源文件不存在：$sourcePath" }
                val mode = modeOverride ?: _config.value.isolationMode

                val srcSize = srcFile.length()
                if (isManualAction) {
                    // 仅当用户显式手动移入时，才撤销历史移出豁免标记
                    val needMd5 = srcSize > 0L && readRestoredExemptRecords().any { it.size == srcSize && !it.md5.isNullOrBlank() }
                    val md5 = if (needMd5) computeFileMd5(srcFile) else null
                    removeRestoredExemptRecord(srcFile.absolutePath, srcSize, md5)
                } else {
                    require(!isPathOrContentRestoredExempt(srcFile.absolutePath, srcSize)) {
                        "该图片曾由用户从隐私空间移出，已永久豁免自动隐藏"
                    }
                }

                val current = loadEntriesInternal().toMutableList()
                current.firstOrNull { it.originalPath.equals(sourcePath, ignoreCase = true) }?.let { existing ->
                    markSelfMutatingPath(existing.originalPath)
                    relockExistingEntryLocked(existing, current)
                    return@runCatching existing
                }

                val entryId = UUID.randomUUID().toString()
                val ext = srcFile.extension.lowercase().ifBlank { "jpg" }
                val vaultFileName = "${entryId}.${ext}.vault"
                val vaultFile = File(vaultItemsDir, vaultFileName)
                val origSize = srcFile.length()
                require(origSize > 0L) { "源文件为空，拒绝移入：$sourcePath" }
                val (origDateTakenMs, origModifiedMs) = readOriginalTimestamps(srcFile)

                // 读取 Room 中已有标签/分类/描述快照，确保进入隐藏相册后元数据完整不丢失
                val dbRow = runCatching { database.imageResultDao().getResultByPath(srcFile.absolutePath) }.getOrNull()
                val snapTags = dbRow?.tagsJson?.let { parseTagsJson(it) }.orEmpty()

                // 1. 原子级字节校验复制到 App 私有安全舱，并保留安全舱文件 mtime
                srcFile.copyTo(vaultFile, overwrite = true)
                require(vaultFile.exists() && vaultFile.length() == origSize) {
                    runCatching { vaultFile.delete() }
                    "安全舱写入校验失败，原图保持未动"
                }
                if (origModifiedMs > 0L) {
                    runCatching { vaultFile.setLastModified(origModifiedMs) }
                }

                // 2. Write-Ahead 写前持久化索引：即便后续删除原图或进程意外中断，安全舱索引也 100% 在盘！
                val resolvedBucket = vaultBucket ?: if (isManualAction && nsfwScore < 0.45f) VaultBucket.MANUAL else VaultBucket.PRIVACY_NSFW
                val mergedSnapTags = if (!tagsOverride.isNullOrEmpty()) {
                    (tagsOverride + snapTags).distinct().take(12)
                } else {
                    snapTags
                }
                val entry = VaultEntry(
                    id = entryId,
                    originalPath = srcFile.absolutePath,
                    vaultFileName = vaultFileName,
                    displayName = srcFile.name,
                    nsfwScore = if (vaultBucket == VaultBucket.IMPORTANT_DOC) nsfwScore else (dbRow?.nsfw ?: nsfwScore),
                    quarantinedAtMs = System.currentTimeMillis(),
                    isolationMode = mode.key,
                    tempUnfrozenUntilMs = 0L,
                    originalSize = origSize,
                    originalModifiedMs = origModifiedMs,
                    originalDateTakenMs = origDateTakenMs,
                    savedCategory = categoryOverride?.takeIf { it.isNotBlank() } ?: dbRow?.category,
                    savedSubcategory = dbRow?.subcategory,
                    savedTags = mergedSnapTags,
                    savedDescription = descriptionOverride?.takeIf { it.isNotBlank() } ?: dbRow?.description,
                    savedMd5 = dbRow?.md5,
                    vaultBucket = resolvedBucket.key,
                    guardEvidenceJson = guardEvidenceJson?.takeIf { it.isNotBlank() }
                )
                current.add(0, entry)
                saveEntriesInternal(current)

                // 3. 标记 8 秒防自毁静音窗，再执行公开路径隔离/占位替换
                markSelfMutatingPath(srcFile.absolutePath)
                if (mode == VaultIsolationMode.DYNAMIC_CAMOUFLAGE) {
                    writeCamouflagePlaceholder(srcFile, vaultFile)
                    val scannedUri = scanMediaFileAwait(srcFile.absolutePath)
                    applyOriginalTimestamps(
                        file = srcFile,
                        scannedUri = scannedUri,
                        dateTakenMs = origDateTakenMs,
                        modifiedMs = origModifiedMs
                    )
                } else {
                    purgePublicFileAndMediaStore(srcFile)
                }
                entry
            }
        }
        if (res.isSuccess) {
            emitMutatedPaths(setOf(res.getOrThrow().originalPath))
        }
        res
    }

    /**
     * 一键扫描全库所有符合阈值与幻影坦克策略的本机图片并全部移入隐私空间。
     */
    suspend fun quarantineAllDetectedNsfw(thresholdOverride: Float? = null): Int = withContext(Dispatchers.IO) {
        val threshold = (thresholdOverride ?: resolveEffectiveThreshold()).coerceIn(0.10f, 0.98f)
        val policy = _config.value.phantomTankPolicy
        val lockedPaths = allVaultOriginalPaths()
        val exemptRecords = readRestoredExemptRecords()
        val candidates = runCatching {
            database.imageResultDao().getAllImages()
        }.getOrDefault(emptyList())
            .mapNotNull { row ->
                if (row.imagePath.startsWith("alist://") ||
                    normalizeMatchPath(row.imagePath) in lockedPaths ||
                    !File(row.imagePath).isFile
                ) return@mapNotNull null
                val f = File(row.imagePath)
                if (isPathOrContentExempt(row.imagePath, f.length(), { computeFileMd5(f) }, exemptRecords)) {
                    return@mapNotNull null
                }
                val tags = parseTagsJson(row.tagsJson)
                val (shouldHide, effScore) = evaluateAutoHideDecision(tags, row.nsfw, threshold, policy)
                if (shouldHide) row.imagePath to effScore else null
            }

        var count = 0
        for ((path, score) in candidates) {
            if (quarantineImage(path, score, isManualAction = false).isSuccess) {
                count++
            }
        }
        count
    }

    /**
     * 更新隐私空间内单张照片的分类/标签/描述，同步写入 Room（按 originalPath）与安全舱 JSON 快照。
     */
    suspend fun updateVaultEntryMetadata(
        entryId: String,
        category: String,
        subcategory: String?,
        tags: List<String>,
        nsfw: Float,
        description: String?
    ): Result<VaultEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val current = loadEntriesInternal().toMutableList()
                val idx = current.indexOfFirst { it.id == entryId }
                require(idx >= 0) { "安全舱中未找到该记录" }
                val entry = current[idx]
                val cleanCat = category.trim().ifBlank { "未分类" }
                val cleanSub = subcategory?.trim()?.takeIf { it.isNotEmpty() }
                val cleanDesc = description?.trim()?.takeIf { it.isNotEmpty() }
                val cleanTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                val updated = entry.copy(
                    nsfwScore = nsfw,
                    savedCategory = cleanCat,
                    savedSubcategory = cleanSub,
                    savedTags = cleanTags,
                    savedDescription = cleanDesc
                )
                current[idx] = updated
                saveEntriesInternal(current)

                // 同步更新或补建 Room 记录
                val dao = database.imageResultDao()
                val existing = dao.getResultByPath(entry.originalPath)
                val tagsJson = gson.toJson(cleanTags)
                if (existing != null) {
                    dao.updateMetadata(
                        path = entry.originalPath,
                        category = cleanCat,
                        subcategory = cleanSub,
                        tagsJson = tagsJson,
                        nsfw = nsfw,
                        description = cleanDesc
                    )
                } else {
                    dao.insert(
                        ImageResultEntity(
                            id = UUID.randomUUID().toString(),
                            taskId = null,
                            imagePath = entry.originalPath,
                            status = "completed",
                            processedAt = System.currentTimeMillis().toString(),
                            category = cleanCat,
                            subcategory = cleanSub,
                            tagsJson = tagsJson,
                            description = cleanDesc,
                            confidence = 1f,
                            nsfw = nsfw,
                            size = entry.originalSize,
                            md5 = entry.savedMd5,
                            organized = false
                        )
                    )
                }
                updated
            }
        }
    }

    private fun parseTagsJson(tagsJson: String?): List<String> {
        if (tagsJson.isNullOrBlank()) return emptyList()
        return runCatching {
            gson.fromJson(tagsJson, Array<String>::class.java)?.filterNotNull().orEmpty()
        }.getOrDefault(emptyList())
    }

    /**
     * 永久还原图片到公有相册目录：
     * - 严格校验安全舱备份存在且完整后才移除索引、最后删安全舱副本；
     * - 原父目录若受权限/路径失效限制，自动兜底到 `Pictures/AIAlbumRestored`（绝不 silently 删除索引丢图）；
     * - 永久加入移出豁免列表 + 8 秒自触发静音，彻底防止 MediaScanner 刚扫描完就被自动首筛反手二次隐藏丢失！
     */
    suspend fun restoreImage(entryId: String): Result<File> = withContext(NonCancellable + Dispatchers.IO) {
        relockJobs.remove(entryId)?.cancel()
        var restoredPath: String? = null
        val res = mutex.withLock {
            runCatching {
                val current = loadEntriesInternal().toMutableList()
                val idx = current.indexOfFirst { it.id == entryId }
                require(idx >= 0) { "安全舱中未找到该记录" }
                val entry = current[idx]
                val vaultFile = getVaultFile(entry)
                require(vaultFile.exists() && vaultFile.isFile && vaultFile.length() > 0L) {
                    "安全舱备份文件不存在或为空，已保留记录以防丢失"
                }
                val expectedSize = vaultFile.length()
                val contentMd5 = entry.savedMd5?.takeIf { it.isNotBlank() } ?: computeFileMd5(vaultFile)
                // 写入公有存储之前即刻写入持久豁免，避免文件刚落地瞬间被 MediaStore 监听误抓回
                markSelfMutatingPath(entry.originalPath)
                addRestoredExemptRecord(entry.originalPath, size = expectedSize, md5 = contentMd5)

                val desiredTarget = File(entry.originalPath)
                val actualTarget: File = run {
                    val primaryOk = runCatching {
                        desiredTarget.parentFile?.mkdirs()
                        markSelfMutatingPath(desiredTarget.absolutePath)
                        vaultFile.copyTo(desiredTarget, overwrite = true)
                        desiredTarget.exists() && desiredTarget.length() == expectedSize
                    }.getOrDefault(false)
                    if (primaryOk) {
                        desiredTarget
                    } else {
                        val fallbackDir = android.os.Environment.getExternalStoragePublicDirectory(
                            android.os.Environment.DIRECTORY_PICTURES
                        ).apply { mkdirs() }
                        val rawName = entry.displayName.ifBlank { desiredTarget.name.ifBlank { "restored_${System.currentTimeMillis()}.jpg" } }
                        var candidate = File(fallbackDir, rawName)
                        if (candidate.exists()) {
                            val base = candidate.nameWithoutExtension
                            val ext = candidate.extension
                            var n = 1
                            while (candidate.exists() && n < 200) {
                                candidate = File(fallbackDir, if (ext.isNotEmpty()) "${base}_$n.$ext" else "${base}_$n")
                                n++
                            }
                        }
                        markSelfMutatingPath(candidate.absolutePath)
                        vaultFile.copyTo(candidate, overwrite = true)
                        require(candidate.exists() && candidate.length() == expectedSize) {
                            runCatching { candidate.delete() }
                            "恢复写入与大小校验失败，原图已安全保留在隐私空间"
                        }
                        candidate
                    }
                }

                // 在调用 MediaScanner 之前登记防自毁窗 + 永久路径与内容指纹豁免，杜绝新图落地触发补扫时二次隐藏！
                markSelfMutatingPath(actualTarget.absolutePath)
                addRestoredExemptRecord(
                    entry.originalPath,
                    actualTarget.absolutePath,
                    size = expectedSize,
                    md5 = contentMd5
                )
                rememberRestoredDirectory(actualTarget.parentFile?.absolutePath)

                // 先同步元数据快照（按实际落盘路径，保证在相册中立即可见原标签/描述）
                restoreMetadataSnapshotForPathLocked(entry, actualTarget.absolutePath)

                // 目标文件已校验无误，此时才安全更新索引并删除安全舱副本
                current.removeAt(idx)
                saveEntriesInternal(current)
                runCatching { vaultFile.delete() }

                val scannedUri = scanMediaFileAwait(actualTarget.absolutePath)
                applyOriginalTimestamps(
                    file = actualTarget,
                    scannedUri = scannedUri,
                    dateTakenMs = entry.originalDateTakenMs,
                    modifiedMs = entry.originalModifiedMs
                )
                restoredPath = actualTarget.absolutePath
                actualTarget
            }
        }
        restoredPath?.let { emitMutatedPaths(setOf(it)) }
        res
    }

    private suspend fun restoreMetadataSnapshotForPathLocked(entry: VaultEntry, targetPath: String) {
        val safeTags = entry.safeSavedTags
        val hasSnapshot = !entry.savedCategory.isNullOrBlank() ||
            safeTags.isNotEmpty() ||
            !entry.savedDescription.isNullOrBlank()
        if (!hasSnapshot) return
        val dao = database.imageResultDao()
        val existing = runCatching { dao.getResultByPath(targetPath) }.getOrNull()
        if (existing != null) return
        runCatching {
            dao.insert(
                ImageResultEntity(
                    id = UUID.randomUUID().toString(),
                    taskId = null,
                    imagePath = targetPath,
                    status = "completed",
                    processedAt = System.currentTimeMillis().toString(),
                    category = entry.savedCategory ?: "未分类",
                    subcategory = entry.savedSubcategory,
                    tagsJson = gson.toJson(safeTags),
                    description = entry.savedDescription,
                    confidence = 1f,
                    nsfw = entry.nsfwScore,
                    size = entry.originalSize,
                    md5 = entry.savedMd5,
                    organized = false
                )
            )
        }
    }

    private suspend fun restoreMetadataSnapshotIfMissingLocked(entry: VaultEntry) {
        restoreMetadataSnapshotForPathLocked(entry, entry.originalPath)
    }

    /**
     * 自动扫描并自愈找回因历史竞态/闪退残留在 `filesDir/privacy_vault/items/` 的孤儿 `.vault` 文件，
     * 让未写入索引的原图重新在隐私空间可见，避免任何隐性丢图！
     */
    private suspend fun recoverOrphanedVaultFilesLocked(): Int {
        val files = vaultItemsDir.listFiles()?.toList().orEmpty()
        if (files.isEmpty()) return 0
        val current = loadEntriesInternal().toMutableList()
        val indexedNames = current.map { it.vaultFileName }.toSet()
        val orphans = findOrphanVaultFiles(files, indexedNames)
        if (orphans.isEmpty()) return 0

        val fallbackDir = android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_PICTURES
        ).absolutePath

        var recovered = 0
        for (orphan in orphans) {
            val baseWithoutVault = orphan.name.removeSuffix(".vault")
            val ext = baseWithoutVault.substringAfterLast('.', "jpg").lowercase(Locale.ROOT).ifBlank { "jpg" }
            val mtime = orphan.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
            val md5 = computeFileMd5(orphan)
            val dbMatch = md5?.let { runCatching { database.imageResultDao().getResultByMd5(it) }.getOrNull() }
            val matchedPath = dbMatch?.imagePath?.takeIf { path ->
                path.isNotBlank() &&
                    !path.startsWith("alist://") &&
                    !isInternalRecoveryDirName(File(path).parentFile?.name.orEmpty())
            }
            val displayName = if (matchedPath != null) {
                File(matchedPath).name.ifBlank { "recovered_${mtime}_${recovered + 1}.$ext" }
            } else {
                "recovered_${mtime}_${recovered + 1}.$ext"
            }
            val entry = VaultEntry(
                id = UUID.randomUUID().toString(),
                originalPath = matchedPath ?: "$fallbackDir/$displayName",
                vaultFileName = orphan.name,
                displayName = displayName,
                nsfwScore = 0.85f,
                quarantinedAtMs = mtime,
                isolationMode = _config.value.isolationMode.key,
                tempUnfrozenUntilMs = 0L,
                originalSize = orphan.length(),
                originalModifiedMs = mtime,
                originalDateTakenMs = mtime,
                savedMd5 = md5
            )
            current.add(0, entry)
            recovered++
        }
        if (recovered > 0) {
            saveEntriesInternal(current)
            Log.w(TAG, "Recovered $recovered orphan vault media file(s) back into Privacy Vault index")
        }
        return recovered
    }

    /**
     * 彻底销毁安全舱中的图片（同时清理占位图或临时解冻副本）。
     */
    suspend fun deleteFromVaultPermanently(entryId: String): Result<Unit> = withContext(NonCancellable + Dispatchers.IO) {
        relockJobs.remove(entryId)?.cancel()
        var deletedPath: String? = null
        val res = mutex.withLock {
            runCatching {
                val current = loadEntriesInternal().toMutableList()
                val idx = current.indexOfFirst { it.id == entryId }
                if (idx < 0) return@runCatching
                val entry = current[idx]
                markSelfMutatingPath(entry.originalPath)
                runCatching { getVaultFile(entry).delete() }
                val orig = File(entry.originalPath)
                if (orig.exists()) {
                    purgePublicFileAndMediaStore(orig)
                }
                deletedPath = entry.originalPath
                current.removeAt(idx)
                saveEntriesInternal(current)
            }
        }
        deletedPath?.let { emitMutatedPaths(setOf(it)) }
        res
    }

    /**
     * 按需临时显示：回写原图并保真恢复原时间戳，等待 MediaStore 扫完再通知首页即刻显示，到期自动二次隐藏。
     */
    suspend fun temporarilyReleaseImage(
        entryId: String,
        durationMs: Long = DEFAULT_TEMP_RELEASE_MS
    ): Result<VaultEntry> = withContext(NonCancellable + Dispatchers.IO) {
        var releasedPath: String? = null
        val res = mutex.withLock {
            runCatching {
                val current = loadEntriesInternal().toMutableList()
                val idx = current.indexOfFirst { it.id == entryId }
                require(idx >= 0) { "安全舱中未找到该记录" }
                val entry = current[idx]
                val vaultFile = getVaultFile(entry)
                require(vaultFile.exists()) { "安全舱备份文件丢失" }

                val targetFile = File(entry.originalPath)
                targetFile.parentFile?.mkdirs()
                markSelfMutatingPath(targetFile.absolutePath)
                vaultFile.copyTo(targetFile, overwrite = true)
                val scannedUri = scanMediaFileAwait(targetFile.absolutePath)
                applyOriginalTimestamps(
                    file = targetFile,
                    scannedUri = scannedUri,
                    dateTakenMs = entry.originalDateTakenMs,
                    modifiedMs = entry.originalModifiedMs
                )
                rememberRestoredDirectory(targetFile.parentFile?.absolutePath)

                val clampedMs = durationMs.coerceIn(MIN_TEMP_RELEASE_SEC * 1000L, MAX_TEMP_RELEASE_SEC * 1000L)
                val expireAt = System.currentTimeMillis() + clampedMs
                val updated = entry.copy(tempUnfrozenUntilMs = expireAt)
                current[idx] = updated
                saveEntriesInternal(current)

                releasedPath = targetFile.absolutePath
                scheduleAutoRelock(entryId, clampedMs)
                updated
            }
        }
        releasedPath?.let { emitMutatedPaths(setOf(it)) }
        res
    }

    /**
     * 一键立即收回所有处于临时显示状态的图片，完成后统一广播首页相册即时刷新。
     */
    suspend fun relockAllTemporaryReleases(): Int = withContext(NonCancellable + Dispatchers.IO) {
        val mutated = mutableSetOf<String>()
        val count = mutex.withLock {
            val current = loadEntriesInternal().toMutableList()
            val active = current.filter { it.tempUnfrozenUntilMs > 0L }
            for (entry in active) {
                relockJobs.remove(entry.id)?.cancel()
                markSelfMutatingPath(entry.originalPath)
                relockExistingEntryLocked(entry, current)
                mutated.add(entry.originalPath)
            }
            active.size
        }
        if (mutated.isNotEmpty()) {
            emitMutatedPaths(mutated)
        }
        count
    }

    /**
     * 立即二次隐藏某个处于「临时显示」状态的图片。
     */
    suspend fun relockTemporaryRelease(entryId: String): Result<Unit> = withContext(NonCancellable + Dispatchers.IO) {
        relockJobs.remove(entryId)?.cancel()
        var relockedPath: String? = null
        val res = mutex.withLock {
            runCatching {
                val current = loadEntriesInternal().toMutableList()
                val entry = current.firstOrNull { it.id == entryId } ?: return@runCatching
                markSelfMutatingPath(entry.originalPath)
                relockExistingEntryLocked(entry, current)
                relockedPath = entry.originalPath
            }
        }
        relockedPath?.let { emitMutatedPaths(setOf(it)) }
        res
    }

    /**
     * 检查并立刻二次隐藏所有已过期的临时解冻条目（防止应用退后台/进程重建后遗留公有副本）。
     */
    suspend fun enforceExpiredTemporaryReleases() = withContext(NonCancellable + Dispatchers.IO) {
        val mutated = mutableSetOf<String>()
        mutex.withLock {
            val current = loadEntriesInternal().toMutableList()
            val now = System.currentTimeMillis()
            val expired = findExpiredTempReleases(current, now)
            if (expired.isNotEmpty()) {
                for (entry in expired) {
                    markSelfMutatingPath(entry.originalPath)
                    relockExistingEntryLocked(entry, current)
                    mutated.add(entry.originalPath)
                }
            }
            current.filter { it.tempUnfrozenUntilMs > now }.forEach { active ->
                scheduleAutoRelock(active.id, (active.tempUnfrozenUntilMs - now).coerceAtLeast(1000L))
            }
        }
        if (mutated.isNotEmpty()) {
            emitMutatedPaths(mutated)
        }
    }

    suspend fun refreshVaultList(): List<VaultEntry> = withContext(Dispatchers.IO) {
        mutex.withLock { recoverOrphanedVaultFilesLocked() }
        enforceExpiredTemporaryReleases()
        mutex.withLock { reloadEntriesLocked() }
    }

    private fun scheduleAutoRelock(entryId: String, delayMs: Long) {
        relockJobs.remove(entryId)?.cancel()
        relockJobs[entryId] = scope.launch {
            delay(delayMs)
            relockTemporaryRelease(entryId)
            Log.i(TAG, "Auto-relocked temporarily released vault entry: $entryId")
        }
    }

    private suspend fun relockExistingEntryLocked(entry: VaultEntry, list: MutableList<VaultEntry>) {
        val publicFile = File(entry.originalPath)
        val mode = VaultIsolationMode.fromKey(entry.isolationMode)
        if (mode == VaultIsolationMode.DYNAMIC_CAMOUFLAGE) {
            val vaultFile = getVaultFile(entry)
            writeCamouflagePlaceholder(publicFile, vaultFile.takeIf { it.isFile })
            val scannedUri = scanMediaFileAwait(publicFile.absolutePath)
            applyOriginalTimestamps(
                file = publicFile,
                scannedUri = scannedUri,
                dateTakenMs = entry.originalDateTakenMs,
                modifiedMs = entry.originalModifiedMs
            )
        } else {
            purgePublicFileAndMediaStore(publicFile)
        }
        val idx = list.indexOfFirst { it.id == entry.id }
        if (idx >= 0) {
            list[idx] = entry.copy(tempUnfrozenUntilMs = 0L)
            saveEntriesInternal(list)
        }
    }

    private fun emitMutatedPaths(paths: Set<String>) {
        if (paths.isNotEmpty()) {
            _mutatedPathsFlow.tryEmit(paths)
        }
    }

    /**
     * 读取源文件最原始的 `(dateTakenMs, modifiedMs)`：优先 MediaStore `DATE_TAKEN`，其次 EXIF 拍摄时间，最后文件 mtime。
     */
    private fun readOriginalTimestamps(file: File): Pair<Long, Long> {
        val absPath = file.absolutePath
        var dateTaken = 0L
        var modifiedMs = file.lastModified()

        fun queryUri(uri: Uri) {
            runCatching {
                val cols = arrayOf(MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_MODIFIED)
                context.contentResolver.query(
                    uri,
                    cols,
                    "${MediaStore.MediaColumns.DATA} = ?",
                    arrayOf(absPath),
                    null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val dtIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                        val dmIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                        val dt = if (dtIdx >= 0) c.getLong(dtIdx) else 0L
                        val dm = if (dmIdx >= 0) c.getLong(dmIdx) else 0L
                        if (dt > 1_000_000_000_000L && dateTaken <= 0L) dateTaken = dt
                        val dmMs = if (dm > 1_000_000_000_000L) dm else dm * 1000L
                        if (dmMs > 0L && modifiedMs <= 0L) modifiedMs = dmMs
                    }
                }
            }
        }

        queryUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        if (dateTaken <= 0L) queryUri(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)

        if (dateTaken <= 0L) {
            dateTaken = runCatching {
                val exif = ExifInterface(absPath)
                val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                if (!raw.isNullOrBlank()) {
                    SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(raw)?.time ?: 0L
                } else 0L
            }.getOrDefault(0L)
        }

        if (dateTaken <= 0L) dateTaken = modifiedMs
        if (modifiedMs <= 0L) modifiedMs = dateTaken
        return dateTaken to modifiedMs
    }

    /**
     * 三重回写原始时间戳（文件系统 `setLastModified` + MediaStore `DATE_TAKEN` + `DATE_MODIFIED`），
     * 防止 Android FUSE 层重置修改时间或让旧照片冲到时间轴最顶部。
     */
    private fun applyOriginalTimestamps(
        file: File,
        scannedUri: Uri?,
        dateTakenMs: Long,
        modifiedMs: Long
    ) {
        val effectiveMod = modifiedMs.takeIf { it > 0L } ?: dateTakenMs
        val effectiveTaken = dateTakenMs.takeIf { it > 0L } ?: effectiveMod
        if (effectiveMod > 0L && file.exists()) {
            runCatching { file.setLastModified(effectiveMod) }
        }
        if (effectiveMod <= 0L && effectiveTaken <= 0L) return

        val values = ContentValues().apply {
            if (effectiveTaken > 0L) put(MediaStore.MediaColumns.DATE_TAKEN, effectiveTaken)
            if (effectiveMod > 0L) put(MediaStore.MediaColumns.DATE_MODIFIED, effectiveMod / 1000L)
        }
        var updated = 0
        if (scannedUri != null) {
            updated = runCatching { context.contentResolver.update(scannedUri, values, null, null) }.getOrDefault(0)
        }
        if (updated <= 0) {
            val absPath = file.absolutePath
            runCatching {
                context.contentResolver.update(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values,
                    "${MediaStore.MediaColumns.DATA} = ?",
                    arrayOf(absPath)
                )
            }
            runCatching {
                context.contentResolver.update(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    values,
                    "${MediaStore.MediaColumns.DATA} = ?",
                    arrayOf(absPath)
                )
            }
        }
    }

    /**
     * MediaStore 真实移除 + 缩略图索引彻底清空（防微信等三方 App 读到残留缩略图）。
     */
    private suspend fun purgePublicFileAndMediaStore(file: File) {
        val absPath = file.absolutePath
        runCatching {
            context.contentResolver.delete(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                "${MediaStore.MediaColumns.DATA} = ?",
                arrayOf(absPath)
            )
        }
        runCatching {
            context.contentResolver.delete(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                "${MediaStore.MediaColumns.DATA} = ?",
                arrayOf(absPath)
            )
        }
        if (file.exists()) {
            runCatching { file.delete() }
        }
        scanMediaFileAwait(absPath, timeoutMs = 450L)
    }

    /**
     * 占位替换生成：
     * - 静态幻影坦克压平为完全无害的白底表图（物理剥离黑底里图，三方 App 点开绝不显影）；
     * - 常规图片写入极简深灰蓝占位图覆写原路径；AI 相册助手自身首页与画报严格过滤锁定条目，不显示占位图。
     */
    private fun writeCamouflagePlaceholder(targetFile: File, sourceVaultFile: File? = null) {
        targetFile.parentFile?.mkdirs()
        val ext = targetFile.extension.lowercase()
        if (sourceVaultFile != null && sourceVaultFile.isFile && ext in setOf("png", "webp")) {
            val flattenedCover = runCatching {
                val raw = sourceVaultFile.readBytes()
                if (PhantomTankDetector.detect(raw, isGif = false).isPhantomTank) {
                    PhantomTankDetector.composeStaticOnBackground(raw, Color.WHITE)
                } else null
            }.getOrNull()
            if (flattenedCover != null && flattenedCover.size > 128) {
                FileOutputStream(targetFile).use { it.write(flattenedCover) }
                return
            }
        }
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.rgb(28, 32, 42))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(120, 140, 175)
                style = Paint.Style.STROKE
                strokeWidth = 4f
            }
            canvas.drawCircle(64f, 64f, 26f, paint)
            val fmt = if (ext == "png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            FileOutputStream(targetFile).use { out ->
                bmp.compress(fmt, 85, out)
            }
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    /**
     * 同步挂起等待 MediaScannerConnection 完成扫描并返回 MediaStore Uri（上限 [timeoutMs]，永不死等）。
     */
    private suspend fun scanMediaFileAwait(path: String, timeoutMs: Long = 600L): Uri? {
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, uri ->
                        if (cont.isActive) cont.resume(uri)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    /**
     * 更新隐私空间内单条媒体的 AI 标签/分类/描述/NSFW 元数据，并同步写回 Room 数据库记录。
     */
    suspend fun updateEntryMetadata(
        entryId: String,
        category: String,
        subcategory: String,
        tags: List<String>,
        nsfw: Float,
        description: String
    ): Result<VaultEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val entries = reloadEntriesLocked().toMutableList()
                val idx = entries.indexOfFirst { it.id == entryId }
                require(idx >= 0) { "未找到对应的隐私空间条目" }
                val old = entries[idx]
                val updated = old.copy(
                    nsfwScore = nsfw.coerceIn(0f, 1f),
                    savedCategory = category.trim().takeIf { it.isNotEmpty() },
                    savedSubcategory = subcategory.trim().takeIf { it.isNotEmpty() },
                    savedTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                    savedDescription = description.trim().takeIf { it.isNotEmpty() }
                )
                entries[idx] = updated
                saveEntriesInternal(entries)

                // 同步更新 Room 中的原路径或安全舱路径元数据，确保恢复后标签/描述保持最新
                try {
                    val dao = database.imageResultDao()
                    val vaultPath = getVaultFile(updated).absolutePath
                    val existing = dao.getResultByPath(updated.originalPath)
                        ?: dao.getResultByPath(vaultPath)
                    if (existing != null) {
                        dao.insert(
                            existing.copy(
                                category = updated.savedCategory ?: existing.category,
                                subcategory = updated.savedSubcategory,
                                tagsJson = gson.toJson(updated.safeSavedTags),
                                nsfw = updated.nsfwScore,
                                description = updated.savedDescription
                            )
                        )
                    }
                } catch (dbErr: Exception) {
                    Log.w(TAG, "Failed to sync vault metadata to Room", dbErr)
                }
                Result.success(updated)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private fun reloadEntriesLocked(): List<VaultEntry> {
        val list = loadEntriesInternal()
        _entries.value = list
        return list
    }

    private fun loadEntriesInternal(): List<VaultEntry> {
        if (!indexFile.isFile) return emptyList()
        return parseEntries(runCatching { indexFile.readText(Charsets.UTF_8) }.getOrNull())
    }

    private fun saveEntriesInternal(entries: List<VaultEntry>) {
        val tmp = File(vaultRootDir, "vault_index.json.tmp")
        tmp.writeText(serializeEntries(entries), Charsets.UTF_8)
        if (!tmp.renameTo(indexFile)) {
            tmp.copyTo(indexFile, overwrite = true)
            tmp.delete()
        }
        _entries.value = entries.toList()
    }
}
