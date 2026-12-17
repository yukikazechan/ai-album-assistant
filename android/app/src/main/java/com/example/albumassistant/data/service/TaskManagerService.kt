package com.example.albumassistant.data.service

import android.graphics.BitmapFactory
import android.util.Log
import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.local.entity.TaskEntity
import com.example.albumassistant.data.local.entity.TaskStatus
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import com.example.albumassistant.service.ClassificationService
import com.example.albumassistant.data.repository.DataStoreManager

/**
 * 分类任务配置
 */
data class ClassificationConfig(
    val sourceMode: String = "local", // local or alist
    val alistUrl: String = "",
    val alistUsername: String = "",
    val alistPassword: String = "",
    val alistToken: String = "",
    val modelBaseUrl: String = "",
    val apiKey: String = "",
    val modelName: String = "gpt-4o",
    val customPrompt: String? = null,
    val batchSize: Int = 16,
    val thumbSize: Int = 768,
    val concurrency: Int = 3,
    val skipProcessed: Boolean = true,
    val subcategoryDepth: Int = 1,
    val language: String = "Chinese",
    val paths: List<String> = emptyList(),
    val outputAlbums: Boolean = false,
    val albumsRoot: String = "",
    val outputBasePath: String? = null, // AList directory captured when the task starts
    val moveMode: String = "copy",
    val provider: String = "openai",
    val taskMode: String = "full",
    val timeoutSeconds: Int = 120,
    val maxRetries: Int = 2,
    val aiBackground: String = "white",
    val enablePhantomTankDetection: Boolean = true,
    val gifSampleFps: Float = 2f,
    val videoSampleFrames: Int = VideoMediaHelper.DEFAULT_FRAME_COUNT,
    val videoSampleStrategy: String = VideoMediaHelper.STRATEGY_UNIFORM,
    val enableRenameByRules: Boolean = false,
    val renameIncludeCategory: Boolean = true,
    val renameIncludeSubcategory: Boolean = false,
    val renameIncludeTags: Boolean = true,
    val renameIncludeResolution: Boolean = false,
    val renameIncludeNsfw: Boolean = true,
    val renameIncludeTime: Boolean = true,
    val renameSubcategoryLevels: Int = 1,
    val renameTagsMaxCount: Int = 3,
    val renameOrder: List<String> = listOf("category", "subcategory", "tags", "resolution", "nsfw", "time"),
    val renamePhantomTagSource: String = "white", // white 或 black
    val enableTwoStageRouting: Boolean = false,
    val twoStageStrategy: String = TwoStageFusionHelper.STRATEGY_COLLABORATIVE,
    val decisionProvider: String = "",
    val decisionBaseUrl: String = "",
    val decisionApiKey: String = "",
    val decisionModelName: String = "",
    val detailCategories: List<String> = DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES.toList(),
    val activeOnnxPackageId: String? = null,
    val enableLocalOnnxPreScreen: Boolean = false,
    val onnxTagRules: OnnxTagRulesConfig = OnnxTagRulesConfig(),
    val localOfflineEngine: String = com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_ONNX,
    val activeMnnPackageId: String? = null,
    val mnnBackend: String = LocalMnnVlmService.BACKEND_CPU,
    val mnnImageSize: Int = 448,
    val enableTaxonomyNormalization: Boolean = true,
    val organizeFromDbRecords: Boolean = false,
    val tagTransformMode: String? = null, // zh | bilingual | restore_origin
    val tagTransformStats: String? = null,
    val tagTransformLogs: List<String>? = null,
    val taskFinishedAtMs: Long? = null,
    val taskElapsedMs: Long? = null,
    val taskPausedMs: Long = 0L,
    val effectiveBatchSize: Int? = null,
    val stage1SettledCount: Int = 0,
    val stage2RefinedCount: Int = 0
)

/**
 * 跨目录批量打标时的目录候选汇总（支持本地 MediaStore 极速扫描 + DB/收藏兜底 + AList 已知目录）
 */
data class PhotoFolderGroup(
    val folderPath: String,
    val displayName: String,
    val isLocal: Boolean,
    val totalCount: Int,
    val unlabeledCount: Int
)

/**
 * 已打标目录汇总项（用于跨目录统一整理：将 A/B/子文件夹里已打标图片一并汇总到统一目录树）
 */
data class LabeledFolderGroup(
    val folderPath: String,
    val displayName: String,
    val isLocal: Boolean,
    val totalCount: Int,
    val unorganizedCount: Int,
    val imagePaths: List<String>
)

/**
 * 全库英文/ONNX 标签一键中文化摘要
 */
data class DatabaseTagTranslationSummary(
    val scannedImages: Int,
    val updatedImages: Int,
    val translatedTagCount: Int,
    val cleanedNoiseTagCount: Int,
    val usedLlm: Boolean,
    val learnedAliases: Map<String, String> = emptyMap(),
    val sampleMappings: List<String> = emptyList(),
    val errorMessage: String? = null
)

/**
 * 分类规范化执行摘要
 */
data class TaxonomyNormalizationSummary(
    val uniquePathsBefore: Int,
    val mergedRuleCount: Int,
    val updatedImages: Int,
    val usedAiJudge: Boolean,
    val sampleMerges: List<String> = emptyList(),
    val engineLabel: String = "确定性规则",
    val evaluatedCandidates: Int = 0,
    val aiError: String? = null,
    val topPathsPreview: List<String> = emptyList()
)

/**
 * 任务进度信息
 */
data class TaskProgressInfo(
    val taskId: String,
    val status: TaskStatus,
    val total: Int,
    val processed: Int,
    val successful: Int,
    val failed: Int,
    val percentage: Float,
    val currentBatch: Int,
    val totalBatches: Int,
    val error: String? = null
)

/**
 * 任务管理服务 - 管理图片分类任务的生命周期
 */
@Singleton
class TaskManagerService @Inject constructor(
    private val database: AppDatabase,
    private val localFileService: LocalFileService,
    private val alistService: AlistService,
    private val aiService: AiClassificationService,
    private val localOnnxService: LocalOnnxClassifierService,
    private val localMnnVlmService: LocalMnnVlmService,
    private val imageTransformService: ImageTransformService,
    @ApplicationContext private val context: Context,
    private val dataStoreManager: DataStoreManager,
    private val fileRepository: com.example.albumassistant.data.repository.FileRepository,
    private val privacyVaultService: PrivacyVaultService,
    private val localCloudGuardService: LocalCloudGuardService
) {
    companion object {
        private const val TAG = "TaskManagerService"
        const val TASK_MODE_FORMAT_CONVERT = "format_convert"
        const val TAG_TRANSFORM_ZH = "zh"
        const val TAG_TRANSFORM_BILINGUAL = "bilingual"
        const val TAG_TRANSFORM_RESTORE_ORIGIN = "restore_origin"
        const val TAG_TOOL_LOCAL_DICT_ID = "__local_dict__"

        /**
         * 统一计算本次任务实际生效的批次大小，保证 computeTotalBatches / processFiles / UI 展示三处 100% 一致：
         * - 云端 / 本地 ONNX：完全遵循用户配置的 batchSize；
         * - 离线两步（ONNX 初筛 + MNN 精标）：支持最高 16 张/批（ONNX 批量张量初筛，仅复杂图交 MNN）；
         * - 纯本地 MNN：支持最高 8 张/批（批次内并行预解码 + 串行推理与即时取消，不再强制锁死每批 1 张）。
         */
        fun resolveEffectiveBatchSize(config: ClassificationConfig, totalFiles: Int = 0): Int {
            val effPrimary = com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
                config.provider, config.modelName, config.modelBaseUrl
            )
            val isMnnMode = com.example.albumassistant.data.model.ApiProfile.isLocalMnnProvider(effPrimary)
            val baseBatch = when {
                isMnnMode && config.enableLocalOnnxPreScreen -> config.batchSize.coerceIn(1, 16)
                isMnnMode -> config.batchSize.coerceIn(1, 8)
                else -> config.batchSize.coerceAtLeast(1)
            }
            return if (totalFiles > 0) baseBatch.coerceAtMost(totalFiles) else baseBatch
        }

        /**
         * 严格 1:1 批次结果对账：
         * 确保输入的每一张 expectedIds 都恰好产出一个结果（去重、不漏计、不重复计），
         * 彻底杜绝两步分流 / ONNX 初筛合流后出现 10/12 计数偏差。
         */
        fun reconcileBatchResults(
            expectedIds: List<String>,
            rawResults: List<ClassificationResult>
        ): List<ClassificationResult> {
            val byId = linkedMapOf<String, ClassificationResult>()
            for (r in rawResults) {
                val existing = byId[r.id]
                // 同 ID 若有冲突，优先保留成功（error == null）且信息更丰富的结果
                if (existing == null || (existing.error != null && r.error == null)) {
                    byId[r.id] = r
                }
            }
            return expectedIds.map { id ->
                byId[id] ?: ClassificationResult(
                    id = id,
                    category = null,
                    subcategory = null,
                    tags = emptyList(),
                    description = null,
                    confidence = 0f,
                    nsfw = null,
                    error = "两步合流未返回该图结果（已自动记为失败便于重试）"
                )
            }
        }

        data class TagTransformOutcome(
            val newTags: List<String>,
            val translatedCount: Int,
            val cleanedNoiseCount: Int,
            val restoredFromBackup: Boolean,
            val sampleChanges: List<String>
        )

        /**
         * 纯函数可逆标签语言转换：
         * - zh：切换为中文（基于原始标签快照 + 词典/LLM译名，可选过滤水标签）
         * - bilingual：切换为中英双语（基于原始标签快照同时保留中文译名与英文原词）
         * - restore_origin：100% 无损还原原始标签（优先用原标签备份，无备份时用反向词典回退）
         */
        fun transformTagsForLanguageMode(
            currentTags: List<String>,
            originBackupTags: List<String>?,
            targetMode: String,
            enToZhMap: Map<String, String>,
            noiseKeys: Set<String>,
            filterNoiseTags: Boolean,
            reverseZhToEnMap: Map<String, String>
        ): TagTransformOutcome {
            if (targetMode == TAG_TRANSFORM_RESTORE_ORIGIN) {
                if (!originBackupTags.isNullOrEmpty()) {
                    val changed = originBackupTags != currentTags
                    return TagTransformOutcome(
                        newTags = originBackupTags,
                        translatedCount = if (changed) originBackupTags.size else 0,
                        cleanedNoiseCount = 0,
                        restoredFromBackup = true,
                        sampleChanges = if (changed) listOf("已从原标签备份无损还原") else emptyList()
                    )
                }
                val restored = mutableListOf<String>()
                var revCount = 0
                val samples = mutableListOf<String>()
                for (t in currentTags) {
                    if (com.example.albumassistant.domain.model.isInternalPtMetaTag(t)) {
                        restored.add(t)
                        continue
                    }
                    val backEn = reverseZhToEnMap[t.trim()]
                    if (!backEn.isNullOrBlank() && backEn != t) {
                        restored.add(backEn)
                        revCount++
                        if (samples.size < 6) samples.add("$t → $backEn")
                    } else {
                        restored.add(t)
                    }
                }
                return TagTransformOutcome(
                    newTags = restored.distinct(),
                    translatedCount = revCount,
                    cleanedNoiseCount = 0,
                    restoredFromBackup = false,
                    sampleChanges = samples
                )
            }

            val baseTags = originBackupTags?.takeIf { it.isNotEmpty() } ?: currentTags
            val out = mutableListOf<String>()
            var translatedCount = 0
            var cleanedCount = 0
            val samples = mutableListOf<String>()

            for (rawTag in baseTags) {
                val trimmed = rawTag.trim()
                if (trimmed.isEmpty()) continue
                if (com.example.albumassistant.domain.model.isInternalPtMetaTag(trimmed)) {
                    out.add(trimmed)
                    continue
                }
                val normKey = OnnxTagLocalization.normalizeKey(trimmed)
                val mapped = enToZhMap[normKey]
                val isNoise = filterNoiseTags && (normKey in noiseKeys || mapped == "")
                if (isNoise) {
                    cleanedCount++
                    if (samples.size < 6) samples.add("清理水标签: $trimmed")
                    continue
                }
                if (!mapped.isNullOrBlank() && !mapped.equals(trimmed, ignoreCase = true)) {
                    translatedCount++
                    if (targetMode == TAG_TRANSFORM_BILINGUAL) {
                        out.add(mapped)
                        out.add(trimmed)
                        if (samples.size < 6) samples.add("$trimmed → $mapped / $trimmed")
                    } else {
                        out.add(mapped)
                        if (samples.size < 6) samples.add("$trimmed → $mapped")
                    }
                } else {
                    out.add(trimmed)
                }
            }

            return TagTransformOutcome(
                newTags = out.distinct(),
                translatedCount = translatedCount,
                cleanedNoiseCount = cleanedCount,
                restoredFromBackup = false,
                sampleChanges = samples
            )
        }
    }
    
    private val gson = Gson()
    private val taskDao = database.taskDao()
    private val resultDao = database.imageResultDao()
    
    // 任务控制与耗时统计（扣除暂停时长）
    private val serviceScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private val taskJobs = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val stopFlags = ConcurrentHashMap<String, Boolean>()
    private val pauseFlags = ConcurrentHashMap<String, Boolean>()
    private val taskStartTimesMs = ConcurrentHashMap<String, Long>()
    private val taskPauseStartedMs = ConcurrentHashMap<String, Long>()
    private val taskAccumulatedPausedMs = ConcurrentHashMap<String, Long>()
    private val runtimeAlistTokens = ConcurrentHashMap<String, String>()
    private val alistRefreshMutex = kotlinx.coroutines.sync.Mutex()
    private val thermalGuard by lazy { ThermalGuard(context) }
    
    // 进度回调
    private val progressCallbacks = ConcurrentHashMap<String, (TaskProgressInfo) -> Unit>()

    private fun computeActiveElapsedMs(taskId: String, nowMs: Long = System.currentTimeMillis()): Long? {
        val startMs = taskStartTimesMs[taskId] ?: return null
        val pausedAccum = taskAccumulatedPausedMs[taskId] ?: 0L
        val currentPause = taskPauseStartedMs[taskId]?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L
        return (nowMs - startMs - pausedAccum - currentPause).coerceAtLeast(0L)
    }

    private suspend fun persistTaskTiming(taskId: String, finished: Boolean) {
        val task = taskDao.getTaskById(taskId) ?: return
        val cfg = runCatching {
            task.configJson?.let { gson.fromJson(it, ClassificationConfig::class.java) }
        }.getOrNull() ?: return
        val nowMs = System.currentTimeMillis()
        val startMs = taskStartTimesMs[taskId] ?: task.startTime?.toLongOrNull() ?: nowMs
        val pausedAccum = taskAccumulatedPausedMs[taskId] ?: cfg.taskPausedMs
        val currentPause = taskPauseStartedMs[taskId]?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L
        val elapsedMs = (nowMs - startMs - pausedAccum - currentPause).coerceAtLeast(0L)
        val updatedCfg = cfg.copy(
            taskElapsedMs = elapsedMs,
            taskPausedMs = pausedAccum + if (finished) currentPause else 0L,
            taskFinishedAtMs = if (finished) nowMs else cfg.taskFinishedAtMs
        )
        taskDao.updateConfigJson(taskId, gson.toJson(updatedCfg))
    }

    private fun currentAlistToken(config: ClassificationConfig): String {
        if (config.alistUrl.isBlank()) return config.alistToken
        return runtimeAlistTokens[config.alistUrl.trim()] ?: config.alistToken
    }

    private suspend fun refreshAlistTokenForTask(config: ClassificationConfig): String? = alistRefreshMutex.withLock {
        if (config.alistUrl.isBlank() || config.alistUsername.isBlank() || config.alistPassword.isEmpty()) {
            return@withLock null
        }
        val res = alistService.login(config.alistUrl.trim(), config.alistUsername.trim(), config.alistPassword)
        val newToken = res.getOrNull()?.trim().orEmpty()
        if (newToken.isNotBlank()) {
            runtimeAlistTokens[config.alistUrl.trim()] = newToken
            runCatching {
                val stored = dataStoreManager.loadConfig()
                dataStoreManager.saveConfig(stored.copy(alistToken = newToken))
            }
            return@withLock newToken
        }
        return@withLock null
    }
    
    /**
     * 获取所有任务
     */
    fun getAllTasks(): Flow<List<TaskEntity>> = taskDao.getAllTasks()
    
    /**
     * 获取任务详情
     */
    suspend fun getTask(taskId: String): TaskEntity? = taskDao.getTaskById(taskId)
    
    /**
     * 获取任务流
     */
    fun getTaskFlow(taskId: String): Flow<TaskEntity?> = taskDao.getTaskByIdFlow(taskId)
    
    /**
     * 开始新的分类任务
     */
    suspend fun startClassificationTask(
        config: ClassificationConfig,
        onProgress: ((TaskProgressInfo) -> Unit)? = null
    ): String {
        val taskId = UUID.randomUUID().toString()
        
        Log.d(TAG, "开始任务: $taskId, 路径: ${config.paths}")
        Log.d(TAG, "任务配置: ${gson.toJson(config)}")
        
        // 创建任务记录
        val startedAtMs = System.currentTimeMillis()
        taskStartTimesMs[taskId] = startedAtMs
        taskAccumulatedPausedMs[taskId] = 0L
        taskPauseStartedMs.remove(taskId)
        val task = TaskEntity(
            id = taskId,
            status = TaskStatus.SCANNING.name,
            startTime = startedAtMs.toString(),
            configJson = gson.toJson(config)
        )
        taskDao.insert(task)
        
        // 注册回调
        if (onProgress != null) {
            progressCallbacks[taskId] = onProgress
        }
        
        // 初始化控制标志
        stopFlags[taskId] = false
        pauseFlags[taskId] = false
        
        // 启动前台服务
        ClassificationService.startService(context)
        
        // 启动后台任务
        val job = serviceScope.launch {
            try {
                if (config.alistUrl.isNotBlank() && config.alistToken.isNotBlank()) {
                    runtimeAlistTokens[config.alistUrl.trim()] = config.alistToken
                }
                // 扫描文件
                val files = scanFiles(taskId, config)
                
                if (files.isEmpty()) {
                    updateTaskStatus(taskId, TaskStatus.COMPLETED, "没有找到需要处理的图片")
                    return@launch
                }
                
                // Check each remote output root before the first AI request. This creates only
                // required output directories and leaves source files and prior labels intact.
                if (config.outputAlbums) {
                    val remotePaths = files.filterNot { it.isLocal }.map { it.path }
                    try {
                        alistService.prepareOutputDirectories(
                            config.alistUrl, currentAlistToken(config),
                            remotePaths, config.albumsRoot, config.outputBasePath
                        )
                    } catch (e: Exception) {
                        if (AlistService.isAuthError(e.message)) {
                            val refreshed = refreshAlistTokenForTask(config)
                            if (!refreshed.isNullOrBlank()) {
                                alistService.prepareOutputDirectories(
                                    config.alistUrl, refreshed,
                                    remotePaths, config.albumsRoot, config.outputBasePath
                                )
                            } else {
                                throw e
                            }
                        } else {
                            throw e
                        }
                    }
                }

                // 更新任务状态（统一使用实际生效批大小，避免 12 张图却显示每批 64 张）
                val effectiveBatch = resolveEffectiveBatchSize(config, files.size)
                val totalBatches = computeTotalBatches(files, effectiveBatch)
                val runtimeConfig = config.copy(effectiveBatchSize = effectiveBatch)
                taskDao.update(task.copy(
                    status = TaskStatus.RUNNING.name,
                    total = files.size,
                    totalBatches = totalBatches,
                    configJson = gson.toJson(runtimeConfig)
                ))
                
                // Immediately notify UI/Service of the total count (processed=0)
                notifyProgress(
                    taskId, TaskStatus.RUNNING,
                    files.size, 0, 0, 0, 
                    0f, 0, totalBatches
                )
                
                // 开始处理
                processFiles(taskId, files, runtimeConfig)
                
            } catch (e: kotlinx.coroutines.CancellationException) {
                Log.i(TAG, "任务已取消: $taskId")
                updateTaskStatus(taskId, TaskStatus.COMPLETED, "任务已停止")
            } catch (e: Exception) {
                Log.e(TAG, "任务异常: $taskId", e)
                updateTaskStatus(taskId, TaskStatus.ERROR, e.message)
                val latest = taskDao.getTaskById(taskId) ?: task
                notifyProgress(taskId, TaskStatus.ERROR, latest.total, latest.processed,
                    latest.successful, latest.failed, latest.percentage, latest.currentBatch,
                    latest.totalBatches, e.message)
                ClassificationService.notifyTaskFinished(
                    context = context,
                    taskId = taskId,
                    total = latest.total,
                    successful = latest.successful,
                    failed = latest.failed,
                    modelSummary = resolveModelSummaryForNotification(config),
                    durationText = computeActiveElapsedMs(taskId)?.let {
                        com.example.albumassistant.domain.model.formatTaskDuration(it)
                    }.orEmpty(),
                    error = e.message
                )
            } finally {
                progressCallbacks.remove(taskId)
                stopFlags.remove(taskId)
                pauseFlags.remove(taskId)
                taskJobs.remove(taskId)
                taskStartTimesMs.remove(taskId)
                taskPauseStartedMs.remove(taskId)
                taskAccumulatedPausedMs.remove(taskId)
                // 如果没有其他运行中的任务，停止前台服务
                if (taskJobs.isEmpty()) {
                    ClassificationService.stopService(context)
                }
            }
        }
        
        taskJobs[taskId] = job
        
        return taskId
    }
    
    /**
     * 暂停任务
     */
    fun pauseTask(taskId: String) {
        pauseFlags[taskId] = true
        taskPauseStartedMs.putIfAbsent(taskId, System.currentTimeMillis())
        // Immediately update status to UI
        serviceScope.launch {
            persistTaskTiming(taskId, finished = false)
            updateTaskStatus(taskId, TaskStatus.PAUSED)
        }
        Log.d(TAG, "暂停任务: $taskId")
    }
    
    /**
     * 恢复任务
     */
    fun resumeTask(taskId: String) {
        pauseFlags[taskId] = false
        val pausedAt = taskPauseStartedMs.remove(taskId)
        if (pausedAt != null) {
            val delta = (System.currentTimeMillis() - pausedAt).coerceAtLeast(0L)
            taskAccumulatedPausedMs.compute(taskId) { _, prev -> (prev ?: 0L) + delta }
        }
        // Immediately update status to UI
        serviceScope.launch {
            persistTaskTiming(taskId, finished = false)
            updateTaskStatus(taskId, TaskStatus.RUNNING)
        }
        Log.d(TAG, "恢复任务: $taskId")
    }
    
    /**
     * 停止任务
     */
    fun stopTask(taskId: String) {
        stopFlags[taskId] = true
        pauseFlags[taskId] = false
        localMnnVlmService.cancelActiveInference()
        
        // 取消协程任务
        taskJobs[taskId]?.cancel()
        
        // Remove callback so UI stops receiving updates immediately
        progressCallbacks.remove(taskId)
        
        // Update status to STOPPED immediately (instead of waiting for worker to see flag)
        serviceScope.launch {
            updateTaskStatus(taskId, TaskStatus.COMPLETED, "任务已停止")
        }
        
        // 如果没有其他运行中的任务，停止前台服务
        if (taskJobs.size <= 1) { // current task is still in map
            ClassificationService.stopService(context)
        }
        
        Log.d(TAG, "停止任务: $taskId")
    }
    
    /**
     * 扫描文件
     */
    private suspend fun scanFiles(
        taskId: String,
        config: ClassificationConfig
    ): List<FileToProcess> {
        // 跨目录统一整理快速模式：直接从本地数据库已打标记录加载，跳过耗时的多层目录遍历，0 AI 费用
        if (config.organizeFromDbRecords) {
            val entities = if (config.paths.isEmpty()) {
                resultDao.getAllCompletedLabeledResults()
            } else {
                config.paths.distinct().chunked(500).flatMap { chunk ->
                    resultDao.getByPaths(chunk)
                }
            }
            val candidates = entities.filter { entity ->
                val isCompleted = entity.category != null &&
                    (entity.status == "completed" || entity.status == "success")
                if (!isCompleted) return@filter false
                if (config.skipProcessed && entity.organized) return@filter false
                val isLocal = !entity.imagePath.startsWith("alist://")
                if (isLocal && !java.io.File(entity.imagePath).exists()) return@filter false
                true
            }.distinctBy { it.imagePath }

            notifyProgress(taskId, TaskStatus.SCANNING, candidates.size, 0, 0, 0, 0f, 0, 0)
            return candidates.map { entity ->
                val isLocal = !entity.imagePath.startsWith("alist://")
                val bounds = if (isLocal) readImageBounds(entity.imagePath) else (null to null)
                FileToProcess(
                    path = entity.imagePath,
                    name = entity.imagePath.substringAfterLast('/'),
                    size = entity.size,
                    isLocal = isLocal,
                    thumbUrl = entity.thumbUrl,
                    rawUrl = entity.rawUrl,
                    md5 = entity.md5,
                    width = bounds.first,
                    height = bounds.second
                )
            }
        }

        val allFiles = mutableListOf<FileToProcess>()
        
        for (path in config.paths) {
            if (checkStopped(taskId)) break
            
            // 收藏/多选任务可能混合 local 与 alist 路径，不能只依赖全局 sourceMode
            val isAlistPath = path.startsWith("alist://")
            if (!isAlistPath) {
                val files = localFileService.scanImagesRecursive(path) { count ->
                    notifyProgress(taskId, TaskStatus.SCANNING, count, 0, 0, 0, 0f, 0, 0)
                }
                allFiles.addAll(files.map {
                    FileToProcess(
                        path = it.path,
                        name = it.name,
                        size = it.size,
                        isLocal = true,
                        width = readImageBounds(it.path).first,
                        height = readImageBounds(it.path).second
                    )
                })
            } else {
                val inputPath = path.removePrefix("alist://").let {
                    if (it.isBlank()) "/" else "/${it.trimStart('/')}"
                }
                val files = try {
                    alistService.scanImagesRecursive(
                        config.alistUrl, currentAlistToken(config), inputPath
                    ) { count ->
                        notifyProgress(taskId, TaskStatus.SCANNING, count, 0, 0, 0, 0f, 0, 0)
                    }
                } catch (e: Exception) {
                    if (AlistService.isAuthError(e.message)) {
                        val refreshed = refreshAlistTokenForTask(config)
                        if (!refreshed.isNullOrBlank()) {
                            alistService.scanImagesRecursive(
                                config.alistUrl, refreshed, inputPath
                            ) { count ->
                                notifyProgress(taskId, TaskStatus.SCANNING, count, 0, 0, 0, 0f, 0, 0)
                            }
                        } else {
                            throw e
                        }
                    } else {
                        throw e
                    }
                }
                allFiles.addAll(files.map {
                    FileToProcess(
                        // AList 在全链路统一使用逻辑路径，避免“找不到图片”
                        path = "alist://${it.path.trimStart('/')}",
                        name = it.name,
                        size = it.size,
                        isLocal = false,
                        thumbUrl = it.thumbUrl,
                        rawUrl = it.rawUrl
                    )
                })
            }
        }
        
        // 增量处理：仅在“跳过已处理”开启时生效
        // 修复：关闭该开关后仍被跳过的问题
        val needCheck = config.skipProcessed

        // 本地防上云防火墙开启且使用在线模型时，已在隐私相册内的文件由 allVaultOriginalPaths 自动隔离跳过；
        // 这里额外跳过此前选「仅阻断不上云」且带本地防上云拦截标记的文件，严防二次上传云端。
        val effScanProvider = com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
            config.provider, config.modelName, config.modelBaseUrl
        )
        val guardCfgForScan = localCloudGuardService.currentConfig()
        if (guardCfgForScan.enabled &&
            !com.example.albumassistant.data.model.ApiProfile.isLocalOfflineProvider(effScanProvider) &&
            config.taskMode != "organize"
        ) {
            val lockedPaths = privacyVaultService.allVaultOriginalPaths()
            val beforeGuard = allFiles.size
            allFiles.removeAll { f ->
                f.isLocal && PrivacyVaultService.normalizeMatchPath(f.path) in lockedPaths
            }
            if (allFiles.size != beforeGuard) {
                Log.i(TAG, "本地防上云预筛：已从在线扫描列表自动跳过 ${beforeGuard - allFiles.size} 个隐私相册内文件")
            }
        }

        if (needCheck && allFiles.isNotEmpty()) {
            // 混合源统一取历史记录，后续按 file.isLocal + md5/path 规则逐条判断
            val processedPaths = resultDao.getProcessedPathsWithMd5()
            
            val pathMd5Map = processedPaths.associate { it.imagePath to it }
            
            val filteredFiles = mutableListOf<FileToProcess>()
            for (file in allFiles) {
                val existing = pathMd5Map[file.path]
                
                if (existing == null) {
                    // DB中无记录(未打标签)
                    // Organize-Only 必须只处理“已有标签可复用”的文件，避免全量扫描后大量 skip
                    if (config.taskMode == "organize") {
                        continue
                    }
                    filteredFiles.add(file)
                } else {
                    // DB中有记录 (已打标签)
                    if (config.skipProcessed) {
                         if (config.taskMode == "organize" || config.taskMode == "full") {
                              if (existing.organized) {
                                  // If already organized, skip.
                                  continue
                              }
                              // If not organized, keep (to organize).
                              // We still need to check MD5 if local and MD5 changed.
                              if (file.isLocal && existing.md5 != null) {
                                  val currentMd5 = localFileService.calculateMd5(file.path)
                                  if (currentMd5 != existing.md5) {
                                      filteredFiles.add(file.copy(md5 = currentMd5))
                                  } else {
                                      // MD5 matches, not organized, so keep for organization.
                                      filteredFiles.add(file)
                                  }
                              } else {
                                  // AList or local without MD5, not organized, keep for organization.
                                  filteredFiles.add(file)
                              }
                         } else { // Tag Only or Default
                              // If existing record exists (success), skip.
                              // Unless MD5 changed for local files.
                              if (file.isLocal && existing.md5 != null) {
                                  val currentMd5 = localFileService.calculateMd5(file.path)
                                  if (currentMd5 != existing.md5) {
                                      filteredFiles.add(file.copy(md5 = currentMd5))
                                  }
                                  // If MD5 matches, skip.
                              } else {
                                  // AList or local without MD5, skip if existing.
                                  continue
                              }
                         }
                    } else {
                                // Full 或 Organize 模式：需要整理
                                // 即使MD5没变，也需要加入列表，以便进入 processSingleBatch -> reuse logic -> organize
                                filteredFiles.add(file)
                            }
                        }
                    }

                
                Log.d(TAG, "增量扫描: ${allFiles.size} -> ${filteredFiles.size} (跳过 ${allFiles.size - filteredFiles.size})")
                return filteredFiles
            }
        
        return allFiles
    }
    
    /**
     * 处理文件 - 真正并发版本
     */
    private suspend fun processFiles(
        taskId: String,
        files: List<FileToProcess>,
        config: ClassificationConfig
    ) {
        val effPrimaryForBatch = com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
            config.provider, config.modelName, config.modelBaseUrl
        )
        val isMnnMode = com.example.albumassistant.data.model.ApiProfile.isLocalMnnProvider(effPrimaryForBatch)
        val batchSize = resolveEffectiveBatchSize(config, files.size)
        // GIF 必须单独成批，避免与静态图/幻影坦克混批导致语义串扰
        val gifBatches = files.filter {
            it.name.substringAfterLast('.', "").equals("gif", ignoreCase = true)
        }.map { listOf(it) }
        val nonGif = files.filterNot {
            it.name.substringAfterLast('.', "").equals("gif", ignoreCase = true)
        }
        val normalBatches = nonGif.chunked(batchSize)
        val batches = gifBatches + normalBatches
        val totalBatches = batches.size.coerceAtLeast(1)
        val semaphore = Semaphore(if (isMnnMode) 1 else config.concurrency)
        val progressMutex = kotlinx.coroutines.sync.Mutex()
        
        // 使用原子计数器以支持并发更新
        val processed = java.util.concurrent.atomic.AtomicInteger(0)
        val successful = java.util.concurrent.atomic.AtomicInteger(0)
        val failed = java.util.concurrent.atomic.AtomicInteger(0)
        val completedBatches = java.util.concurrent.atomic.AtomicInteger(0)
        val stage1SettledTotal = java.util.concurrent.atomic.AtomicInteger(0)
        val stage2RefinedTotal = java.util.concurrent.atomic.AtomicInteger(0)
        var lastPersistedProc = 0
        var lastPersistedBatch = 0
        
        // 加载已有分类（用于命名一致性）
        val initialDbTaxonomy = resultDao.getTaxonomyCounts().map {
            TaxonomyNormalizer.PathFrequency(it.category, it.subcategory, it.count)
        }
        val liveRegistry = TaxonomyNormalizer.LiveTaxonomyRegistry(initialDbTaxonomy)
        // 多批次完整整理启用规范化时：先完成全部批次打标 -> 统一跨批次规范化目录 -> 再一次性整理移动/复制，避免分裂目录
        val deferOrganizationForNormalization = config.enableTaxonomyNormalization &&
            config.taskMode == "full" &&
            config.outputAlbums &&
            batches.size > 1
        val batchEffectiveConfig = if (deferOrganizationForNormalization) {
            config.copy(outputAlbums = false, enableRenameByRules = false)
        } else {
            config
        }
        val deferredFilesByPath = ConcurrentHashMap<String, FileToProcess>()
        
        // 使用 coroutineScope 进行真正的并发处理
        try {
            kotlinx.coroutines.coroutineScope {
                for (batchIndex in batches.indices) {
                    // 检查暂停 - 在启动新批次前
                    while (pauseFlags[taskId] == true) {
                        kotlinx.coroutines.delay(500)
                        if (checkStopped(taskId)) break
                    }
                    // 设备温控保护（M4）：SEVERE 以上自动降温退避，防过热强杀
                    thermalGuard.awaitCoolDownIfNeeded(shouldStop = { checkStopped(taskId) })
                    
                    if (checkStopped(taskId)) {
                        updateTaskStatus(taskId, TaskStatus.COMPLETED, "任务已停止")
                        break
                    }
                    
                    val batchFiles = batches[batchIndex]
                    val currentBatchIndex = batchIndex
                    
                    // 在独立协程中启动批次处理
                    launch {
                        semaphore.withPermit {
                            try {
                                if (deferOrganizationForNormalization) {
                                    batchFiles.forEach { deferredFilesByPath[it.path] = it }
                                }
                                processSingleBatch(
                                    taskId = taskId,
                                    batchFiles = batchFiles,
                                    config = batchEffectiveConfig,
                                    liveRegistry = liveRegistry,
                                    successful = successful,
                                    failed = failed,
                                    stage1SettledCounter = stage1SettledTotal,
                                    stage2RefinedCounter = stage2RefinedTotal
                                )
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.e(TAG, "批次 ${currentBatchIndex + 1} 处理异常", e)
                                batchFiles.forEach { file ->
                                    failed.incrementAndGet()
                                    saveErrorResult(taskId, file, e.message ?: "Unknown error")
                                }
                            } finally {
                                // 使用互斥锁保证并发批次写入单调递增，杜绝后到协程把 12/12 倒写回 10/12
                                progressMutex.withLock {
                                    val batchNum = maxOf(completedBatches.incrementAndGet(), lastPersistedBatch)
                                        .coerceAtMost(totalBatches)
                                    processed.addAndGet(batchFiles.size)
                                    val succ = successful.get().coerceIn(0, files.size)
                                    val fail = failed.get().coerceIn(0, (files.size - succ).coerceAtLeast(0))
                                    val proc = maxOf(succ + fail, lastPersistedProc).coerceIn(0, files.size)
                                    lastPersistedProc = proc
                                    lastPersistedBatch = batchNum
                                    val percentage = if (files.isNotEmpty()) proc.toFloat() / files.size else 0f

                                    notifyProgress(
                                        taskId, TaskStatus.RUNNING,
                                        files.size, proc, succ, fail,
                                        percentage, batchNum, totalBatches
                                    )

                                    // 更新数据库
                                    if (!checkStopped(taskId)) {
                                        taskDao.updateProgress(
                                            taskId = taskId,
                                            status = TaskStatus.RUNNING.name,
                                            processed = proc,
                                            successful = succ,
                                            failed = fail,
                                            percentage = percentage,
                                            currentBatch = batchNum,
                                            totalBatches = totalBatches,
                                            error = null
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            Log.d(TAG, "任务被取消: $taskId")
            updateTaskStatus(taskId, TaskStatus.COMPLETED, "任务已取消")
            return
        }

        // Phase 2: 跨批次分类规范化（消除 1000+ 张分批处理时的目录漂移，如 游戏/二次元/胡桃 -> 游戏/原神/胡桃）
        if (!checkStopped(taskId) && config.enableTaxonomyNormalization && config.taskMode != "organize" && batches.size > 1) {
            runCatching {
                val normSummary = normalizeTaskTaxonomy(taskId, config)
                Log.i(TAG, "任务 $taskId 跨批次规范化完成: 合并 ${normSummary.mergedRuleCount} 条路径，更新 ${normSummary.updatedImages} 张图片")
            }.onFailure {
                Log.w(TAG, "任务 $taskId 跨批次规范化跳过: ${it.message}")
            }
        }

        // Phase 3: 使用规范化后的统一分类执行文件整理（移动 / 复制 / 规则重命名）
        if (!checkStopped(taskId) && deferOrganizationForNormalization) {
            organizeDeferredTaskFiles(taskId, config, deferredFilesByPath, successful, failed)
        }
        
        // 完成：强同步最终计数与两步分流统计到 Room，彻底避免“已完成但显示 10/12”
        if (!checkStopped(taskId)) {
            val finalSucc = successful.get().coerceIn(0, files.size)
            val finalFail = failed.get().coerceIn(0, (files.size - finalSucc).coerceAtLeast(0))
            val finalProc = (finalSucc + finalFail).coerceAtLeast(files.size).coerceAtMost(files.size)
            val s1Count = stage1SettledTotal.get()
            val s2Count = stage2RefinedTotal.get()
            if (s1Count > 0 || s2Count > 0) {
                taskDao.getTaskById(taskId)?.configJson?.let { rawCfg ->
                    runCatching { gson.fromJson(rawCfg, ClassificationConfig::class.java) }.getOrNull()?.let { latestCfg ->
                        taskDao.updateConfigJson(
                            taskId,
                            gson.toJson(
                                latestCfg.copy(
                                    effectiveBatchSize = batchSize,
                                    stage1SettledCount = s1Count,
                                    stage2RefinedCount = s2Count
                                )
                            )
                        )
                    }
                }
            }
            val finishedDurationText = computeActiveElapsedMs(taskId)?.let {
                com.example.albumassistant.domain.model.formatTaskDuration(it)
            }.orEmpty()
            taskDao.updateProgress(
                taskId = taskId,
                status = TaskStatus.COMPLETED.name,
                processed = finalProc,
                successful = finalSucc,
                failed = finalFail,
                percentage = 1f,
                currentBatch = totalBatches,
                totalBatches = totalBatches,
                error = null
            )
            updateTaskStatus(taskId, TaskStatus.COMPLETED)
            notifyProgress(
                taskId, TaskStatus.COMPLETED,
                files.size, finalProc, finalSucc, finalFail,
                1f, totalBatches, totalBatches
            )
            ClassificationService.notifyTaskFinished(
                context = context,
                taskId = taskId,
                total = files.size,
                successful = finalSucc,
                failed = finalFail,
                modelSummary = resolveModelSummaryForNotification(config),
                durationText = finishedDurationText,
                error = null
            )
        }
    }

    /**
     * 规范化指定任务的跨批次分类路径（结合数据库已有高频规范路径 + 确定性规则 + 决策/大模型仲裁）
     */
    private suspend fun normalizeTaskTaxonomy(
        taskId: String,
        config: ClassificationConfig
    ): TaxonomyNormalizationSummary {
        val dbCounts = resultDao.getTaxonomyCounts().map {
            TaxonomyNormalizer.PathFrequency(it.category, it.subcategory, it.count)
        }
        val taskCounts = resultDao.getTaskTaxonomyCounts(taskId).map {
            TaxonomyNormalizer.PathFrequency(it.category, it.subcategory, it.count)
        }
        if (taskCounts.size < 2 && dbCounts.size < 2) {
            return TaxonomyNormalizationSummary(taskCounts.size, 0, 0, false)
        }

        val detPlan = TaxonomyNormalizer.buildDeterministicPlan(dbCounts, maxDepth = config.subcategoryDepth.coerceIn(1, 3))
        var updatedImages = 0
        val appliedMerges = mutableListOf<TaxonomyNormalizer.MergeRule>()

        detPlan.merges.forEach { rule ->
            val (fromCat, fromSub) = TaxonomyNormalizer.splitFullPath(rule.fromPath)
            val (toCat, toSub) = TaxonomyNormalizer.splitFullPath(rule.toPath)
            val changed = resultDao.updateTaskTaxonomyByExactMatch(taskId, fromCat, fromSub, toCat, toSub)
            if (changed > 0) {
                updatedImages += changed
                appliedMerges.add(rule)
            }
        }

        // 再取一次当前频率，对仍存歧义的路径用决策模型（优先）或生成式大模型做最终仲裁
        val postDetCounts = resultDao.getTaxonomyCounts().map {
            TaxonomyNormalizer.PathFrequency(it.category, it.subcategory, it.count)
        }
        val aiResult = runAiTaxonomyJudge(config, postDetCounts)
        val usedAi = aiResult.evaluatedCandidates > 0 && aiResult.errorMessage == null
        if (aiResult.merges.isNotEmpty()) {
            aiResult.merges.forEach { rule ->
                val (fromCat, fromSub) = TaxonomyNormalizer.splitFullPath(rule.fromPath)
                val (toCat, toSub) = TaxonomyNormalizer.splitFullPath(rule.toPath)
                val truncatedToSub = truncateSubcategory(toCat, toSub, config.subcategoryDepth)
                val changed = resultDao.updateTaskTaxonomyByExactMatch(taskId, fromCat, fromSub, toCat, truncatedToSub)
                if (changed > 0) {
                    updatedImages += changed
                    appliedMerges.add(rule)
                }
            }
        }

        return TaxonomyNormalizationSummary(
            uniquePathsBefore = taskCounts.size,
            mergedRuleCount = appliedMerges.size,
            updatedImages = updatedImages,
            usedAiJudge = usedAi,
            sampleMerges = appliedMerges.take(10).map { "${it.fromPath} → ${it.toPath}" },
            engineLabel = "确定性规则 + ${aiResult.engineLabel}",
            evaluatedCandidates = aiResult.evaluatedCandidates,
            aiError = aiResult.errorMessage,
            topPathsPreview = postDetCounts.take(10).map { "${it.fullPath} (${it.count}张)" }
        )
    }

    /**
     * 一键规范化全库已有分类路径（供设置页/任务页手动触发）
     */
    suspend fun normalizeAllDatabaseTaxonomy(config: ClassificationConfig): TaxonomyNormalizationSummary = withContext(Dispatchers.IO) {
        val initialCounts = resultDao.getTaxonomyCounts().map {
            TaxonomyNormalizer.PathFrequency(it.category, it.subcategory, it.count)
        }
        if (initialCounts.size < 2) {
            return@withContext TaxonomyNormalizationSummary(initialCounts.size, 0, 0, false)
        }

        val detPlan = TaxonomyNormalizer.buildDeterministicPlan(initialCounts, maxDepth = config.subcategoryDepth.coerceIn(1, 3))
        var updatedImages = 0
        val appliedMerges = mutableListOf<TaxonomyNormalizer.MergeRule>()

        detPlan.merges.forEach { rule ->
            val (fromCat, fromSub) = TaxonomyNormalizer.splitFullPath(rule.fromPath)
            val (toCat, toSub) = TaxonomyNormalizer.splitFullPath(rule.toPath)
            val changed = resultDao.updateTaxonomyByExactMatch(fromCat, fromSub, toCat, toSub)
            if (changed > 0) {
                updatedImages += changed
                appliedMerges.add(rule)
            }
        }

        val postDetCounts = resultDao.getTaxonomyCounts().map {
            TaxonomyNormalizer.PathFrequency(it.category, it.subcategory, it.count)
        }
        val aiResult = runAiTaxonomyJudge(config, postDetCounts)
        val usedAi = aiResult.evaluatedCandidates > 0 && aiResult.errorMessage == null
        if (aiResult.merges.isNotEmpty()) {
            aiResult.merges.forEach { rule ->
                val (fromCat, fromSub) = TaxonomyNormalizer.splitFullPath(rule.fromPath)
                val (toCat, toSub) = TaxonomyNormalizer.splitFullPath(rule.toPath)
                val truncatedToSub = truncateSubcategory(toCat, toSub, config.subcategoryDepth)
                val changed = resultDao.updateTaxonomyByExactMatch(fromCat, fromSub, toCat, truncatedToSub)
                if (changed > 0) {
                    updatedImages += changed
                    appliedMerges.add(rule)
                }
            }
        }

        TaxonomyNormalizationSummary(
            uniquePathsBefore = initialCounts.size,
            mergedRuleCount = appliedMerges.size,
            updatedImages = updatedImages,
            usedAiJudge = usedAi,
            sampleMerges = appliedMerges.take(12).map { "${it.fromPath} → ${it.toPath}" },
            engineLabel = "确定性规则 + ${aiResult.engineLabel}",
            evaluatedCandidates = aiResult.evaluatedCandidates,
            aiError = aiResult.errorMessage,
            topPathsPreview = postDetCounts.take(10).map { "${it.fullPath} (${it.count}张)" }
        )
    }

    private suspend fun runAiTaxonomyJudge(
        config: ClassificationConfig,
        counts: List<TaxonomyNormalizer.PathFrequency>
    ): AiTaxonomyJudgeResult {
        if (counts.size < 2) return AiTaxonomyJudgeResult(engineLabel = "路径不足 2 条")
        // 始终优先使用用户当前在设置页选中的活跃配置组，避免切换模型后仍误用旧的决策配置
        val primaryIsCloudReady = config.apiKey.isNotBlank() &&
            !com.example.albumassistant.data.model.ApiProfile.isLocalOfflineProvider(config.provider)
        if (primaryIsCloudReady) {
            return aiService.normalizeTaxonomyWithAi(
                provider = config.provider,
                baseUrl = config.modelBaseUrl,
                apiKey = config.apiKey,
                modelName = config.modelName,
                frequencies = counts,
                maxDepth = config.subcategoryDepth.coerceIn(1, 3)
            )
        }
        // 仅当当前主配置为本地 ONNX 或未填 Key 时，才回退到已绑定的决策配置组
        val hasFallbackDecision = com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(config.decisionProvider) &&
            config.decisionApiKey.isNotBlank()
        if (hasFallbackDecision) {
            return aiService.normalizeTaxonomyWithAi(
                provider = config.decisionProvider,
                baseUrl = config.decisionBaseUrl,
                apiKey = config.decisionApiKey,
                modelName = config.decisionModelName,
                frequencies = counts,
                maxDepth = config.subcategoryDepth.coerceIn(1, 3)
            )
        }
        return AiTaxonomyJudgeResult(engineLabel = "未配置云端 API Key（仅本地确定性规则）")
    }

    private fun resolveModelSummaryForNotification(config: ClassificationConfig): String {
        if (config.taskMode == "organize") return "本地复用已有标签"
        val effPrimary = com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
            config.provider, config.modelName, config.modelBaseUrl
        )
        val primaryModel = config.modelName.ifBlank {
            com.example.albumassistant.data.model.ApiProfile.defaultModelFor(effPrimary)
        }
        return when {
            com.example.albumassistant.data.model.ApiProfile.isLocalMnnProvider(effPrimary) -> {
                if (config.enableLocalOnnxPreScreen && !config.activeOnnxPackageId.isNullOrBlank()) {
                    when (TwoStageFusionHelper.normalizeStrategy(config.twoStageStrategy)) {
                        TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION -> "离线协同 · $primaryModel 提细 → ONNX 定框"
                        TwoStageFusionHelper.STRATEGY_ROUTING -> "离线分流 · ONNX 初筛 → $primaryModel"
                        else -> "离线协同 · ONNX 定框 → $primaryModel 细分"
                    }
                } else {
                    "本地 MNN · $primaryModel"
                }
            }
            com.example.albumassistant.data.model.ApiProfile.isLocalOnnxProvider(effPrimary) -> "本地 ONNX"
            config.enableLocalOnnxPreScreen && !config.activeOnnxPackageId.isNullOrBlank() -> "ONNX 协同 → $primaryModel"
            config.enableTwoStageRouting && config.decisionModelName.isNotBlank() -> {
                when (TwoStageFusionHelper.normalizeStrategy(config.twoStageStrategy)) {
                    TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION -> "$primaryModel 提细 → ${config.decisionModelName} 规划"
                    TwoStageFusionHelper.STRATEGY_ROUTING -> "${config.decisionModelName} 分流 → $primaryModel"
                    else -> "${config.decisionModelName} 定框 → $primaryModel 细分"
                }
            }
            else -> "${com.example.albumassistant.data.model.ApiProfile.shortBadgeFor(effPrimary)} · $primaryModel"
        }
    }

    private suspend fun organizeDeferredTaskFiles(
        taskId: String,
        config: ClassificationConfig,
        deferredFilesByPath: Map<String, FileToProcess>,
        successful: java.util.concurrent.atomic.AtomicInteger,
        failed: java.util.concurrent.atomic.AtomicInteger
    ) {
        val completedEntities = resultDao.getCompletedResultsByTaskId(taskId)
        for (entity in completedEntities) {
            if (checkStopped(taskId)) return
            if (entity.organized) continue
            val file = deferredFilesByPath[entity.imagePath] ?: FileToProcess(
                path = entity.imagePath,
                name = entity.imagePath.substringAfterLast('/'),
                size = entity.size,
                isLocal = !entity.imagePath.startsWith("alist://"),
                thumbUrl = entity.thumbUrl,
                rawUrl = entity.rawUrl,
                md5 = entity.md5
            )
            val tags = entity.tagsJson?.let {
                runCatching { gson.fromJson(it, Array<String>::class.java).toList() }.getOrNull()
            }.orEmpty()
            val resultFinal = ClassificationResult(
                id = entity.id,
                category = entity.category,
                subcategory = truncateSubcategory(entity.category, entity.subcategory, config.subcategoryDepth),
                tags = tags,
                description = entity.description?.substringBefore("\n整理失败："),
                confidence = entity.confidence,
                nsfw = entity.nsfw
            )
            val organization = organizeFile(file, resultFinal, config)
            val organizedPath = organization.getOrNull()
            if (organizedPath != null) {
                if (config.moveMode == "copy") {
                    saveSuccessResult(taskId, file, resultFinal, depth = config.subcategoryDepth, organized = true)
                    val destFile = file.copy(path = organizedPath, thumbUrl = null, rawUrl = null)
                    val destResult = resultFinal.copy(id = UUID.randomUUID().toString())
                    saveSuccessResult(taskId, destFile, destResult, depth = config.subcategoryDepth, organized = true)
                } else {
                    val movedFile = file.copy(path = organizedPath, thumbUrl = null, rawUrl = null)
                    saveSuccessResult(taskId, movedFile, resultFinal, depth = config.subcategoryDepth, organized = true)
                    if (file.path != organizedPath) {
                        resultDao.deleteByPaths(listOf(file.path))
                        syncFavoriteImagePathOnRename(file.path, organizedPath)
                    }
                }
            } else {
                recordOrganizationError(file.path, organization.exceptionOrNull())
                failed.incrementAndGet()
                if (successful.get() > 0) successful.decrementAndGet()
            }
        }
    }
    
    /**
     * 处理单个批次 - 包含暂停/停止检查
     */
    private suspend fun processSingleBatch(
        taskId: String,
        batchFiles: List<FileToProcess>,
        config: ClassificationConfig,
        liveRegistry: TaxonomyNormalizer.LiveTaxonomyRegistry,
        successful: java.util.concurrent.atomic.AtomicInteger,
        failed: java.util.concurrent.atomic.AtomicInteger,
        stage1SettledCounter: java.util.concurrent.atomic.AtomicInteger? = null,
        stage2RefinedCounter: java.util.concurrent.atomic.AtomicInteger? = null
    ) {
        // 准备图片数据
        val images = mutableListOf<Pair<String, ByteArray>>()
        val fileMap = mutableMapOf<String, FileToProcess>()
        val phantomMap = mutableMapOf<String, PhantomTankDetectionResult>()
        val rawBytesMap = mutableMapOf<String, ByteArray>()
        val phantomIds = mutableSetOf<String>()
        val videoSamplingInfoMap = mutableMapOf<String, VideoMediaHelper.VideoStoryboardResult>()
        
        Log.d(TAG, "开始处理批次: ${batchFiles.size} 张图片")
        
        for (file in batchFiles) {
            // 检查暂停/停止 - 在每张图片处理前
            while (pauseFlags[taskId] == true) {
                kotlinx.coroutines.delay(500)
                if (checkStopped(taskId)) return
            }
            if (checkStopped(taskId)) return
            
            // 尝试通过 MD5 重用结果
            var md5 = file.md5
            if (file.isLocal && md5 == null) {
                md5 = localFileService.calculateMd5(file.path)
            }
            
            var reused = false
            val extForReuse = file.name.substringAfterLast('.', "").lowercase()
            val ptCarrierForReuse =
                extForReuse == "png" || extForReuse == "webp" || extForReuse == "apng" ||
                    extForReuse == "jpg" || extForReuse == "jpeg"
            if (config.skipProcessed || config.taskMode == "organize") {
                val existingResult = when {
                    // Organize-Only 以“路径已有标签”为第一优先，避免仅因 MD5 变化导致误判为未标注
                    config.taskMode == "organize" -> {
                        resultDao.getResultByPath(file.path) ?: md5?.let { resultDao.getResultByMd5(it) }
                    }
                    md5 != null -> resultDao.getResultByMd5(md5)
                    else -> resultDao.getResultByPath(file.path)
                }
                if (existingResult?.category != null) {
                    val existingTags: List<String> = existingResult.tagsJson
                        ?.let { runCatching { gson.fromJson(it, Array<String>::class.java).toList() }.getOrNull() }
                        ?: emptyList()
                    val hasPtMeta = existingTags.any {
                        it == "幻影坦克" ||
                            it.startsWith("PT模式:") ||
                            it.startsWith("PT置信度:") ||
                            it.startsWith("PT黑底标签:") ||
                            it.startsWith("PT白底标签:")
                    }

                    // Organize-Only 必须优先复用已有标签结果，不能为了 PT 重新检测而放弃复用。
                    // 否则会落入后续“organize 不调用 AI”的分支并产生误报 Skipped。
                    val shouldForcePtReDetect =
                        config.taskMode != "organize" &&
                            config.enablePhantomTankDetection &&
                            ptCarrierForReuse &&
                            !hasPtMeta

                    if (shouldForcePtReDetect) {
                        Log.d(TAG, "跳过复用以触发 PT 检测: ${file.path}")
                    } else {
                    Log.d(TAG, "MD5 命中，重用结果: ${file.path} -> ${existingResult.category}")
                    
                    // Convert ImageResultEntity to ClassificationResult for truncation
                    val baseResult = ClassificationResult(
                        id = existingResult.id,
                        category = existingResult.category,
                        subcategory = existingResult.subcategory,
                        tags = existingResult.tagsJson?.let { gson.fromJson(it, Array<String>::class.java).toList() } ?: emptyList(),
                        description = existingResult.description?.substringBefore("\n整理失败："),
                        confidence = existingResult.confidence,
                        nsfw = existingResult.nsfw
                    )
                    
                    // 确保 subcategory 符合 depth 设置
                    val truncatedResult = baseResult.copy(
                        subcategory = truncateSubcategory(baseResult.category, baseResult.subcategory, config.subcategoryDepth)
                    )
                    
                    // Handle result saving with copy/move logic for REUSED results
                    var reuseSucceeded = true
                    if (config.outputAlbums) {
                        val organization = organizeFile(file.copy(md5 = md5), truncatedResult, config)
                        val organizedPath = organization.getOrNull()
                        if (organizedPath != null) {
                            if (config.moveMode == "copy") {
                                // Copy mode: Save BOTH source and destination records
                                // 1. Save Source record
                                saveSuccessResult(taskId, file.copy(md5 = md5), truncatedResult, depth = config.subcategoryDepth, organized = true)
                                
                                // 2. Save Destination record
                                val destFile = file.copy(path = organizedPath, md5 = md5, thumbUrl = null, rawUrl = null)
                                val destResult = truncatedResult.copy(id = UUID.randomUUID().toString())
                                saveSuccessResult(taskId, destFile, destResult, depth = config.subcategoryDepth, organized = true)
                            } else {
                                // Move mode: Update record to new path
                                val movedFile = file.copy(path = organizedPath, md5 = md5, thumbUrl = null, rawUrl = null)
                                saveSuccessResult(taskId, movedFile, truncatedResult, depth = config.subcategoryDepth, organized = true)
                                if (file.path != organizedPath) {
                                    resultDao.deleteByPaths(listOf(file.path))
                                    syncFavoriteImagePathOnRename(file.path, organizedPath)
                                }
                            }
                        } else {
                            // Organize failed
                            saveSuccessResult(taskId, file.copy(md5 = md5), truncatedResult, depth = config.subcategoryDepth, organized = false)
                            recordOrganizationError(file.path, organization.exceptionOrNull())
                            failed.incrementAndGet()
                            reuseSucceeded = false
                        }
                    } else {
                        // No organization: tag_only/full 也可仅重命名
                        val sourceFile = file.copy(md5 = md5)
                        if (config.enableRenameByRules) {
                            val renamedPath = renameFileOnly(sourceFile, truncatedResult, config)
                            if (renamedPath != null && renamedPath != sourceFile.path) {
                                val renamedFile = sourceFile.copy(path = renamedPath)
                                syncFavoriteImagePathOnRename(sourceFile.path, renamedPath)
                                saveSuccessResult(taskId, renamedFile, truncatedResult, depth = config.subcategoryDepth, organized = false)
                            } else {
                                saveSuccessResult(taskId, sourceFile, truncatedResult, depth = config.subcategoryDepth, organized = false)
                            }
                        } else {
                            saveSuccessResult(taskId, sourceFile, truncatedResult, depth = config.subcategoryDepth, organized = false)
                        }
                    }
                    
                    if (reuseSucceeded) {
                        successful.incrementAndGet()
                    }
                    reused = true
                    }
                }
            }
            
            if (!reused) {
                try {
                    val id = UUID.randomUUID().toString()
                    val extLower = NativeImageDecodeGuard.effectiveMediaExtension(file.path)
                        .ifBlank { NativeImageDecodeGuard.effectiveMediaExtension(file.name) }
                    val isGif = extLower == "gif"
                    val isVideo = extLower in SupportedImageFormats.VIDEO_EXTENSIONS
                    val needRawForPhantom = config.enablePhantomTankDetection && !isGif && !isVideo &&
                        (extLower == "png" || extLower == "webp" || extLower == "apng" || extLower == "jpg" || extLower == "jpeg")

                    suspend fun downloadAlistRawBytes(): ByteArray? {
                        val relPath = file.path.removePrefix("alist://")
                        var dl = alistService.downloadFile(config.alistUrl, currentAlistToken(config), relPath)
                        if (dl.isFailure && AlistService.isAuthError(dl.exceptionOrNull()?.message)) {
                            val refreshed = refreshAlistTokenForTask(config)
                            if (!refreshed.isNullOrBlank()) {
                                dl = alistService.downloadFile(config.alistUrl, refreshed, relPath)
                            }
                        }
                        return dl.getOrNull()?.takeIf { it.isNotEmpty() }
                    }

                    var rawBytes: ByteArray? = null
                    val aiBytes: ByteArray? = if (file.isLocal) {
                        if (isVideo) {
                            // 视频文件绝不整包读入内存：按用户设置的抽帧数与位置策略拼出故事板供所有 AI 引擎分类，并记录实际抽帧时间点
                            val storyboard = VideoMediaHelper.buildVideoStoryboardWithInfo(
                                videoPath = file.path,
                                maxSide = (config.thumbSize * 2).coerceIn(768, 1440),
                                frameCount = config.videoSampleFrames,
                                strategy = config.videoSampleStrategy
                            )
                            if (storyboard != null) {
                                videoSamplingInfoMap[id] = storyboard
                            }
                            storyboard?.jpegBytes
                        } else {
                            rawBytes = localFileService.readFileBytes(file.path)
                            if (isGif) {
                                rawBytes?.let {
                                    PhantomTankDetector.buildGifStoryboardForAi(
                                        bytes = it,
                                        fps = config.gifSampleFps,
                                        maxSide = config.thumbSize,
                                        maxFrames = config.batchSize
                                    )
                                } ?: rawBytes
                            } else {
                                localFileService.generateThumbnail(file.path, config.thumbSize) ?: rawBytes
                            }
                        }
                    } else if (isVideo) {
                        // AList 远程视频：优先复用网盘生成的视频封面缩略图，避免下载数百 MB 原视频耗尽流量与内存
                        if (!file.thumbUrl.isNullOrEmpty()) {
                            alistService.downloadUrl(
                                url = file.thumbUrl,
                                serverUrl = config.alistUrl,
                                token = currentAlistToken(config)
                            ).getOrNull()?.takeIf { ImageDecodeCompat.canDecodeImage(it) }
                        } else {
                            null
                        }
                    } else if (isGif) {
                        rawBytes = downloadAlistRawBytes()
                        rawBytes?.let {
                            PhantomTankDetector.buildGifStoryboardForAi(
                                bytes = it,
                                fps = config.gifSampleFps,
                                maxSide = config.thumbSize,
                                maxFrames = config.batchSize
                            )
                        } ?: rawBytes
                    } else {
                        // AList 远程图：先尝试缩略图并严格校验其是否为可解码合法图片（拦截百度等网盘对 AVIF 返回的错误体或损坏缩略图）
                        var validThumbBytes: ByteArray? = null
                        if (!file.thumbUrl.isNullOrEmpty() && !needRawForPhantom) {
                            Log.d(TAG, "尝试下载 AList 缩略图: ${file.thumbUrl}")
                            val candidateThumb = alistService.downloadUrl(
                                url = file.thumbUrl,
                                serverUrl = config.alistUrl,
                                token = currentAlistToken(config)
                            ).getOrNull()
                            if (candidateThumb != null && ImageDecodeCompat.canDecodeImage(candidateThumb)) {
                                validThumbBytes = candidateThumb
                            } else if (candidateThumb != null) {
                                Log.w(TAG, "AList 缩略图不可解码（如百度网盘 AVIF 缩略图异常），回退下载原图: ${file.path}")
                            }
                        }
                        if (validThumbBytes != null) {
                            validThumbBytes
                        } else {
                            rawBytes = downloadAlistRawBytes()
                            rawBytes
                        }
                    }

                    // 幻影坦克检测字节：优先原图（GIF 必须原图）
                    val detectBytes = rawBytes ?: aiBytes
                    // GIF 不做 PT 检测：动态坦克误判率高且成本大，默认仅检测静态载体
                    val maybePhantomCarrier = PhantomTankDetector.isPotentialPhantomCarrier(
                        imageBytes = detectBytes,
                        fileName = file.name
                    )

                    if (aiBytes != null) {
                        val phantom = if (config.enablePhantomTankDetection && !isGif && !isVideo && maybePhantomCarrier) {
                            detectBytes?.let {
                                PhantomTankDetector.detect(
                                    imageBytes = it,
                                    isGif = isGif,
                                    gifSampleFps = config.gifSampleFps
                                )
                            }
                        } else {
                            null
                        }

                        if (phantom != null) {
                            phantomMap[id] = phantom
                        }
                        rawBytes?.let { rawBytesMap[id] = it }
                        fileMap[id] = file.copy(md5 = md5)

                        // 幻影坦克不走“普通分类”请求，避免额外一次缩略图分类
                        if (phantom?.isPhantomTank == true) {
                            phantomIds.add(id)
                        } else {
                            images.add(id to aiBytes)
                        }
                    } else {
                        Log.e(TAG, "文件读取/缩略图生成失败: ${file.path}")
                        failed.incrementAndGet()
                        saveErrorResult(taskId, file, "无法读取文件或生成缩略图")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "处理文件准备阶段异常: ${file.path}", e)
                    failed.incrementAndGet()
                    saveErrorResult(taskId, file, "处理异常: ${e.message}")
                }
            }
        }
        
        // 检查停止 - AI调用前
        if (checkStopped(taskId)) return
        
        // Organize Mode or Tag Only should NOT trigger AI if we are here (meaning no reuse occurred)
        // Tag Only: If skipProcessed is false, we DO want to re-tag (call AI).
        // Organize Only: We NEVER want to call AI. If we are here, it means no existing result found (or we forced reprocess).
        // But logic is: Organize Only -> Use existing tags.
        // If no existing tags (and we are here), we can't organize.
        // So we skip AI for "organize" mode.
        if (config.taskMode == "organize") {
            if (images.isNotEmpty()) {
                Log.d(TAG, "Organize Only mode: Skipping AI for ${images.size} untagged/non-reused images.")
                // Count them as skipped or failed?
                // Users prefer knowing something happened.
                images.forEach { (id, _) ->
                    fileMap[id]?.let { file ->
                        saveErrorResult(taskId, file, "Skipped (MD5 changed? Please run Full Mode)")
                        failed.incrementAndGet()
                    }
                }
            }
            return
        }

        if (images.isNotEmpty()) {
            Log.d(TAG, "调用 AI 分类 ${images.size} 张图片")
            val gifIds = fileMap
                .filter { (_, f) ->
                    f.name.substringAfterLast('.', "").equals("gif", ignoreCase = true) ||
                        SupportedImageFormats.isVideoName(f.name)
                }
                .keys
                .toSet()
            val hasGifInBatch = gifIds.isNotEmpty()
            val effectiveThumbSize = if (hasGifInBatch) {
                (config.thumbSize * 2).coerceAtMost(1536)
            } else {
                config.thumbSize
            }
            val effectivePrimaryProvider = com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
                config.provider,
                config.modelName,
                config.modelBaseUrl
            )
            val liveExistingPaths = liveRegistry.snapshotTopPaths(limit = 40)
            val livePrimaryCategories = liveRegistry.snapshotPrimaryCategories(limit = 24)
            val sharedCategories = config.onnxTagRules.effectiveCategories()
            val mergedPrimaryCategories = (sharedCategories + livePrimaryCategories).distinct().take(24)
            val mergedExistingPaths = (sharedCategories + liveExistingPaths).distinct().take(48)
            val effectiveDecisionTags = config.onnxTagRules.effectiveDecisionTags()
            val effectiveTagHints = config.onnxTagRules.effectiveTagPool()
                .takeIf { it.isNotEmpty() }
                ?.take(18)
                ?.joinToString("、")
                ?: "角色名、画风、内容描述、系列名、是否R18"
            val detailCats = config.detailCategories.toSet()
                .ifEmpty { DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES }

            // Stage 0: 本地 ONNX 离线推理（主配置为本地 ONNX，或开启了本地 ONNX 初筛/协同）
            val twoStageStrategy = TwoStageFusionHelper.normalizeStrategy(config.twoStageStrategy)
            val isMnnPrimary = com.example.albumassistant.data.model.ApiProfile.isLocalMnnProvider(effectivePrimaryProvider)
            val isCloudPrimary = !com.example.albumassistant.data.model.ApiProfile.isLocalOfflineProvider(effectivePrimaryProvider)
            val hasOnnxStage = config.enableLocalOnnxPreScreen && !config.activeOnnxPackageId.isNullOrBlank()
            var remainingImages: List<Pair<String, ByteArray>> = images
            val preSettledResults = mutableListOf<ClassificationResult>()
            val onnxStageMap = mutableMapOf<String, ClassificationResult>()
            val cloudGuardInterceptedIds = HashSet<String>()

            // Stage -1: 本地 ONNX 防上云防火墙（仅在即将发往在线云端模型时生效，先分出重要文件与隐私图片，绝不上传云端）
            if (isCloudPrimary && localCloudGuardService.currentConfig().enabled && remainingImages.isNotEmpty()) {
                val guardFileMap = fileMap.mapValues { (_, f) ->
                    val realMtime = if (f.isLocal) runCatching { java.io.File(f.path).lastModified() }.getOrDefault(0L) else 0L
                    FileInfo(
                        path = f.path,
                        name = f.name,
                        size = f.size,
                        modified = realMtime,
                        isDirectory = false,
                        md5 = f.md5
                    )
                }
                val guardOutcome = localCloudGuardService.screenAndIsolateBeforeCloud(
                    images = remainingImages,
                    fileMap = guardFileMap,
                    aiBackground = config.aiBackground,
                    activeAppOnnxId = config.activeOnnxPackageId,
                    tagRules = config.onnxTagRules
                )
                if (guardOutcome.interceptedResults.isNotEmpty()) {
                    preSettledResults.addAll(guardOutcome.interceptedResults)
                    guardOutcome.interceptedResults.forEach { cloudGuardInterceptedIds.add(it.id) }
                    remainingImages = guardOutcome.passedImages
                    stage1SettledCounter?.addAndGet(guardOutcome.interceptedResults.size)
                    Log.i(
                        TAG,
                        "本地防上云防火墙拦截 ${guardOutcome.interceptedResults.size} 张（重要文件 ${guardOutcome.interceptedDocCount} · 隐私图 ${guardOutcome.interceptedNsfwCount}），放行上云 ${remainingImages.size} 张"
                    )
                }
            }

            fun buildPriorPromptOverlay(
                basePrompt: String?,
                priorMap: Map<String, ClassificationResult>,
                batchList: List<Pair<String, ByteArray>>
            ): String? {
                val lines = batchList.mapIndexedNotNull { idx, (imgId, _) ->
                    val p = priorMap[imgId] ?: return@mapIndexedNotNull null
                    val cat = p.category?.trim().orEmpty()
                    val tagsStr = p.tags.filter { it.isNotBlank() }.take(5).joinToString("、")
                    if (cat.isBlank() && tagsStr.isBlank()) null
                    else "图${idx + 1}[框架:$cat${if (tagsStr.isNotBlank()) " | 特征:$tagsStr" else ""}]"
                }
                if (lines.isEmpty()) return basePrompt
                val overlay = "【前置模型框架参考】请尊重以下初定大类框架并专注补全精细子分类（具体作品/角色/场景）、细分标签与自然中文描述：" +
                    lines.joinToString("；")
                return if (basePrompt.isNullOrBlank()) overlay else "$basePrompt\n$overlay"
            }

            if (com.example.albumassistant.data.model.ApiProfile.isLocalOnnxProvider(effectivePrimaryProvider)) {
                val onnxPredictions = localOnnxService.classifyImages(
                    packageId = config.activeOnnxPackageId,
                    images = images,
                    aiBackground = config.aiBackground,
                    gifImageIds = gifIds,
                    detailCategories = detailCats,
                    tagRules = config.onnxTagRules
                )
                preSettledResults.addAll(onnxPredictions.map { it.result })
                remainingImages = emptyList()
            } else if (hasOnnxStage && !(isMnnPrimary && twoStageStrategy == TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION)) {
                val onnxPredictions = localOnnxService.classifyImages(
                    packageId = config.activeOnnxPackageId,
                    images = images,
                    aiBackground = config.aiBackground,
                    gifImageIds = gifIds,
                    detailCategories = detailCats,
                    tagRules = config.onnxTagRules
                )
                onnxPredictions.forEach { pred ->
                    if (pred.result.error == null) {
                        onnxStageMap[pred.result.id] = pred.result
                        // 仅在「极速分流省流(routing)」策略下由 ONNX 直接结案常规图；
                        // 在「框架+细分(collaborative)」策略下全部图片带着 ONNX 框架进入 Stage 2 精标融合！
                        if (twoStageStrategy == TwoStageFusionHelper.STRATEGY_ROUTING && !pred.needsCloudRefinement) {
                            preSettledResults.add(pred.result)
                        }
                    }
                }
                val settledIds = preSettledResults.map { it.id }.toSet()
                remainingImages = images.filter { (id, _) -> id !in settledIds }
                if (preSettledResults.isNotEmpty()) {
                    stage1SettledCounter?.addAndGet(preSettledResults.size)
                }
                Log.d(TAG, "本地 ONNX Stage 1 ($twoStageStrategy): 直出 ${preSettledResults.size} 张，进入 Stage 2 细分 ${remainingImages.size} 张")
            }

            val useTwoStage = config.enableTwoStageRouting &&
                com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(config.decisionProvider) &&
                !com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(effectivePrimaryProvider) &&
                config.decisionBaseUrl.isNotBlank() &&
                config.decisionApiKey.isNotBlank()

            val cloudResults: List<ClassificationResult> = if (remainingImages.isEmpty()) {
                emptyList()
            } else if (isMnnPrimary) {
                if (hasOnnxStage && twoStageStrategy == TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION) {
                    // 离线双向协同 B：先由 MNN 视觉大模型提炼画面具体内容/角色/描述，再由 ONNX 锁定统一框架与校准 NSFW
                    val vlmStage = localMnnVlmService.classifyImages(
                        packageId = config.activeMnnPackageId,
                        images = remainingImages,
                        existingCategories = mergedExistingPaths,
                        tagHints = config.onnxTagRules.effectiveTagPool(),
                        subcategoryDepth = config.subcategoryDepth,
                        customPrompt = config.customPrompt,
                        aiBackground = config.aiBackground,
                        gifImageIds = gifIds,
                        backend = config.mnnBackend,
                        imageSize = config.thumbSize.coerceIn(336, 512),
                        onnxTagRules = config.onnxTagRules,
                        shouldCancel = { checkStopped(taskId) }
                    )
                    val onnxPlanner = localOnnxService.classifyImages(
                        packageId = config.activeOnnxPackageId,
                        images = remainingImages,
                        aiBackground = config.aiBackground,
                        gifImageIds = gifIds,
                        detailCategories = detailCats,
                        tagRules = config.onnxTagRules
                    ).associate { it.result.id to it.result }
                    stage2RefinedCounter?.addAndGet(vlmStage.size)
                    vlmStage.map { vlm ->
                        val planner = onnxPlanner[vlm.id]
                        if (planner != null) TwoStageFusionHelper.fuseVlmWithDecisionPlanner(vlm, planner) else vlm
                    }
                } else {
                    val mnnRes = localMnnVlmService.classifyImages(
                        packageId = config.activeMnnPackageId,
                        images = remainingImages,
                        existingCategories = mergedExistingPaths,
                        tagHints = config.onnxTagRules.effectiveTagPool(),
                        subcategoryDepth = config.subcategoryDepth,
                        customPrompt = config.customPrompt,
                        aiBackground = config.aiBackground,
                        gifImageIds = gifIds,
                        backend = config.mnnBackend,
                        imageSize = config.thumbSize.coerceIn(336, 512),
                        onnxTagRules = config.onnxTagRules,
                        stage1PriorHints = onnxStageMap,
                        shouldCancel = { checkStopped(taskId) }
                    )
                    if (hasOnnxStage) {
                        stage2RefinedCounter?.addAndGet(mnnRes.size)
                    }
                    mnnRes.map { mnn ->
                        val onnx = onnxStageMap[mnn.id]
                        if (onnx != null) TwoStageFusionHelper.fuseFrameworkWithVlm(onnx, mnn) else mnn
                    }
                }
            } else if (useTwoStage) {
                when (twoStageStrategy) {
                    TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION -> {
                        // 云端协同 B：大模型先提取具体角色/作品/画面描述 → 决策模型按统一词表与校准 NSFW 归档定框
                        Log.d(TAG, "两步协同(视觉提细→决策规划): Stage 1 大模型 ${config.modelName} 处理 ${remainingImages.size} 张")
                        val vlmStage = aiService.classifyImagesBatch(
                            baseUrl = config.modelBaseUrl,
                            apiKey = config.apiKey,
                            modelName = config.modelName,
                            images = remainingImages,
                            customPrompt = config.customPrompt,
                            subcategoryDepth = config.subcategoryDepth,
                            language = config.language,
                            existingCategories = mergedExistingPaths,
                            thumbSize = effectiveThumbSize,
                            tagHints = effectiveTagHints,
                            provider = config.provider,
                            timeoutSeconds = config.timeoutSeconds,
                            maxRetries = config.maxRetries,
                            aiBackground = config.aiBackground,
                            gifImageIds = gifIds,
                            concurrency = config.concurrency,
                            customDecisionTags = effectiveDecisionTags
                        )
                        val plannerMap = aiService.classifyImagesWithDecisionModel(
                            provider = config.decisionProvider,
                            baseUrl = config.decisionBaseUrl,
                            apiKey = config.decisionApiKey,
                            modelName = config.decisionModelName,
                            images = remainingImages,
                            existingCategories = mergedPrimaryCategories,
                            detailCategories = detailCats,
                            thumbSize = effectiveThumbSize,
                            timeoutSeconds = config.timeoutSeconds,
                            maxRetries = config.maxRetries,
                            aiBackground = config.aiBackground,
                            gifImageIds = gifIds,
                            concurrency = config.concurrency,
                            includeDetailSignal = false,
                            customDecisionTags = effectiveDecisionTags
                        ).associate { it.result.id to it.result }
                        stage2RefinedCounter?.addAndGet(vlmStage.size)
                        vlmStage.map { vlm ->
                            val planner = plannerMap[vlm.id]
                            if (planner != null) TwoStageFusionHelper.fuseVlmWithDecisionPlanner(vlm, planner) else vlm
                        }
                    }

                    TwoStageFusionHelper.STRATEGY_COLLABORATIVE -> {
                        // 云端协同 A（默认）：决策模型先全量定大类框架 + 标准标签 + 校准 NSFW → 视觉大模型携框架细分作品/角色/描述
                        Log.d(TAG, "两步协同(决策定框→大模型细分): Stage 1 ${config.decisionModelName} 构框 ${remainingImages.size} 张")
                        val stage1Outcomes = aiService.classifyImagesWithDecisionModel(
                            provider = config.decisionProvider,
                            baseUrl = config.decisionBaseUrl,
                            apiKey = config.decisionApiKey,
                            modelName = config.decisionModelName,
                            images = remainingImages,
                            existingCategories = mergedPrimaryCategories,
                            detailCategories = detailCats,
                            thumbSize = effectiveThumbSize,
                            timeoutSeconds = config.timeoutSeconds,
                            maxRetries = config.maxRetries,
                            aiBackground = config.aiBackground,
                            gifImageIds = gifIds,
                            concurrency = config.concurrency,
                            includeDetailSignal = false,
                            customDecisionTags = effectiveDecisionTags
                        )
                        val stage1Map = stage1Outcomes.associate { it.result.id to it.result }
                        stage2RefinedCounter?.addAndGet(remainingImages.size)
                        val stage2Prompt = buildPriorPromptOverlay(config.customPrompt, stage1Map, remainingImages)
                        val stage2Results = aiService.classifyImagesBatch(
                            baseUrl = config.modelBaseUrl,
                            apiKey = config.apiKey,
                            modelName = config.modelName,
                            images = remainingImages,
                            customPrompt = stage2Prompt,
                            subcategoryDepth = config.subcategoryDepth,
                            language = config.language,
                            existingCategories = mergedExistingPaths,
                            thumbSize = effectiveThumbSize,
                            tagHints = effectiveTagHints,
                            provider = config.provider,
                            timeoutSeconds = config.timeoutSeconds,
                            maxRetries = config.maxRetries,
                            aiBackground = config.aiBackground,
                            gifImageIds = gifIds,
                            concurrency = config.concurrency,
                            customDecisionTags = effectiveDecisionTags
                        )
                        stage2Results.map { s2 ->
                            val s1 = stage1Map[s2.id]
                            if (s1 != null) TwoStageFusionHelper.fuseFrameworkWithVlm(s1, s2) else s2
                        }
                    }

                    else -> {
                        // 极速分流省流(routing)：常规图 Stage 1 直出，复杂图携先验进入 Stage 2 融合
                        Log.d(TAG, "两级分流 Stage 1 (${config.decisionProvider}/${config.decisionModelName}) 预筛 ${remainingImages.size} 张图片")
                        val stage1Outcomes = aiService.classifyImagesWithDecisionModel(
                            provider = config.decisionProvider,
                            baseUrl = config.decisionBaseUrl,
                            apiKey = config.decisionApiKey,
                            modelName = config.decisionModelName,
                            images = remainingImages,
                            existingCategories = mergedPrimaryCategories,
                            detailCategories = detailCats,
                            thumbSize = effectiveThumbSize,
                            timeoutSeconds = config.timeoutSeconds,
                            maxRetries = config.maxRetries,
                            aiBackground = config.aiBackground,
                            gifImageIds = gifIds,
                            concurrency = config.concurrency,
                            includeDetailSignal = true,
                            customDecisionTags = effectiveDecisionTags
                        )
                        val stage1Map = stage1Outcomes.associate { it.result.id to it.result }
                        val fastSettled = stage1Outcomes
                            .filter { it.result.error == null && !it.needsDetail }
                            .map { it.result }
                        val fastSettledIds = fastSettled.map { it.id }.toSet()
                        val stage2Images = remainingImages.filter { (id, _) -> id !in fastSettledIds }
                        if (fastSettled.isNotEmpty()) stage1SettledCounter?.addAndGet(fastSettled.size)
                        if (stage2Images.isNotEmpty()) stage2RefinedCounter?.addAndGet(stage2Images.size)
                        Log.d(TAG, "两级分流结果: Stage 1 直接归档 ${fastSettled.size} 张，进入 Stage 2 精标 ${stage2Images.size} 张")

                        val stage2Results = if (stage2Images.isNotEmpty()) {
                            val stage2Prompt = buildPriorPromptOverlay(config.customPrompt, stage1Map, stage2Images)
                            aiService.classifyImagesBatch(
                                baseUrl = config.modelBaseUrl,
                                apiKey = config.apiKey,
                                modelName = config.modelName,
                                images = stage2Images,
                                customPrompt = stage2Prompt,
                                subcategoryDepth = config.subcategoryDepth,
                                language = config.language,
                                existingCategories = mergedExistingPaths,
                                thumbSize = effectiveThumbSize,
                                tagHints = effectiveTagHints,
                                provider = config.provider,
                                timeoutSeconds = config.timeoutSeconds,
                                maxRetries = config.maxRetries,
                                aiBackground = config.aiBackground,
                                gifImageIds = gifIds,
                                concurrency = config.concurrency,
                                customDecisionTags = effectiveDecisionTags
                            ).map { s2 ->
                                val s1 = stage1Map[s2.id]
                                if (s1 != null) TwoStageFusionHelper.fuseFrameworkWithVlm(s1, s2) else s2
                            }
                        } else {
                            emptyList()
                        }
                        fastSettled + stage2Results
                    }
                }
            } else {
                val directPrompt = if (onnxStageMap.isNotEmpty()) {
                    buildPriorPromptOverlay(config.customPrompt, onnxStageMap, remainingImages)
                } else config.customPrompt
                val directCloud = aiService.classifyImagesBatch(
                    baseUrl = config.modelBaseUrl,
                    apiKey = config.apiKey,
                    modelName = config.modelName,
                    images = remainingImages,
                    customPrompt = directPrompt,
                    subcategoryDepth = config.subcategoryDepth,
                    language = config.language,
                    existingCategories = if (com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(effectivePrimaryProvider)) mergedPrimaryCategories else mergedExistingPaths,
                    thumbSize = effectiveThumbSize,
                    tagHints = effectiveTagHints,
                    provider = config.provider,
                    timeoutSeconds = config.timeoutSeconds,
                    maxRetries = config.maxRetries,
                    aiBackground = config.aiBackground,
                    gifImageIds = gifIds,
                    concurrency = config.concurrency,
                    customDecisionTags = effectiveDecisionTags
                )
                if (hasOnnxStage) {
                    stage2RefinedCounter?.addAndGet(directCloud.size)
                }
                directCloud.map { cloud ->
                    val local = onnxStageMap[cloud.id]
                    if (local != null) TwoStageFusionHelper.fuseFrameworkWithVlm(local, cloud) else cloud
                }
            }

            // 严格 1:1 对账：保证 images 中的每张图均恰好产出 1 条结果，杜绝两步合流遗漏导致 10/12
            val results: List<ClassificationResult> = reconcileBatchResults(
                expectedIds = images.map { it.first },
                rawResults = preSettledResults + cloudResults
            )
            
            for (result in results) {
                // 检查停止 - 保存结果前
                if (checkStopped(taskId)) return
                
                var file = fileMap[result.id] ?: continue
                
                // Truncate subcategory before saving/organizing
                val resultToSave = result.copy(
                    subcategory = truncateSubcategory(result.category, result.subcategory, config.subcategoryDepth)
                )

                if (result.error != null) {
                    failed.incrementAndGet()
                    saveErrorResult(taskId, file, result.error)
                } else if (result.id in cloudGuardInterceptedIds) {
                    // 已被本地防上云防火墙拦截并处理（移入隐私相册 / 转入隔离相册 / 本地标记跳过）：
                    // 不再执行在线任务目录整理或规则重命名，确保已移动的私密/重要文件不会被覆盖或二次搬运
                    successful.incrementAndGet()
                    liveRegistry.record(resultToSave.category, resultToSave.subcategory)
                    if (java.io.File(file.path).isFile || !file.isLocal) {
                        saveSuccessResult(taskId, file, resultToSave, depth = config.subcategoryDepth, organized = false)
                    }
                } else {
                    successful.incrementAndGet()
                    liveRegistry.record(resultToSave.category, resultToSave.subcategory)

                    // 幻影坦克已在专用流程处理，这里只处理普通图片
                    val resultWithPhantom = resultToSave

                    // GIF / 视频独立语义：GIF 补充抽帧频率标签；视频补充实际抽帧策略与精确时间点到描述中，让用户清楚知道抽了几帧、抽了哪几帧
                    val currentIsGif = file.name.substringAfterLast('.', "").equals("gif", ignoreCase = true)
                    val videoSampleInfo = videoSamplingInfoMap[result.id]
                    val resultFinal = when {
                        currentIsGif -> resultWithPhantom.copy(
                            tags = (resultWithPhantom.tags + listOf("GIF", "动态图", "GIF抽帧:${config.gifSampleFps}fps")).distinct()
                        )
                        videoSampleInfo != null -> {
                            val traceNote = VideoMediaHelper.formatSamplingTraceNote(videoSampleInfo)
                            val baseDesc = resultWithPhantom.description?.trim().orEmpty()
                            val mergedDesc = when {
                                baseDesc.isBlank() -> traceNote
                                baseDesc.contains("[视频抽帧:") -> baseDesc
                                else -> "$baseDesc\n$traceNote"
                            }
                            resultWithPhantom.copy(
                                description = mergedDesc,
                                tags = (resultWithPhantom.tags + listOf("视频")).distinct()
                            )
                        }
                        else -> resultWithPhantom
                    }

                    // Handle result saving with copy/move logic
                    if (config.outputAlbums) {
                        val organization = organizeFile(file, resultFinal, config)
                        val organizedPath = organization.getOrNull()
                        if (organizedPath != null) {
                            if (config.moveMode == "copy") {
                                // Copy mode: Save BOTH source and destination records
                                // 1. Save Source record (marked as organized/processed)
                                saveSuccessResult(taskId, file, resultFinal, depth = config.subcategoryDepth, organized = true)

                                // 2. Save Destination record (with new ID)
                                val destFile = file.copy(path = organizedPath, thumbUrl = null, rawUrl = null)
                                val destResult = resultFinal.copy(id = UUID.randomUUID().toString())
                                saveSuccessResult(taskId, destFile, destResult, depth = config.subcategoryDepth, organized = true)
                            } else {
                                // Move mode: Update record to point to new path
                                val movedFile = file.copy(path = organizedPath, thumbUrl = null, rawUrl = null)
                                saveSuccessResult(taskId, movedFile, resultFinal, depth = config.subcategoryDepth, organized = true)
                                if (file.path != organizedPath) {
                                    resultDao.deleteByPaths(listOf(file.path))
                                    syncFavoriteImagePathOnRename(file.path, organizedPath)
                                }
                            }
                        } else {
                            // Organize failed, save as is (unorganized)
                            saveSuccessResult(taskId, file, resultFinal, depth = config.subcategoryDepth, organized = false)
                            recordOrganizationError(file.path, organization.exceptionOrNull())
                            failed.incrementAndGet()
                            successful.decrementAndGet()
                        }
                    } else {
                        // No organization needed/requested: tag_only/full 也可仅重命名
                        if (config.enableRenameByRules) {
                            val renamedPath = renameFileOnly(file, resultFinal, config)
                            if (renamedPath != null && renamedPath != file.path) {
                                val renamedFile = file.copy(path = renamedPath)
                                syncFavoriteImagePathOnRename(file.path, renamedPath)
                                saveSuccessResult(taskId, renamedFile, resultFinal, depth = config.subcategoryDepth, organized = false)
                            } else {
                                saveSuccessResult(taskId, file, resultFinal, depth = config.subcategoryDepth, organized = false)
                            }
                        } else {
                            saveSuccessResult(taskId, file, resultFinal, depth = config.subcategoryDepth, organized = false)
                        }
                    }
                }
                }
        }

        // 幻影坦克专用流程：仅做黑/白双输入，不再做第三套普通分类
        if (phantomIds.isNotEmpty()) {
            Log.d(TAG, "幻影坦克专用分类 ${phantomIds.size} 张图片（每张黑白双输入）")
            for (pid in phantomIds) {
                if (checkStopped(taskId)) return

                val file = fileMap[pid] ?: continue
                val phantom = phantomMap[pid] ?: continue
                val rawBytes = rawBytesMap[pid]
                if (rawBytes == null) {
                    failed.incrementAndGet()
                    saveErrorResult(taskId, file, "幻影坦克原图读取失败")
                    continue
                }

                val currentIsGif = file.name.substringAfterLast('.', "").equals("gif", ignoreCase = true)

                val blackInputs: List<ByteArray> = if (currentIsGif) {
                    PhantomTankDetector.buildGifFramesForAi(
                        bytes = rawBytes,
                        fps = config.gifSampleFps,
                        background = android.graphics.Color.BLACK,
                        maxSide = config.thumbSize,
                        maxFrames = 25
                    )
                } else {
                    listOfNotNull(
                        PhantomTankDetector.composeStaticOnBackground(
                            bytes = rawBytes,
                            background = android.graphics.Color.BLACK,
                            maxSide = config.thumbSize
                        )
                    )
                }

                val whiteInputs: List<ByteArray> = if (currentIsGif) {
                    PhantomTankDetector.buildGifFramesForAi(
                        bytes = rawBytes,
                        fps = config.gifSampleFps,
                        background = android.graphics.Color.WHITE,
                        maxSide = config.thumbSize,
                        maxFrames = 25
                    )
                } else {
                    listOfNotNull(
                        PhantomTankDetector.composeStaticOnBackground(
                            bytes = rawBytes,
                            background = android.graphics.Color.WHITE,
                            maxSide = config.thumbSize
                        )
                    )
                }

                val dualImages = buildList {
                    blackInputs.forEachIndexed { idx, b -> add("PT_BLACK_${idx.toString().padStart(3, '0')}" to b) }
                    whiteInputs.forEachIndexed { idx, b -> add("PT_WHITE_${idx.toString().padStart(3, '0')}" to b) }
                }

                if (dualImages.isEmpty()) {
                    failed.incrementAndGet()
                    saveErrorResult(taskId, file, "幻影坦克黑白双输入构建失败")
                    continue
                }

                val effectivePtProvider = com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
                    config.provider, config.modelName, config.modelBaseUrl
                )
                val dualResults = if (com.example.albumassistant.data.model.ApiProfile.isLocalOnnxProvider(effectivePtProvider)) {
                    localOnnxService.classifyImages(
                        packageId = config.activeOnnxPackageId,
                        images = dualImages,
                        aiBackground = config.aiBackground,
                        gifImageIds = if (currentIsGif) dualImages.map { it.first }.toSet() else emptySet(),
                        tagRules = config.onnxTagRules
                    ).map { it.result }
                } else if (com.example.albumassistant.data.model.ApiProfile.isLocalMnnProvider(effectivePtProvider)) {
                    localMnnVlmService.classifyImages(
                        packageId = config.activeMnnPackageId,
                        images = dualImages,
                        existingCategories = liveRegistry.snapshotTopPaths(limit = 20),
                        tagHints = config.onnxTagRules.effectiveTagPool(),
                        subcategoryDepth = config.subcategoryDepth,
                        customPrompt = config.customPrompt,
                        aiBackground = config.aiBackground,
                        gifImageIds = if (currentIsGif) dualImages.map { it.first }.toSet() else emptySet(),
                        backend = config.mnnBackend,
                        imageSize = config.mnnImageSize,
                        onnxTagRules = config.onnxTagRules,
                        shouldCancel = { checkStopped(taskId) }
                    )
                } else {
                    aiService.classifyImagesBatch(
                        baseUrl = config.modelBaseUrl,
                        apiKey = config.apiKey,
                        modelName = config.modelName,
                        images = dualImages,
                        customPrompt = config.customPrompt,
                        subcategoryDepth = config.subcategoryDepth,
                        language = config.language,
                        existingCategories = liveRegistry.snapshotTopPaths(limit = 30),
                        thumbSize = if (currentIsGif) (config.thumbSize * 2).coerceAtMost(1536) else config.thumbSize,
                        provider = config.provider,
                        timeoutSeconds = config.timeoutSeconds,
                        maxRetries = config.maxRetries,
                        aiBackground = config.aiBackground,
                        gifImageIds = if (currentIsGif) dualImages.map { it.first }.toSet() else emptySet(),
                        concurrency = config.concurrency
                    )
                }

                val blackResolved = dualResults.filter { it.id.startsWith("PT_BLACK_") && it.error == null }
                val whiteResolved = dualResults.filter { it.id.startsWith("PT_WHITE_") && it.error == null }

                if (blackResolved.isEmpty() && whiteResolved.isEmpty()) {
                    failed.incrementAndGet()
                    val firstError = dualResults.firstOrNull { it.error != null }?.error ?: "未知错误"
                    saveErrorResult(taskId, file, "幻影坦克黑白识别失败: $firstError")
                    continue
                }

                val p = (phantom.confidence * 100).toInt().coerceIn(0, 100)

                fun mergeTags(list: List<ClassificationResult>): String {
                    return list.flatMap { it.tags }
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .take(8)
                        .joinToString("、")
                }
                fun mergeDesc(list: List<ClassificationResult>): String {
                    return list.mapNotNull { it.description?.trim()?.takeIf { d -> d.isNotEmpty() } }
                        .distinct()
                        .take(2)
                        .joinToString("；")
                }

                val blackMergedTags = mergeTags(blackResolved)
                val whiteMergedTags = mergeTags(whiteResolved)
                val blackTagText = if (blackMergedTags.isBlank()) {
                    "幻影坦克"
                } else {
                    "$blackMergedTags、幻影坦克"
                }
                val whiteTagText = if (whiteMergedTags.isBlank()) {
                    "幻影坦克"
                } else {
                    "$whiteMergedTags、幻影坦克"
                }
                val isDecisionOnly = com.example.albumassistant.data.model.ApiProfile.isLightweightNoDescriptionProvider(
                    com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
                        config.provider,
                        config.modelName,
                        config.modelBaseUrl
                    )
                )
                val blackDescText = mergeDesc(blackResolved).ifBlank {
                    if (isDecisionOnly) "" else "未提取到黑底描述"
                }
                val whiteDescText = mergeDesc(whiteResolved).ifBlank {
                    if (isDecisionOnly) "" else "未提取到白底描述"
                }

                val blackBase = blackResolved.firstOrNull()
                val whiteBase = whiteResolved.firstOrNull()

                // 仅在“单值决策”场景（整理目录/重命名）使用来源偏好；
                // 打标签阶段仍保留黑白双套分类语义（通过 PT* 元标签保存）。
                val preferredSingleBase = when (config.renamePhantomTagSource.lowercase()) {
                    "black" -> blackBase ?: whiteBase
                    else -> whiteBase ?: blackBase
                }

                val blackCategoryText = blackBase?.category?.takeIf { it.isNotBlank() } ?: "未提取"
                val whiteCategoryText = whiteBase?.category?.takeIf { it.isNotBlank() } ?: "未提取"
                val blackSubcategoryText = truncateSubcategory(blackBase?.category, blackBase?.subcategory, config.subcategoryDepth)
                    ?.takeIf { it.isNotBlank() } ?: "未提取"
                val whiteSubcategoryText = truncateSubcategory(whiteBase?.category, whiteBase?.subcategory, config.subcategoryDepth)
                    ?.takeIf { it.isNotBlank() } ?: "未提取"

                val blackNsfw = blackResolved.mapNotNull { it.nsfw }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                val whiteNsfw = whiteResolved.mapNotNull { it.nsfw }.takeIf { it.isNotEmpty() }?.average()?.toFloat()

                val resultFinal = ClassificationResult(
                    id = pid,
                    category = preferredSingleBase?.category,
                    subcategory = truncateSubcategory(preferredSingleBase?.category, preferredSingleBase?.subcategory, config.subcategoryDepth),
                    tags = listOf(
                        "幻影坦克",
                        "PT模式:${phantom.mode}",
                        "PT置信度:${p}%",
                        "PT采样帧:${phantom.sampledFrames}",
                        "PT黑底分类:$blackCategoryText",
                        "PT白底分类:$whiteCategoryText",
                        "PT黑底子分类:$blackSubcategoryText",
                        "PT白底子分类:$whiteSubcategoryText",
                        "PT黑底标签:$blackTagText",
                        "PT白底标签:$whiteTagText",
                        "PT黑底描述:$blackDescText",
                        "PT白底描述:$whiteDescText",
                        "PT黑底NSFW:${blackNsfw?.let { String.format(java.util.Locale.US, "%.4f", it) } ?: ""}",
                        "PT白底NSFW:${whiteNsfw?.let { String.format(java.util.Locale.US, "%.4f", it) } ?: ""}"
                    ),
                    description = null,
                    confidence = preferredSingleBase?.confidence ?: 0f,
                    nsfw = preferredSingleBase?.nsfw,
                    error = null
                )

                successful.incrementAndGet()
                if (config.outputAlbums) {
                    val organization = organizeFile(file, resultFinal, config)
                        val organizedPath = organization.getOrNull()
                    if (organizedPath != null) {
                        if (config.moveMode == "copy") {
                            saveSuccessResult(taskId, file, resultFinal, depth = config.subcategoryDepth, organized = true)
                            val destFile = file.copy(path = organizedPath, thumbUrl = null, rawUrl = null)
                            val destResult = resultFinal.copy(id = UUID.randomUUID().toString())
                            saveSuccessResult(taskId, destFile, destResult, depth = config.subcategoryDepth, organized = true)
                        } else {
                            val movedFile = file.copy(path = organizedPath, thumbUrl = null, rawUrl = null)
                            saveSuccessResult(taskId, movedFile, resultFinal, depth = config.subcategoryDepth, organized = true)
                                if (file.path != organizedPath) {
                                    resultDao.deleteByPaths(listOf(file.path))
                                    syncFavoriteImagePathOnRename(file.path, organizedPath)
                                }
                        }
                    } else {
                        saveSuccessResult(taskId, file, resultFinal, depth = config.subcategoryDepth, organized = false)
                            recordOrganizationError(file.path, organization.exceptionOrNull())
                            failed.incrementAndGet()
                            successful.decrementAndGet()
                    }
                } else {
                    // 幻影坦克分支在不整理目录时，也要支持仅重命名
                    if (config.enableRenameByRules) {
                        val renamedPath = renameFileOnly(file, resultFinal, config)
                        if (renamedPath != null && renamedPath != file.path) {
                            val renamedFile = file.copy(path = renamedPath)
                            syncFavoriteImagePathOnRename(file.path, renamedPath)
                            saveSuccessResult(taskId, renamedFile, resultFinal, depth = config.subcategoryDepth, organized = false)
                        } else {
                            saveSuccessResult(taskId, file, resultFinal, depth = config.subcategoryDepth, organized = false)
                        }
                    } else {
                        saveSuccessResult(taskId, file, resultFinal, depth = config.subcategoryDepth, organized = false)
                    }
                }
            }
        }
    }
    
    /**
     * 保存成功结果
     */
    private suspend fun renameFileOnly(
        file: FileToProcess,
        result: ClassificationResult,
        config: ClassificationConfig
    ): String? {
        return try {
            val desiredName = buildRenameByRules(file, result, config)
            if (desiredName.isBlank() || desiredName == file.name) return file.path

            if (file.isLocal) {
                val dir = file.path.substringBeforeLast('/', "")
                val targetName = resolveUniqueTargetName(
                    desiredName = desiredName,
                    finalRootDir = dir,
                    categoryPath = "",
                    isLocal = true,
                    config = config
                )
                val targetPath = listOf(dir, targetName).filter { it.isNotBlank() }.joinToString("/")
                val ok = localFileService.moveFile(file.path, targetPath)
                if (ok) {
                    localFileService.scanFile(targetPath)
                    targetPath
                } else {
                    null
                }
            } else {
                // AList 当前未接入 rename API，先保留原路径
                file.path
            }
        } catch (e: Exception) {
            Log.e(TAG, "仅重命名失败: ${file.path}", e)
            null
        }
    }

    private suspend fun syncFavoriteImagePathOnRename(oldPath: String, newPath: String) {
        if (oldPath == newPath) return
        runCatching {
            val config = dataStoreManager.loadConfig()
            val normOld = oldPath.removePrefix("local://")
            val normNew = newPath.removePrefix("local://")
            var changed = false
            val updatedFavs = config.favoriteImages.map { fav ->
                val clean = fav.removePrefix("local://")
                if (clean == normOld) {
                    changed = true
                    if (fav.startsWith("local://")) "local://$normNew" else normNew
                } else fav
            }.toSet()
            if (changed) {
                dataStoreManager.saveConfig(config.copy(favoriteImages = updatedFavs))
            }
        }.onFailure { e ->
            Log.w(TAG, "同步收藏路径失败: $oldPath -> $newPath", e)
        }
    }

    private suspend fun saveSuccessResult(
        taskId: String?,
        file: FileToProcess,
        result: ClassificationResult,
        depth: Int,
        organized: Boolean = false
    ) {
        // Check for existing record by path to enforce uniqueness
        val existing = resultDao.getResultByPath(file.path)
        
        val id = existing?.id ?: UUID.randomUUID().toString()
        val createdTime = existing?.processedAt ?: System.currentTimeMillis().toString()
        
        val hierarchy = com.example.albumassistant.domain.model.normalizeHierarchy(result.category, result.subcategory, depth)
        val normalizedTags = result.tags.map { tag ->
            val prefix = listOf("PT黑底子分类:", "PT白底子分类:").firstOrNull { tag.startsWith(it) }
            if (prefix == null) tag else prefix + com.example.albumassistant.domain.model.normalizeSubcategory(tag.removePrefix(prefix), depth).orEmpty()
        }
        val entity = ImageResultEntity(
            id = id,
            taskId = taskId, // TODO: Decide if we update taskId. For now, yes, to show in current task.
            imagePath = file.path,
            thumbUrl = file.thumbUrl,
            rawUrl = file.rawUrl,
            status = "completed",
            processedAt = System.currentTimeMillis().toString(), // Update processed time
            category = hierarchy.category,
            subcategory = hierarchy.subcategory,
            tagsJson = if (result.tags.isNotEmpty()) gson.toJson(normalizedTags) else null,
            description = result.description,
            confidence = result.confidence,
            nsfw = result.nsfw,
            size = file.size,
            md5 = file.md5,
            organized = organized
        )
        resultDao.insert(entity) // Insert with REPLACE strategy handles both update and new
        fileRepository.notifyMediaUpdated(file.path)
        val existingVaultEntry = if (!file.path.startsWith("alist://")) {
            runCatching { privacyVaultService.findEntryByVaultPath(file.path) }.getOrNull()
        } else null
        if (existingVaultEntry != null) {
            runCatching {
                privacyVaultService.updateEntryMetadata(
                    entryId = existingVaultEntry.id,
                    category = hierarchy.category,
                    subcategory = hierarchy.subcategory.orEmpty(),
                    tags = normalizedTags,
                    nsfw = result.nsfw ?: existingVaultEntry.nsfwScore,
                    description = result.description.orEmpty()
                )
            }
        } else if (!file.path.startsWith("alist://")) {
            // 若隐私空间自动隔离已开启且满足敏感阈值或幻影坦克策略，自动移入私有目录
            val score = result.nsfw ?: 0f
            val quarantined = runCatching {
                privacyVaultService.maybeAutoQuarantineAfterClassification(file.path, score, normalizedTags)
            }.getOrDefault(false)
            if (quarantined) {
                fileRepository.notifyBatchChanged()
            }
        }
    }
    
    /**
     * 保存错误结果
     */
    private suspend fun saveErrorResult(
        taskId: String,
        file: FileToProcess,
        error: String
    ) {
        // Check for existing record to preserve ID
        val existing = resultDao.getResultByPath(file.path)
        val id = existing?.id ?: UUID.randomUUID().toString()
        
        val entity = ImageResultEntity(
            id = id,
            taskId = taskId,
            imagePath = file.path,
            status = "error",
            processedAt = System.currentTimeMillis().toString(),
            description = error,
            size = file.size,
            md5 = file.md5,
            organized = false // Error result is never organized
        )
        resultDao.insert(entity)
    }
    
    /**
     * 更新任务状态
     */
    private suspend fun updateTaskStatus(
        taskId: String,
        status: TaskStatus,
        error: String? = null
    ) {
        val finished = status == TaskStatus.COMPLETED || status == TaskStatus.ERROR
        persistTaskTiming(taskId, finished = finished)
        val task = taskDao.getTaskById(taskId) ?: return
        taskDao.update(task.copy(
            status = status.name,
            error = error
        ))
        if (status == TaskStatus.COMPLETED) {
            fileRepository.notifyBatchChanged()
        }
    }
    
    /**
     * 检查是否停止
     */
    private fun checkStopped(taskId: String): Boolean {
        return stopFlags[taskId] == true
    }
    
    /**
     * 通知进度
     */
    private fun notifyProgress(
        taskId: String,
        status: TaskStatus,
        total: Int,
        processed: Int,
        successful: Int,
        failed: Int,
        percentage: Float,
        currentBatch: Int,
        totalBatches: Int,
        error: String? = null
    ) {
        progressCallbacks[taskId]?.invoke(TaskProgressInfo(
            taskId = taskId,
            status = status,
            total = total,
            processed = processed,
            successful = successful,
            failed = failed,
            percentage = percentage,
            currentBatch = currentBatch,
            totalBatches = totalBatches,
            error = error
        ))
        
        // 更新前台服务通知
        val progressText = when (status) {
            TaskStatus.SCANNING -> "正在扫描文件... ($total)"
            TaskStatus.RUNNING -> "处理中 $processed/$total (成功: $successful, 失败: $failed)"
            TaskStatus.COMPLETED -> "任务完成 (成功: $successful, 失败: $failed)"
            else -> "处理中..."
        }
        ClassificationService.updateProgress(context, progressText, processed, total)
    }
    /**
     * 构建分类路径 (根据子分类深度)
     * 输出根目录不计入层数：1 -> "动漫"，2 -> "动漫/原创"，3 -> "动漫/原创/少女"
     */
    private fun buildCategoryPath(result: ClassificationResult, subcategoryDepth: Int): String =
        com.example.albumassistant.domain.model.classificationDirectory(result.category, result.subcategory, subcategoryDepth)

    /**
     * 整理文件 (移动或复制)
     * @return 新的文件路径，或保留具体原因的失败结果
     */
    private suspend fun organizeFile(
        file: FileToProcess,
        result: ClassificationResult,
        config: ClassificationConfig
    ): Result<String> {

        try {
            // 确定根目录 (用于本地和AList)
            val finalRootDir = if (file.isLocal) {
                val srcDir = file.path.substringBeforeLast('/', "")
                if (config.albumsRoot.isEmpty()) {
                    srcDir
                } else if (config.albumsRoot.startsWith("/storage") || config.albumsRoot.startsWith("/data")) {
                    config.albumsRoot
                } else {
                    val cleanRelative = config.albumsRoot.trimStart('/')
                    if (srcDir.endsWith('/')) "$srcDir$cleanRelative" else "$srcDir/$cleanRelative"
                }
            } else {
                 // AList logic（逻辑路径 alist:// -> 原始路径 /...）
                 com.example.albumassistant.domain.model.remoteAlbumRoot(file.path, config.albumsRoot, config.outputBasePath)
            }

            // 构建分类文件夹路径 (支持子分类深度)
            val categoryPath = buildCategoryPath(result, config.subcategoryDepth)

            val desiredName = if (config.enableRenameByRules) buildRenameByRules(file, result, config) else file.name
            val targetName = if (file.isLocal) {
                resolveUniqueTargetName(
                    desiredName = desiredName,
                    finalRootDir = finalRootDir,
                    categoryPath = categoryPath,
                    isLocal = true,
                    config = config
                )
            } else file.name

            var success = false
            if (file.isLocal) {
                // 本地文件整理
                val destPath = listOf(finalRootDir, categoryPath, targetName)
                    .filter { it.isNotBlank() }
                    .joinToString("/").replace(Regex("/{2,}"), "/")
                success = if (config.moveMode == "move") {
                    val moved = localFileService.moveFile(file.path, destPath)
                    if (moved) {
                        syncFavoriteImagePathOnRename(file.path, destPath)
                    }
                    moved
                } else {
                    localFileService.copyFile(file.path, destPath)
                }
            } else {
                // AList 文件整理
                val srcRawPath = "/" + file.path.removePrefix("alist://").trimStart('/')
                val srcDir = srcRawPath.substringBeforeLast('/', "").ifEmpty { "/" }
                val dstDir = listOf(finalRootDir, categoryPath)
                    .filter { it.isNotBlank() }
                    .joinToString("/").replace(Regex("/{2,}"), "/")
                
                // 确保目标目录存在
                
                suspend fun runTransfer(tokenToUse: String): Boolean = if (config.moveMode == "move") {
                    alistService.moveFile(
                        serverUrl = config.alistUrl,
                        token = tokenToUse,
                        srcDir = srcDir,
                        dstDir = dstDir,
                        fileName = file.name
                    )
                } else {
                    alistService.copyFile(
                        serverUrl = config.alistUrl,
                        token = tokenToUse,
                        srcDir = srcDir,
                        dstDir = dstDir,
                        fileName = file.name
                    )
                }
                success = try {
                    runTransfer(currentAlistToken(config))
                } catch (e: Exception) {
                    if (AlistService.isAuthError(e.message)) {
                        val refreshed = refreshAlistTokenForTask(config)
                        if (!refreshed.isNullOrBlank()) {
                            runTransfer(refreshed)
                        } else {
                            throw e
                        }
                    } else {
                        throw e
                    }
                }
            }
            
            if (success) {
                val newPath = listOf(finalRootDir, categoryPath, targetName)
                    .filter { it.isNotBlank() }
                    .joinToString("/").replace(Regex("/{2,}"), "/")
                Log.d(TAG, "文件整理成功: ${file.name} -> $newPath")

                // Scan the file so it appears in Gallery immediately
                if (file.isLocal) {
                    localFileService.scanFile(newPath)
                    return Result.success(newPath)
                }

                // AList 返回逻辑路径，保证后续浏览/收藏/分类一致
                return Result.success("alist://${newPath.trimStart('/')}")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "整理文件失败: ${file.path}", e)
            return Result.failure(e)
        }
        return Result.failure(java.io.IOException("文件整理失败，请检查目标目录和权限"))
    }

    private suspend fun recordOrganizationError(path: String, error: Throwable?) {
        val entity = resultDao.getResultByPath(path) ?: return
        resultDao.update(entity.copy(status = "error", organized = false,
            description = entity.description.orEmpty().substringBefore("\n整理失败：") + "\n整理失败：" + (error?.message ?: "未知错误")))
    }

    private suspend fun resolveUniqueTargetName(
        desiredName: String,
        finalRootDir: String,
        categoryPath: String,
        isLocal: Boolean,
        config: ClassificationConfig
    ): String {
        val ext = desiredName.substringAfterLast('.', "")
        val stem = desiredName.substringBeforeLast('.', desiredName)
        var index = 0
        while (index < 2000) {
            val candidate = if (index == 0) desiredName else {
                val suffix = "_${index}"
                if (ext.isNotEmpty()) "$stem$suffix.$ext" else "$stem$suffix"
            }
            val fullPath = "${finalRootDir}/${categoryPath}/${candidate}"
            val exists = if (isLocal) {
                localFileService.fileExists(fullPath)
            } else {
                alistService.getFileInfo(config.alistUrl, currentAlistToken(config), fullPath).isSuccess
            }
            if (!exists) return candidate
            index++
        }
        return desiredName
    }

    private fun readImageBounds(path: String): Pair<Int?, Int?> {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            val w = options.outWidth
            val h = options.outHeight
            if (w > 0 && h > 0) w to h else null to null
        } catch (_: Exception) {
            null to null
        }
    }

    /**
     * 计算总批次数（GIF 单图单批次，非 GIF 按 batchSize 分批）
     */
    private fun computeTotalBatches(files: List<FileToProcess>, batchSize: Int): Int {
        if (files.isEmpty()) return 0
        val gifCount = files.count { it.name.substringAfterLast('.', "").equals("gif", ignoreCase = true) }
        val nonGifCount = files.size - gifCount
        val normalBatches = if (nonGifCount == 0) 0 else (nonGifCount + batchSize - 1) / batchSize
        return (gifCount + normalBatches).coerceAtLeast(1)
    }

    private fun buildRenameByRules(file: FileToProcess, result: ClassificationResult, config: ClassificationConfig): String {
        val ext = file.name.substringAfterLast('.', "")
        val stem = file.name.substringBeforeLast('.', file.name)

        fun sanitize(input: String): String {
            return input.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        val partMap = linkedMapOf<String, String>()
        if (config.renameIncludeCategory) {
            result.category?.takeIf { it.isNotBlank() }?.let { partMap["category"] = sanitize(it) }
        }
        if (config.renameIncludeSubcategory) {
            result.subcategory?.takeIf { it.isNotBlank() }?.let {
                val sub = it.split('/', ',', '>', '、')
                    .map { s -> s.trim() }
                    .filter { s -> s.isNotEmpty() }
                    .take(config.renameSubcategoryLevels.coerceIn(1, 5))
                    .joinToString("-")
                if (sub.isNotBlank()) partMap["subcategory"] = sanitize(sub)
            }
        }
        if (config.renameIncludeTags) {
            val maxTags = config.renameTagsMaxCount.coerceIn(1, 12)

            fun extractPtTags(prefix: String): List<String> {
                val raw = result.tags.firstOrNull { it.startsWith(prefix) }
                    ?.removePrefix(prefix)
                    ?.trim()
                    .orEmpty()
                return raw.split('、', ',', ';')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it != "幻影坦克" }
            }

            val whitePt = extractPtTags("PT白底标签:")
            val blackPt = extractPtTags("PT黑底标签:")
            val preferredPt = when (config.renamePhantomTagSource.lowercase()) {
                "black" -> if (blackPt.isNotEmpty()) blackPt else whitePt
                else -> if (whitePt.isNotEmpty()) whitePt else blackPt
            }

            val normalTags = result.tags
                .map { it.trim() }
                .filter {
                    it.isNotEmpty() &&
                        !it.startsWith("PT") &&
                        it != "幻影坦克"
                }

            val mergedTags = (preferredPt + normalTags)
                .map { sanitize(it) }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(maxTags)

            if (mergedTags.isNotEmpty()) partMap["tags"] = sanitize(mergedTags.joinToString("-"))
        }
        if (config.renameIncludeResolution) {
            if ((file.width ?: 0) > 0 && (file.height ?: 0) > 0) {
                partMap["resolution"] = "${file.width}x${file.height}"
            }
        }
        if (config.renameIncludeNsfw) {
            result.nsfw?.let {
                val score = (it * 100).toInt().coerceIn(0, 100)
                partMap["nsfw"] = "ns$score"
            }
        }
        if (config.renameIncludeTime) {
            partMap["time"] = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault()).format(java.util.Date())
        }

        val orderedKeys = (config.renameOrder + listOf("category", "subcategory", "tags", "resolution", "nsfw", "time")).distinct()
        val parts = orderedKeys.mapNotNull { key -> partMap[key] }.filter { it.isNotBlank() }
        val newStem = parts.joinToString("_").ifBlank { sanitize(stem) }
        return if (ext.isNotEmpty()) "$newStem.$ext" else newStem
    }

    /**
     * 截断子分类深度
     */
    private fun truncateSubcategory(category: String?, subcategory: String?, depth: Int): String? =
        com.example.albumassistant.domain.model.normalizeHierarchy(category, subcategory, depth).subcategory

    /**
     * 枚举手机本地及已知 AList 目录用于「跨目录批量打标」：
     * - 本地存储：通过 MediaStore 极速汇总全部含图目录，再合并数据库已有目录、收藏目录与常见相册子目录（覆盖 .nomedia 与未触发媒体扫描目录）；
     * - AList 网盘：汇总收藏目录与数据库已有 AList 目录。
     */
    suspend fun listPhotoFolderGroupsForTagging(
        favoriteFolders: Set<String> = emptySet()
    ): List<PhotoFolderGroup> = withContext(Dispatchers.IO) {
        val labeledPaths = resultDao.getProcessedPaths().toSet()
        val localFolderFiles = linkedMapOf<String, MutableSet<String>>()
        val alistFolderCounts = linkedMapOf<String, Int>()
        val imageExts = SupportedImageFormats.EXTENSIONS

        // 1. 极速查询 MediaStore 全部本地图片所在目录
        runCatching {
            val projection = arrayOf(android.provider.MediaStore.Images.Media.DATA)
            context.contentResolver.query(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndex(android.provider.MediaStore.Images.Media.DATA)
                if (dataCol >= 0) {
                    while (cursor.moveToNext()) {
                        val filePath = cursor.getString(dataCol) ?: continue
                        val parent = filePath.substringBeforeLast('/', "")
                        if (parent.isNotBlank()) {
                            localFolderFiles.getOrPut(parent) { linkedSetOf() }.add(filePath)
                        }
                    }
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "MediaStore 目录汇总失败，将回退文件系统扫描: ${e.message}")
        }

        // 2. 合并数据库已知目录与收藏目录（覆盖 .nomedia / 隐藏目录 / 未被 MediaStore 索引的目录）
        val extraLocalDirs = linkedSetOf<String>()
        labeledPaths.forEach { path ->
            if (path.startsWith("alist://")) {
                val raw = path.removePrefix("alist://").trimStart('/')
                val parent = raw.substringBeforeLast('/', "")
                val key = if (parent.isBlank() || parent == raw) "alist://" else "alist://$parent"
                alistFolderCounts[key] = (alistFolderCounts[key] ?: 0) + 1
            } else {
                val parent = path.substringBeforeLast('/', "")
                if (parent.isNotBlank()) extraLocalDirs.add(parent)
            }
        }
        favoriteFolders.forEach { fav ->
            val cleaned = when {
                fav.startsWith("local:") -> fav.removePrefix("local:")
                fav.startsWith("alist:") && !fav.startsWith("alist://") -> "alist://${fav.removePrefix("alist:").trimStart('/')}"
                else -> fav
            }
            if (cleaned.startsWith("alist://")) {
                alistFolderCounts.putIfAbsent(cleaned, 0)
            } else if (cleaned.isNotBlank()) {
                extraLocalDirs.add(cleaned)
            }
        }
        // 兜底：若 MediaStore 未索引（如模拟器直接 push 文件），顺带检查 Pictures / DCIM / Download 下两级目录
        val extRoot = android.os.Environment.getExternalStorageDirectory()
        listOf("Pictures", "DCIM", "Download").forEach { top ->
            val topDir = java.io.File(extRoot, top)
            if (topDir.isDirectory) {
                extraLocalDirs.add(topDir.absolutePath)
                topDir.listFiles()?.filter { it.isDirectory }?.forEach { sub ->
                    extraLocalDirs.add(sub.absolutePath)
                    sub.listFiles()?.filter { it.isDirectory }?.forEach { sub2 ->
                        extraLocalDirs.add(sub2.absolutePath)
                    }
                }
            }
        }

        extraLocalDirs.forEach { dirPath ->
            val dir = java.io.File(dirPath)
            if (!dir.isDirectory) return@forEach
            val existingSet = localFolderFiles.getOrPut(dirPath) { linkedSetOf() }
            dir.listFiles()?.forEach { child ->
                if (child.isFile) {
                    val ext = child.name.substringAfterLast('.', "").lowercase()
                    if (ext in imageExts) existingSet.add(child.absolutePath)
                }
            }
        }

        val localResult = localFolderFiles.entries
            .filter { (_, paths) -> paths.isNotEmpty() }
            .map { (folderPath, paths) ->
                val unlabeled = paths.count { it !in labeledPaths }
                val displayName = folderPath
                    .removePrefix("/storage/emulated/0/")
                    .removePrefix("/storage/emulated/0")
                    .trimStart('/')
                    .ifBlank { "内部存储" }
                PhotoFolderGroup(
                    folderPath = folderPath,
                    displayName = displayName,
                    isLocal = true,
                    totalCount = paths.size,
                    unlabeledCount = unlabeled
                )
            }
            .sortedWith(
                compareByDescending<PhotoFolderGroup> { it.unlabeledCount }
                    .thenByDescending { it.totalCount }
                    .thenBy { it.displayName }
            )

        val alistResult = alistFolderCounts.entries.map { (folderPath, knownLabeledCount) ->
            val rel = folderPath.removePrefix("alist://").trimStart('/')
            PhotoFolderGroup(
                folderPath = folderPath,
                displayName = if (rel.isBlank()) "AList 根目录" else "/$rel",
                isLocal = false,
                totalCount = knownLabeledCount,
                unlabeledCount = 0
            )
        }.sortedBy { it.displayName }

        localResult + alistResult
    }

    private val originBackupFile: java.io.File
        get() = java.io.File(context.filesDir, "tag_origin_backup.json")

    private val originBackupMutex = kotlinx.coroutines.sync.Mutex()

    private fun readOriginTagBackupSync(): MutableMap<String, List<String>> {
        val file = originBackupFile
        if (!file.exists()) return linkedMapOf()
        return runCatching {
            val type = object : com.google.gson.reflect.TypeToken<MutableMap<String, List<String>>>() {}.type
            gson.fromJson<MutableMap<String, List<String>>>(file.readText(), type) ?: linkedMapOf()
        }.getOrElse { linkedMapOf() }
    }

    private fun writeOriginTagBackupSync(map: Map<String, List<String>>) {
        runCatching {
            val tmp = java.io.File(context.filesDir, "tag_origin_backup.json.tmp")
            tmp.writeText(gson.toJson(map))
            if (!tmp.renameTo(originBackupFile)) {
                tmp.copyTo(originBackupFile, overwrite = true)
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "保存原标签备份失败: ${it.message}") }
    }

    /**
     * 以真实后台任务执行「全库历史标签语言转换」（支持切换中文 / 切换中英双语 / 无损还原原标签），
     * 在「任务列表」中完整展示所选模型、实时进度、耗时与逐条变更明细。
     */
    suspend fun startTagLanguageTransformTask(
        targetMode: String,
        llmProvider: String,
        llmBaseUrl: String,
        llmApiKey: String,
        llmModelName: String,
        modelDisplayLabel: String,
        filterNoiseTags: Boolean,
        rules: OnnxTagRulesConfig
    ): String {
        val taskId = UUID.randomUUID().toString()
        val startedAtMs = System.currentTimeMillis()
        taskStartTimesMs[taskId] = startedAtMs
        taskAccumulatedPausedMs[taskId] = 0L
        taskPauseStartedMs.remove(taskId)
        stopFlags[taskId] = false
        pauseFlags[taskId] = false

        val initialConfig = ClassificationConfig(
            provider = llmProvider,
            modelBaseUrl = llmBaseUrl,
            modelName = llmModelName,
            taskMode = "tag_translate",
            tagTransformMode = targetMode,
            tagTransformStats = "准备扫描全库标签...",
            tagTransformLogs = emptyList()
        )
        taskDao.insert(
            TaskEntity(
                id = taskId,
                status = TaskStatus.RUNNING.name,
                startTime = startedAtMs.toString(),
                configJson = gson.toJson(initialConfig)
            )
        )
        ClassificationService.startService(context)

        val job = serviceScope.launch {
            try {
                val entities = resultDao.getAllCompletedLabeledResults()
                val totalCount = entities.size
                taskDao.updateProgress(
                    taskId = taskId,
                    status = TaskStatus.RUNNING.name,
                    processed = 0,
                    successful = 0,
                    failed = 0,
                    percentage = 0f,
                    currentBatch = 1,
                    totalBatches = 1,
                    error = null
                )
                taskDao.getTaskById(taskId)?.let { t ->
                    taskDao.update(t.copy(total = totalCount))
                }
                notifyProgress(taskId, TaskStatus.RUNNING, totalCount, 0, 0, 0, 0f, 1, 1)

                if (entities.isEmpty()) {
                    val emptyCfg = initialConfig.copy(
                        tagTransformStats = "库内暂无已打标图片",
                        tagTransformLogs = listOf("未发现可转换的图片记录"),
                        taskFinishedAtMs = System.currentTimeMillis(),
                        taskElapsedMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
                    )
                    taskDao.updateConfigJson(taskId, gson.toJson(emptyCfg))
                    updateTaskStatus(taskId, TaskStatus.COMPLETED)
                    return@launch
                }

                val listType = object : com.google.gson.reflect.TypeToken<List<String>>() {}.type
                val parsedRows = entities.map { entity ->
                    val tags: List<String> = entity.tagsJson?.let { json ->
                        runCatching { gson.fromJson<List<String>>(json, listType) }.getOrNull()
                    }.orEmpty()
                    entity to tags
                }

                // 自动为尚未备份过原标签的图片写入无损快照（保证随时可无损切回英文或双语）
                val originBackup = originBackupMutex.withLock {
                    val map = readOriginTagBackupSync()
                    var backupDirty = false
                    for ((entity, tags) in parsedRows) {
                        if (!map.containsKey(entity.id) && tags.isNotEmpty()) {
                            map[entity.id] = tags
                            backupDirty = true
                        }
                    }
                    if (backupDirty) writeOriginTagBackupSync(map)
                    map.toMap()
                }

                // 准备正反向译名表（内置 240+ 词典 + 历史缓存 customAliases）
                val enToZhMap = linkedMapOf<String, String>()
                OnnxTagLocalization.BUILTIN_ZH_TAG_MAP.forEach { (k, v) ->
                    enToZhMap[OnnxTagLocalization.normalizeKey(k)] = v
                }
                rules.customAliases.forEach { (k, v) ->
                    val nk = OnnxTagLocalization.normalizeKey(k)
                    if (nk.isNotBlank() && v.isNotBlank()) enToZhMap[nk] = v.trim()
                }
                val reverseZhToEnMap = linkedMapOf<String, String>()
                enToZhMap.forEach { (en, zh) ->
                    if (zh.isNotBlank() && !reverseZhToEnMap.containsKey(zh)) {
                        reverseZhToEnMap[zh] = en
                    }
                }
                val noiseKeys = OnnxTagLocalization.NOISE_DANBOORU_TAGS

                val protectedAcronyms = setOf(
                    "gif", "nsfw", "sfw", "cg", "pv", "ai", "3d", "2d", "cos", "cosplay",
                    "hdr", "ui", "ppt", "pdf", "bmp", "png", "jpg", "jpeg", "webp", "avif",
                    "r18", "4k", "8k", "live2d", "vtuber", "pixiv"
                )
                val asciiLetterRegex = Regex("[A-Za-z]")
                val cjkRegex = Regex("[\\u4e00-\\u9fff]")
                fun isTranslatableEn(tag: String): Boolean {
                    val trimmed = tag.trim()
                    if (trimmed.isEmpty()) return false
                    if (com.example.albumassistant.domain.model.isInternalPtMetaTag(trimmed)) return false
                    if (cjkRegex.containsMatchIn(trimmed)) return false
                    if (!asciiLetterRegex.containsMatchIn(trimmed)) return false
                    if (trimmed.lowercase() in protectedAcronyms) return false
                    return true
                }

                val learnedAliases = linkedMapOf<String, String>()
                var llmError: String? = null

                // 当目标为「转中文」或「转双语」且用户选择了云端大模型时，对词典未覆盖的英文标签分批调用所选大模型
                if (targetMode != TAG_TRANSFORM_RESTORE_ORIGIN && llmApiKey.isNotBlank() &&
                    com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(
                        com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
                            llmProvider, llmModelName, llmBaseUrl
                        )
                    )
                ) {
                    val missingEnTags = linkedSetOf<String>()
                    for ((entity, currentTags) in parsedRows) {
                        val base = originBackup[entity.id]?.takeIf { it.isNotEmpty() } ?: currentTags
                        for (t in base) {
                            if (!isTranslatableEn(t)) continue
                            val nk = OnnxTagLocalization.normalizeKey(t)
                            if (filterNoiseTags && nk in noiseKeys) continue
                            if (enToZhMap.containsKey(nk)) continue
                            val canon = TaxonomyNormalizer.canonicalizeSegment(t.replace('_', ' '))
                            if (cjkRegex.containsMatchIn(canon)) {
                                enToZhMap[nk] = canon
                            } else {
                                missingEnTags.add(t.trim())
                            }
                        }
                    }

                    if (missingEnTags.isNotEmpty()) {
                        val batches = missingEnTags.take(450).chunked(45)
                        for ((idx, batch) in batches.withIndex()) {
                            if (checkStopped(taskId)) break
                            val midProgress = ((idx.toFloat() / batches.size.coerceAtLeast(1)) * 0.45f)
                            taskDao.updateProgress(
                                taskId = taskId,
                                status = TaskStatus.RUNNING.name,
                                processed = (totalCount * midProgress).toInt(),
                                successful = 0,
                                failed = 0,
                                percentage = midProgress,
                                currentBatch = idx + 1,
                                totalBatches = batches.size,
                                error = null
                            )
                            val res = aiService.translateTagsToChineseWithLlm(
                                provider = llmProvider,
                                baseUrl = llmBaseUrl,
                                apiKey = llmApiKey,
                                modelName = llmModelName,
                                rawEnglishTags = batch
                            )
                            if (res.isSuccess) {
                                res.getOrNull().orEmpty().forEach { (orig, zh) ->
                                    val nk = OnnxTagLocalization.normalizeKey(orig)
                                    val cleanZh = zh.trim()
                                    enToZhMap[nk] = cleanZh
                                    if (cleanZh.isNotBlank() && !cleanZh.equals(orig.trim(), ignoreCase = true)) {
                                        learnedAliases[nk] = cleanZh
                                    }
                                }
                            } else {
                                llmError = res.exceptionOrNull()?.message
                                break
                            }
                        }
                    }
                } else if (targetMode != TAG_TRANSFORM_RESTORE_ORIGIN) {
                    // 本地词典模式：也补查 TaxonomyNormalizer 内置作品/角色双语表
                    for ((entity, currentTags) in parsedRows) {
                        val base = originBackup[entity.id]?.takeIf { it.isNotEmpty() } ?: currentTags
                        for (t in base) {
                            if (!isTranslatableEn(t)) continue
                            val nk = OnnxTagLocalization.normalizeKey(t)
                            if (enToZhMap.containsKey(nk)) continue
                            val canon = TaxonomyNormalizer.canonicalizeSegment(t.replace('_', ' '))
                            if (cjkRegex.containsMatchIn(canon)) {
                                enToZhMap[nk] = canon
                            }
                        }
                    }
                }

                // 持久化大模型新学到的译名到 DataStore，供后续本地 ONNX 直接离线复用
                if (learnedAliases.isNotEmpty()) {
                    runCatching {
                        val stored = dataStoreManager.loadConfig()
                        val merged = stored.onnxTagRules.customAliases + learnedAliases
                        dataStoreManager.saveConfig(
                            stored.copy(onnxTagRules = stored.onnxTagRules.copy(customAliases = merged))
                        )
                    }
                }

                var updatedImages = 0
                var translatedTagCount = 0
                var cleanedNoiseCount = 0
                val changeLogs = linkedSetOf<String>()

                parsedRows.forEachIndexed { idx, (entity, currentTags) ->
                    if (checkStopped(taskId)) return@forEachIndexed
                    val outcome = transformTagsForLanguageMode(
                        currentTags = currentTags,
                        originBackupTags = originBackup[entity.id],
                        targetMode = targetMode,
                        enToZhMap = enToZhMap,
                        noiseKeys = noiseKeys,
                        filterNoiseTags = filterNoiseTags,
                        reverseZhToEnMap = reverseZhToEnMap
                    )
                    if (outcome.newTags != currentTags) {
                        resultDao.updateTagsJson(entity.id, gson.toJson(outcome.newTags))
                        updatedImages++
                        translatedTagCount += outcome.translatedCount
                        cleanedNoiseCount += outcome.cleanedNoiseCount
                        outcome.sampleChanges.forEach { sample ->
                            if (changeLogs.size < 40) changeLogs.add(sample)
                        }
                    }
                    if ((idx + 1) % 25 == 0 || idx == parsedRows.lastIndex) {
                        val pct = if (totalCount > 0) (idx + 1).toFloat() / totalCount else 1f
                        taskDao.updateProgress(
                            taskId = taskId,
                            status = TaskStatus.RUNNING.name,
                            processed = idx + 1,
                            successful = updatedImages,
                            failed = 0,
                            percentage = pct,
                            currentBatch = 1,
                            totalBatches = 1,
                            error = null
                        )
                        notifyProgress(taskId, TaskStatus.RUNNING, totalCount, idx + 1, updatedImages, 0, pct, 1, 1)
                    }
                }

                val elapsedMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
                val statsSummary = when (targetMode) {
                    TAG_TRANSFORM_RESTORE_ORIGIN ->
                        "扫描 $totalCount 张 · 还原 $updatedImages 张原始标签"
                    TAG_TRANSFORM_BILINGUAL ->
                        "扫描 $totalCount 张 · 更新 $updatedImages 张 · 双语对照 $translatedTagCount 处" +
                            if (cleanedNoiseCount > 0) " · 清理 $cleanedNoiseCount 水标签" else ""
                    else ->
                        "扫描 $totalCount 张 · 更新 $updatedImages 张 · 中文化 $translatedTagCount 处" +
                            if (cleanedNoiseCount > 0) " · 清理 $cleanedNoiseCount 水标签" else "" +
                            if (learnedAliases.isNotEmpty()) " · 新增 ${learnedAliases.size} 条离线译名" else ""
                }
                val finalLogs = buildList {
                    add("使用模型：$modelDisplayLabel")
                    if (!llmError.isNullOrBlank()) add("云端翻译提示：$llmError（已保留离线词典结果）")
                    if (changeLogs.isEmpty()) {
                        add("所有图片标签已符合目标格式，无需修改")
                    } else {
                        addAll(changeLogs)
                    }
                }
                val finalConfig = initialConfig.copy(
                    tagTransformStats = statsSummary,
                    tagTransformLogs = finalLogs,
                    taskFinishedAtMs = System.currentTimeMillis(),
                    taskElapsedMs = elapsedMs
                )
                taskDao.updateConfigJson(taskId, gson.toJson(finalConfig))
                taskDao.updateProgress(
                    taskId = taskId,
                    status = TaskStatus.COMPLETED.name,
                    processed = totalCount,
                    successful = updatedImages,
                    failed = 0,
                    percentage = 1f,
                    currentBatch = 1,
                    totalBatches = 1,
                    error = llmError
                )
                updateTaskStatus(taskId, TaskStatus.COMPLETED, error = llmError)
            } catch (e: kotlinx.coroutines.CancellationException) {
                updateTaskStatus(taskId, TaskStatus.COMPLETED, "任务已停止")
            } catch (e: Exception) {
                Log.e(TAG, "全库标签语言转换任务异常", e)
                updateTaskStatus(taskId, TaskStatus.ERROR, e.message ?: "标签转换失败")
            } finally {
                taskJobs.remove(taskId)
                stopFlags.remove(taskId)
                pauseFlags.remove(taskId)
                progressCallbacks.remove(taskId)
                taskStartTimesMs.remove(taskId)
                taskPauseStartedMs.remove(taskId)
                taskAccumulatedPausedMs.remove(taskId)
                if (taskJobs.isEmpty()) {
                    ClassificationService.stopService(context)
                }
            }
        }
        taskJobs[taskId] = job
        return taskId
    }

    /**
     * 汇总全库已打标图片按所在文件夹分组（用于跨目录统一整理：将 A 文件夹、B 文件夹与细分目录一并整理到统一目标目录树）
     */
    suspend fun listLabeledFolderGroups(): List<LabeledFolderGroup> = withContext(Dispatchers.IO) {
        val labeled = resultDao.getAllCompletedLabeledResults()
        if (labeled.isEmpty()) return@withContext emptyList()

        val grouped = linkedMapOf<String, MutableList<ImageResultEntity>>()
        labeled.forEach { entity ->
            val path = entity.imagePath
            val isLocal = !path.startsWith("alist://")
            if (isLocal && !java.io.File(path).exists()) return@forEach
            val folderKey = if (isLocal) {
                path.substringBeforeLast('/', "").ifBlank { "/" }
            } else {
                val raw = path.removePrefix("alist://").trimStart('/')
                val parent = raw.substringBeforeLast('/', "")
                if (parent.isBlank() || parent == raw) "alist://" else "alist://$parent"
            }
            grouped.getOrPut(folderKey) { mutableListOf() }.add(entity)
        }

        grouped.entries.map { (folderPath, items) ->
            val isLocal = !folderPath.startsWith("alist://")
            val displayName = if (isLocal) {
                folderPath
                    .removePrefix("/storage/emulated/0/")
                    .removePrefix("/storage/emulated/0")
                    .trimStart('/')
                    .ifBlank { "内部存储" }
            } else {
                val rel = folderPath.removePrefix("alist://").trimStart('/')
                if (rel.isBlank()) "AList 根目录" else "/$rel"
            }
            val uniqueItems = items.distinctBy { it.imagePath }
            LabeledFolderGroup(
                folderPath = folderPath,
                displayName = displayName,
                isLocal = isLocal,
                totalCount = uniqueItems.size,
                unorganizedCount = uniqueItems.count { !it.organized },
                imagePaths = uniqueItems.map { it.imagePath }
            )
        }.sortedWith(
            compareByDescending<LabeledFolderGroup> { it.unorganizedCount }
                .thenByDescending { it.totalCount }
                .thenBy { it.displayName }
        )
    }

    /**
     * 一键中文化全库英文 / ONNX 历史标签：
     * 1) 先应用内置 240+ 词典、已缓存译名与 Danbooru 水标签清理（如 no humans / highres 等，0 费用）；
     * 2) 若配置了生成式大模型 API Key，再把剩余英文标签按每批 45 个交由大模型翻译并润色为自然中文；
     * 3) 原地更新 Room 数据库 tagsJson，并返回新学到的译名表供自动持久化到 customAliases（后续离线 ONNX 直接 0 费用复用）。
     */
    suspend fun translateDatabaseEnglishTags(
        llmProvider: String,
        llmBaseUrl: String,
        llmApiKey: String,
        llmModelName: String,
        rules: OnnxTagRulesConfig
    ): DatabaseTagTranslationSummary = withContext(Dispatchers.IO) {
        val entities = resultDao.getAllCompletedLabeledResults()
        if (entities.isEmpty()) {
            return@withContext DatabaseTagTranslationSummary(
                scannedImages = 0,
                updatedImages = 0,
                translatedTagCount = 0,
                cleanedNoiseTagCount = 0,
                usedLlm = false
            )
        }

        val protectedAcronyms = setOf(
            "gif", "nsfw", "sfw", "cg", "pv", "ai", "3d", "2d", "cos", "cosplay",
            "hdr", "ui", "ppt", "pdf", "bmp", "png", "jpg", "jpeg", "webp", "avif",
            "r18", "4k", "8k", "live2d", "vtuber", "pixiv"
        )
        val asciiLetterRegex = Regex("[A-Za-z]")
        val cjkRegex = Regex("[\\u4e00-\\u9fff]")

        fun isTranslatableEnglishTag(tag: String): Boolean {
            val trimmed = tag.trim()
            if (trimmed.isEmpty()) return false
            if (com.example.albumassistant.domain.model.isInternalPtMetaTag(trimmed)) return false
            if (cjkRegex.containsMatchIn(trimmed)) return false
            if (!asciiLetterRegex.containsMatchIn(trimmed)) return false
            if (trimmed.lowercase() in protectedAcronyms) return false
            return true
        }

        val listType = object : com.google.gson.reflect.TypeToken<List<String>>() {}.type
        val parsedRows = entities.map { entity ->
            val tags: List<String> = entity.tagsJson?.let { json ->
                runCatching { gson.fromJson<List<String>>(json, listType) }.getOrNull()
            }.orEmpty()
            entity to tags
        }

        // 先用离线词典与水标签规则预处理
        val zhRules = rules.copy(languageMode = OnnxTagRulesConfig.LANG_ZH, filterNoiseTags = true)
        val offlineResolved = linkedMapOf<String, String>() // normalized key -> zh (empty string = drop)
        val remainingForLlm = linkedSetOf<String>() // original readable English tag

        for ((_, tags) in parsedRows) {
            for (rawTag in tags) {
                if (!isTranslatableEnglishTag(rawTag)) continue
                val key = OnnxTagLocalization.normalizeKey(rawTag)
                if (offlineResolved.containsKey(key)) continue
                if (OnnxTagLocalization.isNoiseTag(rawTag, zhRules)) {
                    offlineResolved[key] = ""
                } else {
                    val localized = OnnxTagLocalization.localizeTag(rawTag, zhRules).firstOrNull().orEmpty()
                    if (localized.isNotBlank() && cjkRegex.containsMatchIn(localized)) {
                        offlineResolved[key] = localized
                    } else {
                        remainingForLlm.add(rawTag.trim())
                    }
                }
            }
        }

        val learnedAliases = linkedMapOf<String, String>()
        var usedLlm = false
        var llmError: String? = null
        val canCallLlm = llmApiKey.isNotBlank() &&
            com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(
                com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
                    llmProvider, llmModelName, llmBaseUrl
                )
            )

        if (remainingForLlm.isNotEmpty() && canCallLlm) {
            usedLlm = true
            val batches = remainingForLlm.take(360).chunked(45)
            for (batch in batches) {
                val res = aiService.translateTagsToChineseWithLlm(
                    provider = llmProvider,
                    baseUrl = llmBaseUrl,
                    apiKey = llmApiKey,
                    modelName = llmModelName,
                    rawEnglishTags = batch
                )
                if (res.isSuccess) {
                    val mapped = res.getOrNull().orEmpty()
                    mapped.forEach { (orig, zh) ->
                        val normKey = OnnxTagLocalization.normalizeKey(orig)
                        val cleanZh = zh.trim()
                        offlineResolved[normKey] = cleanZh
                        if (cleanZh.isNotBlank() && !cleanZh.equals(orig.trim(), ignoreCase = true)) {
                            learnedAliases[normKey] = cleanZh
                        }
                    }
                } else {
                    llmError = res.exceptionOrNull()?.message
                    break
                }
            }
        }

        var updatedImages = 0
        var translatedTagCount = 0
        var cleanedNoiseTagCount = 0
        val sampleMappings = linkedSetOf<String>()

        for ((entity, tags) in parsedRows) {
            if (tags.isEmpty()) continue
            var changed = false
            val newTags = mutableListOf<String>()
            for (rawTag in tags) {
                if (!isTranslatableEnglishTag(rawTag)) {
                    newTags.add(rawTag)
                    continue
                }
                val key = OnnxTagLocalization.normalizeKey(rawTag)
                if (!offlineResolved.containsKey(key)) {
                    newTags.add(rawTag)
                    continue
                }
                val mapped = offlineResolved[key].orEmpty()
                if (mapped.isEmpty()) {
                    changed = true
                    cleanedNoiseTagCount++
                    if (sampleMappings.size < 10) sampleMappings.add("清理: $rawTag")
                } else if (mapped != rawTag) {
                    changed = true
                    translatedTagCount++
                    newTags.add(mapped)
                    if (sampleMappings.size < 10) sampleMappings.add("$rawTag → $mapped")
                } else {
                    newTags.add(rawTag)
                }
            }
            val deduped = newTags.distinct()
            if (changed || deduped.size != tags.size) {
                resultDao.updateTagsJson(entity.id, gson.toJson(deduped))
                updatedImages++
            }
        }

        DatabaseTagTranslationSummary(
            scannedImages = entities.size,
            updatedImages = updatedImages,
            translatedTagCount = translatedTagCount,
            cleanedNoiseTagCount = cleanedNoiseTagCount,
            usedLlm = usedLlm,
            learnedAliases = learnedAliases,
            sampleMappings = sampleMappings.toList(),
            errorMessage = llmError
        )
    }

    /**
     * 启动图片格式批量转换任务并完整接入「任务」页（支持实时进度、暂停/继续/停止、已省空间与逐项转换明细日志）
     */
    suspend fun startFormatConvertTask(
        sourcePaths: List<String>,
        labelPath: String = "",
        targetFormat: TargetImageFormat,
        quality: Int = targetFormat.defaultQuality,
        lossless: Boolean = false,
        maxSide: Int = 0,
        replaceOriginal: Boolean = false,
        skipIfNotSmaller: Boolean = true
    ): String {
        val taskId = UUID.randomUUID().toString()
        val startedAtMs = System.currentTimeMillis()
        taskStartTimesMs[taskId] = startedAtMs
        taskAccumulatedPausedMs[taskId] = 0L
        taskPauseStartedMs.remove(taskId)
        stopFlags[taskId] = false
        pauseFlags[taskId] = false

        val cleanPaths = sourcePaths.distinct().filter { it.isNotBlank() && !it.startsWith("alist://") }
        val modeNote = buildString {
            append("目标 ${targetFormat.shortLabel}")
            if (targetFormat != TargetImageFormat.PNG && targetFormat != TargetImageFormat.GIF) append(" · 质量 $quality")
            if (maxSide > 0) append(" · 长边≤${maxSide}px")
            append(if (replaceOriginal) " · 替换原图" else " · 保留原图")
            if (skipIfNotSmaller) append(" · 未变小跳过")
        }
        val initialConfig = ClassificationConfig(
            provider = "local_transform",
            modelName = targetFormat.shortLabel,
            taskMode = TASK_MODE_FORMAT_CONVERT,
            paths = listOf(labelPath.ifBlank { "已选 ${cleanPaths.size} 张图片" }),
            tagTransformStats = "$modeNote · 准备中 (${cleanPaths.size} 张)...",
            tagTransformLogs = emptyList()
        )
        taskDao.insert(
            TaskEntity(
                id = taskId,
                status = TaskStatus.RUNNING.name,
                startTime = startedAtMs.toString(),
                total = cleanPaths.size,
                processed = 0,
                successful = 0,
                failed = 0,
                percentage = 0f,
                currentBatch = 1,
                totalBatches = 1,
                configJson = gson.toJson(initialConfig)
            )
        )
        ClassificationService.startService(context)

        val job = serviceScope.launch {
            val detailLogs = mutableListOf<String>()
            var lastDbWriteMs = 0L
            try {
                if (cleanPaths.isEmpty()) {
                    val emptyCfg = initialConfig.copy(
                        tagTransformStats = "未找到可转换的本地图片",
                        tagTransformLogs = listOf("所选目录或清单下没有支持的本地图片文件"),
                        taskFinishedAtMs = System.currentTimeMillis(),
                        taskElapsedMs = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
                    )
                    taskDao.updateConfigJson(taskId, gson.toJson(emptyCfg))
                    updateTaskStatus(taskId, TaskStatus.COMPLETED)
                    return@launch
                }

                val summary = imageTransformService.batchConvertPaths(
                    sourcePaths = cleanPaths,
                    labelPath = labelPath,
                    targetFormat = targetFormat,
                    quality = quality,
                    lossless = lossless,
                    maxSide = maxSide,
                    replaceOriginal = replaceOriginal,
                    skipIfNotSmaller = skipIfNotSmaller,
                    shouldPause = { pauseFlags[taskId] == true || thermalGuard.shouldPauseHeavyWork() },
                    shouldStop = { stopFlags[taskId] == true },
                    onItemDone = { done, total, converted, skipped, skippedNotSmaller, failed, totalBefore, totalAfter, logLine ->
                        if (!logLine.isNullOrBlank() && detailLogs.size < 60) {
                            detailLogs.add(logLine)
                        }
                        val now = System.currentTimeMillis()
                        val shouldPersist = done == total || done <= 3 || (now - lastDbWriteMs >= 450L)
                        if (shouldPersist) {
                            lastDbWriteMs = now
                            val pct = if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 1f
                            val savedBytes = (totalBefore - totalAfter).coerceAtLeast(0L)
                            val liveStats = buildString {
                                append("目标 ${targetFormat.shortLabel} · 已转换 $converted")
                                if (skipped > 0) append(" · 跳过 $skipped")
                                if (failed > 0) append(" · 失败 $failed")
                                if (savedBytes > 0L) append(" · 已省 ${ImageTransformService.formatBytesShort(savedBytes)}")
                            }
                            serviceScope.launch {
                                runCatching {
                                    taskDao.updateProgress(
                                        taskId = taskId,
                                        status = if (pauseFlags[taskId] == true) TaskStatus.PAUSED.name else TaskStatus.RUNNING.name,
                                        processed = done,
                                        successful = converted,
                                        failed = failed,
                                        percentage = pct,
                                        currentBatch = 1,
                                        totalBatches = 1,
                                        error = null
                                    )
                                    taskDao.updateConfigJson(
                                        taskId,
                                        gson.toJson(
                                            initialConfig.copy(
                                                tagTransformStats = liveStats,
                                                tagTransformLogs = detailLogs.toList()
                                            )
                                        )
                                    )
                                }
                            }
                            notifyProgress(
                                taskId = taskId,
                                status = if (pauseFlags[taskId] == true) TaskStatus.PAUSED else TaskStatus.RUNNING,
                                total = total,
                                processed = done,
                                successful = converted,
                                failed = failed,
                                percentage = pct,
                                currentBatch = 1,
                                totalBatches = 1
                            )
                        }
                    }
                )

                val finishedAtMs = System.currentTimeMillis()
                val elapsedMs = (finishedAtMs - startedAtMs - (taskAccumulatedPausedMs[taskId] ?: 0L)).coerceAtLeast(0L)
                val wasStopped = stopFlags[taskId] == true
                val beforeStr = ImageTransformService.formatBytesShort(summary.totalBeforeBytes)
                val afterStr = ImageTransformService.formatBytesShort(summary.totalAfterBytes)
                val savedStr = ImageTransformService.formatBytesShort(summary.savedBytes)
                val finalStats = buildString {
                    if (wasStopped) append("已手动停止 · ")
                    append("目标 ${targetFormat.shortLabel} · 成功 ${summary.convertedCount} 张")
                    if (summary.skippedNotSmallerCount > 0) append(" · 未变小跳过 ${summary.skippedNotSmallerCount} 张")
                    val otherSkip = (summary.skippedCount - summary.skippedNotSmallerCount).coerceAtLeast(0)
                    if (otherSkip > 0) append(" · 跳过 $otherSkip 张")
                    if (summary.failedCount > 0) append(" · 失败 ${summary.failedCount} 张")
                    if (summary.convertedCount > 0) {
                        append(" · $beforeStr → $afterStr")
                        if (summary.savedBytes > 0L) append("（净省 $savedStr）")
                    }
                }
                val totalHandled = (summary.convertedCount + summary.skippedCount + summary.failedCount)
                    .coerceAtMost(cleanPaths.size)
                val finalPct = if (cleanPaths.isNotEmpty()) {
                    (totalHandled.toFloat() / cleanPaths.size.toFloat()).coerceIn(0f, 1f)
                } else 1f
                val finalConfig = initialConfig.copy(
                    tagTransformStats = finalStats,
                    tagTransformLogs = detailLogs.toList(),
                    taskFinishedAtMs = finishedAtMs,
                    taskElapsedMs = elapsedMs
                )
                taskDao.updateConfigJson(taskId, gson.toJson(finalConfig))
                taskDao.updateProgress(
                    taskId = taskId,
                    status = TaskStatus.COMPLETED.name,
                    processed = totalHandled,
                    successful = summary.convertedCount,
                    failed = summary.failedCount,
                    percentage = if (wasStopped) finalPct else 1f,
                    currentBatch = 1,
                    totalBatches = 1,
                    error = if (summary.sampleErrors.isNotEmpty()) summary.sampleErrors.joinToString("\n") else null
                )
                notifyProgress(
                    taskId = taskId,
                    status = TaskStatus.COMPLETED,
                    total = cleanPaths.size,
                    processed = totalHandled,
                    successful = summary.convertedCount,
                    failed = summary.failedCount,
                    percentage = if (wasStopped) finalPct else 1f,
                    currentBatch = 1,
                    totalBatches = 1
                )
                fileRepository.notifyBatchChanged()
            } catch (e: Exception) {
                val finishedAtMs = System.currentTimeMillis()
                val elapsedMs = (finishedAtMs - startedAtMs).coerceAtLeast(0L)
                val errMsg = e.message ?: "格式转换任务失败"
                val errConfig = initialConfig.copy(
                    tagTransformStats = "转换中断：$errMsg",
                    tagTransformLogs = detailLogs.toList(),
                    taskFinishedAtMs = finishedAtMs,
                    taskElapsedMs = elapsedMs
                )
                runCatching {
                    taskDao.updateConfigJson(taskId, gson.toJson(errConfig))
                    updateTaskStatus(taskId, TaskStatus.ERROR, errMsg)
                }
            } finally {
                taskJobs.remove(taskId)
                stopFlags.remove(taskId)
                pauseFlags.remove(taskId)
                taskStartTimesMs.remove(taskId)
                taskAccumulatedPausedMs.remove(taskId)
                taskPauseStartedMs.remove(taskId)
                if (taskJobs.isEmpty()) {
                    ClassificationService.stopService(context)
                }
            }
        }
        taskJobs[taskId] = job
        return taskId
    }

    /**
     * 启动单图编辑/转格式或视频转动态图后台任务，实时显示在「任务」页（支持进度阶段、耗时计时、前台保活与主动停止）。
     */
    suspend fun startSingleMediaTransformTask(
        sourcePath: String,
        targetFormat: TargetImageFormat,
        quality: Int = targetFormat.defaultQuality,
        lossless: Boolean = false,
        edit: ImageEditSpec = ImageEditSpec(),
        replaceOriginal: Boolean = false,
        videoAnimOptions: AnimatedImageTranscoder.VideoToAnimatedOptions = AnimatedImageTranscoder.VideoToAnimatedOptions(),
        onFinished: ((Result<SingleTransformResult>) -> Unit)? = null
    ): String {
        val taskId = UUID.randomUUID().toString()
        val startedAtMs = System.currentTimeMillis()
        taskStartTimesMs[taskId] = startedAtMs
        taskAccumulatedPausedMs[taskId] = 0L
        taskPauseStartedMs.remove(taskId)
        stopFlags[taskId] = false
        pauseFlags[taskId] = false

        val srcFile = java.io.File(sourcePath)
        val srcName = srcFile.name.ifBlank { sourcePath.substringAfterLast('/') }
        val isVideo = SupportedImageFormats.isVideoName(srcName)
        val resolvedFmt = if (isVideo && targetFormat == TargetImageFormat.KEEP_ORIGINAL) {
            TargetImageFormat.JXL
        } else {
            TargetImageFormat.resolveForSource(targetFormat, srcFile.extension.lowercase())
        }
        val actionTitle = if (isVideo) "视频转动图 → 动态 ${resolvedFmt.shortLabel}" else "格式转换 → ${resolvedFmt.shortLabel}"
        val initialConfig = ClassificationConfig(
            provider = "local_transform",
            modelName = resolvedFmt.shortLabel,
            taskMode = TASK_MODE_FORMAT_CONVERT,
            paths = listOf(sourcePath),
            tagTransformStats = "$actionTitle · 准备中...",
            tagTransformLogs = listOf("开始处理：$srcName")
        )
        taskDao.insert(
            TaskEntity(
                id = taskId,
                status = TaskStatus.RUNNING.name,
                startTime = startedAtMs.toString(),
                total = 1,
                processed = 0,
                successful = 0,
                failed = 0,
                percentage = 0.08f,
                currentBatch = 1,
                totalBatches = 1,
                configJson = gson.toJson(initialConfig)
            )
        )
        ClassificationService.startService(context)

        val job = serviceScope.launch {
            var lastDbWriteMs = 0L
            try {
                val res = imageTransformService.transformSingleImage(
                    sourcePath = sourcePath,
                    targetFormat = targetFormat,
                    quality = quality,
                    lossless = lossless,
                    edit = edit,
                    replaceOriginal = replaceOriginal,
                    videoAnimOptions = videoAnimOptions,
                    isCancelled = { stopFlags[taskId] == true },
                    onStageProgress = { stage ->
                        val now = System.currentTimeMillis()
                        if (now - lastDbWriteMs >= 300L) {
                            lastDbWriteMs = now
                            ClassificationService.updateProgress(context, "$actionTitle · $stage", 0, 1)
                            serviceScope.launch {
                                runCatching {
                                    taskDao.updateConfigJson(
                                        taskId,
                                        gson.toJson(
                                            initialConfig.copy(
                                                tagTransformStats = "$actionTitle · $stage",
                                                tagTransformLogs = listOf("$srcName · $stage")
                                            )
                                        )
                                    )
                                }
                            }
                        }
                    }
                )
                val finishedAtMs = System.currentTimeMillis()
                val elapsedMs = (finishedAtMs - startedAtMs).coerceAtLeast(0L)
                res.onSuccess { r ->
                    val outName = java.io.File(r.outputPath).name
                    val beforeStr = ImageTransformService.formatBytesShort(r.beforeBytes)
                    val afterStr = ImageTransformService.formatBytesShort(r.afterBytes)
                    val savedBytes = (r.beforeBytes - r.afterBytes).coerceAtLeast(0L)
                    val statsText = buildString {
                        append("$actionTitle · $beforeStr → $afterStr")
                        if (savedBytes > 0L) append("（净省 ${ImageTransformService.formatBytesShort(savedBytes)}）")
                        if (r.width > 0 && r.height > 0) append(" · ${r.width}×${r.height}")
                        if (r.preservedAnimation) append(" · 动图")
                    }
                    val finalCfg = initialConfig.copy(
                        tagTransformStats = statsText,
                        tagTransformLogs = listOf("$srcName → $outName ($beforeStr → $afterStr)"),
                        taskFinishedAtMs = finishedAtMs,
                        taskElapsedMs = elapsedMs
                    )
                    taskDao.updateProgress(
                        taskId = taskId,
                        status = TaskStatus.COMPLETED.name,
                        processed = 1,
                        successful = 1,
                        failed = 0,
                        percentage = 1f,
                        currentBatch = 1,
                        totalBatches = 1,
                        error = null
                    )
                    taskDao.updateConfigJson(taskId, gson.toJson(finalCfg))
                }.onFailure { err ->
                    val isStopped = stopFlags[taskId] == true || err is java.util.concurrent.CancellationException
                    val msg = if (isStopped) "任务已手动停止" else (err.message ?: "转换失败")
                    val failCfg = initialConfig.copy(
                        tagTransformStats = "$actionTitle · ${if (isStopped) "已停止" else "失败"}",
                        tagTransformLogs = listOf("$srcName · $msg"),
                        taskFinishedAtMs = finishedAtMs,
                        taskElapsedMs = elapsedMs
                    )
                    taskDao.updateProgress(
                        taskId = taskId,
                        status = if (isStopped) TaskStatus.PAUSED.name else TaskStatus.ERROR.name,
                        processed = if (isStopped) 0 else 1,
                        successful = 0,
                        failed = if (isStopped) 0 else 1,
                        percentage = if (isStopped) 0f else 1f,
                        currentBatch = 1,
                        totalBatches = 1,
                        error = if (isStopped) null else msg
                    )
                    taskDao.updateConfigJson(taskId, gson.toJson(failCfg))
                }
                onFinished?.invoke(res)
            } finally {
                taskJobs.remove(taskId)
                stopFlags.remove(taskId)
                pauseFlags.remove(taskId)
                taskStartTimesMs.remove(taskId)
                taskAccumulatedPausedMs.remove(taskId)
                taskPauseStartedMs.remove(taskId)
                if (taskJobs.isEmpty()) {
                    ClassificationService.stopService(context)
                }
            }
        }
        taskJobs[taskId] = job
        return taskId
    }

    /**
     * 记录单张图片修图/格式转换任务历史（让单图转换也在「任务」页可查体积变化与去向）
     */
    suspend fun recordSingleImageTransformTask(
        sourcePath: String,
        result: SingleTransformResult
    ) {
        val nowMs = System.currentTimeMillis()
        val taskId = UUID.randomUUID().toString()
        val srcName = java.io.File(sourcePath).name
        val outName = java.io.File(result.outputPath).name
        val isVideo = SupportedImageFormats.isVideoName(srcName)
        val beforeStr = ImageTransformService.formatBytesShort(result.beforeBytes)
        val afterStr = ImageTransformService.formatBytesShort(result.afterBytes)
        val savedBytes = (result.beforeBytes - result.afterBytes).coerceAtLeast(0L)
        val statsText = buildString {
            append(if (isVideo) "视频转动图 → 动态 ${result.format.shortLabel}" else "单图转换 → ${result.format.shortLabel}")
            append(" · $beforeStr → $afterStr")
            if (savedBytes > 0L) append("（净省 ${ImageTransformService.formatBytesShort(savedBytes)}）")
            if (result.preservedAnimation) append(" · 动图")
        }
        val cfg = ClassificationConfig(
            provider = "local_transform",
            modelName = result.format.shortLabel,
            taskMode = TASK_MODE_FORMAT_CONVERT,
            paths = listOf(sourcePath),
            tagTransformStats = statsText,
            tagTransformLogs = listOf("$srcName → $outName ($beforeStr → $afterStr)"),
            taskFinishedAtMs = nowMs,
            taskElapsedMs = 0L
        )
        runCatching {
            taskDao.insert(
                TaskEntity(
                    id = taskId,
                    status = TaskStatus.COMPLETED.name,
                    startTime = nowMs.toString(),
                    total = 1,
                    processed = 1,
                    successful = 1,
                    failed = 0,
                    percentage = 1f,
                    currentBatch = 1,
                    totalBatches = 1,
                    configJson = gson.toJson(cfg)
                )
            )
        }
    }

}

/**
 * 待处理文件
 */
private data class FileToProcess(
    val path: String,
    val name: String,
    val size: Long,
    val isLocal: Boolean,
    val thumbUrl: String? = null,
    val rawUrl: String? = null, // 原图完整URL（AList模式）
    val md5: String? = null,
    val width: Int? = null,
    val height: Int? = null
)

