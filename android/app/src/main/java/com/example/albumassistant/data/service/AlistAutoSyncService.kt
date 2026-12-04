package com.example.albumassistant.data.service

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.repository.ConfigRepository
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * AList 本机自动云同步配置（对标系统手机相册云服务）
 */
data class AlistSyncConfig(
    @SerializedName("enabled")
    val enabled: Boolean = false,
    @SerializedName("remoteRootPath")
    val remoteRootPath: String = "/相册备份",
    @SerializedName("deviceFolderName")
    val deviceFolderName: String = AlistAutoSyncService.defaultDeviceFolderName(),
    @SerializedName("preserveAlbumStructure")
    val preserveAlbumStructure: Boolean = true,
    @SerializedName("selectedLocalDirs")
    val selectedLocalDirs: List<String> = emptyList(),
    @SerializedName("includeVideos")
    val includeVideos: Boolean = true,
    @SerializedName("wifiOnly")
    val wifiOnly: Boolean = true,
    @SerializedName("chargingOnly")
    val chargingOnly: Boolean = false,
    @SerializedName("autoWatchNewMedia")
    val autoWatchNewMedia: Boolean = true,
    @SerializedName("skipHiddenVaultFiles")
    val skipHiddenVaultFiles: Boolean = true,
    @SerializedName("syncTags")
    val syncTags: Boolean = true,
    /** 单文件上传体积上限（MB），0 表示不限；超过该体积的文件将自动跳过上传以免反代报错或占满流量 */
    @SerializedName("maxUploadFileSizeMb")
    val maxUploadFileSizeMb: Int = 0,
    /** 从云端拉回时是否跳过视频（false = 包含视频，兼容旧配置默认行为） */
    @SerializedName("pullSkipVideos")
    val pullSkipVideos: Boolean = false,
    /** 从云端拉回的单文件体积上限（MB），0 表示不限 */
    @SerializedName("pullMaxFileSizeMb")
    val pullMaxFileSizeMb: Int = 0,
    /** 从云端拉回时是否仅拉取已勾选的本机相册目录 */
    @SerializedName("pullSelectedFoldersOnly")
    val pullSelectedFoldersOnly: Boolean = false
) {
    fun sanitized(): AlistSyncConfig {
        val safeRoot = @Suppress("USELESS_ELVIS") (remoteRootPath as String?)
            ?.let { AlistAutoSyncService.normalizeRemotePath(it) }
            ?.takeIf { it.isNotBlank() }
            ?: "/相册备份"
        val safeDevice = @Suppress("USELESS_ELVIS") (deviceFolderName as String?)
            ?.let { AlistAutoSyncService.sanitizePathSegment(it, AlistAutoSyncService.defaultDeviceFolderName()) }
            ?: AlistAutoSyncService.defaultDeviceFolderName()
        val safeDirs = @Suppress("USELESS_ELVIS") (selectedLocalDirs as List<String>?)
            ?.filterNotNull()
            ?.map { it.trim().trimEnd('/') }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()
        return copy(
            remoteRootPath = safeRoot,
            deviceFolderName = safeDevice,
            selectedLocalDirs = safeDirs,
            maxUploadFileSizeMb = maxUploadFileSizeMb.coerceAtLeast(0),
            pullMaxFileSizeMb = pullMaxFileSizeMb.coerceAtLeast(0)
        )
    }
}

/**
 * 上传失败文件的退避/隔离记录（防止单个大文件失败后每次新增照片都重复拉起上传浪费流量）
 */
data class AlistSyncFailureRecord(
    @SerializedName("localPath")
    val localPath: String,
    @SerializedName("sizeBytes")
    val sizeBytes: Long,
    @SerializedName("modifiedMs")
    val modifiedMs: Long,
    @SerializedName("attempts")
    val attempts: Int = 1,
    @SerializedName("lastFailedAtMs")
    val lastFailedAtMs: Long = 0L,
    @SerializedName("lastError")
    val lastError: String = "",
    @SerializedName("permanentSkip")
    val permanentSkip: Boolean = false
) {
    fun sanitized(): AlistSyncFailureRecord? {
        val safeLocal = @Suppress("USELESS_ELVIS") (localPath as String?)?.trim().orEmpty()
        if (safeLocal.isEmpty()) return null
        return copy(
            localPath = safeLocal,
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            attempts = attempts.coerceAtLeast(1),
            lastError = @Suppress("USELESS_ELVIS") (lastError as String?).orEmpty()
        )
    }
}

/**
 * 已同步文件本地增量账本记录（避免重复上传并精确统计本机同步占用量）
 */
data class AlistSyncedFileRecord(
    @SerializedName("localPath")
    val localPath: String,
    @SerializedName("remotePath")
    val remotePath: String,
    @SerializedName("sizeBytes")
    val sizeBytes: Long,
    @SerializedName("modifiedMs")
    val modifiedMs: Long,
    @SerializedName("syncedAtMs")
    val syncedAtMs: Long
) {
    fun sanitized(): AlistSyncedFileRecord? {
        val safeLocal = @Suppress("USELESS_ELVIS") (localPath as String?)?.trim().orEmpty()
        val safeRemote = @Suppress("USELESS_ELVIS") (remotePath as String?)?.trim().orEmpty()
        if (safeLocal.isEmpty() || safeRemote.isEmpty()) return null
        return copy(
            localPath = safeLocal,
            remotePath = safeRemote,
            sizeBytes = sizeBytes.coerceAtLeast(0L)
        )
    }
}

/**
 * 最近同步日志记录
 */
data class AlistSyncLogEntry(
    @SerializedName("timestampMs")
    val timestampMs: Long,
    @SerializedName("fileName")
    val fileName: String,
    @SerializedName("remotePath")
    val remotePath: String,
    @SerializedName("sizeBytes")
    val sizeBytes: Long,
    @SerializedName("status")
    val status: String, // uploaded, skipped_remote, failed
    @SerializedName("detail")
    val detail: String = ""
)

/**
 * 云端 AI 标签伴生清单单条记录（存于 `{deviceBackupRoot}/.album_assistant_tags.json`）
 */
data class AlistCloudTagEntry(
    @SerializedName("relativePath")
    val relativePath: String = "",
    @SerializedName("remotePath")
    val remotePath: String = "",
    @SerializedName("fileName")
    val fileName: String = "",
    @SerializedName("sizeBytes")
    val sizeBytes: Long = 0L,
    @SerializedName("modifiedMs")
    val modifiedMs: Long = 0L,
    @SerializedName("md5")
    val md5: String? = null,
    @SerializedName("category")
    val category: String? = null,
    @SerializedName("subcategory")
    val subcategory: String? = null,
    @SerializedName("tags")
    val tags: List<String> = emptyList(),
    @SerializedName("description")
    val description: String? = null,
    @SerializedName("confidence")
    val confidence: Float = 0f,
    @SerializedName("nsfw")
    val nsfw: Float? = null
) {
    fun hasLabelData(): Boolean =
        !category.isNullOrBlank() || !description.isNullOrBlank() || safeTags.isNotEmpty() || nsfw != null

    val safeTags: List<String>
        get() = @Suppress("USELESS_ELVIS") ((tags as List<String>?)?.filterNotNull().orEmpty())

    fun sanitized(): AlistCloudTagEntry? {
        val safeRel = @Suppress("USELESS_ELVIS") (relativePath as String?)?.trim()?.trimStart('/').orEmpty()
        val safeRemote = @Suppress("USELESS_ELVIS") (remotePath as String?)?.trim().orEmpty()
        val safeName = @Suppress("USELESS_ELVIS") (fileName as String?)?.trim().orEmpty()
            .ifEmpty { safeRel.substringAfterLast('/') }
            .ifEmpty { safeRemote.substringAfterLast('/') }
        if (safeRel.isEmpty() && safeRemote.isEmpty()) return null
        return copy(
            relativePath = safeRel.ifEmpty { safeRemote.trimStart('/') },
            remotePath = safeRemote,
            fileName = safeName,
            tags = safeTags
        )
    }
}

/**
 * 云端 AI 标签伴生清单文件
 */
data class AlistCloudTagManifest(
    @SerializedName("version")
    val version: Int = 1,
    @SerializedName("deviceName")
    val deviceName: String = "",
    @SerializedName("updatedAtMs")
    val updatedAtMs: Long = 0L,
    @SerializedName("entries")
    val entries: List<AlistCloudTagEntry> = emptyList()
) {
    fun sanitized(): AlistCloudTagManifest {
        val safeEntries = @Suppress("USELESS_ELVIS") (entries as List<AlistCloudTagEntry>?)
            ?.mapNotNull { it?.sanitized() }
            .orEmpty()
        return copy(
            deviceName = @Suppress("USELESS_ELVIS") (deviceName as String?)?.trim().orEmpty(),
            entries = safeEntries
        )
    }
}

/**
 * 可选同步本机相册目录信息
 */
data class LocalAlbumSyncFolder(
    val path: String,
    val displayName: String,
    val itemCount: Int,
    val totalBytes: Long
)

/**
 * 仿 OneDrive 媒体/文件夹云同步四态角标
 */
enum class CloudSyncBadgeState {
    NONE,
    CLOUD_ONLY,      // 仅在 AList 云端（蓝色镂空云）
    SYNCING,         // 正在上传或拉回（旋转同步箭头）
    SYNCED,          // 已与 AList 云端同步一致（绿色对勾）
    PENDING_UPLOAD   // 位于自动备份范围内等待上传（待传云标）
}

/**
 * AList 自动云同步实时运行状态与手机同步空间占用统计
 */
data class AlistSyncRuntimeState(
    val isSyncing: Boolean = false,
    val isScanningLocal: Boolean = false,
    val syncDirection: String = "idle", // idle, upload, download
    val currentFileName: String = "",
    val currentLocalPath: String = "",
    val currentFileSentBytes: Long = 0L,
    val currentFileTotalBytes: Long = 0L,
    val currentFileSpeedBps: Long = 0L,
    val currentFileStage: String = "", // "", "uploading", "server_transfer", "downloading"
    val currentServerProgress: Float = -1f, // 0..100
    val completedInRun: Int = 0,
    val totalInRun: Int = 0,
    val uploadedBytesInRun: Long = 0L,
    val syncedCount: Int = 0,
    val syncedBytes: Long = 0L,
    val pendingCount: Int = 0,
    val pendingBytes: Long = 0L,
    val localScopeTotalCount: Int = 0,
    val localScopeTotalBytes: Long = 0L,
    val failedCount: Int = 0,
    val skippedOversizeCount: Int = 0,
    val skippedFailedCount: Int = 0,
    val remoteMeasuredCount: Int? = null,
    val remoteMeasuredBytes: Long? = null,
    val remoteMeasuredAtMs: Long = 0L,
    val isMeasuringRemote: Boolean = false,
    val lastSyncAtMs: Long = 0L,
    val lastStatusText: String = "",
    val recentLogs: List<AlistSyncLogEntry> = emptyList(),
    val syncedLocalPaths: Set<String> = emptySet(),
    val syncedRemotePaths: Set<String> = emptySet(),
    val pendingLocalPaths: Set<String> = emptySet(),
    val syncedDirPaths: Set<String> = emptySet(),
    val pendingDirPaths: Set<String> = emptySet()
) {
    /**
     * 计算包含当前单文件实时字节/服务端转存进度的平滑总进度 [0f, 1f]，彻底解决单个大视频一直卡在 0/1 的问题。
     */
    fun overallRunFraction(): Float {
        if (totalInRun <= 0) return 0f
        val fileFraction = when {
            currentFileStage == "server_transfer" && currentServerProgress >= 0f ->
                (0.85f + 0.15f * (currentServerProgress / 100f)).coerceIn(0f, 1f)
            currentFileTotalBytes > 0L -> {
                val raw = (currentFileSentBytes.toFloat() / currentFileTotalBytes.toFloat()).coerceIn(0f, 1f)
                if (syncDirection == "upload" && currentFileTotalBytes >= 16L * 1024L * 1024L) {
                    raw * 0.85f
                } else {
                    raw
                }
            }
            else -> 0f
        }
        return ((completedInRun.toFloat() + fileFraction) / totalInRun.toFloat()).coerceIn(0f, 1f)
    }

    fun currentFilePercent(): Int {
        if (currentFileStage == "server_transfer" && currentServerProgress >= 0f) {
            return currentServerProgress.toInt().coerceIn(0, 100)
        }
        if (currentFileTotalBytes <= 0L) return 0
        return ((currentFileSentBytes.toDouble() / currentFileTotalBytes.toDouble()) * 100.0)
            .toInt()
            .coerceIn(0, 100)
    }
}

/**
 * AList 本机自动云同步备份服务（v3.0.2）：
 * - 对标手机系统云相册服务：自定义云端备份根路径 + 自动按本机型号建目录（如 `/网盘/相册备份/MyPhone/DCIM/Camera`）
 * - 支持「保留本机相册目录结构」或「按拍摄年月平铺」两种远端组织方式
 * - 自动监听系统相册新增照片/视频，按 Wi-Fi / 充电策略静默增量上传，且自动跳过隐私空间已隐藏照片
 * - 实时追踪本机同步量（已同步/待同步张数与体积）并支持一键测量 AList 云端本机目录实际占用量
 */
@Singleton
class AlistAutoSyncService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val configRepository: ConfigRepository,
    private val alistService: AlistService,
    private val privacyVaultService: PrivacyVaultService
) {
    companion object {
        private const val TAG = "AlistAutoSyncService"
        private const val PREFS_NAME = "alist_auto_sync_prefs"
        private const val KEY_CONFIG_JSON = "config_json"
        private const val KEY_LAST_SYNC_AT = "last_sync_at_ms"
        private const val KEY_LAST_STATUS = "last_status_text"
        private const val KEY_REMOTE_COUNT = "remote_measured_count"
        private const val KEY_REMOTE_BYTES = "remote_measured_bytes"
        private const val KEY_REMOTE_AT = "remote_measured_at_ms"
        private const val LEDGER_FILE_NAME = "alist_auto_sync_ledger.json"
        private const val FAILURES_FILE_NAME = "alist_auto_sync_failures.json"
        const val CLOUD_TAG_MANIFEST_FILE_NAME = ".album_assistant_tags.json"
        private const val AUTO_WATCH_DEBOUNCE_MS = 6_000L
        private const val MAX_RECENT_LOGS = 30
        private const val MODIFIED_TOLERANCE_MS = 2_000L
        private const val LARGE_FILE_BACKOFF_THRESHOLD_BYTES = 32L * 1024L * 1024L
        private const val AUTO_RETRY_COOLDOWN_MS = 24L * 60L * 60L * 1000L
        private const val MANUAL_RETRY_COOLDOWN_MS = 6L * 60L * 60L * 1000L

        private val DEFAULT_STANDARD_ROOTS = listOf("DCIM", "Pictures", "Movies")

        private val FORBIDDEN_SEGMENT_REGEX = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

        private val syncedRemoteToLocalMap = ConcurrentHashMap<String, String>()

        /**
         * 同步刷新全局 `云端规范路径 -> 本机真实路径` 索引，供图库/搜索/大图预览零流量本地直读。
         */
        fun updateSyncedRemoteToLocalIndex(ledger: Map<String, AlistSyncedFileRecord>) {
            val next = HashMap<String, String>(ledger.size)
            for (rec in ledger.values) {
                val normRemote = normalizeRemotePath(rec.remotePath).lowercase(Locale.ROOT)
                if (normRemote.isNotEmpty() && rec.localPath.isNotBlank()) {
                    next[normRemote] = rec.localPath
                }
            }
            syncedRemoteToLocalMap.clear()
            syncedRemoteToLocalMap.putAll(next)
        }

        /**
         * 若某条 `alist://` 云端媒体在同步账本中有对应本机文件且本机文件仍存在，返回该本机绝对路径以直接本地加载。
         */
        fun resolveSyncedLocalPath(remoteOrAlistPath: String): String? {
            if (remoteOrAlistPath.isBlank()) return null
            val normRemote = normalizeRemotePath(remoteOrAlistPath).lowercase(Locale.ROOT)
            val localPath = syncedRemoteToLocalMap[normRemote] ?: return null
            val file = File(localPath)
            return if (file.isFile && file.length() > 0L) file.absolutePath else null
        }

        fun isPermanentUploadFailure(errorMessage: String?): Boolean {
            if (errorMessage.isNullOrBlank()) return false
            val lower = errorMessage.lowercase(Locale.ROOT)
            return lower.contains("413") ||
                lower.contains("payload too large") ||
                lower.contains("request entity too large") ||
                lower.contains("file too large") ||
                errorMessage.contains("体积超过")
        }

        fun isTransientTransportFailure(errorMessage: String?): Boolean {
            if (errorMessage.isNullOrBlank()) return false
            val lower = errorMessage.lowercase(Locale.ROOT)
            return lower.contains("stream was reset") ||
                lower.contains("connection closed") ||
                lower.contains("broken pipe") ||
                lower.contains("reset by peer") ||
                lower.contains("timeout") ||
                lower.contains("timed out") ||
                lower.contains("unexpected end of stream") ||
                lower.contains("eof")
        }

        /**
         * 判断某失败文件在常规同步中是否应跳过/隔离，避免单一大文件拖累后续新增照片或反复空耗流量。
         */
        fun shouldSkipFailedFile(
            record: AlistSyncFailureRecord?,
            fileSizeBytes: Long,
            modifiedMs: Long,
            manual: Boolean,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (record == null) return false
            // 文件被修改/替换后允许重新尝试
            if (record.sizeBytes != fileSizeBytes || abs(record.modifiedMs - modifiedMs) > MODIFIED_TOLERANCE_MS) {
                return false
            }
            if (record.permanentSkip) return true
            val ageMs = (nowMs - record.lastFailedAtMs).coerceAtLeast(0L)
            val isLarge = fileSizeBytes >= LARGE_FILE_BACKOFF_THRESHOLD_BYTES
            if (isLarge && record.attempts >= 1) {
                return ageMs < if (manual) MANUAL_RETRY_COOLDOWN_MS else AUTO_RETRY_COOLDOWN_MS
            }
            if (record.attempts >= 2) {
                return ageMs < if (manual) MANUAL_RETRY_COOLDOWN_MS else AUTO_RETRY_COOLDOWN_MS
            }
            return false
        }

        fun matchesMaxSizeMb(sizeBytes: Long, maxSizeMb: Int): Boolean {
            if (maxSizeMb <= 0) return true
            return sizeBytes.coerceAtLeast(0L) <= maxSizeMb.toLong() * 1024L * 1024L
        }

        fun matchesSelectedPullFolders(
            localTargetPath: String,
            selectedLocalDirs: List<String>,
            onlySelected: Boolean
        ): Boolean {
            if (!onlySelected || selectedLocalDirs.isEmpty()) return true
            val normTarget = PrivacyVaultService.normalizeMatchPath(localTargetPath)
            if (normTarget.isEmpty()) return false
            return selectedLocalDirs.any { rawDir ->
                val normDir = PrivacyVaultService.normalizeMatchPath(rawDir).trimEnd('/')
                normDir.isNotEmpty() && (normTarget == normDir || normTarget.startsWith("$normDir/"))
            }
        }

        fun sortPendingFilesSmallestFirst(files: List<File>): List<File> {
            return files.sortedWith(
                compareBy<File> { it.length().coerceAtLeast(0L) }
                    .thenByDescending { it.lastModified() }
            )
        }

        fun defaultDeviceFolderName(rawModel: String? = null): String {
            val candidate = rawModel ?: runCatching { Build.MODEL }.getOrNull()
            return sanitizePathSegment(candidate.orEmpty(), fallback = "AndroidPhone")
        }

        fun sanitizePathSegment(raw: String, fallback: String = "AndroidPhone"): String {
            val cleaned = raw.trim()
                .replace(FORBIDDEN_SEGMENT_REGEX, "_")
                .replace(Regex("\\s+"), " ")
                .trim('.', ' ', '_')
            return if (cleaned.isEmpty()) fallback else cleaned.take(48)
        }

        fun normalizeRemotePath(raw: String): String {
            val stripped = raw.trim()
                .removePrefix("alist://")
                .replace('\\', '/')
                .replace(Regex("/{2,}"), "/")
                .trimEnd('/')
            if (stripped.isEmpty()) return "/"
            return if (stripped.startsWith("/")) stripped else "/$stripped"
        }

        fun buildDeviceBackupRoot(remoteRootPath: String, deviceFolderName: String): String {
            val root = normalizeRemotePath(remoteRootPath)
            val device = sanitizePathSegment(deviceFolderName, defaultDeviceFolderName())
            return if (root == "/") "/$device" else "$root/$device"
        }

        fun extractLocalRelativeSubdir(localPath: String): String {
            val normalized = localPath.replace('\\', '/')
            val parent = normalized.substringBeforeLast('/', "")
            if (parent.isEmpty()) return ""
            val prefixes = listOf(
                "/storage/emulated/0/",
                "/sdcard/",
                "/storage/self/primary/"
            )
            for (prefix in prefixes) {
                if (parent.startsWith(prefix, ignoreCase = true)) {
                    return parent.substring(prefix.length).trim('/')
                }
            }
            val markerIdx = parent.indexOf("/DCIM/", ignoreCase = true)
                .takeIf { it >= 0 }
                ?: parent.indexOf("/Pictures/", ignoreCase = true).takeIf { it >= 0 }
                ?: parent.indexOf("/Movies/", ignoreCase = true).takeIf { it >= 0 }
            if (markerIdx != null && markerIdx >= 0) {
                return parent.substring(markerIdx + 1).trim('/')
            }
            return parent.substringAfterLast('/').trim('/')
        }

        /**
         * 计算本地媒体文件对应的 AList 远端目录与文件名：
         * - preserveAlbumStructure = true:  `{remoteRoot}/{deviceFolderName}/{DCIM/Camera}` + `IMG_001.jpg`
         * - preserveAlbumStructure = false: `{remoteRoot}/{deviceFolderName}/{yyyy-MM}` + `IMG_001.jpg`
         */
        fun buildRemoteTargetPath(
            remoteRootPath: String,
            deviceFolderName: String,
            localPath: String,
            preserveAlbumStructure: Boolean,
            modifiedMs: Long
        ): Pair<String, String> {
            val normalizedLocal = localPath.replace('\\', '/')
            val fileName = sanitizePathSegment(normalizedLocal.substringAfterLast('/'), fallback = "media_file")
            val deviceRoot = buildDeviceBackupRoot(remoteRootPath, deviceFolderName)
            val subDir = if (preserveAlbumStructure) {
                extractLocalRelativeSubdir(normalizedLocal)
                    .split('/')
                    .filter { it.isNotBlank() && it != "." && it != ".." }
                    .joinToString("/") { sanitizePathSegment(it, "Album") }
            } else {
                val safeTs = if (modifiedMs > 0L) modifiedMs else System.currentTimeMillis()
                SimpleDateFormat("yyyy-MM", Locale.US).format(Date(safeTs))
            }
            val remoteDir = if (subDir.isEmpty()) deviceRoot else "$deviceRoot/$subDir"
            return normalizeRemotePath(remoteDir) to fileName
        }

        /**
         * 增量去重判断：仅当账本无记录、体积变化或修改时间偏差超过 2 秒时才重新上传。
         */
        fun needsUpload(
            localPath: String,
            sizeBytes: Long,
            modifiedMs: Long,
            ledgerByLowerPath: Map<String, AlistSyncedFileRecord>
        ): Boolean {
            val rec = ledgerByLowerPath[localPath.trim().lowercase(Locale.ROOT)] ?: return true
            if (rec.sizeBytes != sizeBytes) return true
            if (modifiedMs > 0L && rec.modifiedMs > 0L && abs(rec.modifiedMs - modifiedMs) > MODIFIED_TOLERANCE_MS) {
                return true
            }
            return false
        }

        fun extractLocalRelativePath(localPath: String): String {
            val normalized = localPath.replace('\\', '/')
            val prefixes = listOf(
                "/storage/emulated/0/",
                "/sdcard/",
                "/storage/self/primary/"
            )
            for (prefix in prefixes) {
                if (normalized.startsWith(prefix, ignoreCase = true)) {
                    return normalized.substring(prefix.length).trimStart('/')
                }
            }
            val sub = extractLocalRelativeSubdir(localPath)
            val name = normalized.substringAfterLast('/')
            return if (sub.isNotEmpty()) "$sub/$name" else name
        }

        /**
         * 从云端相对路径推导拉回本机相册的目标绝对路径（兼容按原相册结构、按年月或裸文件名）。
         */
        fun resolveLocalRestoreTarget(
            storageRootPath: String,
            relativePathFromDeviceRoot: String,
            fileName: String
        ): String {
            val root = storageRootPath.trimEnd('/', '\\')
            val cleanRel = relativePathFromDeviceRoot.replace('\\', '/').trim('/').ifBlank { fileName }
            val safeSub = cleanRel.split('/')
                .filter { it.isNotBlank() && it != "." && it != ".." }
                .joinToString("/") { sanitizePathSegment(it, "Album") }
            val topSeg = safeSub.substringBefore('/', "")
            val hasStandardTop = topSeg.equals("DCIM", ignoreCase = true) ||
                topSeg.equals("Pictures", ignoreCase = true) ||
                topSeg.equals("Movies", ignoreCase = true)
            return if (hasStandardTop) {
                "$root/$safeSub"
            } else {
                "$root/Pictures/AListRestore/$safeSub"
            }
        }

        fun isInternalRecoveryPath(path: String): Boolean {
            if (path.isBlank()) return false
            return path.replace('\\', '/')
                .split('/')
                .any { PrivacyVaultService.isInternalRecoveryDirName(it) }
        }

        internal fun extractAncestorDirs(filePath: String): List<String> {
            val norm = PrivacyVaultService.normalizeMatchPath(filePath)
            val parent = norm.substringBeforeLast('/', "")
            if (parent.isEmpty()) return emptyList()
            val dirs = ArrayList<String>(4)
            var cur = parent
            while (cur.length > 1) {
                dirs.add(cur)
                if (cur == "/storage/emulated/0" || cur == "/sdcard" || cur == "/storage/self/primary") {
                    break
                }
                val next = cur.substringBeforeLast('/', "")
                if (next.isEmpty() || next == cur) break
                cur = next
            }
            return dirs
        }

        fun resolveFileSyncBadge(
            path: String,
            isAlistSourceEnabled: Boolean,
            config: AlistSyncConfig,
            state: AlistSyncRuntimeState
        ): CloudSyncBadgeState {
            if (!isAlistSourceEnabled || path.isBlank()) return CloudSyncBadgeState.NONE
            val normLower = PrivacyVaultService.normalizeMatchPath(path)
            if (state.isSyncing && state.currentLocalPath.isNotEmpty() &&
                PrivacyVaultService.normalizeMatchPath(state.currentLocalPath) == normLower
            ) {
                return CloudSyncBadgeState.SYNCING
            }
            if (path.startsWith("alist://", ignoreCase = true)) {
                val remoteNorm = normalizeRemotePath(path).lowercase(Locale.ROOT)
                return if (remoteNorm in state.syncedRemotePaths) {
                    CloudSyncBadgeState.SYNCED
                } else {
                    CloudSyncBadgeState.CLOUD_ONLY
                }
            }
            if (!config.enabled) return CloudSyncBadgeState.NONE
            if (state.isSyncing && normLower in state.pendingLocalPaths) return CloudSyncBadgeState.PENDING_UPLOAD
            if (normLower in state.syncedLocalPaths) return CloudSyncBadgeState.SYNCED
            return CloudSyncBadgeState.NONE
        }

        fun resolveFolderSyncBadge(
            folderPath: String,
            isAlistSourceEnabled: Boolean,
            config: AlistSyncConfig,
            state: AlistSyncRuntimeState
        ): CloudSyncBadgeState {
            if (!isAlistSourceEnabled || folderPath.isBlank()) return CloudSyncBadgeState.NONE
            if (folderPath.startsWith("alist://", ignoreCase = true)) {
                if (folderPath == "alist://") return CloudSyncBadgeState.CLOUD_ONLY
                val remoteNorm = normalizeRemotePath(folderPath).lowercase(Locale.ROOT)
                val hasSyncedChild = state.syncedRemotePaths.any { it.startsWith("$remoteNorm/") }
                return if (hasSyncedChild) CloudSyncBadgeState.SYNCED else CloudSyncBadgeState.CLOUD_ONLY
            }
            if (!config.enabled) return CloudSyncBadgeState.NONE
            val normLower = PrivacyVaultService.normalizeMatchPath(folderPath)
            if (state.isSyncing && state.currentLocalPath.isNotEmpty() &&
                SyncFolderTreeHelper.isSameOrDescendantPath(
                    PrivacyVaultService.normalizeMatchPath(state.currentLocalPath),
                    normLower
                )
            ) {
                return CloudSyncBadgeState.SYNCING
            }
            if (state.isSyncing && normLower in state.pendingDirPaths) return CloudSyncBadgeState.PENDING_UPLOAD
            if (normLower in state.syncedDirPaths) return CloudSyncBadgeState.SYNCED
            return CloudSyncBadgeState.NONE
        }

        fun formatStorageBytes(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe < 1024L -> "$safe B"
                safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
                safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
                else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            }
        }
    }

    private val gson = Gson()
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val ledgerFile: File
        get() = File(context.filesDir, LEDGER_FILE_NAME)
    private val failuresFile: File
        get() = File(context.filesDir, FAILURES_FILE_NAME)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ledgerMutex = Mutex()
    private val syncMutex = Mutex()

    private val _configFlow = MutableStateFlow(loadConfigFromPrefs())
    val configFlow: StateFlow<AlistSyncConfig> = _configFlow.asStateFlow()

    private val _stateFlow = MutableStateFlow(loadInitialRuntimeState())
    val stateFlow: StateFlow<AlistSyncRuntimeState> = _stateFlow.asStateFlow()

    private val _syncEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val syncEvents: SharedFlow<String> = _syncEvents.asSharedFlow()

    private val _mediaDownloadedEvents = MutableSharedFlow<Set<String>>(extraBufferCapacity = 8)
    val mediaDownloadedEvents: SharedFlow<Set<String>> = _mediaDownloadedEvents.asSharedFlow()

    @Volatile
    private var ledgerCache: MutableMap<String, AlistSyncedFileRecord> = LinkedHashMap()

    @Volatile
    private var failuresCache: MutableMap<String, AlistSyncFailureRecord> = LinkedHashMap()

    @Volatile
    private var activeSyncJob: Job? = null

    @Volatile
    private var autoWatchDebounceJob: Job? = null

    @Volatile
    private var cachedAlistSourceEnabled: Boolean = false

    private var mediaObserver: ContentObserver? = null

    init {
        val loaded = loadLedgerInternal()
        ledgerCache = loaded
        updateSyncedRemoteToLocalIndex(loaded)
        failuresCache = loadFailuresInternal()
        val (syncedCount, syncedBytes) = summarizeLedger(loaded)
        val (syncedLocal, syncedRemote, syncedDirs) = buildLedgerIndexSets(loaded)
        _stateFlow.update {
            it.copy(
                syncedCount = syncedCount,
                syncedBytes = syncedBytes,
                skippedFailedCount = failuresCache.size,
                syncedLocalPaths = syncedLocal,
                syncedRemotePaths = syncedRemote,
                syncedDirPaths = syncedDirs
            )
        }
    }

    private fun loadConfigFromPrefs(): AlistSyncConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null)?.takeIf { it.isNotBlank() }
            ?: return AlistSyncConfig()
        return runCatching {
            gson.fromJson(raw, AlistSyncConfig::class.java)?.sanitized() ?: AlistSyncConfig()
        }.getOrElse {
            Log.w(TAG, "Failed to parse AlistSyncConfig, resetting defaults", it)
            AlistSyncConfig()
        }
    }

    private fun loadInitialRuntimeState(): AlistSyncRuntimeState {
        val remoteAt = prefs.getLong(KEY_REMOTE_AT, 0L)
        val hasRemote = remoteAt > 0L && prefs.contains(KEY_REMOTE_COUNT)
        return AlistSyncRuntimeState(
            remoteMeasuredCount = if (hasRemote) prefs.getInt(KEY_REMOTE_COUNT, 0) else null,
            remoteMeasuredBytes = if (hasRemote) prefs.getLong(KEY_REMOTE_BYTES, 0L) else null,
            remoteMeasuredAtMs = remoteAt,
            lastSyncAtMs = prefs.getLong(KEY_LAST_SYNC_AT, 0L),
            lastStatusText = prefs.getString(KEY_LAST_STATUS, "").orEmpty()
        )
    }

    private fun loadLedgerInternal(): MutableMap<String, AlistSyncedFileRecord> {
        val file = ledgerFile
        if (!file.exists()) return LinkedHashMap()
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            val arr = gson.fromJson(raw, Array<AlistSyncedFileRecord>::class.java).orEmpty()
            val map = LinkedHashMap<String, AlistSyncedFileRecord>(arr.size)
            for (item in arr) {
                val clean = item?.sanitized() ?: continue
                map[clean.localPath.lowercase(Locale.ROOT)] = clean
            }
            map
        }.getOrElse {
            Log.w(TAG, "Failed to read sync ledger", it)
            LinkedHashMap()
        }
    }

    private fun saveLedgerInternal(map: Map<String, AlistSyncedFileRecord>) {
        updateSyncedRemoteToLocalIndex(map)
        runCatching {
            val parent = ledgerFile.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmp = File(ledgerFile.parentFile, "$LEDGER_FILE_NAME.tmp")
            tmp.writeText(gson.toJson(map.values.toTypedArray()), Charsets.UTF_8)
            if (ledgerFile.exists()) ledgerFile.delete()
            if (!tmp.renameTo(ledgerFile)) {
                tmp.copyTo(ledgerFile, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            Log.e(TAG, "Failed to persist sync ledger", it)
        }
    }

    private fun loadFailuresInternal(): MutableMap<String, AlistSyncFailureRecord> {
        val file = failuresFile
        if (!file.exists()) return LinkedHashMap()
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            val arr = gson.fromJson(raw, Array<AlistSyncFailureRecord>::class.java).orEmpty()
            val map = LinkedHashMap<String, AlistSyncFailureRecord>(arr.size)
            for (item in arr) {
                val clean = item?.sanitized() ?: continue
                map[clean.localPath.lowercase(Locale.ROOT)] = clean
            }
            map
        }.getOrElse {
            Log.w(TAG, "Failed to read sync failures cache", it)
            LinkedHashMap()
        }
    }

    private fun saveFailuresInternal(map: Map<String, AlistSyncFailureRecord>) {
        runCatching {
            val parent = failuresFile.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmp = File(failuresFile.parentFile, "$FAILURES_FILE_NAME.tmp")
            tmp.writeText(gson.toJson(map.values.toTypedArray()), Charsets.UTF_8)
            if (failuresFile.exists()) failuresFile.delete()
            if (!tmp.renameTo(failuresFile)) {
                tmp.copyTo(failuresFile, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            Log.e(TAG, "Failed to persist sync failures cache", it)
        }
    }

    private fun summarizeLedger(map: Map<String, AlistSyncedFileRecord>): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        for (rec in map.values) {
            count++
            bytes += rec.sizeBytes.coerceAtLeast(0L)
        }
        return count to bytes
    }

    private fun buildLedgerIndexSets(
        map: Map<String, AlistSyncedFileRecord>
    ): Triple<Set<String>, Set<String>, Set<String>> {
        val localSet = HashSet<String>(map.size)
        val remoteSet = HashSet<String>(map.size)
        val dirSet = HashSet<String>()
        for (rec in map.values) {
            val normLocal = PrivacyVaultService.normalizeMatchPath(rec.localPath)
            if (normLocal.isNotEmpty()) {
                localSet.add(normLocal)
                dirSet.addAll(extractAncestorDirs(normLocal))
            }
            val normRemote = normalizeRemotePath(rec.remotePath).lowercase(Locale.ROOT)
            if (normRemote.isNotEmpty()) {
                remoteSet.add(normRemote)
            }
        }
        return Triple(localSet, remoteSet, dirSet)
    }

    fun currentConfig(): AlistSyncConfig = _configFlow.value

    fun setAlistSourceActive(enabled: Boolean) {
        cachedAlistSourceEnabled = enabled
        if (!enabled) {
            autoWatchDebounceJob?.cancel()
            activeSyncJob?.cancel()
            activeSyncJob = null
            _stateFlow.update {
                it.copy(
                    isSyncing = false,
                    syncDirection = "idle",
                    currentFileName = "",
                    currentLocalPath = "",
                    lastStatusText = "照片来源已关闭 AList，云同步已暂停"
                )
            }
        } else {
            _stateFlow.update { cur ->
                if (cur.lastStatusText.startsWith("照片来源已关闭 AList")) {
                    cur.copy(lastStatusText = "")
                } else cur
            }
        }
        syncObserverState()
    }

    fun updateConfig(transform: (AlistSyncConfig) -> AlistSyncConfig) {
        val next = transform(_configFlow.value).sanitized()
        _configFlow.value = next
        prefs.edit().putString(KEY_CONFIG_JSON, gson.toJson(next)).apply()
        syncObserverState()
        scope.launch {
            val isSourceAlist = runCatching {
                configRepository.loadConfig().sourceMode.equals("alist", ignoreCase = true)
            }.getOrDefault(cachedAlistSourceEnabled)
            cachedAlistSourceEnabled = isSourceAlist
            syncObserverState()
            scanPendingStats()
            if (isSourceAlist && next.enabled && next.autoWatchNewMedia) {
                scheduleAutoSyncDebounced(delayMs = 2_000L)
            }
        }
    }

    /**
     * 应用启动时注册新媒体防抖监听（仅在照片来源开启 AList 且启用自动同步时生效）。
     */
    fun ensureObserverStarted() {
        val cfg = _configFlow.value
        scope.launch {
            val appCfg = runCatching { configRepository.loadConfig() }.getOrNull()
            val isSourceAlist = appCfg?.sourceMode.equals("alist", ignoreCase = true)
            cachedAlistSourceEnabled = isSourceAlist
            syncObserverState()
            if (!isSourceAlist) return@launch
            if (cfg.enabled) {
                scanPendingStats()
                if (cfg.syncTags && (!cfg.wifiOnly || isOnUnmeteredWifi())) {
                    runCatching { syncBackFromCloud(downloadMissingMedia = false, silent = true) }
                }
                if (cfg.autoWatchNewMedia) {
                    scheduleAutoSyncDebounced(delayMs = 8_000L)
                }
            }
        }
    }

    private fun syncObserverState() {
        val shouldWatch = cachedAlistSourceEnabled && _configFlow.value.enabled && _configFlow.value.autoWatchNewMedia
        Handler(Looper.getMainLooper()).post {
            if (shouldWatch) {
                if (mediaObserver == null) {
                    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean, uri: Uri?) {
                            super.onChange(selfChange, uri)
                            if (cachedAlistSourceEnabled && _configFlow.value.enabled && _configFlow.value.autoWatchNewMedia) {
                                scheduleAutoSyncDebounced(delayMs = AUTO_WATCH_DEBOUNCE_MS)
                            }
                        }
                    }
                    runCatching {
                        context.contentResolver.registerContentObserver(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            true,
                            observer
                        )
                        context.contentResolver.registerContentObserver(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            true,
                            observer
                        )
                        mediaObserver = observer
                    }.onFailure {
                        Log.w(TAG, "Register MediaStore observer failed", it)
                    }
                }
            } else {
                mediaObserver?.let { obs ->
                    runCatching { context.contentResolver.unregisterContentObserver(obs) }
                    mediaObserver = null
                }
                autoWatchDebounceJob?.cancel()
            }
        }
    }

    private fun scheduleAutoSyncDebounced(delayMs: Long) {
        autoWatchDebounceJob?.cancel()
        autoWatchDebounceJob = scope.launch {
            delay(delayMs)
            val cfg = _configFlow.value
            if (!cachedAlistSourceEnabled || !cfg.enabled || !cfg.autoWatchNewMedia) return@launch
            if (_stateFlow.value.isSyncing) return@launch
            syncNow(manual = false)
        }
    }

    private fun isOnUnmeteredWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isDeviceCharging(): Boolean {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return false
        val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun isSupportedSyncMedia(file: File, includeVideos: Boolean): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        val name = file.name
        if (name.startsWith(".") || name.endsWith(".tmp", ignoreCase = true) || name.endsWith(".pending", ignoreCase = true)) {
            return false
        }
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isEmpty()) return false
        return if (includeVideos) {
            ext in SupportedImageFormats.MEDIA_EXTENSIONS
        } else {
            ext in SupportedImageFormats.EXTENSIONS
        }
    }

    private fun shouldSkipDirectory(dir: File): Boolean {
        val name = dir.name
        if (name.startsWith(".")) return true
        if (PrivacyVaultService.isInternalRecoveryDirName(name)) return true
        val lower = name.lowercase(Locale.ROOT)
        if (lower == "thumbnails" || lower == ".thumbnails" || lower == "cache" || lower == "temp") return true
        val pathLower = dir.absolutePath.lowercase(Locale.ROOT)
        if (isInternalRecoveryPath(pathLower)) return true
        if (pathLower.contains("/android/data/") || pathLower.contains("/android/obb/")) return true
        return false
    }

    private fun collectMediaFilesUnderRoots(
        roots: List<File>,
        includeVideos: Boolean,
        skipHiddenVault: Boolean
    ): List<File> {
        val vaultPaths = if (skipHiddenVault) {
            privacyVaultService.allVaultOriginalPaths()
        } else {
            emptySet()
        }
        val seen = HashSet<String>()
        val results = ArrayList<File>(256)
        for (root in roots) {
            if (!root.exists() || !root.isDirectory) continue
            root.walkTopDown()
                .onEnter { dir -> !shouldSkipDirectory(dir) }
                .forEach { f ->
                    if (isSupportedSyncMedia(f, includeVideos)) {
                        val key = f.absolutePath.lowercase(Locale.ROOT)
                        if (key !in vaultPaths && seen.add(key)) {
                            results.add(f)
                        }
                    }
                }
        }
        results.sortByDescending { it.lastModified() }
        return results
    }

    private fun resolveTargetLocalRoots(config: AlistSyncConfig): List<File> {
        if (config.selectedLocalDirs.isNotEmpty()) {
            return config.selectedLocalDirs.map { File(it) }.filter { it.exists() && it.isDirectory }
        }
        val storageRoot = Environment.getExternalStorageDirectory()
        return DEFAULT_STANDARD_ROOTS.map { File(storageRoot, it) }.filter { it.exists() && it.isDirectory }
    }

    /**
     * 扫描设备常用相册子目录（供用户在云同步面板按需勾选/取消特定相册目录）
     */
    suspend fun listLocalAlbumFolders(): List<LocalAlbumSyncFolder> = withContext(Dispatchers.IO) {
        val cfg = _configFlow.value
        val storageRoot = Environment.getExternalStorageDirectory()
        val standardRoots = DEFAULT_STANDARD_ROOTS.map { File(storageRoot, it) }.filter { it.exists() && it.isDirectory }
        val files = collectMediaFilesUnderRoots(
            roots = standardRoots,
            includeVideos = cfg.includeVideos,
            skipHiddenVault = cfg.skipHiddenVaultFiles
        )
        val grouped = LinkedHashMap<String, Pair<Int, Long>>()
        for (f in files) {
            val parent = f.parentFile?.absolutePath ?: continue
            val prev = grouped[parent]
            grouped[parent] = if (prev == null) {
                1 to f.length()
            } else {
                (prev.first + 1) to (prev.second + f.length())
            }
        }
        val storagePrefix = storageRoot.absolutePath.trimEnd('/') + "/"
        grouped.entries
            .map { (dirPath, stats) ->
                val display = if (dirPath.startsWith(storagePrefix, ignoreCase = true)) {
                    dirPath.substring(storagePrefix.length)
                } else {
                    dirPath.substringAfterLast('/')
                }
                LocalAlbumSyncFolder(
                    path = dirPath,
                    displayName = display.ifBlank { dirPath },
                    itemCount = stats.first,
                    totalBytes = stats.second
                )
            }
            .sortedByDescending { it.itemCount }
    }

    /**
     * 获取 AList 根目录下的挂载网盘列表，方便用户一键选定远端备份路径前缀
     */
    suspend fun listRemoteRootMounts(): Result<List<String>> = withContext(Dispatchers.IO) {
        val appCfg = configRepository.loadConfig()
        val serverUrl = appCfg.alistUrl.trim()
        if (serverUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("请先在「照片来源」中配置 AList 地址与账号"))
        }
        var token = appCfg.alistToken
        var res = alistService.listDirectory(serverUrl, token, "/", refresh = false)
        if (res.isFailure && AlistService.isAuthError(res.exceptionOrNull()?.message)) {
            val refreshed = configRepository.refreshAlistTokenIfPossible(alistService)
            if (!refreshed.isNullOrBlank()) {
                token = refreshed
                res = alistService.listDirectory(serverUrl, token, "/", refresh = false)
            }
        }
        res.map { entries ->
            entries.filter { it.isDirectory }
                .map { normalizeRemotePath(it.path) }
                .filter { it != "/" }
                .distinct()
        }
    }

    /**
     * 刷新本机待同步与已同步量统计（不发起网络请求）
     */
    suspend fun scanPendingStats(): AlistSyncRuntimeState = withContext(Dispatchers.IO) {
        _stateFlow.update { it.copy(isScanningLocal = true) }
        try {
            val cfg = _configFlow.value
            val files = collectMediaFilesUnderRoots(
                roots = resolveTargetLocalRoots(cfg),
                includeVideos = cfg.includeVideos,
                skipHiddenVault = cfg.skipHiddenVaultFiles
            )
            val (ledgerSnapshot, failuresSnapshot) = ledgerMutex.withLock {
                HashMap(ledgerCache) to HashMap(failuresCache)
            }
            val (syncedCount, syncedBytes) = summarizeLedger(ledgerSnapshot)

            var pendingCount = 0
            var pendingBytes = 0L
            var skippedOversizeCount = 0
            var skippedFailedCount = 0
            var scopeTotalCount = 0
            var scopeTotalBytes = 0L
            val pendingLocal = HashSet<String>()
            val pendingDirs = HashSet<String>()
            val nowMs = System.currentTimeMillis()

            for (f in files) {
                val len = f.length().coerceAtLeast(0L)
                scopeTotalCount++
                scopeTotalBytes += len
                if (!needsUpload(f.absolutePath, len, f.lastModified(), ledgerSnapshot)) continue
                if (!matchesMaxSizeMb(len, cfg.maxUploadFileSizeMb)) {
                    skippedOversizeCount++
                    continue
                }
                val failRec = failuresSnapshot[f.absolutePath.lowercase(Locale.ROOT)]
                if (shouldSkipFailedFile(failRec, len, f.lastModified(), manual = false, nowMs = nowMs)) {
                    skippedFailedCount++
                    continue
                }
                pendingCount++
                pendingBytes += len
                val normLocal = PrivacyVaultService.normalizeMatchPath(f.absolutePath)
                if (normLocal.isNotEmpty()) {
                    pendingLocal.add(normLocal)
                    pendingDirs.addAll(extractAncestorDirs(normLocal))
                }
            }

            val (syncedLocal, syncedRemote, syncedDirs) = buildLedgerIndexSets(ledgerSnapshot)
            _stateFlow.update {
                it.copy(
                    isScanningLocal = false,
                    syncedCount = syncedCount,
                    syncedBytes = syncedBytes,
                    pendingCount = pendingCount,
                    pendingBytes = pendingBytes,
                    skippedOversizeCount = skippedOversizeCount,
                    skippedFailedCount = skippedFailedCount,
                    localScopeTotalCount = scopeTotalCount,
                    localScopeTotalBytes = scopeTotalBytes,
                    syncedLocalPaths = syncedLocal,
                    syncedRemotePaths = syncedRemote,
                    pendingLocalPaths = pendingLocal,
                    syncedDirPaths = syncedDirs,
                    pendingDirPaths = pendingDirs
                )
            }
            _stateFlow.value
        } catch (e: Exception) {
            Log.w(TAG, "scanPendingStats failed", e)
            _stateFlow.update { it.copy(isScanningLocal = false) }
            _stateFlow.value
        }
    }

    /**
     * 触发一次增量同步任务（manual = true 立即执行；manual = false 遵守 Wi-Fi / 充电与自动开关策略）
     */
    fun syncNow(manual: Boolean = true, includeFailedRetry: Boolean = false): Job {
        if (_stateFlow.value.isSyncing && activeSyncJob?.isActive == true) {
            return activeSyncJob!!
        }
        val job = scope.launch {
            runSyncInternal(manual = manual, includeFailedRetry = includeFailedRetry)
        }
        activeSyncJob = job
        return job
    }

    /**
     * 清空失败隔离记录并立即触发一次手动同步，重新尝试此前被跳过的大文件或失败项。
     */
    fun retryFailedUploads(): Job {
        if (_stateFlow.value.isSyncing && activeSyncJob?.isActive == true) {
            return activeSyncJob!!
        }
        val job = scope.launch {
            ledgerMutex.withLock {
                failuresCache.clear()
                saveFailuresInternal(failuresCache)
            }
            _stateFlow.update { it.copy(skippedFailedCount = 0) }
            runSyncInternal(manual = true, includeFailedRetry = true)
        }
        activeSyncJob = job
        return job
    }

    suspend fun clearFailedRecords() = withContext(Dispatchers.IO) {
        ledgerMutex.withLock {
            failuresCache.clear()
            saveFailuresInternal(failuresCache)
        }
        _stateFlow.update {
            it.copy(
                skippedFailedCount = 0,
                lastStatusText = "已清除失败跳过记录"
            )
        }
        scanPendingStats()
    }

    fun stopSync() {
        activeSyncJob?.cancel()
        activeSyncJob = null
        _stateFlow.update {
            it.copy(
                isSyncing = false,
                syncDirection = "idle",
                currentFileName = "",
                currentLocalPath = "",
                currentFileSentBytes = 0L,
                currentFileTotalBytes = 0L,
                currentFileSpeedBps = 0L,
                currentFileStage = "",
                currentServerProgress = -1f,
                lastStatusText = "已手动暂停同步"
            )
        }
    }

    suspend fun clearSyncLedger() = withContext(Dispatchers.IO) {
        ledgerMutex.withLock {
            ledgerCache.clear()
            saveLedgerInternal(ledgerCache)
            failuresCache.clear()
            saveFailuresInternal(failuresCache)
        }
        _stateFlow.update {
            it.copy(
                syncedCount = 0,
                syncedBytes = 0L,
                failedCount = 0,
                skippedFailedCount = 0,
                recentLogs = emptyList(),
                syncedLocalPaths = emptySet(),
                syncedRemotePaths = emptySet(),
                syncedDirPaths = emptySet(),
                lastStatusText = "已清空本机同步账本（云端已备份文件不会被删除）"
            )
        }
        scanPendingStats()
    }

    /**
     * 实测 AList 云端本机备份目录的实际文件数与占用体积
     */
    suspend fun measureRemoteDeviceUsage(): Result<Pair<Int, Long>> = withContext(Dispatchers.IO) {
        val appCfg = configRepository.loadConfig()
        if (!appCfg.sourceMode.equals("alist", ignoreCase = true)) {
            return@withContext Result.failure(IllegalStateException("请先在「照片来源」开启 AList 网盘"))
        }
        val serverUrl = appCfg.alistUrl.trim()
        if (serverUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("请先配置 AList 服务器地址"))
        }
        val syncCfg = _configFlow.value
        val deviceRoot = buildDeviceBackupRoot(syncCfg.remoteRootPath, syncCfg.deviceFolderName)
        _stateFlow.update { it.copy(isMeasuringRemote = true) }

        try {
            var token = appCfg.alistToken
            var totalCount = 0
            var totalBytes = 0L
            val maxItemsCap = 20_000

            suspend fun listWithAuth(dirPath: String): Result<List<AlistFileInfo>> {
                var r = alistService.listDirectory(serverUrl, token, dirPath, refresh = false)
                if (r.isFailure && AlistService.isAuthError(r.exceptionOrNull()?.message)) {
                    val refreshed = configRepository.refreshAlistTokenIfPossible(alistService)
                    if (!refreshed.isNullOrBlank()) {
                        token = refreshed
                        r = alistService.listDirectory(serverUrl, token, dirPath, refresh = false)
                    }
                }
                return r
            }

            suspend fun walkRemote(dirPath: String, depth: Int) {
                if (depth > 8 || totalCount >= maxItemsCap) return
                val res = listWithAuth(dirPath)
                if (res.isFailure) {
                    if (depth == 0) {
                        val msg = res.exceptionOrNull()?.message.orEmpty()
                        if (msg.contains("not found", ignoreCase = true) || msg.contains("no such", ignoreCase = true)) {
                            return // 远端尚未创建该设备目录，占用量为 0
                        }
                        throw res.exceptionOrNull() ?: IllegalStateException("读取远端目录失败")
                    }
                    return
                }
                val children = res.getOrNull().orEmpty()
                for (child in children) {
                    if (totalCount >= maxItemsCap) break
                    if (child.isDirectory) {
                        if (!child.name.startsWith(".")) {
                            walkRemote(child.path, depth + 1)
                        }
                    } else {
                        totalCount++
                        totalBytes += child.size.coerceAtLeast(0L)
                    }
                }
            }

            walkRemote(deviceRoot, 0)
            val now = System.currentTimeMillis()
            prefs.edit()
                .putInt(KEY_REMOTE_COUNT, totalCount)
                .putLong(KEY_REMOTE_BYTES, totalBytes)
                .putLong(KEY_REMOTE_AT, now)
                .apply()

            _stateFlow.update {
                it.copy(
                    isMeasuringRemote = false,
                    remoteMeasuredCount = totalCount,
                    remoteMeasuredBytes = totalBytes,
                    remoteMeasuredAtMs = now
                )
            }
            Result.success(totalCount to totalBytes)
        } catch (e: Exception) {
            Log.w(TAG, "measureRemoteDeviceUsage failed for $deviceRoot", e)
            _stateFlow.update { it.copy(isMeasuringRemote = false) }
            Result.failure(e)
        }
    }

    private suspend fun ensureRemoteDirHierarchy(
        serverUrl: String,
        tokenProvider: () -> String?,
        onTokenRefresh: suspend () -> String?,
        targetDir: String,
        verifiedDirs: MutableSet<String>
    ) {
        val norm = normalizeRemotePath(targetDir)
        if (norm == "/" || norm in verifiedDirs) return
        val segments = norm.trimStart('/').split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return

        // 逐级建目录：第 1 层可能是网盘挂载点（如 /OneDrive），若已存在则跳过
        var current = ""
        for ((idx, seg) in segments.withIndex()) {
            current = "$current/$seg"
            if (current in verifiedDirs) continue
            if (idx == 0 && segments.size > 1) {
                // 检查首层挂载点是否存在，避免向挂载点本身发 mkdir 触发 storage error
                val probe = alistService.listDirectory(serverUrl, tokenProvider(), current, refresh = false)
                if (probe.isSuccess) {
                    verifiedDirs.add(current)
                    continue
                }
            }
            var created = runCatching { alistService.mkdir(serverUrl, tokenProvider(), current) }
            if (created.isFailure && AlistService.isAuthError(created.exceptionOrNull()?.message)) {
                val refreshed = onTokenRefresh()
                if (!refreshed.isNullOrBlank()) {
                    created = runCatching { alistService.mkdir(serverUrl, refreshed, current) }
                }
            }
            if (created.isSuccess) {
                verifiedDirs.add(current)
            } else if (idx == segments.lastIndex) {
                throw created.exceptionOrNull() ?: IllegalStateException("创建远端目录失败：$current")
            }
        }
    }

    private suspend fun runSyncInternal(manual: Boolean, includeFailedRetry: Boolean = false) = syncMutex.withLock {
        val syncCfg = _configFlow.value
        if (!manual && !syncCfg.enabled) return@withLock

        val appCfg = configRepository.loadConfig()
        val isSourceAlist = appCfg.sourceMode.equals("alist", ignoreCase = true)
        cachedAlistSourceEnabled = isSourceAlist
        if (!isSourceAlist) {
            syncObserverState()
            updateStatusText("照片来源已关闭 AList，云同步已停用")
            return@withLock
        }
        val serverUrl = appCfg.alistUrl.trim()
        if (serverUrl.isBlank()) {
            updateStatusText("请先在「照片来源」填写 AList 地址并登录")
            return@withLock
        }

        if (!isNetworkConnected()) {
            updateStatusText("当前无网络连接，已延后云同步")
            return@withLock
        }
        if (syncCfg.wifiOnly && !isOnUnmeteredWifi()) {
            updateStatusText(if (manual) "已开启「仅 Wi-Fi 同步」，请连接 Wi-Fi 或关闭限制" else "等待 Wi-Fi 网络后自动同步")
            return@withLock
        }
        if (syncCfg.chargingOnly && !isDeviceCharging()) {
            updateStatusText(if (manual) "已开启「仅充电时同步」，请接入电源或关闭限制" else "等待设备充电后自动同步")
            return@withLock
        }

        val remoteRoot = normalizeRemotePath(syncCfg.remoteRootPath)
        if (remoteRoot == "/") {
            updateStatusText("请先选择或填写具体的 AList 备份路径（不能为根目录 /）")
            return@withLock
        }

        _stateFlow.update {
            it.copy(
                isSyncing = true,
                syncDirection = "upload",
                currentFileName = "正在扫描待同步媒体...",
                currentLocalPath = "",
                currentFileSentBytes = 0L,
                currentFileTotalBytes = 0L,
                currentFileSpeedBps = 0L,
                currentFileStage = "",
                currentServerProgress = -1f,
                completedInRun = 0,
                totalInRun = 0,
                uploadedBytesInRun = 0L,
                failedCount = 0
            )
        }

        try {
            val allFiles = collectMediaFilesUnderRoots(
                roots = resolveTargetLocalRoots(syncCfg),
                includeVideos = syncCfg.includeVideos,
                skipHiddenVault = syncCfg.skipHiddenVaultFiles
            )
            val (ledgerSnapshot, failuresSnapshot) = ledgerMutex.withLock {
                HashMap(ledgerCache) to HashMap(failuresCache)
            }
            val nowStartMs = System.currentTimeMillis()
            var skippedOversizeCount = 0
            var skippedFailedCount = 0
            val rawPendingFiles = ArrayList<File>()
            for (f in allFiles) {
                val len = f.length().coerceAtLeast(0L)
                val mod = f.lastModified()
                if (!needsUpload(f.absolutePath, len, mod, ledgerSnapshot)) continue
                if (!matchesMaxSizeMb(len, syncCfg.maxUploadFileSizeMb)) {
                    skippedOversizeCount++
                    continue
                }
                if (!includeFailedRetry) {
                    val failRec = failuresSnapshot[f.absolutePath.lowercase(Locale.ROOT)]
                    if (shouldSkipFailedFile(failRec, len, mod, manual = manual, nowMs = nowStartMs)) {
                        skippedFailedCount++
                        continue
                    }
                }
                rawPendingFiles.add(f)
            }
            // 小文件优先上传，避免大视频卡住新增照片备份
            val pendingFiles = sortPendingFilesSmallestFirst(rawPendingFiles)

            val scopeBytes = allFiles.sumOf { it.length().coerceAtLeast(0L) }
            val pendingBytes = pendingFiles.sumOf { it.length().coerceAtLeast(0L) }

            _stateFlow.update {
                it.copy(
                    totalInRun = pendingFiles.size,
                    pendingCount = pendingFiles.size,
                    pendingBytes = pendingBytes,
                    skippedOversizeCount = skippedOversizeCount,
                    skippedFailedCount = skippedFailedCount,
                    localScopeTotalCount = allFiles.size,
                    localScopeTotalBytes = scopeBytes
                )
            }

            if (pendingFiles.isEmpty()) {
                val now = System.currentTimeMillis()
                val msg = buildString {
                    append("本机相册已同步完成（共 ${allFiles.size} 项）")
                    if (skippedOversizeCount > 0) append("，跳过超限 $skippedOversizeCount 项")
                    if (skippedFailedCount > 0) append("，已隔离失败 $skippedFailedCount 项")
                }
                persistLastStatus(now, msg)
                _stateFlow.update {
                    it.copy(
                        isSyncing = false,
                        syncDirection = "idle",
                        currentFileName = "",
                        currentLocalPath = "",
                        currentFileSentBytes = 0L,
                        currentFileTotalBytes = 0L,
                        currentFileSpeedBps = 0L,
                        currentFileStage = "",
                        currentServerProgress = -1f,
                        lastSyncAtMs = now,
                        lastStatusText = msg
                    )
                }
                return@withLock
            }

            var activeToken = appCfg.alistToken
            val verifiedRemoteDirs = HashSet<String>()
            val remoteDirFileSizes = HashMap<String, MutableMap<String, Long>>()
            val collectedTagEntries = ArrayList<AlistCloudTagEntry>()

            suspend fun refreshToken(): String? {
                val refreshed = configRepository.refreshAlistTokenIfPossible(alistService)
                if (!refreshed.isNullOrBlank()) {
                    activeToken = refreshed
                }
                return refreshed
            }

            var uploadedCount = 0
            var skippedRemoteCount = 0
            var failedCount = 0
            var uploadedBytes = 0L
            var syncedTagCount = 0
            var dirtySinceSave = 0
            var remainingPendingBytes = pendingBytes

            for ((idx, file) in pendingFiles.withIndex()) {
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) {
                    throw CancellationException("Sync cancelled")
                }
                if (!manual && syncCfg.wifiOnly && !isOnUnmeteredWifi()) {
                    throw CancellationException("Wi-Fi disconnected")
                }
                if (!file.exists() || !file.isFile) continue

                val fileLen = file.length().coerceAtLeast(0L)
                val fileMod = file.lastModified()
                val (remoteDir, remoteName) = buildRemoteTargetPath(
                    remoteRootPath = syncCfg.remoteRootPath,
                    deviceFolderName = syncCfg.deviceFolderName,
                    localPath = file.absolutePath,
                    preserveAlbumStructure = syncCfg.preserveAlbumStructure,
                    modifiedMs = fileMod
                )
                val fullRemotePath = "$remoteDir/$remoteName".replace(Regex("/{2,}"), "/")

                _stateFlow.update {
                    it.copy(
                        currentFileName = file.name,
                        currentLocalPath = file.absolutePath,
                        currentFileSentBytes = 0L,
                        currentFileTotalBytes = fileLen,
                        currentFileSpeedBps = 0L,
                        currentFileStage = "uploading",
                        currentServerProgress = -1f,
                        completedInRun = idx
                    )
                }

                try {
                    ensureRemoteDirHierarchy(
                        serverUrl = serverUrl,
                        tokenProvider = { activeToken },
                        onTokenRefresh = ::refreshToken,
                        targetDir = remoteDir,
                        verifiedDirs = verifiedRemoteDirs
                    )

                    val remoteExistingMap = remoteDirFileSizes.getOrPut(remoteDir) {
                        var listRes = alistService.listDirectory(serverUrl, activeToken, remoteDir, refresh = false)
                        if (listRes.isFailure && AlistService.isAuthError(listRes.exceptionOrNull()?.message)) {
                            val refreshed = refreshToken()
                            if (!refreshed.isNullOrBlank()) {
                                listRes = alistService.listDirectory(serverUrl, refreshed, remoteDir, refresh = false)
                            }
                        }
                        val map = HashMap<String, Long>()
                        listRes.getOrNull().orEmpty().filter { !it.isDirectory }.forEach { info ->
                            map[info.name] = info.size
                        }
                        map
                    }

                    val existingRemoteSize = remoteExistingMap[remoteName]
                    val status: String
                    val detail: String
                    if (existingRemoteSize != null && existingRemoteSize == fileLen) {
                        skippedRemoteCount++
                        status = "skipped_remote"
                        detail = "云端已存在同体积文件，秒传登记"
                    } else {
                        var speedWindowStartNs = System.nanoTime()
                        var speedWindowStartBytes = 0L
                        var latestSpeedBps = 0L
                        val uploadProgressCb: (Long, Long) -> Unit = { sent, total ->
                            val nowNs = System.nanoTime()
                            val elapsedNs = nowNs - speedWindowStartNs
                            if (elapsedNs >= 600_000_000L && sent > speedWindowStartBytes) {
                                val deltaBytes = sent - speedWindowStartBytes
                                latestSpeedBps = ((deltaBytes.toDouble() * 1_000_000_000.0) / elapsedNs.toDouble()).toLong().coerceAtLeast(0L)
                                speedWindowStartNs = nowNs
                                speedWindowStartBytes = sent
                            } else if (latestSpeedBps == 0L && elapsedNs > 100_000_000L && sent > 0L) {
                                latestSpeedBps = ((sent.toDouble() * 1_000_000_000.0) / elapsedNs.toDouble()).toLong().coerceAtLeast(0L)
                            }
                            _stateFlow.update { st ->
                                st.copy(
                                    currentFileSentBytes = sent,
                                    currentFileTotalBytes = total.coerceAtLeast(fileLen),
                                    currentFileSpeedBps = latestSpeedBps,
                                    currentFileStage = "uploading",
                                    currentServerProgress = -1f
                                )
                            }
                        }
                        val serverProgressCb: (Float) -> Unit = { pct ->
                            _stateFlow.update { st ->
                                st.copy(
                                    currentFileSentBytes = fileLen,
                                    currentFileTotalBytes = fileLen,
                                    currentFileSpeedBps = 0L,
                                    currentFileStage = "server_transfer",
                                    currentServerProgress = pct
                                )
                            }
                        }

                        var uploadRes = runCatching {
                            alistService.uploadFile(
                                serverUrl = serverUrl,
                                token = activeToken,
                                remoteDir = remoteDir,
                                localFile = file,
                                remoteName = remoteName,
                                onProgress = uploadProgressCb,
                                onServerTaskProgress = serverProgressCb
                            )
                        }
                        if (uploadRes.isFailure && AlistService.isAuthError(uploadRes.exceptionOrNull()?.message)) {
                            val refreshed = refreshToken()
                            if (!refreshed.isNullOrBlank()) {
                                speedWindowStartNs = System.nanoTime()
                                speedWindowStartBytes = 0L
                                latestSpeedBps = 0L
                                uploadRes = runCatching {
                                    alistService.uploadFile(
                                        serverUrl = serverUrl,
                                        token = refreshed,
                                        remoteDir = remoteDir,
                                        localFile = file,
                                        remoteName = remoteName,
                                        onProgress = uploadProgressCb,
                                        onServerTaskProgress = serverProgressCb
                                    )
                                }
                            }
                        }
                        if (uploadRes.isFailure) {
                            // 若反代在服务端落盘瞬间超时断开，先刷新目录核对文件是否已完整落地，避免重复失败重传
                            val verifiedRemote = runCatching {
                                alistService.listDirectory(serverUrl, activeToken, remoteDir, refresh = true)
                                    .getOrNull()
                                    .orEmpty()
                                    .firstOrNull { !it.isDirectory && it.name == remoteName && it.size == fileLen }
                            }.getOrNull()
                            if (verifiedRemote == null) {
                                throw uploadRes.exceptionOrNull() ?: IllegalStateException("上传失败")
                            }
                        }
                        remoteExistingMap[remoteName] = fileLen
                        uploadedCount++
                        uploadedBytes += fileLen
                        status = "uploaded"
                        detail = "已上传至 $remoteDir"
                    }

                    // 同步收集并镜像 AI 标签/分类/描述到 Room(alist://) 与云端伴生标签清单
                    if (syncCfg.syncTags) {
                        val localRow = runCatching {
                            database.imageResultDao().getResultByPath(file.absolutePath)
                        }.getOrNull()
                        if (localRow != null &&
                            (!localRow.category.isNullOrBlank() || !localRow.description.isNullOrBlank() || !localRow.tagsJson.isNullOrBlank() || localRow.nsfw != null)
                        ) {
                            val tagEntry = buildCloudTagEntry(file, fullRemotePath, localRow)
                            collectedTagEntries.add(tagEntry)
                            mirrorLocalRowToAlistRoom(fullRemotePath, localRow, fileLen)
                            syncedTagCount++
                        }
                    }

                    val record = AlistSyncedFileRecord(
                        localPath = file.absolutePath,
                        remotePath = fullRemotePath,
                        sizeBytes = fileLen,
                        modifiedMs = fileMod,
                        syncedAtMs = System.currentTimeMillis()
                    )
                    val (syncedCount, syncedBytes) = ledgerMutex.withLock {
                        val keyLower = file.absolutePath.lowercase(Locale.ROOT)
                        ledgerCache[keyLower] = record
                        syncedRemoteToLocalMap[normalizeRemotePath(fullRemotePath).lowercase(Locale.ROOT)] = file.absolutePath
                        if (failuresCache.remove(keyLower) != null) {
                            saveFailuresInternal(failuresCache)
                        }
                        dirtySinceSave++
                        if (dirtySinceSave >= 5) {
                            saveLedgerInternal(ledgerCache)
                            dirtySinceSave = 0
                        }
                        summarizeLedger(ledgerCache)
                    }

                    remainingPendingBytes = (remainingPendingBytes - fileLen).coerceAtLeast(0L)
                    val logEntry = AlistSyncLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        fileName = file.name,
                        remotePath = fullRemotePath,
                        sizeBytes = fileLen,
                        status = status,
                        detail = detail
                    )
                    _stateFlow.update { st ->
                        st.copy(
                            completedInRun = idx + 1,
                            currentFileSentBytes = 0L,
                            currentFileTotalBytes = 0L,
                            currentFileSpeedBps = 0L,
                            currentFileStage = "",
                            currentServerProgress = -1f,
                            uploadedBytesInRun = uploadedBytes,
                            syncedCount = syncedCount,
                            syncedBytes = syncedBytes,
                            pendingCount = (pendingFiles.size - idx - 1).coerceAtLeast(0),
                            pendingBytes = remainingPendingBytes,
                            recentLogs = (listOf(logEntry) + st.recentLogs).take(MAX_RECENT_LOGS)
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    failedCount++
                    val errMsg = e.message?.take(120).orEmpty().ifBlank { "上传异常" }
                    Log.w(TAG, "Upload failed for ${file.absolutePath} -> $fullRemotePath: $errMsg", e)
                    val isPerm = isPermanentUploadFailure(errMsg)
                    val quarantined = ledgerMutex.withLock {
                        val keyLower = file.absolutePath.lowercase(Locale.ROOT)
                        val prev = failuresCache[keyLower]
                        val nextAttempts = if (prev != null && prev.sizeBytes == fileLen && abs(prev.modifiedMs - fileMod) <= MODIFIED_TOLERANCE_MS) {
                            prev.attempts + 1
                        } else {
                            1
                        }
                        val nextRec = AlistSyncFailureRecord(
                            localPath = file.absolutePath,
                            sizeBytes = fileLen,
                            modifiedMs = fileMod,
                            attempts = nextAttempts,
                            lastFailedAtMs = System.currentTimeMillis(),
                            lastError = errMsg,
                            permanentSkip = isPerm
                        )
                        failuresCache[keyLower] = nextRec
                        saveFailuresInternal(failuresCache)
                        shouldSkipFailedFile(nextRec, fileLen, fileMod, manual = false)
                    }
                    if (quarantined) {
                        skippedFailedCount++
                    }
                    val detailMsg = if (quarantined) {
                        "$errMsg（已隔离跳过，不影响后续新照片）"
                    } else {
                        errMsg
                    }
                    val logEntry = AlistSyncLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        fileName = file.name,
                        remotePath = fullRemotePath,
                        sizeBytes = fileLen,
                        status = "failed",
                        detail = detailMsg
                    )
                    _stateFlow.update { st ->
                        st.copy(
                            completedInRun = idx + 1,
                            currentFileSentBytes = 0L,
                            currentFileTotalBytes = 0L,
                            currentFileSpeedBps = 0L,
                            currentFileStage = "",
                            currentServerProgress = -1f,
                            failedCount = failedCount,
                            skippedFailedCount = skippedFailedCount,
                            recentLogs = (listOf(logEntry) + st.recentLogs).take(MAX_RECENT_LOGS)
                        )
                    }
                }
            }

            if (dirtySinceSave > 0) {
                ledgerMutex.withLock { saveLedgerInternal(ledgerCache) }
            }

            // 将已同步文件的 AI 标签与描述合并上传到云端 `.album_assistant_tags.json`
            if (syncCfg.syncTags && collectedTagEntries.isNotEmpty()) {
                val deviceRoot = buildDeviceBackupRoot(syncCfg.remoteRootPath, syncCfg.deviceFolderName)
                runCatching {
                    mergeAndUploadCloudTagManifest(
                        serverUrl = serverUrl,
                        tokenProvider = { activeToken },
                        onTokenRefresh = ::refreshToken,
                        deviceRoot = deviceRoot,
                        deviceFolderName = syncCfg.deviceFolderName,
                        newEntries = collectedTagEntries
                    )
                }.onFailure {
                    Log.w(TAG, "Upload cloud tag manifest failed", it)
                }
            }

            val now = System.currentTimeMillis()
            val summary = buildString {
                append("同步完成：上传 $uploadedCount 项")
                if (uploadedBytes > 0L) append(" (${formatStorageBytes(uploadedBytes)})")
                if (skippedRemoteCount > 0) append("，云端秒传 $skippedRemoteCount 项")
                if (syncedTagCount > 0) append("，同步标签 $syncedTagCount 项")
                if (failedCount > 0) append("，失败 $failedCount 项（已自动隔离）")
                if (skippedOversizeCount > 0) append("，跳过超限 $skippedOversizeCount 项")
            }
            val finalLedgerSnapshot = ledgerMutex.withLock { HashMap(ledgerCache) }
            val (syncedLocal, syncedRemote, syncedDirs) = buildLedgerIndexSets(finalLedgerSnapshot)
            val normUploadedPending = pendingFiles
                .drop((uploadedCount + skippedRemoteCount).coerceAtMost(pendingFiles.size))
                .mapNotNull { PrivacyVaultService.normalizeMatchPath(it.absolutePath).takeIf { p -> p.isNotEmpty() } }
                .toSet()
            persistLastStatus(now, summary)
            _stateFlow.update {
                it.copy(
                    isSyncing = false,
                    syncDirection = "idle",
                    currentFileName = "",
                    currentLocalPath = "",
                    currentFileSentBytes = 0L,
                    currentFileTotalBytes = 0L,
                    currentFileSpeedBps = 0L,
                    currentFileStage = "",
                    currentServerProgress = -1f,
                    skippedOversizeCount = skippedOversizeCount,
                    skippedFailedCount = skippedFailedCount,
                    lastSyncAtMs = now,
                    lastStatusText = summary,
                    syncedLocalPaths = syncedLocal,
                    syncedRemotePaths = syncedRemote,
                    syncedDirPaths = syncedDirs,
                    pendingLocalPaths = if (failedCount == 0) emptySet() else normUploadedPending,
                    pendingDirPaths = if (failedCount == 0) emptySet() else it.pendingDirPaths
                )
            }
            if (uploadedCount > 0 || manual) {
                _syncEvents.tryEmit(summary)
            }
        } catch (ce: CancellationException) {
            ledgerMutex.withLock { saveLedgerInternal(ledgerCache) }
            val reason = ce.message?.takeIf { it.isNotBlank() } ?: "已暂停同步"
            _stateFlow.update {
                it.copy(
                    isSyncing = false,
                    syncDirection = "idle",
                    currentFileName = "",
                    currentLocalPath = "",
                    currentFileSentBytes = 0L,
                    currentFileTotalBytes = 0L,
                    currentFileSpeedBps = 0L,
                    currentFileStage = "",
                    currentServerProgress = -1f,
                    lastStatusText = reason
                )
            }
        } catch (e: Exception) {
            ledgerMutex.withLock { saveLedgerInternal(ledgerCache) }
            val msg = "同步中断：${e.message ?: "未知错误"}"
            Log.e(TAG, msg, e)
            persistLastStatus(System.currentTimeMillis(), msg)
            _stateFlow.update {
                it.copy(
                    isSyncing = false,
                    syncDirection = "idle",
                    currentFileName = "",
                    currentLocalPath = "",
                    currentFileSentBytes = 0L,
                    currentFileTotalBytes = 0L,
                    currentFileSpeedBps = 0L,
                    currentFileStage = "",
                    currentServerProgress = -1f,
                    lastStatusText = msg
                )
            }
        }
    }

    // ==================== 云端 AI 标签同步与无感拉回手机 ====================

    private fun parseTagsJsonSafe(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            gson.fromJson(raw, Array<String>::class.java)?.filterNotNull().orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun buildCloudTagEntry(file: File, fullRemotePath: String, row: ImageResultEntity): AlistCloudTagEntry {
        return AlistCloudTagEntry(
            relativePath = extractLocalRelativePath(file.absolutePath),
            remotePath = fullRemotePath,
            fileName = file.name,
            sizeBytes = file.length().coerceAtLeast(0L),
            modifiedMs = file.lastModified(),
            md5 = row.md5,
            category = row.category,
            subcategory = row.subcategory,
            tags = parseTagsJsonSafe(row.tagsJson),
            description = row.description,
            confidence = row.confidence,
            nsfw = row.nsfw
        )
    }

    private suspend fun mirrorLocalRowToAlistRoom(
        fullRemotePath: String,
        localRow: ImageResultEntity,
        fileLen: Long
    ) {
        val dao = database.imageResultDao()
        val alistKey = "alist://$fullRemotePath"
        val existing = runCatching { dao.getResultByPath(alistKey) }.getOrNull()
        runCatching {
            dao.insert(
                localRow.copy(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    taskId = existing?.taskId,
                    imagePath = alistKey,
                    size = fileLen.takeIf { it > 0L } ?: localRow.size
                )
            )
        }
    }

    private suspend fun downloadRemoteTagManifest(
        serverUrl: String,
        tokenProvider: () -> String?,
        onTokenRefresh: suspend () -> String?,
        deviceRoot: String
    ): AlistCloudTagManifest? {
        val manifestPath = "$deviceRoot/$CLOUD_TAG_MANIFEST_FILE_NAME".replace(Regex("/{2,}"), "/")
        var res = alistService.downloadFile(serverUrl, tokenProvider(), manifestPath)
        if (res.isFailure && AlistService.isAuthError(res.exceptionOrNull()?.message)) {
            val refreshed = onTokenRefresh()
            if (!refreshed.isNullOrBlank()) {
                res = alistService.downloadFile(serverUrl, refreshed, manifestPath)
            }
        }
        val bytes = res.getOrNull() ?: return null
        return runCatching {
            gson.fromJson(bytes.toString(Charsets.UTF_8), AlistCloudTagManifest::class.java)?.sanitized()
        }.getOrNull()
    }

    private suspend fun mergeAndUploadCloudTagManifest(
        serverUrl: String,
        tokenProvider: () -> String?,
        onTokenRefresh: suspend () -> String?,
        deviceRoot: String,
        deviceFolderName: String,
        newEntries: List<AlistCloudTagEntry>
    ) {
        val existingManifest = downloadRemoteTagManifest(serverUrl, tokenProvider, onTokenRefresh, deviceRoot)
        val mergedMap = LinkedHashMap<String, AlistCloudTagEntry>()
        existingManifest?.entries.orEmpty().forEach { e ->
            val key = e.remotePath.ifBlank { e.relativePath }.lowercase(Locale.ROOT)
            if (key.isNotEmpty()) mergedMap[key] = e
        }
        newEntries.forEach { e ->
            val key = e.remotePath.ifBlank { e.relativePath }.lowercase(Locale.ROOT)
            if (key.isNotEmpty()) mergedMap[key] = e
        }
        val manifest = AlistCloudTagManifest(
            version = 1,
            deviceName = deviceFolderName,
            updatedAtMs = System.currentTimeMillis(),
            entries = mergedMap.values.toList()
        )
        val tmpFile = File(context.cacheDir, "alist_tags_upload_${System.currentTimeMillis()}.json")
        try {
            tmpFile.writeText(gson.toJson(manifest), Charsets.UTF_8)
            var uploadRes = runCatching {
                alistService.uploadFile(serverUrl, tokenProvider(), deviceRoot, tmpFile, CLOUD_TAG_MANIFEST_FILE_NAME)
            }
            if (uploadRes.isFailure && AlistService.isAuthError(uploadRes.exceptionOrNull()?.message)) {
                val refreshed = onTokenRefresh()
                if (!refreshed.isNullOrBlank()) {
                    uploadRes = runCatching {
                        alistService.uploadFile(serverUrl, refreshed, deviceRoot, tmpFile, CLOUD_TAG_MANIFEST_FILE_NAME)
                    }
                }
            }
            uploadRes.getOrThrow()
        } finally {
            runCatching { tmpFile.delete() }
        }
    }

    private suspend fun applyTagEntryToLocalRoom(localPath: String, entry: AlistCloudTagEntry): Boolean {
        if (!entry.hasLabelData()) return false
        val dao = database.imageResultDao()
        val existing = runCatching { dao.getResultByPath(localPath) }.getOrNull()
        val tagsJson = gson.toJson(entry.safeTags)
        if (existing != null && (!existing.category.isNullOrBlank() || !existing.tagsJson.isNullOrBlank())) {
            return false // 本机已有完整标签，不覆盖用户后续本地微调
        }
        return runCatching {
            dao.insert(
                ImageResultEntity(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    taskId = existing?.taskId,
                    imagePath = localPath,
                    status = "completed",
                    processedAt = System.currentTimeMillis().toString(),
                    category = entry.category ?: existing?.category ?: "未分类",
                    subcategory = entry.subcategory ?: existing?.subcategory,
                    tagsJson = tagsJson,
                    description = entry.description ?: existing?.description,
                    confidence = entry.confidence,
                    nsfw = entry.nsfw ?: existing?.nsfw,
                    size = entry.sizeBytes.takeIf { it > 0L } ?: existing?.size ?: 0L,
                    md5 = entry.md5 ?: existing?.md5,
                    organized = existing?.organized ?: false
                )
            )
            true
        }.getOrDefault(false)
    }

    /**
     * 从 AList 云端无感同步标签与缺失照片回本机：
     * - [downloadMissingMedia] = false：仅静默拉取 `.album_assistant_tags.json` 补全本机缺失的 AI 分类/标签/描述；
     * - [downloadMissingMedia] = true：额外扫描云端设备目录，将本机已删/换机缺失的照片下载回对应相册、恢复 mtime、登记同步账本并还原标签。
     */
    suspend fun syncBackFromCloud(
        downloadMissingMedia: Boolean = true,
        silent: Boolean = false
    ): Result<String> = syncMutex.withLock {
        val syncCfg = _configFlow.value
        val appCfg = configRepository.loadConfig()
        if (!appCfg.sourceMode.equals("alist", ignoreCase = true)) {
            return@withLock Result.failure(IllegalStateException("照片来源已关闭 AList，云端回传已停用"))
        }
        val serverUrl = appCfg.alistUrl.trim()
        if (serverUrl.isBlank()) {
            return@withLock Result.failure(IllegalStateException("请先配置 AList 服务地址与账号"))
        }
        val deviceRoot = buildDeviceBackupRoot(syncCfg.remoteRootPath, syncCfg.deviceFolderName)
        var activeToken = appCfg.alistToken

        suspend fun refreshToken(): String? {
            val refreshed = configRepository.refreshAlistTokenIfPossible(alistService)
            if (!refreshed.isNullOrBlank()) activeToken = refreshed
            return refreshed
        }

        if (!silent) {
            _stateFlow.update {
                it.copy(
                    isSyncing = true,
                    syncDirection = "download",
                    currentFileName = "正在读取云端标签与备份清单...",
                    currentLocalPath = "",
                    completedInRun = 0,
                    totalInRun = 0
                )
            }
        }

        try {
            val storageRoot = Environment.getExternalStorageDirectory()
            val dao = database.imageResultDao()
            val manifest = downloadRemoteTagManifest(serverUrl, { activeToken }, ::refreshToken, deviceRoot)
            val entries = manifest?.entries.orEmpty()
            val byRemoteLower = HashMap<String, AlistCloudTagEntry>(entries.size)
            entries.forEach { e ->
                if (e.remotePath.isNotBlank()) byRemoteLower[e.remotePath.lowercase(Locale.ROOT)] = e
            }

            var restoredTagCount = 0
            // 1. 先按清单回填本机已存在图片缺失的 AI 标签
            for (entry in entries) {
                if (!entry.hasLabelData()) continue
                if (isInternalRecoveryPath(entry.relativePath) || isInternalRecoveryPath(entry.remotePath)) continue
                val directTarget = resolveLocalRestoreTarget(
                    storageRoot.absolutePath,
                    entry.relativePath,
                    entry.fileName
                )
                val targetFile = File(directTarget)
                val existingLocal = when {
                    targetFile.isFile -> targetFile.absolutePath
                    !entry.md5.isNullOrBlank() -> runCatching { dao.getResultByMd5(entry.md5) }.getOrNull()?.imagePath
                    else -> null
                }
                if (existingLocal != null && File(existingLocal).isFile) {
                    if (applyTagEntryToLocalRoom(existingLocal, entry)) {
                        restoredTagCount++
                    }
                }
            }

            var downloadedCount = 0
            var downloadedBytes = 0L
            val downloadedPathsForScan = ArrayList<String>()

            if (downloadMissingMedia) {
                val remoteFiles = ArrayList<AlistFileInfo>()
                suspend fun listWithAuth(dirPath: String): Result<List<AlistFileInfo>> {
                    var r = alistService.listDirectory(serverUrl, activeToken, dirPath, refresh = false)
                    if (r.isFailure && AlistService.isAuthError(r.exceptionOrNull()?.message)) {
                        val refreshed = refreshToken()
                        if (!refreshed.isNullOrBlank()) {
                            r = alistService.listDirectory(serverUrl, refreshed, dirPath, refresh = false)
                        }
                    }
                    return r
                }

                suspend fun collectRemote(dirPath: String, depth: Int) {
                    if (depth > 8) return
                    val r = listWithAuth(dirPath)
                    val children = r.getOrNull() ?: return
                    for (child in children) {
                        if (child.isDirectory) {
                            if (!child.name.startsWith(".") &&
                                !PrivacyVaultService.isInternalRecoveryDirName(child.name)
                            ) {
                                collectRemote(child.path, depth + 1)
                            }
                        } else if (!child.name.startsWith(".") && child.name != CLOUD_TAG_MANIFEST_FILE_NAME) {
                            val ext = child.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                            if (ext in SupportedImageFormats.MEDIA_EXTENSIONS) {
                                remoteFiles.add(child)
                            }
                        }
                    }
                }

                collectRemote(deviceRoot, 0)
                val normDevicePrefix = deviceRoot.trimEnd('/') + "/"
                val ledgerSnapshot = ledgerMutex.withLock { HashMap(ledgerCache) }
                val vaultOrigPaths = if (syncCfg.skipHiddenVaultFiles) {
                    privacyVaultService.allVaultOriginalPaths()
                } else {
                    emptySet()
                }

                val missingRemote = remoteFiles.filter { info ->
                    val ext = info.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (syncCfg.pullSkipVideos && ext in SupportedImageFormats.VIDEO_EXTENSIONS) {
                        return@filter false
                    }
                    if (!matchesMaxSizeMb(info.size, syncCfg.pullMaxFileSizeMb)) {
                        return@filter false
                    }
                    val normPath = normalizeRemotePath(info.path)
                    if (isInternalRecoveryPath(normPath)) return@filter false
                    val rel = if (normPath.startsWith(normDevicePrefix, ignoreCase = true)) {
                        normPath.substring(normDevicePrefix.length)
                    } else {
                        info.name
                    }
                    val manifestEntry = byRemoteLower[normPath.lowercase(Locale.ROOT)]
                    if (isInternalRecoveryPath(manifestEntry?.relativePath.orEmpty()) || isInternalRecoveryPath(rel)) {
                        return@filter false
                    }
                    val localTarget = resolveLocalRestoreTarget(
                        storageRoot.absolutePath,
                        manifestEntry?.relativePath ?: rel,
                        info.name
                    )
                    if (!matchesSelectedPullFolders(localTarget, syncCfg.selectedLocalDirs, syncCfg.pullSelectedFoldersOnly)) {
                        return@filter false
                    }
                    if (localTarget.lowercase(Locale.ROOT) in vaultOrigPaths ||
                        PrivacyVaultService.normalizeMatchPath(localTarget) in vaultOrigPaths
                    ) {
                        return@filter false
                    }
                    val targetFile = File(localTarget)
                    val trackedElsewhere = ledgerSnapshot.values.any {
                        it.remotePath.equals(normPath, ignoreCase = true) && File(it.localPath).isFile
                    }
                    !targetFile.isFile && !trackedElsewhere
                }.sortedBy { it.size.coerceAtLeast(0L) }

                _stateFlow.update {
                    it.copy(
                        syncDirection = "download",
                        currentFileSentBytes = 0L,
                        currentFileTotalBytes = 0L,
                        currentFileSpeedBps = 0L,
                        currentFileStage = "",
                        currentServerProgress = -1f,
                        totalInRun = missingRemote.size,
                        completedInRun = 0
                    )
                }

                for ((idx, info) in missingRemote.withIndex()) {
                    if (!kotlinx.coroutines.currentCoroutineContext().isActive) break
                    val normPath = normalizeRemotePath(info.path)
                    val rel = if (normPath.startsWith(normDevicePrefix, ignoreCase = true)) {
                        normPath.substring(normDevicePrefix.length)
                    } else {
                        info.name
                    }
                    val manifestEntry = byRemoteLower[normPath.lowercase(Locale.ROOT)]
                    val localTarget = resolveLocalRestoreTarget(
                        storageRoot.absolutePath,
                        manifestEntry?.relativePath ?: rel,
                        info.name
                    )
                    _stateFlow.update {
                        it.copy(
                            syncDirection = "download",
                            currentFileName = info.name,
                            currentLocalPath = localTarget,
                            currentFileSentBytes = 0L,
                            currentFileTotalBytes = info.size.coerceAtLeast(0L),
                            currentFileSpeedBps = 0L,
                            currentFileStage = "downloading",
                            currentServerProgress = -1f,
                            completedInRun = idx
                        )
                    }

                    var dlSpeedWindowStartNs = System.nanoTime()
                    var dlSpeedWindowStartBytes = 0L
                    var dlLatestSpeedBps = 0L
                    val dlProgressCb: (Long, Long) -> Unit = { got, total ->
                        val nowNs = System.nanoTime()
                        val elapsedNs = nowNs - dlSpeedWindowStartNs
                        if (elapsedNs >= 600_000_000L && got > dlSpeedWindowStartBytes) {
                            val delta = got - dlSpeedWindowStartBytes
                            dlLatestSpeedBps = ((delta.toDouble() * 1_000_000_000.0) / elapsedNs.toDouble()).toLong().coerceAtLeast(0L)
                            dlSpeedWindowStartNs = nowNs
                            dlSpeedWindowStartBytes = got
                        } else if (dlLatestSpeedBps == 0L && elapsedNs > 100_000_000L && got > 0L) {
                            dlLatestSpeedBps = ((got.toDouble() * 1_000_000_000.0) / elapsedNs.toDouble()).toLong().coerceAtLeast(0L)
                        }
                        _stateFlow.update { st ->
                            st.copy(
                                currentFileSentBytes = got,
                                currentFileTotalBytes = if (total > 0L) total else info.size.coerceAtLeast(0L),
                                currentFileSpeedBps = dlLatestSpeedBps,
                                currentFileStage = "downloading",
                                currentServerProgress = -1f
                            )
                        }
                    }

                    val outFile = File(localTarget)
                    var dl = alistService.downloadFileToFileWithResume(
                        serverUrl = serverUrl,
                        token = activeToken,
                        path = normPath,
                        destFile = outFile,
                        expectedSize = info.size,
                        onProgress = dlProgressCb
                    )
                    if (dl.isFailure && AlistService.isAuthError(dl.exceptionOrNull()?.message)) {
                        val refreshed = refreshToken()
                        if (!refreshed.isNullOrBlank()) {
                            dlSpeedWindowStartNs = System.nanoTime()
                            dlSpeedWindowStartBytes = 0L
                            dlLatestSpeedBps = 0L
                            dl = alistService.downloadFileToFileWithResume(
                                serverUrl = serverUrl,
                                token = refreshed,
                                path = normPath,
                                destFile = outFile,
                                expectedSize = info.size,
                                onProgress = dlProgressCb
                            )
                        }
                    }
                    if (dl.isFailure) continue
                    val restoredMtime = manifestEntry?.modifiedMs?.takeIf { it > 0L } ?: System.currentTimeMillis()
                    runCatching { outFile.setLastModified(restoredMtime) }
                    downloadedPathsForScan.add(outFile.absolutePath)

                    if (manifestEntry != null && applyTagEntryToLocalRoom(outFile.absolutePath, manifestEntry)) {
                        restoredTagCount++
                    }

                    val savedBytes = outFile.length()
                    val rec = AlistSyncedFileRecord(
                        localPath = outFile.absolutePath,
                        remotePath = normPath,
                        sizeBytes = savedBytes,
                        modifiedMs = outFile.lastModified(),
                        syncedAtMs = System.currentTimeMillis()
                    )
                    ledgerMutex.withLock {
                        ledgerCache[outFile.absolutePath.lowercase(Locale.ROOT)] = rec
                        syncedRemoteToLocalMap[normPath.lowercase(Locale.ROOT)] = outFile.absolutePath
                    }
                    downloadedCount++
                    downloadedBytes += savedBytes
                    val logEntry = AlistSyncLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        fileName = outFile.name,
                        remotePath = normPath,
                        sizeBytes = savedBytes,
                        status = "downloaded",
                        detail = "已同步回本机 ${outFile.parentFile?.name.orEmpty()}"
                    )
                    _stateFlow.update {
                        it.copy(
                            completedInRun = idx + 1,
                            currentFileSentBytes = 0L,
                            currentFileTotalBytes = 0L,
                            currentFileSpeedBps = 0L,
                            currentFileStage = "",
                            currentServerProgress = -1f,
                            recentLogs = (listOf(logEntry) + it.recentLogs).take(MAX_RECENT_LOGS)
                        )
                    }
                }

                if (downloadedCount > 0) {
                    ledgerMutex.withLock { saveLedgerInternal(ledgerCache) }
                    runCatching {
                        MediaScannerConnection.scanFile(
                            context,
                            downloadedPathsForScan.toTypedArray(),
                            null,
                            null
                        )
                    }
                }
            }

            val msg = buildString {
                append("云端同步到本机完成：")
                if (downloadMissingMedia) {
                    append("拉回 $downloadedCount 项")
                    if (downloadedBytes > 0L) append(" (${formatStorageBytes(downloadedBytes)})")
                    append("，")
                }
                append("补全 AI 标签 $restoredTagCount 项")
            }
            val now = System.currentTimeMillis()
            val hasVisibleDelta = downloadedCount > 0 || restoredTagCount > 0
            if (!silent || hasVisibleDelta) {
                persistLastStatus(now, msg)
                val logNote = if (downloadedCount > 0 || restoredTagCount > 0) {
                    listOf(
                        AlistSyncLogEntry(
                            timestampMs = now,
                            fileName = if (downloadedCount > 0) "云端拉回 $downloadedCount 项" else "AI 标签同步",
                            remotePath = deviceRoot,
                            sizeBytes = downloadedBytes,
                            status = "downloaded",
                            detail = msg
                        )
                    )
                } else emptyList()
                val updatedLedger = ledgerMutex.withLock { HashMap(ledgerCache) }
                val (syncedLocal, syncedRemote, syncedDirs) = buildLedgerIndexSets(updatedLedger)
                _stateFlow.update { st ->
                    st.copy(
                        isSyncing = false,
                        syncDirection = "idle",
                        currentFileName = "",
                        currentLocalPath = "",
                        currentFileSentBytes = 0L,
                        currentFileTotalBytes = 0L,
                        currentFileSpeedBps = 0L,
                        currentFileStage = "",
                        currentServerProgress = -1f,
                        lastSyncAtMs = now,
                        lastStatusText = msg,
                        syncedCount = updatedLedger.size,
                        syncedBytes = summarizeLedger(updatedLedger).second,
                        syncedLocalPaths = syncedLocal,
                        syncedRemotePaths = syncedRemote,
                        syncedDirPaths = syncedDirs,
                        recentLogs = if (downloadedCount == 0 && logNote.isNotEmpty()) {
                            (logNote + st.recentLogs).take(MAX_RECENT_LOGS)
                        } else st.recentLogs
                    )
                }
                _syncEvents.tryEmit(msg)
            } else {
                _stateFlow.update {
                    it.copy(
                        syncDirection = "idle",
                        currentLocalPath = "",
                        currentFileSentBytes = 0L,
                        currentFileTotalBytes = 0L,
                        currentFileSpeedBps = 0L,
                        currentFileStage = "",
                        currentServerProgress = -1f
                    )
                }
            }
            if (downloadedCount > 0) {
                _mediaDownloadedEvents.tryEmit(downloadedPathsForScan.toSet())
                scanPendingStats()
            } else if (!silent) {
                scanPendingStats()
            }
            Result.success(msg)
        } catch (e: Exception) {
            Log.w(TAG, "syncBackFromCloud failed", e)
            val errMsg = "云端同步回本机失败：${e.message ?: "未知错误"}"
            if (!silent) {
                _stateFlow.update {
                    it.copy(
                        isSyncing = false,
                        syncDirection = "idle",
                        currentFileName = "",
                        currentLocalPath = "",
                        currentFileSentBytes = 0L,
                        currentFileTotalBytes = 0L,
                        currentFileSpeedBps = 0L,
                        currentFileStage = "",
                        currentServerProgress = -1f,
                        lastStatusText = errMsg
                    )
                }
                _syncEvents.tryEmit(errMsg)
            }
            Result.failure(e)
        }
    }

    private fun updateStatusText(msg: String) {
        val now = System.currentTimeMillis()
        persistLastStatus(now, msg)
        _stateFlow.update { it.copy(lastStatusText = msg) }
    }

    private fun persistLastStatus(timestampMs: Long, status: String) {
        prefs.edit()
            .putLong(KEY_LAST_SYNC_AT, timestampMs)
            .putString(KEY_LAST_STATUS, status)
            .apply()
    }
}
