package com.example.albumassistant.data.service

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
    val skipHiddenVaultFiles: Boolean = true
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
            selectedLocalDirs = safeDirs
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
 * 可选同步本机相册目录信息
 */
data class LocalAlbumSyncFolder(
    val path: String,
    val displayName: String,
    val itemCount: Int,
    val totalBytes: Long
)

/**
 * AList 自动云同步实时运行状态与手机同步空间占用统计
 */
data class AlistSyncRuntimeState(
    val isSyncing: Boolean = false,
    val isScanningLocal: Boolean = false,
    val currentFileName: String = "",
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
    val remoteMeasuredCount: Int? = null,
    val remoteMeasuredBytes: Long? = null,
    val remoteMeasuredAtMs: Long = 0L,
    val isMeasuringRemote: Boolean = false,
    val lastSyncAtMs: Long = 0L,
    val lastStatusText: String = "",
    val recentLogs: List<AlistSyncLogEntry> = emptyList()
)

/**
 * AList 本机自动云同步备份服务（v3.0.2）：
 * - 对标手机系统云相册服务：自定义云端备份根路径 + 自动按本机型号建目录（如 `/网盘/相册备份/V2509A/DCIM/Camera`）
 * - 支持「保留本机相册目录结构」或「按拍摄年月平铺」两种远端组织方式
 * - 自动监听系统相册新增照片/视频，按 Wi-Fi / 充电策略静默增量上传，且自动跳过隐私空间已隐藏照片
 * - 实时追踪本机同步量（已同步/待同步张数与体积）并支持一键测量 AList 云端本机目录实际占用量
 */
@Singleton
class AlistAutoSyncService @Inject constructor(
    @ApplicationContext private val context: Context,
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
        private const val AUTO_WATCH_DEBOUNCE_MS = 6_000L
        private const val MAX_RECENT_LOGS = 30
        private const val MODIFIED_TOLERANCE_MS = 2_000L

        private val DEFAULT_STANDARD_ROOTS = listOf("DCIM", "Pictures", "Movies")

        private val FORBIDDEN_SEGMENT_REGEX = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ledgerMutex = Mutex()
    private val syncMutex = Mutex()

    private val _configFlow = MutableStateFlow(loadConfigFromPrefs())
    val configFlow: StateFlow<AlistSyncConfig> = _configFlow.asStateFlow()

    private val _stateFlow = MutableStateFlow(loadInitialRuntimeState())
    val stateFlow: StateFlow<AlistSyncRuntimeState> = _stateFlow.asStateFlow()

    @Volatile
    private var ledgerCache: MutableMap<String, AlistSyncedFileRecord> = LinkedHashMap()

    @Volatile
    private var activeSyncJob: Job? = null

    @Volatile
    private var autoWatchDebounceJob: Job? = null

    private var mediaObserver: ContentObserver? = null

    init {
        val loaded = loadLedgerInternal()
        ledgerCache = loaded
        val (syncedCount, syncedBytes) = summarizeLedger(loaded)
        _stateFlow.update {
            it.copy(
                syncedCount = syncedCount,
                syncedBytes = syncedBytes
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

    private fun summarizeLedger(map: Map<String, AlistSyncedFileRecord>): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        for (rec in map.values) {
            count++
            bytes += rec.sizeBytes.coerceAtLeast(0L)
        }
        return count to bytes
    }

    fun currentConfig(): AlistSyncConfig = _configFlow.value

    fun updateConfig(transform: (AlistSyncConfig) -> AlistSyncConfig) {
        val next = transform(_configFlow.value).sanitized()
        _configFlow.value = next
        prefs.edit().putString(KEY_CONFIG_JSON, gson.toJson(next)).apply()
        syncObserverState()
        scope.launch {
            scanPendingStats()
            if (next.enabled && next.autoWatchNewMedia) {
                scheduleAutoSyncDebounced(delayMs = 2_000L)
            }
        }
    }

    /**
     * 应用启动时注册新媒体防抖监听（仅在启用自动同步且勾选自动监听新媒体时触发上传）。
     */
    fun ensureObserverStarted() {
        syncObserverState()
        val cfg = _configFlow.value
        if (cfg.enabled) {
            scope.launch {
                scanPendingStats()
                if (cfg.autoWatchNewMedia) {
                    scheduleAutoSyncDebounced(delayMs = 8_000L)
                }
            }
        }
    }

    private fun syncObserverState() {
        val shouldWatch = _configFlow.value.enabled && _configFlow.value.autoWatchNewMedia
        Handler(Looper.getMainLooper()).post {
            if (shouldWatch) {
                if (mediaObserver == null) {
                    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean, uri: Uri?) {
                            super.onChange(selfChange, uri)
                            if (_configFlow.value.enabled && _configFlow.value.autoWatchNewMedia) {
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
            if (!cfg.enabled || !cfg.autoWatchNewMedia) return@launch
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
        val lower = name.lowercase(Locale.ROOT)
        if (lower == "thumbnails" || lower == ".thumbnails" || lower == "cache" || lower == "temp") return true
        val pathLower = dir.absolutePath.lowercase(Locale.ROOT)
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
            val ledgerSnapshot = ledgerMutex.withLock { HashMap(ledgerCache) }
            val (syncedCount, syncedBytes) = summarizeLedger(ledgerSnapshot)

            var pendingCount = 0
            var pendingBytes = 0L
            var scopeTotalCount = 0
            var scopeTotalBytes = 0L

            for (f in files) {
                val len = f.length().coerceAtLeast(0L)
                scopeTotalCount++
                scopeTotalBytes += len
                if (needsUpload(f.absolutePath, len, f.lastModified(), ledgerSnapshot)) {
                    pendingCount++
                    pendingBytes += len
                }
            }

            _stateFlow.update {
                it.copy(
                    isScanningLocal = false,
                    syncedCount = syncedCount,
                    syncedBytes = syncedBytes,
                    pendingCount = pendingCount,
                    pendingBytes = pendingBytes,
                    localScopeTotalCount = scopeTotalCount,
                    localScopeTotalBytes = scopeTotalBytes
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
    fun syncNow(manual: Boolean = true): Job {
        if (_stateFlow.value.isSyncing && activeSyncJob?.isActive == true) {
            return activeSyncJob!!
        }
        val job = scope.launch {
            runSyncInternal(manual)
        }
        activeSyncJob = job
        return job
    }

    fun stopSync() {
        activeSyncJob?.cancel()
        activeSyncJob = null
        _stateFlow.update {
            it.copy(
                isSyncing = false,
                currentFileName = "",
                lastStatusText = "已手动暂停同步"
            )
        }
    }

    suspend fun clearSyncLedger() = withContext(Dispatchers.IO) {
        ledgerMutex.withLock {
            ledgerCache.clear()
            saveLedgerInternal(ledgerCache)
        }
        _stateFlow.update {
            it.copy(
                syncedCount = 0,
                syncedBytes = 0L,
                failedCount = 0,
                recentLogs = emptyList(),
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

    private suspend fun runSyncInternal(manual: Boolean) = syncMutex.withLock {
        val syncCfg = _configFlow.value
        if (!manual && !syncCfg.enabled) return@withLock

        val appCfg = configRepository.loadConfig()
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
                currentFileName = "正在扫描待同步媒体...",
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
            val ledgerSnapshot = ledgerMutex.withLock { HashMap(ledgerCache) }
            val pendingFiles = allFiles.filter { f ->
                needsUpload(f.absolutePath, f.length(), f.lastModified(), ledgerSnapshot)
            }

            val scopeBytes = allFiles.sumOf { it.length().coerceAtLeast(0L) }
            val pendingBytes = pendingFiles.sumOf { it.length().coerceAtLeast(0L) }

            _stateFlow.update {
                it.copy(
                    totalInRun = pendingFiles.size,
                    pendingCount = pendingFiles.size,
                    pendingBytes = pendingBytes,
                    localScopeTotalCount = allFiles.size,
                    localScopeTotalBytes = scopeBytes
                )
            }

            if (pendingFiles.isEmpty()) {
                val now = System.currentTimeMillis()
                val msg = "本机相册已全部同步至 AList（共 ${allFiles.size} 项）"
                persistLastStatus(now, msg)
                _stateFlow.update {
                    it.copy(
                        isSyncing = false,
                        currentFileName = "",
                        lastSyncAtMs = now,
                        lastStatusText = msg
                    )
                }
                return@withLock
            }

            var activeToken = appCfg.alistToken
            val verifiedRemoteDirs = HashSet<String>()
            val remoteDirFileSizes = HashMap<String, MutableMap<String, Long>>()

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
                        var uploadRes = runCatching {
                            alistService.uploadFile(serverUrl, activeToken, remoteDir, file, remoteName)
                        }
                        if (uploadRes.isFailure && AlistService.isAuthError(uploadRes.exceptionOrNull()?.message)) {
                            val refreshed = refreshToken()
                            if (!refreshed.isNullOrBlank()) {
                                uploadRes = runCatching {
                                    alistService.uploadFile(serverUrl, refreshed, remoteDir, file, remoteName)
                                }
                            }
                        }
                        if (uploadRes.isFailure) {
                            throw uploadRes.exceptionOrNull() ?: IllegalStateException("上传失败")
                        }
                        remoteExistingMap[remoteName] = fileLen
                        uploadedCount++
                        uploadedBytes += fileLen
                        status = "uploaded"
                        detail = "已上传至 $remoteDir"
                    }

                    val record = AlistSyncedFileRecord(
                        localPath = file.absolutePath,
                        remotePath = fullRemotePath,
                        sizeBytes = fileLen,
                        modifiedMs = fileMod,
                        syncedAtMs = System.currentTimeMillis()
                    )
                    val (syncedCount, syncedBytes) = ledgerMutex.withLock {
                        ledgerCache[file.absolutePath.lowercase(Locale.ROOT)] = record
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
                            uploadedBytesInRun = uploadedBytes,
                            syncedCount = syncedCount,
                            syncedBytes = syncedBytes,
                            pendingCount = (pendingFiles.size - idx - 1 + failedCount).coerceAtLeast(0),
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
                    val logEntry = AlistSyncLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        fileName = file.name,
                        remotePath = fullRemotePath,
                        sizeBytes = fileLen,
                        status = "failed",
                        detail = errMsg
                    )
                    _stateFlow.update { st ->
                        st.copy(
                            completedInRun = idx + 1,
                            failedCount = failedCount,
                            recentLogs = (listOf(logEntry) + st.recentLogs).take(MAX_RECENT_LOGS)
                        )
                    }
                }
            }

            if (dirtySinceSave > 0) {
                ledgerMutex.withLock { saveLedgerInternal(ledgerCache) }
            }

            val now = System.currentTimeMillis()
            val summary = buildString {
                append("同步完成：上传 $uploadedCount 项")
                if (uploadedBytes > 0L) append(" (${formatStorageBytes(uploadedBytes)})")
                if (skippedRemoteCount > 0) append("，云端秒传 $skippedRemoteCount 项")
                if (failedCount > 0) append("，失败 $failedCount 项")
            }
            persistLastStatus(now, summary)
            _stateFlow.update {
                it.copy(
                    isSyncing = false,
                    currentFileName = "",
                    lastSyncAtMs = now,
                    lastStatusText = summary
                )
            }
        } catch (ce: CancellationException) {
            ledgerMutex.withLock { saveLedgerInternal(ledgerCache) }
            val reason = ce.message?.takeIf { it.isNotBlank() } ?: "已暂停同步"
            _stateFlow.update {
                it.copy(
                    isSyncing = false,
                    currentFileName = "",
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
                    currentFileName = "",
                    lastStatusText = msg
                )
            }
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
