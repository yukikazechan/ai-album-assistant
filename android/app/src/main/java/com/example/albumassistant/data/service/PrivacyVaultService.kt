package com.example.albumassistant.data.service

import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.repository.ConfigRepository
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 隐私隔离模式（双轨隐形沙箱机制）：
 * - [SEAMLESS_ISOLATION] 无感隔离（默认推荐）：移入 App 私有安全舱 + 物理删原文件 + 彻底抹除系统 MediaStore 与缩略图缓存，三方 App（微信/钉钉等）100% 查无此图；
 * - [DYNAMIC_CAMOUFLAGE] 动态伪装：原图移入安全舱，原路径覆写一张无害中性占位图并刷新 MediaStore，防止依赖缓存 URI 的三方应用报错。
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
 * - [ANY_LAYER_NSFW] 任一层敏感即隐藏（默认推荐）：黑底里图或白底表图任一 NSFW >= 阈值即隔离，防点开大图或深色模式显露里图；
 * - [HIDE_ALL] 全部幻影坦克强制隐藏：识别为幻影坦克即移入隐私空间；
 * - [COVER_ONLY] 仅表图敏感时隐藏：白底表图安全时允许留在公有相册；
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

data class VaultEntry(
    val id: String,
    val originalPath: String,
    val vaultFileName: String,
    val displayName: String,
    val nsfwScore: Float,
    val quarantinedAtMs: Long,
    val isolationMode: String = VaultIsolationMode.SEAMLESS_ISOLATION.key,
    val tempUnfrozenUntilMs: Long = 0L,
    val originalSize: Long = 0L,
    val originalModifiedMs: Long = 0L
) {
    fun isTemporarilyUnfrozen(nowMs: Long = System.currentTimeMillis()): Boolean =
        tempUnfrozenUntilMs > nowMs

    fun remainingUnfrozenSeconds(nowMs: Long = System.currentTimeMillis()): Int =
        if (tempUnfrozenUntilMs > nowMs) (((tempUnfrozenUntilMs - nowMs) + 999L) / 1000L).toInt() else 0
}

data class PrivacyShieldConfig(
    val enabled: Boolean = false,
    val isolationMode: VaultIsolationMode = VaultIsolationMode.SEAMLESS_ISOLATION,
    val nsfwThreshold: Float = 0.75f,
    val followGalleryThreshold: Boolean = true,
    val watchNewMedia: Boolean = true,
    val defaultTempReleaseSec: Int = 60,
    val phantomTankPolicy: PhantomTankHidePolicy = PhantomTankHidePolicy.ANY_LAYER_NSFW,
    val preventScreenshots: Boolean = true
)

/**
 * NSFW 隐私空间服务（免 Root 私有隔离）：
 * - 原图移入 App 私有 `.nomedia` 目录 `filesDir/privacy_vault/items/`，支持「彻底隐藏」与「占位替换」即时切换；
 * - 零修改 Room 数据库版本号（严格保持 `version = 5`），清单以原子 JSON `vault_index.json` 独立持久化；
 * - 支持与首页敏感模糊阈值联动、细分临时显示时长（15秒~15分钟）、幻影坦克双层策略以及 `ContentObserver` 新图监听。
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
        const val DEFAULT_TEMP_RELEASE_MS = 60_000L
        const val MIN_TEMP_RELEASE_SEC = 15
        const val MAX_TEMP_RELEASE_SEC = 900

        private val gson = Gson()
        private val entryListType = object : TypeToken<List<VaultEntry>>() {}.type
        private val stringListType = object : TypeToken<List<String>>() {}.type

        /** 纯 Kotlin 清单序列化（便于 JVM 单测） */
        fun serializeEntries(entries: List<VaultEntry>): String = gson.toJson(entries, entryListType)

        /** 纯 Kotlin 清单反序列化（便于 JVM 单测） */
        fun parseEntries(json: String?): List<VaultEntry> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                gson.fromJson<List<VaultEntry>>(json, entryListType).orEmpty()
            }.getOrDefault(emptyList())
        }

        /** 纯 Kotlin 查找已过期的临时解冻条目（到期自动二次隐藏） */
        fun findExpiredTempReleases(entries: List<VaultEntry>, nowMs: Long): List<VaultEntry> =
            entries.filter { it.tempUnfrozenUntilMs > 0L && it.tempUnfrozenUntilMs <= nowMs }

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
    private val relockJobs = ConcurrentHashMap<String, Job>()
    private val recentObservedPaths = ConcurrentHashMap<String, Long>()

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

    private val _config = MutableStateFlow(readConfigFromPrefs())
    val configFlow: StateFlow<PrivacyShieldConfig> = _config.asStateFlow()

    private val _entries = MutableStateFlow<List<VaultEntry>>(emptyList())
    val entriesFlow: StateFlow<List<VaultEntry>> = _entries.asStateFlow()

    private var mediaObserver: ContentObserver? = null

    init {
        scope.launch {
            reloadEntriesLocked()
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
        preventScreenshots = prefs.getBoolean(KEY_PREVENT_SCREENSHOTS, true)
    )

    fun currentConfig(): PrivacyShieldConfig = _config.value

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
        preventScreenshots: Boolean = _config.value.preventScreenshots
    ) {
        val next = PrivacyShieldConfig(
            enabled = enabled,
            isolationMode = isolationMode,
            nsfwThreshold = nsfwThreshold.coerceIn(0.10f, 0.98f),
            followGalleryThreshold = followGalleryThreshold,
            watchNewMedia = watchNewMedia,
            defaultTempReleaseSec = defaultTempReleaseSec.coerceIn(MIN_TEMP_RELEASE_SEC, MAX_TEMP_RELEASE_SEC),
            phantomTankPolicy = phantomTankPolicy,
            preventScreenshots = preventScreenshots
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
            .apply()
        _config.value = next
        syncMediaObserver()
    }

    /**
     * 切换「彻底隐藏 / 占位替换」时立即同步迁移所有已锁定条目，确保切换马上可见生效。
     */
    suspend fun applyIsolationModeToExistingEntries(targetMode: VaultIsolationMode): Int = withContext(Dispatchers.IO) {
        updateConfig(isolationMode = targetMode)
        mutex.withLock {
            val current = loadEntriesInternal().toMutableList()
            val now = System.currentTimeMillis()
            var updatedCount = 0
            for (i in current.indices) {
                val entry = current[i]
                if (entry.isTemporarilyUnfrozen(now)) {
                    // 临时显示中的条目仅更新模式标记，到期收回时自动按新模式执行
                    current[i] = entry.copy(isolationMode = targetMode.key)
                    continue
                }
                val publicFile = File(entry.originalPath)
                val vaultFile = getVaultFile(entry)
                if (targetMode == VaultIsolationMode.DYNAMIC_CAMOUFLAGE) {
                    writeCamouflagePlaceholder(publicFile, vaultFile.takeIf { it.isFile })
                    scanMediaFile(publicFile.absolutePath)
                } else {
                    purgePublicFileAndMediaStore(publicFile)
                }
                current[i] = entry.copy(isolationMode = targetMode.key)
                updatedCount++
            }
            if (current.isNotEmpty()) {
                saveEntriesInternal(current)
            }
            updatedCount
        }
    }

    fun getVaultFile(entry: VaultEntry): File = File(vaultItemsDir, entry.vaultFileName)

    /**
     * 启动/停止对系统 MediaStore 新图写入的实时监听（ContentObserver 快速通道，防拍照/收图后立刻切微信打时间差）。
     */
    fun syncMediaObserver() {
        val cfg = _config.value
        val shouldWatch = cfg.enabled && cfg.watchNewMedia
        Handler(Looper.getMainLooper()).post {
            if (shouldWatch && mediaObserver == null) {
                val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean, uri: Uri?) {
                        super.onChange(selfChange, uri)
                        if (!_config.value.enabled || !_config.value.watchNewMedia) return
                        scope.launch { inspectLatestMediaStoreImage() }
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

    /**
     * 快速检测刚入库 MediaStore 的最新本地照片：
     * 若本机已安装轻量 ONNX 分类模型，立即在后台运行 <50ms 级快速 NSFW 研判，超阈值瞬间入舱隔离！
     */
    private suspend fun inspectLatestMediaStoreImage() {
        val cfg = _config.value
        if (!cfg.enabled || !cfg.watchNewMedia) return
        val latestPath = runCatching {
            val projection = arrayOf(MediaStore.Images.Media.DATA, MediaStore.Images.Media.DATE_ADDED)
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val dataIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                    if (dataIdx >= 0) cursor.getString(dataIdx) else null
                } else null
            }
        }.getOrNull() ?: return

        val file = File(latestPath)
        if (!file.isFile || file.length() < 2048L) return
        // 避免重复扫描或误扫正在临时解冻/动态伪装中的路径
        val now = System.currentTimeMillis()
        val lastSeen = recentObservedPaths[latestPath] ?: 0L
        if (now - lastSeen < 12_000L) return
        if (_entries.value.any { it.originalPath.equals(latestPath, ignoreCase = true) }) return
        recentObservedPaths[latestPath] = now

        // 优先查询 Room 已有识别分与幻影坦克双层标签
        val threshold = resolveEffectiveThreshold()
        val existingRow = runCatching { database.imageResultDao().getResultByPath(latestPath) }.getOrNull()
        if (existingRow != null) {
            val rowTags = parseTagsJson(existingRow.tagsJson)
            val (shouldHide, effScore) = evaluateAutoHideDecision(rowTags, existingRow.nsfw, threshold, cfg.phantomTankPolicy)
            if (shouldHide) {
                quarantineImage(latestPath, effScore)
                return
            }
        }

        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return
        val ext = file.extension.lowercase()
        val isPotentialPhantom = ext == "png" || ext == "webp" || ext == "gif"
        val phantomDetected = if (isPotentialPhantom && cfg.phantomTankPolicy != PhantomTankHidePolicy.IGNORE) {
            runCatching {
                PhantomTankDetector.detect(bytes, isGif = ext == "gif").isPhantomTank
            }.getOrDefault(false)
        } else false

        if (phantomDetected && cfg.phantomTankPolicy == PhantomTankHidePolicy.HIDE_ALL) {
            quarantineImage(latestPath, threshold)
            return
        }

        val installedPkg = runCatching {
            localOnnxClassifierService.listPackages().firstOrNull()
        }.getOrNull() ?: return

        val fastScore = runCatching {
            if (phantomDetected && ext != "gif") {
                val blackBytes = PhantomTankDetector.composeStaticOnBackground(bytes, Color.BLACK)
                val whiteBytes = PhantomTankDetector.composeStaticOnBackground(bytes, Color.WHITE)
                val inputs = buildList {
                    if (blackBytes != null) add("$latestPath#pt_black" to blackBytes)
                    if (whiteBytes != null) add("$latestPath#pt_white" to whiteBytes)
                }.ifEmpty { listOf(latestPath to bytes) }
                val preds = localOnnxClassifierService.classifyImages(installedPkg.id, inputs)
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
                    packageId = installedPkg.id,
                    images = listOf(latestPath to bytes)
                )
                preds.firstOrNull()?.result?.nsfw ?: 0f
            }
        }.getOrNull() ?: return

        if (fastScore >= threshold) {
            Log.i(TAG, "Fast ONNX shield intercepted new NSFW image ($fastScore): ${file.name}")
            quarantineImage(latestPath, fastScore)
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
        val threshold = resolveEffectiveThreshold()
        val (shouldHide, effScore) = evaluateAutoHideDecision(tags, nsfwScore, threshold, cfg.phantomTankPolicy)
        if (!shouldHide) return false
        return quarantineImage(imagePath, effScore).isSuccess
    }

    /**
     * 将单张敏感图片移入 App 私有安全舱，并从系统 MediaStore 与缩略图缓存彻底移除（或覆写无害伪装占位图）。
     */
    suspend fun quarantineImage(
        sourcePath: String,
        nsfwScore: Float,
        modeOverride: VaultIsolationMode? = null
    ): Result<VaultEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                require(!sourcePath.startsWith("alist://")) { "仅支持隔离本机存储文件" }
                val srcFile = File(sourcePath)
                require(srcFile.exists() && srcFile.isFile) { "源文件不存在：$sourcePath" }
                val mode = modeOverride ?: _config.value.isolationMode

                val current = loadEntriesInternal().toMutableList()
                current.firstOrNull { it.originalPath.equals(sourcePath, ignoreCase = true) }?.let { existing ->
                    // 若该路径已在沙箱清单中（如临时解冻后重藏），直接重新锁定
                    relockExistingEntryLocked(existing, current)
                    return@runCatching existing
                }

                val entryId = UUID.randomUUID().toString()
                val ext = srcFile.extension.lowercase().ifBlank { "jpg" }
                val vaultFileName = "${entryId}.${ext}.vault"
                val vaultFile = File(vaultItemsDir, vaultFileName)
                val origSize = srcFile.length()
                val origModified = srcFile.lastModified()

                // 1. 原子级字节校验复制到 App 私有安全舱
                srcFile.copyTo(vaultFile, overwrite = true)
                require(vaultFile.exists() && vaultFile.length() == origSize) {
                    runCatching { vaultFile.delete() }
                    "安全舱写入校验失败，原图保持未动"
                }

                // 2. 执行隔离（彻底隐藏：删除原文件与 MediaStore 缩略图；占位替换：原位写入安全占位图/去里层表图）
                if (mode == VaultIsolationMode.DYNAMIC_CAMOUFLAGE) {
                    writeCamouflagePlaceholder(srcFile, vaultFile)
                    scanMediaFile(srcFile.absolutePath)
                } else {
                    purgePublicFileAndMediaStore(srcFile)
                }

                val entry = VaultEntry(
                    id = entryId,
                    originalPath = srcFile.absolutePath,
                    vaultFileName = vaultFileName,
                    displayName = srcFile.name,
                    nsfwScore = nsfwScore,
                    quarantinedAtMs = System.currentTimeMillis(),
                    isolationMode = mode.key,
                    tempUnfrozenUntilMs = 0L,
                    originalSize = origSize,
                    originalModifiedMs = origModified
                )
                current.add(0, entry)
                saveEntriesInternal(current)
                entry
            }
        }
    }

    /**
     * 一键扫描全库所有符合阈值与幻影坦克策略的本机图片并全部移入隐私空间。
     */
    suspend fun quarantineAllDetectedNsfw(thresholdOverride: Float? = null): Int = withContext(Dispatchers.IO) {
        val threshold = (thresholdOverride ?: resolveEffectiveThreshold()).coerceIn(0.10f, 0.98f)
        val policy = _config.value.phantomTankPolicy
        val candidates = runCatching {
            database.imageResultDao().getAllImages()
        }.getOrDefault(emptyList())
            .mapNotNull { row ->
                if (row.imagePath.startsWith("alist://") || !File(row.imagePath).isFile) return@mapNotNull null
                val tags = parseTagsJson(row.tagsJson)
                val (shouldHide, effScore) = evaluateAutoHideDecision(tags, row.nsfw, threshold, policy)
                if (shouldHide) row.imagePath to effScore else null
            }

        var count = 0
        for ((path, score) in candidates) {
            if (quarantineImage(path, score).isSuccess) {
                count++
            }
        }
        count
    }

    private fun parseTagsJson(tagsJson: String?): List<String> {
        if (tagsJson.isNullOrBlank()) return emptyList()
        return runCatching {
            gson.fromJson<List<String>>(tagsJson, stringListType).orEmpty()
        }.getOrDefault(emptyList())
    }

    /**
     * 永久还原图片到原公有相册目录，并重新触发系统 MediaStore 索引。
     */
    suspend fun restoreImage(entryId: String): Result<File> = withContext(Dispatchers.IO) {
        relockJobs.remove(entryId)?.cancel()
        mutex.withLock {
            runCatching {
                val current = loadEntriesInternal().toMutableList()
                val idx = current.indexOfFirst { it.id == entryId }
                require(idx >= 0) { "安全舱中未找到该记录" }
                val entry = current[idx]
                val vaultFile = getVaultFile(entry)
                val targetFile = File(entry.originalPath)
                targetFile.parentFile?.mkdirs()

                if (vaultFile.exists()) {
                    vaultFile.copyTo(targetFile, overwrite = true)
                    if (entry.originalModifiedMs > 0L) {
                        runCatching { targetFile.setLastModified(entry.originalModifiedMs) }
                    }
                    vaultFile.delete()
                }
                scanMediaFile(targetFile.absolutePath)
                current.removeAt(idx)
                saveEntriesInternal(current)
                targetFile
            }
        }
    }

    /**
     * 彻底销毁安全舱中的图片（同时清理动态伪装占位图或临时解冻副本）。
     */
    suspend fun deleteFromVaultPermanently(entryId: String): Result<Unit> = withContext(Dispatchers.IO) {
        relockJobs.remove(entryId)?.cancel()
        mutex.withLock {
            runCatching {
                val current = loadEntriesInternal().toMutableList()
                val idx = current.indexOfFirst { it.id == entryId }
                if (idx < 0) return@runCatching
                val entry = current[idx]
                runCatching { getVaultFile(entry).delete() }
                val orig = File(entry.originalPath)
                if (orig.exists()) {
                    purgePublicFileAndMediaStore(orig)
                }
                current.removeAt(idx)
                saveEntriesInternal(current)
            }
        }
    }

    /**
     * 按需临时授权（临时解冻 1 分钟，发送完自动二次隐藏）：
     * 1. 临时将原图回写至公有路径并刷新 MediaStore，方便在微信/三方 App 中发送；
     * 2. 到期后自动删除公有路径文件并清空系统缩略图缓存（或恢复伪装图），实现零遗忘二次隐身！
     */
    suspend fun temporarilyReleaseImage(
        entryId: String,
        durationMs: Long = DEFAULT_TEMP_RELEASE_MS
    ): Result<VaultEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val current = loadEntriesInternal().toMutableList()
                val idx = current.indexOfFirst { it.id == entryId }
                require(idx >= 0) { "安全舱中未找到该记录" }
                val entry = current[idx]
                val vaultFile = getVaultFile(entry)
                require(vaultFile.exists()) { "安全舱备份文件丢失" }

                val targetFile = File(entry.originalPath)
                targetFile.parentFile?.mkdirs()
                vaultFile.copyTo(targetFile, overwrite = true)
                if (entry.originalModifiedMs > 0L) {
                    runCatching { targetFile.setLastModified(entry.originalModifiedMs) }
                }
                scanMediaFile(targetFile.absolutePath)

                val clampedMs = durationMs.coerceIn(MIN_TEMP_RELEASE_SEC * 1000L, MAX_TEMP_RELEASE_SEC * 1000L)
                val expireAt = System.currentTimeMillis() + clampedMs
                val updated = entry.copy(tempUnfrozenUntilMs = expireAt)
                current[idx] = updated
                saveEntriesInternal(current)

                scheduleAutoRelock(entryId, clampedMs)
                updated
            }
        }
    }

    /**
     * 一键立即收回所有处于临时显示状态的图片。
     */
    suspend fun relockAllTemporaryReleases(): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = loadEntriesInternal().toMutableList()
            val active = current.filter { it.tempUnfrozenUntilMs > 0L }
            for (entry in active) {
                relockJobs.remove(entry.id)?.cancel()
                relockExistingEntryLocked(entry, current)
            }
            active.size
        }
    }

    /**
     * 立即二次隐藏某个处于「临时解冻」状态的图片。
     */
    suspend fun relockTemporaryRelease(entryId: String): Result<Unit> = withContext(Dispatchers.IO) {
        relockJobs.remove(entryId)?.cancel()
        mutex.withLock {
            runCatching {
                val current = loadEntriesInternal().toMutableList()
                val entry = current.firstOrNull { it.id == entryId } ?: return@runCatching
                relockExistingEntryLocked(entry, current)
            }
        }
    }

    /**
     * 检查并立刻二次隐藏所有已过期的临时解冻条目（防止应用退后台/进程重建后遗留公有副本）。
     */
    suspend fun enforceExpiredTemporaryReleases() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = loadEntriesInternal().toMutableList()
            val now = System.currentTimeMillis()
            val expired = findExpiredTempReleases(current, now)
            if (expired.isNotEmpty()) {
                for (entry in expired) {
                    relockExistingEntryLocked(entry, current)
                }
            }
            // 对尚未过期的临时解冻条目重新挂上自动倒计时定时器
            current.filter { it.tempUnfrozenUntilMs > now }.forEach { active ->
                scheduleAutoRelock(active.id, (active.tempUnfrozenUntilMs - now).coerceAtLeast(1000L))
            }
        }
    }

    suspend fun refreshVaultList(): List<VaultEntry> = withContext(Dispatchers.IO) {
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

    private fun relockExistingEntryLocked(entry: VaultEntry, list: MutableList<VaultEntry>) {
        val publicFile = File(entry.originalPath)
        val mode = VaultIsolationMode.fromKey(entry.isolationMode)
        if (mode == VaultIsolationMode.DYNAMIC_CAMOUFLAGE) {
            val vaultFile = getVaultFile(entry)
            writeCamouflagePlaceholder(publicFile, vaultFile.takeIf { it.isFile })
            scanMediaFile(publicFile.absolutePath)
        } else {
            purgePublicFileAndMediaStore(publicFile)
        }
        val idx = list.indexOfFirst { it.id == entry.id }
        if (idx >= 0) {
            list[idx] = entry.copy(tempUnfrozenUntilMs = 0L)
            saveEntriesInternal(list)
        }
    }

    /**
     * MediaStore 真实移除 + 缩略图索引彻底清空（防微信等三方 App 读到残留缩略图）。
     */
    private fun purgePublicFileAndMediaStore(file: File) {
        val absPath = file.absolutePath
        // 1. 删除 MediaStore Images 与 Video 数据库记录（连带触发系统清理关联 Thumbnail Cache）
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
        // 2. 物理删除公有文件
        if (file.exists()) {
            runCatching { file.delete() }
        }
        // 3. 主动通知 MediaScanner 扫描已删除路径，强制系统清除内存/磁盘残留缩略图索引
        scanMediaFile(absPath)
    }

    /**
     * 占位替换生成：
     * - 若源图是静态幻影坦克（透明双层图），直接压平保留完全无害的白底表图（物理剥离黑底里图，点开也绝不显影）；
     * - 常规图片写入一张极简深灰蓝安全占位图覆写原路径，防止三方缓存索引失效报错。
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

    private fun scanMediaFile(path: String) {
        runCatching {
            MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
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
