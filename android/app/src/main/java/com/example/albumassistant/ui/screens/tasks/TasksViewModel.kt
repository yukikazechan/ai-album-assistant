package com.example.albumassistant.ui.screens.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.albumassistant.data.repository.ConfigRepository
import com.example.albumassistant.data.repository.TaskRepository
import com.example.albumassistant.domain.model.TaskInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 任务页面状态
 */
data class TasksUiState(
    val tasks: List<TaskInfo> = emptyList(),
    val isLoading: Boolean = false,
    val isNormalizing: Boolean = false,
    val lastNormalizationSummary: com.example.albumassistant.data.service.TaxonomyNormalizationSummary? = null,
    val showNormalizationReport: Boolean = false,
    val showCrossFolderSheet: Boolean = false,
    val isLoadingFolderGroups: Boolean = false,
    val isLaunchingCrossFolder: Boolean = false,
    val labeledFolderGroups: List<com.example.albumassistant.data.service.LabeledFolderGroup> = emptyList(),
    val showCrossFolderTagSheet: Boolean = false,
    val isLoadingPhotoFolderGroups: Boolean = false,
    val isLaunchingCrossFolderTag: Boolean = false,
    val photoFolderGroups: List<com.example.albumassistant.data.service.PhotoFolderGroup> = emptyList(),
    val activeEngineSummary: String = "",
    val alistEnabled: Boolean = false,
    val skipProcessed: Boolean = true,
    val albumsRoot: String = "",
    val moveMode: String = "copy",
    val subcategoryDepth: Int = 1,
    val error: String? = null,
    val message: String? = null,
    val viewerBackground: String = "white"
)

/**
 * 任务页面 ViewModel
 */
@HiltViewModel
class TasksViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val configRepository: ConfigRepository,
    private val localCloudGuardService: com.example.albumassistant.data.service.LocalCloudGuardService,
    private val localOnnxClassifierService: com.example.albumassistant.data.service.LocalOnnxClassifierService,
    private val localMnnVlmService: com.example.albumassistant.data.service.LocalMnnVlmService,
    private val decisionStudioService: com.example.albumassistant.data.service.DecisionStudioService
) : ViewModel() {
    
    private val _uiState = MutableStateFlow(TasksUiState())
    val uiState: StateFlow<TasksUiState> = _uiState.asStateFlow()

    val cloudGuardConfig: StateFlow<com.example.albumassistant.data.service.LocalCloudGuardConfig> =
        localCloudGuardService.configFlow
    val cloudGuardScanProgress: StateFlow<com.example.albumassistant.data.service.CloudGuardScanProgress> =
        localCloudGuardService.scanProgressFlow
    val cloudGuardAuditLogs: StateFlow<List<com.example.albumassistant.data.service.GuardAuditLogEntry>> =
        localCloudGuardService.auditLogsFlow
    val cloudGuardSafeCacheCount: StateFlow<Int> = localCloudGuardService.safeCacheCountFlow
    val onnxDownloadProgress: StateFlow<com.example.albumassistant.data.service.OnnxDownloadProgress?> =
        localOnnxClassifierService.downloadProgressFlow
    private val _installedOnnxPackages = MutableStateFlow<List<com.example.albumassistant.data.service.OnnxModelPackage>>(emptyList())
    val installedOnnxPackages: StateFlow<List<com.example.albumassistant.data.service.OnnxModelPackage>> =
        _installedOnnxPackages.asStateFlow()
    private val _installedMnnPackages = MutableStateFlow<List<com.example.albumassistant.data.service.MnnVlmPackage>>(emptyList())
    val installedMnnPackages: StateFlow<List<com.example.albumassistant.data.service.MnnVlmPackage>> =
        _installedMnnPackages.asStateFlow()
    private val _cloudGuardExemptCount = MutableStateFlow(localCloudGuardService.getUserExemptCount())
    val cloudGuardExemptCount: StateFlow<Int> = _cloudGuardExemptCount.asStateFlow()
    private val _cloudGuardPreviewResult = MutableStateFlow<com.example.albumassistant.data.service.GuardPreviewScanResult?>(null)
    val cloudGuardPreviewResult: StateFlow<com.example.albumassistant.data.service.GuardPreviewScanResult?> =
        _cloudGuardPreviewResult.asStateFlow()
    private val _cloudGuardCommitSummary = MutableStateFlow<com.example.albumassistant.data.service.GuardCommitSummary?>(null)
    val cloudGuardCommitSummary: StateFlow<com.example.albumassistant.data.service.GuardCommitSummary?> =
        _cloudGuardCommitSummary.asStateFlow()
    private val _cloudGuardDiagnosticResult = MutableStateFlow<com.example.albumassistant.data.service.GuardDiagnosticResult?>(null)
    val cloudGuardDiagnosticResult: StateFlow<com.example.albumassistant.data.service.GuardDiagnosticResult?> =
        _cloudGuardDiagnosticResult.asStateFlow()
    private val _isDiagnosingCloudGuard = MutableStateFlow(false)
    val isDiagnosingCloudGuard: StateFlow<Boolean> = _isDiagnosingCloudGuard.asStateFlow()
    private var cloudGuardScanJob: kotlinx.coroutines.Job? = null

    val decisionStudioRunState: StateFlow<com.example.albumassistant.data.service.DecisionStudioRunState> =
        decisionStudioService.runState
    private val _decisionStudioLastResult = MutableStateFlow<com.example.albumassistant.data.service.DecisionStudioRunResult?>(null)
    val decisionStudioLastResult: StateFlow<com.example.albumassistant.data.service.DecisionStudioRunResult?> =
        _decisionStudioLastResult.asStateFlow()
    private val _activeDecisionModelLabel = MutableStateFlow<String?>(null)
    val activeDecisionModelLabel: StateFlow<String?> = _activeDecisionModelLabel.asStateFlow()
    private var decisionStudioJob: kotlinx.coroutines.Job? = null

    fun refreshGuardAndStudioMeta() {
        viewModelScope.launch {
            _installedOnnxPackages.value = runCatching { localOnnxClassifierService.listPackages() }.getOrDefault(emptyList())
            _installedMnnPackages.value = runCatching { localMnnVlmService.listPackages() }.getOrDefault(emptyList())
            _cloudGuardExemptCount.value = localCloudGuardService.getUserExemptCount()
            val ep = runCatching { decisionStudioService.resolveActiveDecisionEndpoint() }.getOrNull()
            _activeDecisionModelLabel.value = ep?.let {
                "${com.example.albumassistant.data.model.ApiProfile.shortBadgeFor(it.provider)} / ${it.modelName}"
            }
        }
    }

    fun updateCloudGuardConfig(
        transform: (com.example.albumassistant.data.service.LocalCloudGuardConfig) -> com.example.albumassistant.data.service.LocalCloudGuardConfig
    ) {
        localCloudGuardService.updateConfig(transform)
    }

    fun downloadCloudGuardPreset(presetId: String) {
        val preset = com.example.albumassistant.data.service.LocalOnnxClassifierService.BUILTIN_PRESETS
            .firstOrNull { it.id == presetId } ?: return
        localOnnxClassifierService.startPresetDownloadInBackground(preset = preset, useMirror = true)
    }

    fun pauseOnnxDownload() {
        localOnnxClassifierService.pauseActiveDownload()
    }

    fun runLocalCloudGuardPreview(scope: com.example.albumassistant.data.service.CloudGuardScanScope) {
        if (cloudGuardScanJob?.isActive == true) return
        cloudGuardScanJob = viewModelScope.launch {
            _cloudGuardCommitSummary.value = null
            runCatching {
                val cfg = configRepository.loadConfig()
                localCloudGuardService.previewLocalPhotosForReview(
                    scope = scope,
                    activeAppOnnxId = cfg.activeOnnxPackageId,
                    tagRules = cfg.onnxTagRules
                )
            }.onSuccess { res ->
                _cloudGuardPreviewResult.value = res
                _cloudGuardExemptCount.value = localCloudGuardService.getUserExemptCount()
                _uiState.update {
                    it.copy(
                        message = if (res.candidates.isEmpty()) {
                            "安检完成：共扫描 ${res.scannedCount} 张（跳过已过筛 ${res.skippedCachedSafeCount} 张），未发现需拦截图"
                        } else {
                            "安检预览就绪：检出 ${res.candidates.size} 张待审核照片，请勾选确认移入"
                        }
                    )
                }
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    _uiState.update { it.copy(error = "本地安检异常：${err.message}") }
                }
            }
        }
    }

    fun cancelLocalCloudGuardSort() {
        cloudGuardScanJob?.cancel()
        cloudGuardScanJob = null
    }

    fun commitLocalCloudGuardReview(
        toProtect: List<com.example.albumassistant.data.service.GuardCandidatePreview>,
        toExempt: List<com.example.albumassistant.data.service.GuardCandidatePreview>
    ) {
        viewModelScope.launch {
            runCatching {
                localCloudGuardService.commitReviewedCandidates(toProtect, toExempt)
            }.onSuccess { summary ->
                _cloudGuardCommitSummary.value = summary
                _cloudGuardPreviewResult.value = null
                _cloudGuardExemptCount.value = localCloudGuardService.getUserExemptCount()
                _uiState.update {
                    it.copy(message = "已移入隐私相册 ${summary.movedToVaultCount} 张，永久豁免误判 ${summary.markedExemptCount} 张")
                }
            }.onFailure { err ->
                _uiState.update { it.copy(error = "提交审核失败：${err.message}") }
            }
        }
    }

    fun diagnoseCloudGuardImageBytes(displayName: String, bytes: ByteArray) {
        if (_isDiagnosingCloudGuard.value) return
        viewModelScope.launch {
            _isDiagnosingCloudGuard.value = true
            try {
                val cfg = configRepository.loadConfig()
                _cloudGuardDiagnosticResult.value = localCloudGuardService.diagnoseImageBytes(
                    displayName = displayName,
                    bytes = bytes,
                    activeAppOnnxId = cfg.activeOnnxPackageId,
                    tagRules = cfg.onnxTagRules
                )
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "单图诊断失败：${e.message}") }
            } finally {
                _isDiagnosingCloudGuard.value = false
            }
        }
    }

    fun undoCloudGuardAuditEntry(auditId: String) {
        viewModelScope.launch {
            val ok = localCloudGuardService.undoSingleAuditEntry(auditId)
            _cloudGuardExemptCount.value = localCloudGuardService.getUserExemptCount()
            _uiState.update { it.copy(message = if (ok) "已撤回原相册并永久豁免" else "撤回失败") }
        }
    }

    fun undoCloudGuardAuditBatch(batchId: String) {
        viewModelScope.launch {
            val n = localCloudGuardService.undoAuditBatch(batchId)
            _cloudGuardExemptCount.value = localCloudGuardService.getUserExemptCount()
            _uiState.update { it.copy(message = if (n > 0) "已整批撤回 $n 张并永久豁免" else "无待撤回条目") }
        }
    }

    fun clearCloudGuardSafeCache() {
        localCloudGuardService.clearSafeCache()
        _uiState.update { it.copy(message = "已清空安全图缓存") }
    }

    fun clearCloudGuardExemptions() {
        localCloudGuardService.clearAllUserExemptions()
        _cloudGuardExemptCount.value = localCloudGuardService.getUserExemptCount()
        _uiState.update { it.copy(message = "已清空永久豁免名单") }
    }

    fun runDecisionStudioScan(
        mode: com.example.albumassistant.data.service.DecisionModelCodec.StudioMode,
        maxPhotos: Int,
        customRules: List<String>,
        customBuckets: List<String>
    ) {
        if (decisionStudioJob?.isActive == true) return
        decisionStudioJob = viewModelScope.launch {
            runCatching {
                decisionStudioService.runStudioScan(
                    mode = mode,
                    maxPhotos = maxPhotos,
                    customRules = customRules,
                    customBuckets = customBuckets
                )
            }.onSuccess { result ->
                _decisionStudioLastResult.value = result
                if (!result.error.isNullOrBlank()) {
                    _uiState.update { it.copy(error = result.error) }
                }
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    _uiState.update { it.copy(error = "决策评估失败：${err.message}") }
                }
            }
        }
    }

    fun cancelDecisionStudioScan() {
        decisionStudioJob?.cancel()
        decisionStudioJob = null
    }

    fun decisionStudioBatchFavorite(paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val cfg = configRepository.loadConfig()
            configRepository.saveConfig(cfg.copy(favoriteImages = cfg.favoriteImages + paths))
            _uiState.update { it.copy(message = "已收藏 ${paths.size} 张精选图片") }
        }
    }

    fun decisionStudioBatchTag(paths: List<String>, tag: String) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val n = decisionStudioService.applyTagToImages(paths, tag)
            _uiState.update { it.copy(message = "已为 $n 张图片写入标签「$tag」") }
        }
    }

    fun decisionStudioBatchMoveToAlbum(paths: List<String>, albumName: String) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val n = decisionStudioService.moveImagesToAlbum(paths, albumName)
            _uiState.update { it.copy(message = "已移动 $n 张图片到相册「$albumName」") }
        }
    }

    fun decisionStudioBatchDelete(paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val n = decisionStudioService.deleteClutterImages(paths)
            _decisionStudioLastResult.update { prev ->
                prev?.copy(items = prev.items.filterNot { it.path in paths.toSet() })
            }
            _uiState.update { it.copy(message = "已清理 $n 张废片") }
        }
    }
    
    init {
        loadTasks()
        observeTaskUpdates()
        observeConfig()
    }
    
    /**
     * 加载任务列表
     */
    private fun loadTasks() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val tasks = taskRepository.getAllTasks()
                _uiState.update { it.copy(isLoading = false, tasks = tasks, error = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }
    
    /**
     * 监听任务更新
     */
    private fun observeTaskUpdates() {
        viewModelScope.launch {
            taskRepository.getAllTasksFlow().collect { tasks ->
                _uiState.update { state ->
                    state.copy(tasks = tasks, isLoading = false)
                }
            }
        }
    }
    
    private fun observeConfig() {
        viewModelScope.launch {
            configRepository.configFlow.collect { cfg ->
                _uiState.update {
                    it.copy(
                        viewerBackground = cfg.viewerBackground,
                        albumsRoot = cfg.albumsRoot,
                        moveMode = cfg.moveMode,
                        subcategoryDepth = cfg.subcategoryDepth,
                        alistEnabled = cfg.sourceMode == "alist" && cfg.alistUrl.isNotBlank(),
                        skipProcessed = cfg.skipProcessed
                    )
                }
            }
        }
    }

    fun openCrossFolderTagSheet() {
        _uiState.update { it.copy(showCrossFolderTagSheet = true, isLoadingPhotoFolderGroups = true, error = null) }
        viewModelScope.launch {
            runCatching {
                val groups = taskRepository.getPhotoFolderGroupsForTagging()
                val engine = taskRepository.currentAiEngineSummary()
                groups to engine
            }.onSuccess { (groups, engine) ->
                _uiState.update {
                    it.copy(
                        isLoadingPhotoFolderGroups = false,
                        photoFolderGroups = groups,
                        activeEngineSummary = engine
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isLoadingPhotoFolderGroups = false,
                        error = "扫描相册目录失败：${e.message}"
                    )
                }
            }
        }
    }

    fun dismissCrossFolderTagSheet() {
        _uiState.update { it.copy(showCrossFolderTagSheet = false) }
    }

    fun startCrossFolderTagging(
        selectedFolderPaths: List<String>,
        taskMode: String,
        skipProcessed: Boolean
    ) {
        if (selectedFolderPaths.isEmpty() || _uiState.value.isLaunchingCrossFolderTag) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLaunchingCrossFolderTag = true, error = null, message = null) }
            runCatching {
                taskRepository.startClassification(
                    paths = selectedFolderPaths,
                    outputBasePath = selectedFolderPaths.firstOrNull(),
                    overrideTaskMode = taskMode,
                    overrideSkipProcessed = skipProcessed
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isLaunchingCrossFolderTag = false,
                        showCrossFolderTagSheet = false,
                        message = "已开始跨目录批量打标（${selectedFolderPaths.size} 个目录）"
                    )
                }
                loadTasks()
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isLaunchingCrossFolderTag = false,
                        error = "创建跨目录打标任务失败：${e.message}"
                    )
                }
            }
        }
    }

    fun openCrossFolderOrganizeSheet() {
        _uiState.update { it.copy(showCrossFolderSheet = true, isLoadingFolderGroups = true, error = null) }
        viewModelScope.launch {
            runCatching {
                taskRepository.getLabeledFolderGroups()
            }.onSuccess { groups ->
                _uiState.update { it.copy(isLoadingFolderGroups = false, labeledFolderGroups = groups) }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isLoadingFolderGroups = false,
                        error = "读取已打标目录失败：${e.message}"
                    )
                }
            }
        }
    }

    fun dismissCrossFolderOrganizeSheet() {
        _uiState.update { it.copy(showCrossFolderSheet = false) }
    }

    fun startCrossFolderOrganize(
        selectedImagePaths: List<String>,
        isLocalScope: Boolean,
        targetRootDir: String,
        moveMode: String,
        subcategoryDepth: Int,
        includeAlreadyOrganized: Boolean,
        normalizeBeforeOrganize: Boolean
    ) {
        if (_uiState.value.isLaunchingCrossFolder) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLaunchingCrossFolder = true, error = null, message = null) }
            runCatching {
                taskRepository.startCrossFolderOrganize(
                    selectedImagePaths = selectedImagePaths,
                    isLocalScope = isLocalScope,
                    targetRootDir = targetRootDir,
                    moveMode = moveMode,
                    subcategoryDepth = subcategoryDepth,
                    includeAlreadyOrganized = includeAlreadyOrganized,
                    normalizeBeforeOrganize = normalizeBeforeOrganize
                )
            }.onSuccess { (_, normSummary) ->
                val normNote = if (normSummary != null && normSummary.mergedRuleCount > 0) {
                    "（已先合并 ${normSummary.mergedRuleCount} 组相近分类）"
                } else ""
                _uiState.update {
                    it.copy(
                        isLaunchingCrossFolder = false,
                        showCrossFolderSheet = false,
                        message = "已创建跨目录统一整理任务$normNote"
                    )
                }
                loadTasks()
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isLaunchingCrossFolder = false,
                        error = "创建跨目录整理任务失败：${e.message}"
                    )
                }
            }
        }
    }

    fun normalizeAllTaxonomy() {
        if (_uiState.value.isNormalizing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isNormalizing = true, error = null, message = null) }
            runCatching {
                taskRepository.normalizeAllDatabaseTaxonomy()
            }.onSuccess { summary ->
                val msg = when {
                    summary.mergedRuleCount > 0 ->
                        "规范化完成：归并 ${summary.mergedRuleCount} 组路径，更新 ${summary.updatedImages} 张图片"
                    !summary.aiError.isNullOrBlank() ->
                        "仅执行了确定性规则，AI 仲裁异常（请查看详情报告）"
                    else ->
                        "已扫描 ${summary.uniquePathsBefore} 个路径，未发现需合并项"
                }
                _uiState.update {
                    it.copy(
                        isNormalizing = false,
                        lastNormalizationSummary = summary,
                        showNormalizationReport = true,
                        message = msg
                    )
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isNormalizing = false, error = "规范化失败：${e.message}") }
            }
        }
    }

    fun dismissNormalizationReport() {
        _uiState.update { it.copy(showNormalizationReport = false) }
    }

    fun clearHistoryTasks() {
        viewModelScope.launch {
            runCatching {
                taskRepository.clearHistoryTasks()
            }.onSuccess { deleted ->
                _uiState.update {
                    it.copy(
                        message = if (deleted > 0) "已清除 $deleted 条历史任务记录（图片分类标签已保留）"
                        else "当前没有可清除的历史任务记录"
                    )
                }
            }.onFailure { e ->
                _uiState.update { it.copy(error = "清除历史任务失败：${e.message}") }
            }
        }
    }

    fun toggleViewerBackground() {
        val current = _uiState.value.viewerBackground
        val next = if (current.equals("black", ignoreCase = true)) "white" else "black"
        configRepository.updateThemeOptimistically(viewerBackground = next)
        _uiState.update { it.copy(viewerBackground = next) }
        viewModelScope.launch {
            runCatching {
                val cfg = configRepository.loadConfig()
                configRepository.saveConfig(cfg.copy(viewerBackground = next))
            }
        }
    }

    /**
     * 刷新任务列表
     */
    fun refresh() {
        loadTasks()
    }
    
    /**
     * 暂停任务
     */
    fun pauseTask(taskId: String) {
        viewModelScope.launch {
            try {
                taskRepository.pauseTask(taskId)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }
    
    /**
     * 恢复任务
     */
    fun resumeTask(taskId: String) {
        viewModelScope.launch {
            try {
                taskRepository.resumeTask(taskId)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }
    
    /**
     * 停止任务
     */
    fun stopTask(taskId: String) {
        viewModelScope.launch {
            try {
                taskRepository.stopTask(taskId)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }
    
    /**
     * 删除任务
     */
    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            try {
                taskRepository.deleteTask(taskId)
                loadTasks() // 删除后刷新列表
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    private val _errorDialogState = MutableStateFlow<List<com.example.albumassistant.data.local.entity.ImageResultEntity>?>(null)
    val errorDialogState: StateFlow<List<com.example.albumassistant.data.local.entity.ImageResultEntity>?> = _errorDialogState.asStateFlow()
    private val _errorDialogTaskId = MutableStateFlow<String?>(null)
    val errorDialogTaskId: StateFlow<String?> = _errorDialogTaskId.asStateFlow()

    // 任务结果状态
    data class TaskResultState(
        val results: List<com.example.albumassistant.data.local.entity.ImageResultEntity> = emptyList(),
        val page: Int = 1,
        val pageSize: Int = 20,
        val totalCount: Int = 0,
        val totalPages: Int = 0
    )

    // 每个任务的处理结果（按 taskId 展开/折叠）
    private val _taskResultsMap = MutableStateFlow<Map<String, TaskResultState>>(emptyMap())
    val taskResultsMap: StateFlow<Map<String, TaskResultState>> = _taskResultsMap.asStateFlow()

    fun showTaskErrors(taskId: String) {
        viewModelScope.launch {
            val errors = taskRepository.getTaskErrors(taskId)
            _errorDialogTaskId.value = taskId
            _errorDialogState.value = errors
        }
    }

    fun dismissErrorDialog() {
        _errorDialogState.value = null
        _errorDialogTaskId.value = null
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null) }
    }

    /**
     * 一键重试任务中的失败项
     */
    fun retryFailedItems(taskId: String) {
        viewModelScope.launch {
            try {
                val newTaskId = taskRepository.retryFailedTaskItems(taskId)
                dismissErrorDialog()
                if (newTaskId != null) {
                    _uiState.update { it.copy(message = "已创建失败项重试任务") }
                    loadTasks()
                } else {
                    _uiState.update { it.copy(message = "没有找到可重试的失败项") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "重试失败: ${e.message}") }
            }
        }
    }

    /**
     * 加载/折叠任务的处理结果
     */
    fun toggleTaskResults(taskId: String) {
        val currentMap = _taskResultsMap.value
        if (currentMap.containsKey(taskId)) {
            // 已展开 -> 折叠
            _taskResultsMap.value = currentMap - taskId
        } else {
            // 加载并展开
            viewModelScope.launch {
                val pageSize = 20
                val count = taskRepository.getTaskResultsCount(taskId)
                val totalPages = if (count == 0) 0 else (count + pageSize - 1) / pageSize
                
                val results = if (count > 0) taskRepository.getTaskResultsPaged(taskId, 1, pageSize) else emptyList()
                
                val state = TaskResultState(
                    results = results,
                    page = 1,
                    pageSize = pageSize,
                    totalCount = count,
                    totalPages = totalPages
                )
                _taskResultsMap.update { it + (taskId to state) }
            }
        }
    }

    /**
     * 加载更多任务结果
     */
    /**
     * 加载指定页的任务结果
     */
    fun loadTaskResultPage(taskId: String, page: Int) {
        val currentMap = _taskResultsMap.value
        val currentState = currentMap[taskId] ?: return
        if (page < 1 || page > currentState.totalPages) return

        viewModelScope.launch {
            val results = taskRepository.getTaskResultsPaged(taskId, page, currentState.pageSize)
            
            _taskResultsMap.update { map ->
                val updatedState = currentState.copy(
                    results = results,
                    page = page
                )
                map + (taskId to updatedState)
            }
        }
    }
}
