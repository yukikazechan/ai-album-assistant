package com.example.albumassistant.data.service

import android.content.Context
import android.util.Log
import coil.Coil
import com.example.albumassistant.data.local.AppDatabase
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 存储空间与数据健康扫描快照（供设置页仪表盘、分项清理预览与 AI 助手只读巡检共用）
 */
data class StorageHealthSnapshot(
    val dbBytes: Long = 0L,
    val tagOriginBackupBytes: Long = 0L,
    val onnxModelsBytes: Long = 0L,
    val mnnModelsBytes: Long = 0L,
    val modelPartialCacheBytes: Long = 0L,
    val imageDiskCacheBytes: Long = 0L,
    val tempPreviewCacheBytes: Long = 0L,
    val mnnMmapCacheBytes: Long = 0L,
    val totalImageRows: Int = 0,
    val labeledImageCount: Int = 0,
    val taskCount: Int = 0,
    val customSkillCount: Int = 0,
    // 可清理项预览统计（均不触碰用户相册原图）
    val invalidLocalRecordCount: Int = 0,
    val ghostClearedRecordCount: Int = 0,
    val failedRecordCount: Int = 0,
    val historyTaskCount: Int = 0,
    val excessHistoryTaskCount: Int = 0,
    val orphanOriginBackupCount: Int = 0,
    val coilCacheLimitMb: Int = StorageMaintenanceService.DEFAULT_COIL_CACHE_LIMIT_MB,
    val autoCleanStaleTempEnabled: Boolean = true
) {
    val metadataBytes: Long get() = dbBytes + tagOriginBackupBytes
    val modelsBytes: Long get() = onnxModelsBytes + mnnModelsBytes + modelPartialCacheBytes
    val cacheBytes: Long get() = imageDiskCacheBytes + tempPreviewCacheBytes + mnnMmapCacheBytes
    val totalAppBytes: Long get() = metadataBytes + modelsBytes + cacheBytes
    val reclaimableCacheBytes: Long get() = imageDiskCacheBytes + tempPreviewCacheBytes + mnnMmapCacheBytes + modelPartialCacheBytes
    val totalDirtyRecordCount: Int
        get() = invalidLocalRecordCount + ghostClearedRecordCount + failedRecordCount + orphanOriginBackupCount
}

/**
 * 分项清理选项（严格只清理缓存/元数据，绝不删除用户相册原图）
 */
data class CleanupOptions(
    val cleanImageAndTempCache: Boolean = true,
    val cleanModelPartialCache: Boolean = true,
    val cleanInvalidLocalRecords: Boolean = true,
    val cleanGhostAndFailedRecords: Boolean = true,
    val trimHistoryTasksKeepRecent: Boolean = false,
    val keepRecentTaskCount: Int = 20,
    val cleanOrphanOriginBackup: Boolean = true,
    val compactDatabaseVacuum: Boolean = true
)

data class CleanupExecutionReport(
    val freedBytes: Long = 0L,
    val removedInvalidRecords: Int = 0,
    val removedGhostAndFailedRecords: Int = 0,
    val removedHistoryTasks: Int = 0,
    val removedOrphanOriginEntries: Int = 0,
    val dbBytesBefore: Long = 0L,
    val dbBytesAfter: Long = 0L,
    val vacuumSucceeded: Boolean = false
) {
    val dbReclaimedBytes: Long get() = (dbBytesBefore - dbBytesAfter).coerceAtLeast(0L)
    val totalFreedBytes: Long get() = freedBytes + dbReclaimedBytes

    fun toSummaryText(): String {
        val parts = mutableListOf<String>()
        if (totalFreedBytes > 0) parts.add("释放 ${StorageMaintenanceService.formatBytes(totalFreedBytes)}")
        if (removedInvalidRecords > 0) parts.add("失效记录 $removedInvalidRecords 条")
        if (removedGhostAndFailedRecords > 0) parts.add("空/失败行 $removedGhostAndFailedRecords 条")
        if (removedHistoryTasks > 0) parts.add("历史任务 $removedHistoryTasks 条")
        if (removedOrphanOriginEntries > 0) parts.add("孤儿备份 $removedOrphanOriginEntries 条")
        if (vacuumSucceeded && dbReclaimedBytes > 0) {
            parts.add("数据库压缩 ${StorageMaintenanceService.formatBytes(dbReclaimedBytes)}")
        }
        return if (parts.isEmpty()) {
            "当前存储状态良好，无需清理"
        } else {
            "清理完成：${parts.joinToString(" · ")}"
        }
    }
}

/**
 * v2.0 统一存储计量、分项清理、缓存上限管控与 SQLite 压缩服务。
 */
@Singleton
class StorageMaintenanceService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val localFileService: LocalFileService,
    private val localOnnxClassifierService: LocalOnnxClassifierService,
    private val localMnnVlmService: LocalMnnVlmService,
    private val skillStore: AlbumSkillStore,
    private val privacyVaultService: PrivacyVaultService
) {
    private val gson = Gson()

    companion object {
        private const val TAG = "StorageMaintenance"
        private const val PREFS_NAME = "storage_maintenance_prefs"
        private const val KEY_COIL_CACHE_LIMIT_MB = "coil_disk_cache_limit_mb"
        private const val KEY_AUTO_CLEAN_TEMP = "auto_clean_stale_temp"
        const val DEFAULT_COIL_CACHE_LIMIT_MB = 256
        val COIL_CACHE_LIMIT_PRESETS_MB = listOf(128, 256, 512, 1024)
        private const val DEFAULT_KEEP_RECENT_TASKS = 20

        fun readCoilDiskCacheLimitMb(context: Context): Int {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getInt(KEY_COIL_CACHE_LIMIT_MB, DEFAULT_COIL_CACHE_LIMIT_MB).coerceIn(64, 2048)
        }

        fun writeCoilDiskCacheLimitMb(context: Context, limitMb: Int) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putInt(KEY_COIL_CACHE_LIMIT_MB, limitMb.coerceIn(64, 2048)).apply()
        }

        fun isAutoCleanTempEnabled(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_AUTO_CLEAN_TEMP, true)
        }

        fun setAutoCleanTempEnabled(context: Context, enabled: Boolean) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(KEY_AUTO_CLEAN_TEMP, enabled).apply()
        }

        /**
         * 应用启动时后台静默回收：
         * 1. 无论开关状态，立即清空上次异常退出遗留的 mnn_vlm_mmap 权重映射目录（启动时必无常驻 MNN 会话）；
         * 2. 开启自动清理时，回收超过 [maxAgeDays] 天的外部预览、临时解码、MNN 临时图与导入临时 db。
         */
        fun cleanupStaleTempFilesQuietly(context: Context, maxAgeDays: Int = 7): Long {
            var freed = 0L
            val cacheDir = context.cacheDir

            // 1. 应用启动时无常驻 MNN 会话，直接清空异常退出遗留的 mnn_vlm_mmap 权重映射文件，防止 1GB 僵尸缓存长期滞留
            val staleMmapDir = File(cacheDir, "mnn_vlm_mmap")
            if (staleMmapDir.exists()) {
                staleMmapDir.listFiles()?.forEach { child ->
                    freed += measureRecursiveQuiet(child)
                    child.deleteRecursively()
                }
            }

            if (!isAutoCleanTempEnabled(context)) {
                if (freed > 0) {
                    Log.d(TAG, "Startup orphaned MNN mmap cleanup freed ${formatBytes(freed)}")
                }
                return freed
            }

            // 2. 清理超期临时预览与解码残留
            val cutoff = System.currentTimeMillis() - maxAgeDays * 24L * 3600L * 1000L
            val previewDir = File(cacheDir, "external_preview")
            if (previewDir.exists()) {
                previewDir.listFiles()?.forEach { f ->
                    if (f.isFile && f.lastModified() < cutoff) {
                        val sz = f.length()
                        if (f.delete()) freed += sz
                    }
                }
            }
            cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff &&
                    (f.name.startsWith("mnn_img_") || f.name.startsWith("decode_") || f.name.startsWith("restore-import-"))
                ) {
                    val sz = f.length()
                    if (f.delete()) freed += sz
                }
            }
            if (freed > 0) {
                Log.d(TAG, "Startup stale temp cleanup freed ${formatBytes(freed)}")
            }
            return freed
        }

        private fun measureRecursiveQuiet(file: File): Long {
            if (!file.exists()) return 0L
            if (file.isFile) return file.length()
            var sum = 0L
            file.walkTopDown().forEach { if (it.isFile) sum += it.length() }
            return sum
        }

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = 1024.0
            val mb = kb * 1024.0
            val gb = mb * 1024.0
            return when {
                bytes >= gb -> String.format(java.util.Locale.US, "%.2f GB", bytes / gb)
                bytes >= mb -> String.format(java.util.Locale.US, "%.1f MB", bytes / mb)
                bytes >= kb -> String.format(java.util.Locale.US, "%.0f KB", bytes / kb)
                else -> "$bytes B"
            }
        }

        internal fun pruneOrphanOriginEntries(
            originMap: Map<String, List<String>>,
            existingPaths: Set<String>
        ): Pair<Map<String, List<String>>, Int> {
            if (originMap.isEmpty()) return emptyMap<String, List<String>>() to 0
            val kept = linkedMapOf<String, List<String>>()
            var removed = 0
            originMap.forEach { (path, tags) ->
                if (path in existingPaths) {
                    kept[path] = tags
                } else {
                    removed++
                }
            }
            return kept to removed
        }
    }

    fun getCoilDiskCacheLimitMb(): Int = readCoilDiskCacheLimitMb(context)

    fun setCoilDiskCacheLimitMb(limitMb: Int) = writeCoilDiskCacheLimitMb(context, limitMb)

    fun isAutoCleanTempEnabled(): Boolean = isAutoCleanTempEnabled(context)

    fun setAutoCleanTempEnabled(enabled: Boolean) = setAutoCleanTempEnabled(context, enabled)

    /**
     * 全面扫描应用存储占用与数据健康状态（只读，不修改任何文件或记录）
     */
    suspend fun inspectStorageAndHealth(): StorageHealthSnapshot = withContext(Dispatchers.IO) {
        val dbBytes = measureDatabaseBytes()
        val originFile = File(context.filesDir, "tag_origin_backup.json")
        val originBytes = if (originFile.exists()) originFile.length() else 0L

        val onnxDir = File(context.filesDir, "onnx_models")
        val mnnDir = File(context.filesDir, "mnn_vlm_models")
        val onnxPartial = runCatching { localOnnxClassifierService.listPartialCacheBytes().values.sum() }.getOrDefault(0L)
        val mnnPartial = runCatching { localMnnVlmService.listPartialCacheBytes().values.sum() }.getOrDefault(0L)
        val partialTotal = onnxPartial + mnnPartial
        // 避免把存放在 models 内的 .part 文件重复计入已安装模型体积
        val onnxBytes = (measurePathBytes(onnxDir) - onnxPartial).coerceAtLeast(0L)
        val mnnBytes = (measurePathBytes(mnnDir) - mnnPartial).coerceAtLeast(0L)

        val imageCacheDir = File(context.cacheDir, "image_cache")
        val imageCacheBytes = measurePathBytes(imageCacheDir) + NativeThumbDiskCache.measureBytes(context)
        val tempPreviewBytes = measureTempPreviewBytes()
        val mnnMmapBytes = measurePathBytes(File(context.cacheDir, "mnn_vlm_mmap"))

        val imageDao = database.imageResultDao()
        val taskDao = database.taskDao()

        val allImages = imageDao.getAllImages()
        val totalRows = allImages.size
        val labeledCount = allImages.count { it.status == "completed" || it.status == "success" }
        val ghostCleared = allImages.count { it.status == "cleared" }
        val failedCount = allImages.count { it.status == "error" }

        var invalidLocal = 0
        val protectedVaultPaths = privacyVaultService.allVaultOriginalPaths()
        val existingPathSet = HashSet<String>(allImages.size)
        allImages.forEach { entity ->
            existingPathSet.add(entity.imagePath)
            if (!entity.imagePath.startsWith("alist://") &&
                entity.imagePath.lowercase() !in protectedVaultPaths &&
                !localFileService.fileExists(entity.imagePath)
            ) {
                invalidLocal++
            }
        }

        val taskCount = taskDao.countAll()
        val historyTaskCount = taskDao.countHistoryTasks()
        val excessTasks = (historyTaskCount - DEFAULT_KEEP_RECENT_TASKS).coerceAtLeast(0)

        val originMap = readOriginBackupMap(originFile)
        val (_, orphanOriginCount) = pruneOrphanOriginEntries(originMap, existingPathSet)

        StorageHealthSnapshot(
            dbBytes = dbBytes,
            tagOriginBackupBytes = originBytes,
            onnxModelsBytes = onnxBytes,
            mnnModelsBytes = mnnBytes,
            modelPartialCacheBytes = partialTotal,
            imageDiskCacheBytes = imageCacheBytes,
            tempPreviewCacheBytes = tempPreviewBytes,
            mnnMmapCacheBytes = mnnMmapBytes,
            totalImageRows = totalRows,
            labeledImageCount = labeledCount,
            taskCount = taskCount,
            customSkillCount = skillStore.listCustomSkills().size,
            invalidLocalRecordCount = invalidLocal,
            ghostClearedRecordCount = ghostCleared,
            failedRecordCount = failedCount,
            historyTaskCount = historyTaskCount,
            excessHistoryTaskCount = excessTasks,
            orphanOriginBackupCount = orphanOriginCount,
            coilCacheLimitMb = getCoilDiskCacheLimitMb(),
            autoCleanStaleTempEnabled = isAutoCleanTempEnabled()
        )
    }

    /**
     * 按用户勾选的清理规则安全执行清理（严格仅清理缓存与数据库元数据，不删除任何原图）
     */
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun executeCleanup(options: CleanupOptions): CleanupExecutionReport = withContext(Dispatchers.IO) {
        val dbBefore = measureDatabaseBytes()
        var freedBytes = 0L
        var removedInvalid = 0
        var removedGhostFailed = 0
        var removedTasks = 0
        var removedOrphanOrigin = 0

        // 1. 清理图片磁盘缓存、AList 外部预览缓存、临时解码/MNN 临时图、MNN mmap 缓存
        if (options.cleanImageAndTempCache) {
            // 先记录并安全释放活跃 MNN 会话，避免删除正在映射的 mmap 文件失败或漏计释放字节
            val mmapDir = File(context.cacheDir, "mnn_vlm_mmap")
            val mmapBefore = measurePathBytes(mmapDir)
            runCatching { localMnnVlmService.unloadActiveModel() }
            val mmapAfterUnload = measurePathBytes(mmapDir)
            freedBytes += (mmapBefore - mmapAfterUnload).coerceAtLeast(0L)
            freedBytes += clearDirectoryContents(mmapDir)

            // 先通过 Coil 官方 API 清空磁盘与内存缓存（同步重置 Okio journal，确保容量上限持续准确生效）
            val imageCacheDir = File(context.cacheDir, "image_cache")
            val imageCacheBefore = measurePathBytes(imageCacheDir)
            runCatching {
                val loader = Coil.imageLoader(context)
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            }
            val imageCacheAfterApi = measurePathBytes(imageCacheDir)
            freedBytes += (imageCacheBefore - imageCacheAfterApi).coerceAtLeast(0L)
            if (imageCacheAfterApi > 1024L * 1024L) {
                freedBytes += clearDirectoryContents(imageCacheDir)
            }
            freedBytes += NativeThumbDiskCache.clear(context)
            ViewerBaseBitmapCache.clear()
            freedBytes += clearDirectoryContents(File(context.cacheDir, "external_preview"))
            context.cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.startsWith("mnn_img_") || f.name.startsWith("decode_") || f.name.startsWith("restore-import-"))) {
                    val sz = f.length()
                    if (f.delete()) freedBytes += sz
                }
            }
        }

        // 2. 清理未完成的 ONNX / MNN 模型断点下载缓存
        if (options.cleanModelPartialCache) {
            runCatching {
                localOnnxClassifierService.listPartialCacheBytes().forEach { (presetId, bytes) ->
                    localOnnxClassifierService.clearPartialCache(presetId)
                    freedBytes += bytes
                }
            }
            runCatching {
                localMnnVlmService.listPartialCacheBytes().forEach { (presetId, bytes) ->
                    localMnnVlmService.clearPartialCache(presetId)
                    freedBytes += bytes
                }
            }
        }

        val imageDao = database.imageResultDao()
        val taskDao = database.taskDao()

        // 3. 清理本地路径已失效的记录（严格保护隐私空间安全舱中的原路径记录不被误删）
        if (options.cleanInvalidLocalRecords) {
            val protectedVaultPaths = privacyVaultService.allVaultOriginalPaths()
            val allImages = imageDao.getAllImages()
            val invalidPaths = allImages
                .filter { entity ->
                    !entity.imagePath.startsWith("alist://") &&
                        entity.imagePath.lowercase() !in protectedVaultPaths &&
                        !localFileService.fileExists(entity.imagePath)
                }
                .map { it.imagePath }
            if (invalidPaths.isNotEmpty()) {
                invalidPaths.chunked(400).forEach { chunk ->
                    imageDao.deleteByPaths(chunk)
                }
                removedInvalid = invalidPaths.size
            }
        }

        // 4. 清理已清空标签的幽灵行 (cleared) 与失败残缺行 (error)
        if (options.cleanGhostAndFailedRecords) {
            removedGhostFailed = imageDao.deleteByStatuses(listOf("cleared", "error"))
        }

        // 5. 裁剪已完结历史任务记录（保留最近 N 条与所有活动任务）
        if (options.trimHistoryTasksKeepRecent) {
            removedTasks = taskDao.deleteHistoryTasksKeepRecent(options.keepRecentTaskCount.coerceAtLeast(0))
        }

        // 6. 裁剪 tag_origin_backup.json 中已不存在于数据库的孤儿映射
        if (options.cleanOrphanOriginBackup) {
            val originFile = File(context.filesDir, "tag_origin_backup.json")
            if (originFile.exists()) {
                val beforeSize = originFile.length()
                val existingPaths = imageDao.getAllPaths().toSet()
                val originMap = readOriginBackupMap(originFile)
                val (pruned, removedCount) = pruneOrphanOriginEntries(originMap, existingPaths)
                if (removedCount > 0) {
                    writeOriginBackupMap(originFile, pruned)
                    removedOrphanOrigin = removedCount
                    freedBytes += (beforeSize - originFile.length()).coerceAtLeast(0L)
                }
            }
        }

        // 7. SQLite WAL 刷盘与 VACUUM 压缩回收空闲页
        var vacuumOk = false
        if (options.compactDatabaseVacuum) {
            vacuumOk = compactDatabase()
        }
        val dbAfter = measureDatabaseBytes()

        CleanupExecutionReport(
            freedBytes = freedBytes,
            removedInvalidRecords = removedInvalid,
            removedGhostAndFailedRecords = removedGhostFailed,
            removedHistoryTasks = removedTasks,
            removedOrphanOriginEntries = removedOrphanOrigin,
            dbBytesBefore = dbBefore,
            dbBytesAfter = dbAfter,
            vacuumSucceeded = vacuumOk
        )
    }

    private fun compactDatabase(): Boolean {
        return runCatching {
            val sqlDb = database.openHelper.writableDatabase
            sqlDb.query("PRAGMA wal_checkpoint(TRUNCATE)").use { c ->
                if (c.moveToFirst()) Unit
            }
            sqlDb.execSQL("VACUUM")
            true
        }.onFailure { e ->
            Log.w(TAG, "SQLite VACUUM failed: ${e.message}")
        }.getOrDefault(false)
    }

    private fun measureDatabaseBytes(): Long {
        val dbFile = context.getDatabasePath("album_assistant.db")
        val walFile = File("${dbFile.absolutePath}-wal")
        val shmFile = File("${dbFile.absolutePath}-shm")
        return listOf(dbFile, walFile, shmFile).sumOf { if (it.exists()) it.length() else 0L }
    }

    private fun measureTempPreviewBytes(): Long {
        var total = measurePathBytes(File(context.cacheDir, "external_preview"))
        context.cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.startsWith("mnn_img_") || f.name.startsWith("decode_") || f.name.startsWith("restore-import-"))) {
                total += f.length()
            }
        }
        return total
    }

    private fun measurePathBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var sum = 0L
        file.walkTopDown().forEach { f ->
            if (f.isFile) sum += f.length()
        }
        return sum
    }

    private fun clearDirectoryContents(dir: File): Long {
        if (!dir.exists() || !dir.isDirectory) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            freed += deleteRecursivelyCountBytes(child)
        }
        return freed
    }

    private fun deleteRecursivelyCountBytes(target: File): Long {
        if (!target.exists()) return 0L
        if (target.isFile) {
            val sz = target.length()
            return if (target.delete()) sz else 0L
        }
        var freed = 0L
        target.listFiles()?.forEach { child ->
            freed += deleteRecursivelyCountBytes(child)
        }
        target.delete()
        return freed
    }

    private fun readOriginBackupMap(file: File): Map<String, List<String>> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            val type = object : TypeToken<Map<String, List<String>>>() {}.type
            gson.fromJson<Map<String, List<String>>>(file.readText(Charsets.UTF_8), type) ?: emptyMap()
        }.getOrDefault(emptyMap())
    }

    private fun writeOriginBackupMap(file: File, map: Map<String, List<String>>) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(gson.toJson(map), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "重写 tag_origin_backup.json 失败: ${it.message}") }
    }
}
