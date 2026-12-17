package com.example.albumassistant.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.albumassistant.data.model.ApiProfile
import com.example.albumassistant.data.repository.ConfigRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/**
 * 设置页面状态
 */
data class SettingsUiState(
    // 后端配置
    val serverUrl: String = "http://localhost:8000",
    
    // 数据源配置
    val sourceMode: String = "local", // local or alist
    val alistUrl: String = "",
    val alistUsername: String = "",
    val alistPassword: String = "",
    val alistToken: String = "",

    // 备份与存储维护配置
    val backupFormat: String = "json", // json or db
    val backupLocalPath: String = "",
    val backupIncludeTagRules: Boolean = true,
    val backupIncludeCustomSkills: Boolean = true,
    val backupIncludeAppConfig: Boolean = true,
    val backupSanitizeSecrets: Boolean = true,
    val backupImportMergeMode: Boolean = true,
    val webdavUrl: String = "",
    val webdavUsername: String = "",
    val webdavPassword: String = "",
    val webdavRemotePath: String = "album_assistant/album_assistant_db_backup.json",
    val storageHealth: com.example.albumassistant.data.service.StorageHealthSnapshot? = null,
    val isScanningStorage: Boolean = false,
    val isRunningCleanup: Boolean = false,
    
    // AI 运行策略：llm（大模型）| decision（纯决策）| two_stage（智能两步）| local_onnx（本地离线）
    val aiRunMode: String = ApiProfile.AI_RUN_MODE_LLM,

    // === 独立配置槽 A：大模型（生成式 LLM） ===
    val provider: String = ApiProfile.PROVIDER_OPENAI,
    val modelBaseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val modelName: String = "gpt-4o",
    val customPrompt: String = "",
    
    // API 配置组（内部同时存储大模型与决策配置组，按协议类型自动隔离展示）
    val apiProfiles: List<ApiProfile> = emptyList(),
    val activeProfileId: String? = null,

    // === 独立配置槽 B：决策模型（零输出快速分类） ===
    val enableTwoStageRouting: Boolean = false,
    val twoStageStrategy: String = com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_COLLABORATIVE,
    val decisionProfileId: String? = null,
    val decisionProvider: String = ApiProfile.PROVIDER_GEMINI_DECISIONS,
    val decisionBaseUrl: String = ApiProfile.DEFAULT_GEMINI_BASE_URL,
    val decisionApiKey: String = "",
    val decisionModelName: String = ApiProfile.DEFAULT_GEMINI_DECISIONS_MODEL,
    val decisionModels: List<String> = emptyList(),
    val isTestingDecisionConnection: Boolean = false,
    val decisionConnectionProbe: com.example.albumassistant.data.service.ProtocolProbeResult? = null,
    val detailCategories: Set<String> = com.example.albumassistant.data.service.DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES,

    // 本地 ONNX 离线模型包 & 跨批次分类规范化
    val onnxPackages: List<com.example.albumassistant.data.service.OnnxModelPackage> = emptyList(),
    val activeOnnxPackageId: String? = null,
    val enableLocalOnnxPreScreen: Boolean = false,
    val onnxTagRules: com.example.albumassistant.data.service.OnnxTagRulesConfig = com.example.albumassistant.data.service.OnnxTagRulesConfig(),
    val enableTaxonomyNormalization: Boolean = true,
    val isImportingOnnx: Boolean = false,
    val onnxDownloadProgress: com.example.albumassistant.data.service.OnnxDownloadProgress? = null,
    val onnxPartialCacheBytes: Map<String, Long> = emptyMap(),
    val useOnnxMirror: Boolean = true,

    // 本地 MNN 视觉大模型（0.45B ~ 4B）
    val localOfflineEngine: String = ApiProfile.LOCAL_ENGINE_ONNX,
    val mnnPackages: List<com.example.albumassistant.data.service.MnnVlmPackage> = emptyList(),
    val activeMnnPackageId: String? = null,
    val mnnBackend: String = com.example.albumassistant.data.service.LocalMnnVlmService.BACKEND_CPU,
    val mnnImageSize: Int = 448,
    val isImportingMnn: Boolean = false,
    val isTestingMnn: Boolean = false,
    val mnnDownloadProgress: com.example.albumassistant.data.service.MnnDownloadProgress? = null,
    val mnnPartialCacheBytes: Map<String, Long> = emptyMap(),
    val mnnDeviceCapability: com.example.albumassistant.data.service.MnnVlmBridge.DeviceCapability? = null,

    val isNormalizingTaxonomy: Boolean = false,
    val lastNormalizationSummary: com.example.albumassistant.data.service.TaxonomyNormalizationSummary? = null,
    val showNormalizationReport: Boolean = false,
    val isGeneratingTagVocab: Boolean = false,
    val isTranslatingDbTags: Boolean = false,
    val lastTagVocabMessage: String? = null,
    val selectedTagToolProfileId: String? = null,
    val inspectingLabelPackageId: String? = null,
    val inspectingPackageLabels: List<com.example.albumassistant.data.service.OnnxTagParser.OnnxTagEntry> = emptyList(),
    val isLoadingPackageLabels: Boolean = false,
    
    // 分类设置
    val batchSize: Int = 16,
    val concurrency: Int = 3,
    val thumbSize: Int = 768,
    val skipProcessed: Boolean = true,
    val fastMode: Boolean = false,
    val taskMode: String = "full", // full, tag_only, organize
    val timeoutSeconds: Int = 120,
    val maxRetries: Int = 2,
    
    // 显示设置
    val blurNsfw: Boolean = true,
    val nsfwThreshold: Float = 0.7f,
    val subcategoryDepth: Int = 1,
    val enableSearchPoster: Boolean = true,
    val enableSlideshow: Boolean = true,
    val slideshowInterval: Long = 5000L,
    val posterHideNsfw: Boolean = true,
    val posterIncludeAlist: Boolean = false,
    val viewerBackground: String = "white", // white, black, system, schedule
    val themePalette: String = "sky", // sky, cobalt, violet, emerald, sakura, amber, dynamic
    val tileStreamDensity: String = "auto", // auto, fast, balanced, fine
    val appLanguage: String = "system", // system, zh, en
    val aiBackground: String = "white", // white or black，AI识图时透明图合成背景
    val enablePhantomTankDetection: Boolean = false,
    val gifSampleFps: Float = 2f,
    val videoSampleFrames: Int = com.example.albumassistant.data.service.VideoMediaHelper.DEFAULT_FRAME_COUNT,
    val videoSampleStrategy: String = com.example.albumassistant.data.service.VideoMediaHelper.STRATEGY_UNIFORM,
    
    // 存储设置
    val albumsRoot: String = "",
    val outputAlbums: Boolean = false,
    val moveMode: String = "copy",
    val viewMode: String = "timeline",

    // 文件重命名规则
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
    val renamePhantomTagSource: String = "white",

    // Root 权限
    val rootEnabled: Boolean = false,
    
    val models: List<String> = emptyList(),
    // 状态
    val isSaving: Boolean = false,
    val isTestingConnection: Boolean = false,
    val connectionProbe: com.example.albumassistant.data.service.ProtocolProbeResult? = null,
    val error: String? = null,
    val message: String? = null
)

/**
 * 设置页面 ViewModel
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val configRepository: ConfigRepository,
    private val alistService: com.example.albumassistant.data.service.AlistService,
    private val aiClassificationService: com.example.albumassistant.data.service.AiClassificationService,
    private val localOnnxClassifierService: com.example.albumassistant.data.service.LocalOnnxClassifierService,
    private val localMnnVlmService: com.example.albumassistant.data.service.LocalMnnVlmService,
    private val fileRepository: com.example.albumassistant.data.repository.FileRepository,
    private val taskRepository: com.example.albumassistant.data.repository.TaskRepository,
    private val databaseBackupService: com.example.albumassistant.data.service.DatabaseBackupService,
    private val webDavService: com.example.albumassistant.data.service.WebDavService,
    private val storageMaintenanceService: com.example.albumassistant.data.service.StorageMaintenanceService,
    private val alistAutoSyncService: com.example.albumassistant.data.service.AlistAutoSyncService,
    private val localCloudGuardService: com.example.albumassistant.data.service.LocalCloudGuardService
) : ViewModel() {
    
    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    // v3.0.2: AList 本机自动云同步状态与元数据流
    val alistSyncConfig: StateFlow<com.example.albumassistant.data.service.AlistSyncConfig> =
        alistAutoSyncService.configFlow
    val alistSyncState: StateFlow<com.example.albumassistant.data.service.AlistSyncRuntimeState> =
        alistAutoSyncService.stateFlow

    private val _alistSyncLocalFolders = MutableStateFlow<List<com.example.albumassistant.data.service.LocalAlbumSyncFolder>>(emptyList())
    val alistSyncLocalFolders: StateFlow<List<com.example.albumassistant.data.service.LocalAlbumSyncFolder>> =
        _alistSyncLocalFolders.asStateFlow()

    private val _alistSyncRemoteMounts = MutableStateFlow<List<String>>(emptyList())
    val alistSyncRemoteMounts: StateFlow<List<String>> = _alistSyncRemoteMounts.asStateFlow()

    private val _isLoadingAlistSyncMeta = MutableStateFlow(false)
    val isLoadingAlistSyncMeta: StateFlow<Boolean> = _isLoadingAlistSyncMeta.asStateFlow()

    // 上云前本地预筛与安全安检状态流（v3.1.0 合并预筛 + 先扫后审 + 单图诊断 + 审计撤回）
    val cloudGuardConfig: StateFlow<com.example.albumassistant.data.service.LocalCloudGuardConfig> =
        localCloudGuardService.configFlow
    val cloudGuardScanProgress: StateFlow<com.example.albumassistant.data.service.CloudGuardScanProgress> =
        localCloudGuardService.scanProgressFlow
    val cloudGuardAuditLogs: StateFlow<List<com.example.albumassistant.data.service.GuardAuditLogEntry>> =
        localCloudGuardService.auditLogsFlow
    val cloudGuardSafeCacheCount: StateFlow<Int> = localCloudGuardService.safeCacheCountFlow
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
    private var cloudGuardScanJob: Job? = null

    fun refreshCloudGuardMeta() {
        _cloudGuardExemptCount.value = localCloudGuardService.getUserExemptCount()
    }

    fun updateCloudGuardConfig(
        transform: (com.example.albumassistant.data.service.LocalCloudGuardConfig) -> com.example.albumassistant.data.service.LocalCloudGuardConfig
    ) {
        localCloudGuardService.updateConfig(transform)
    }

    fun downloadCloudGuardPreset(presetId: String) {
        val preset = com.example.albumassistant.data.service.LocalOnnxClassifierService.BUILTIN_PRESETS
            .firstOrNull { it.id == presetId } ?: return
        downloadOnnxPreset(preset)
    }

    fun runLocalCloudGuardPreview(scope: com.example.albumassistant.data.service.CloudGuardScanScope) {
        if (cloudGuardScanJob?.isActive == true) return
        cloudGuardScanJob = viewModelScope.launch {
            _cloudGuardCommitSummary.value = null
            runCatching {
                localCloudGuardService.previewLocalPhotosForReview(
                    scope = scope,
                    activeAppOnnxId = _uiState.value.activeOnnxPackageId,
                    tagRules = _uiState.value.onnxTagRules
                )
            }.onSuccess { res ->
                _cloudGuardPreviewResult.value = res
                refreshCloudGuardMeta()
                _uiState.update {
                    it.copy(
                        message = if (res.candidates.isEmpty()) {
                            "安检完成：共扫描 ${res.scannedCount} 张（跳过缓存 ${res.skippedCachedSafeCount} 张），未发现需拦截照片"
                        } else {
                            "安检预览就绪：检出 ${res.candidates.size} 张待审核照片（请核对分值后确认移入）"
                        }
                    )
                }
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    _uiState.update { it.copy(error = "本地安检扫描异常：${err.message}") }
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
                refreshCloudGuardMeta()
                _uiState.update {
                    it.copy(
                        message = "已移入隐私相册 ${summary.movedToVaultCount} 张，标为误判永久豁免 ${summary.markedExemptCount} 张"
                    )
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
                val res = localCloudGuardService.diagnoseImageBytes(
                    displayName = displayName,
                    bytes = bytes,
                    activeAppOnnxId = _uiState.value.activeOnnxPackageId,
                    tagRules = _uiState.value.onnxTagRules
                )
                _cloudGuardDiagnosticResult.value = res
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
            refreshCloudGuardMeta()
            _uiState.update {
                it.copy(message = if (ok) "已撤回原相册并加入永久豁免" else "撤回失败或原条目已不存在")
            }
        }
    }

    fun undoCloudGuardAuditBatch(batchId: String) {
        viewModelScope.launch {
            val count = localCloudGuardService.undoAuditBatch(batchId)
            refreshCloudGuardMeta()
            _uiState.update {
                it.copy(message = if (count > 0) "已整批撤回 $count 张照片回原相册并永久豁免" else "没有可撤回的条目")
            }
        }
    }

    fun clearCloudGuardSafeCache() {
        localCloudGuardService.clearSafeCache()
        _uiState.update { it.copy(message = "已清空安全图缓存，下次将重新评估") }
    }

    fun clearCloudGuardExemptions() {
        localCloudGuardService.clearAllUserExemptions()
        refreshCloudGuardMeta()
        _uiState.update { it.copy(message = "已清空永久豁免白名单") }
    }
    
    private var pendingSaveJob: Job? = null

    init {
        _uiState.update {
            val downloadDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            it.copy(
                backupLocalPath = java.io.File(downloadDir, "album_assistant_db_backup.json").absolutePath,
                webdavRemotePath = "album_assistant/album_assistant_db_backup.json"
            )
        }
        loadConfig()
        observeExternalConfigMutations()
        refreshOnnxPackages()
        observeOnnxDownloads()
        refreshMnnPackages()
        observeMnnDownloads()
        refreshStorageHealth()
        viewModelScope.launch {
            runCatching { alistAutoSyncService.scanPendingStats() }
        }
    }

    private fun observeMnnDownloads() {
        viewModelScope.launch {
            localMnnVlmService.downloadProgressFlow.collect { progress ->
                _uiState.update { it.copy(mnnDownloadProgress = progress) }
            }
        }
        viewModelScope.launch {
            localMnnVlmService.packagesVersionFlow.collect {
                val pkgs = runCatching { localMnnVlmService.listPackages() }.getOrDefault(emptyList())
                val cacheMap = runCatching { localMnnVlmService.listPartialCacheBytes() }.getOrDefault(emptyMap())
                val newlyCompletedId = localMnnVlmService.lastCompletedPackageIdFlow.value
                val shouldActivateNew = !newlyCompletedId.isNullOrBlank() && pkgs.any { it.id == newlyCompletedId }
                if (shouldActivateNew) {
                    localMnnVlmService.consumeLastCompletedPackageId()
                }
                _uiState.update { state ->
                    val resolvedActive = when {
                        shouldActivateNew -> newlyCompletedId
                        state.activeMnnPackageId != null && pkgs.any { it.id == state.activeMnnPackageId } -> state.activeMnnPackageId
                        else -> pkgs.firstOrNull()?.id
                    }
                    state.copy(
                        mnnPackages = pkgs,
                        activeMnnPackageId = resolvedActive,
                        mnnPartialCacheBytes = cacheMap
                    )
                }
                if (shouldActivateNew) {
                    saveConfig(immediate = true)
                }
            }
        }
        viewModelScope.launch {
            localMnnVlmService.downloadEventFlow.collect { event ->
                when (event) {
                    is com.example.albumassistant.data.service.MnnDownloadEvent.Completed -> {
                        localMnnVlmService.consumeLastCompletedPackageId()
                        val pkgs = localMnnVlmService.listPackages()
                        val cacheMap = localMnnVlmService.listPartialCacheBytes()
                        _uiState.update {
                            it.copy(
                                mnnPackages = pkgs,
                                activeMnnPackageId = event.pkg.id,
                                mnnPartialCacheBytes = cacheMap,
                                message = "已下载并启用「${event.pkg.name}」(${event.pkg.sizeDisplayText})"
                            )
                        }
                        saveConfig(immediate = true)
                    }
                    is com.example.albumassistant.data.service.MnnDownloadEvent.Paused -> {
                        val cacheMap = localMnnVlmService.listPartialCacheBytes()
                        val mb = String.format(java.util.Locale.US, "%.1f", event.cachedBytes / (1024.0 * 1024.0))
                        _uiState.update {
                            it.copy(
                                mnnPartialCacheBytes = cacheMap,
                                message = "已暂停「${event.presetName}」（已保留 ${mb} MB 断点缓存，下次点击继续下载）"
                            )
                        }
                    }
                    is com.example.albumassistant.data.service.MnnDownloadEvent.Failed -> {
                        val cacheMap = localMnnVlmService.listPartialCacheBytes()
                        val mb = String.format(java.util.Locale.US, "%.1f", event.cachedBytes / (1024.0 * 1024.0))
                        _uiState.update {
                            it.copy(
                                mnnPartialCacheBytes = cacheMap,
                                error = "MNN 模型下载中断（已保留 ${mb} MB 断点，可继续续传）：${event.error}"
                            )
                        }
                    }
                }
            }
        }
    }

    private fun observeOnnxDownloads() {
        viewModelScope.launch {
            localOnnxClassifierService.downloadProgressFlow.collect { progress ->
                _uiState.update { it.copy(onnxDownloadProgress = progress) }
            }
        }
        viewModelScope.launch {
            localOnnxClassifierService.packagesVersionFlow.collect {
                val pkgs = localOnnxClassifierService.listPackages()
                val cacheMap = localOnnxClassifierService.listPartialCacheBytes()
                val newlyCompletedId = localOnnxClassifierService.lastCompletedPackageIdFlow.value
                val shouldActivateNew = !newlyCompletedId.isNullOrBlank() && pkgs.any { it.id == newlyCompletedId }
                if (shouldActivateNew) {
                    localOnnxClassifierService.consumeLastCompletedPackageId()
                }
                _uiState.update { state ->
                    val resolvedActive = when {
                        shouldActivateNew -> newlyCompletedId
                        state.activeOnnxPackageId != null && pkgs.any { it.id == state.activeOnnxPackageId } -> state.activeOnnxPackageId
                        else -> pkgs.firstOrNull()?.id
                    }
                    state.copy(
                        onnxPackages = pkgs,
                        activeOnnxPackageId = resolvedActive,
                        onnxPartialCacheBytes = cacheMap
                    )
                }
                if (shouldActivateNew) {
                    saveConfig(immediate = true)
                }
            }
        }
        viewModelScope.launch {
            localOnnxClassifierService.downloadEventFlow.collect { event ->
                when (event) {
                    is com.example.albumassistant.data.service.OnnxDownloadEvent.Completed -> {
                        localOnnxClassifierService.consumeLastCompletedPackageId()
                        val pkgs = localOnnxClassifierService.listPackages()
                        val cacheMap = localOnnxClassifierService.listPartialCacheBytes()
                        _uiState.update {
                            it.copy(
                                onnxPackages = pkgs,
                                activeOnnxPackageId = event.pkg.id,
                                onnxPartialCacheBytes = cacheMap,
                                message = "已下载并启用「${event.pkg.name}」(${event.pkg.shapeSummary}，${event.pkg.tagCount} 标签)"
                            )
                        }
                        saveConfig(immediate = true)
                    }
                    is com.example.albumassistant.data.service.OnnxDownloadEvent.Paused -> {
                        val cacheMap = localOnnxClassifierService.listPartialCacheBytes()
                        val mb = String.format(java.util.Locale.US, "%.1f", event.cachedBytes / (1024.0 * 1024.0))
                        _uiState.update {
                            it.copy(
                                onnxPartialCacheBytes = cacheMap,
                                message = "已暂停「${event.presetName}」（已保留 ${mb} MB 断点缓存，下次点击继续下载）"
                            )
                        }
                    }
                    is com.example.albumassistant.data.service.OnnxDownloadEvent.Failed -> {
                        val cacheMap = localOnnxClassifierService.listPartialCacheBytes()
                        val mb = String.format(java.util.Locale.US, "%.1f", event.cachedBytes / (1024.0 * 1024.0))
                        _uiState.update {
                            it.copy(
                                onnxPartialCacheBytes = cacheMap,
                                error = "下载中断（已保留 ${mb} MB 断点，点击「继续下载」即可续传）：${event.error}"
                            )
                        }
                    }
                }
            }
        }
    }
    
    /**
     * 登录 / 检查 AList 连接：
     * 1. 若已填写用户名和密码，优先走账号密码登录并自动更新缓存 Token（无需手动删除旧 Token）。
     * 2. 仅填写 Token 时直接校验 Token 连通性。
     */
    fun loginAlist() {
        val currentState = _uiState.value
        val url = currentState.alistUrl.trim()
        val username = currentState.alistUsername.trim()
        val password = currentState.alistPassword
        val token = currentState.alistToken.trim()

        if (url.isBlank() || (token.isBlank() && (username.isBlank() || password.isEmpty()))) {
            _uiState.update { it.copy(error = "请填写 AList 地址，以及 Token 或用户名和密码") }
            return
        }
        
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            if (username.isNotBlank() && password.isNotEmpty()) {
                val result = alistService.login(url, username, password)
                if (result.isSuccess) {
                    val newToken = result.getOrNull()?.trim().orEmpty()
                    _uiState.update { it.copy(alistToken = newToken) }
                    saveConfig(immediate = true)
                    val check = alistService.listDirectory(url, newToken, "/")
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            message = if (check.isSuccess) "账号登录成功，Token 已自动更新" else "登录成功并已更新 Token",
                            error = if (check.isFailure) "目录检查失败: ${check.exceptionOrNull()?.message}" else null
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            error = result.exceptionOrNull()?.message ?: "账号密码登录失败"
                        )
                    }
                }
            } else {
                val check = alistService.listDirectory(url, token, "/")
                val errMsg = check.exceptionOrNull()?.message
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        message = if (check.isSuccess) "连接成功，Token 可用" else null,
                        error = if (check.isFailure) {
                            if (com.example.albumassistant.data.service.AlistService.isAuthError(errMsg)) {
                                "Token 无效或已过期，请更新 Token 或填写用户名和密码后登录"
                            } else {
                                errMsg
                            }
                        } else null
                    )
                }
            }
        }
    }

    /**
     * 获取模型列表
     */
    fun fetchModels() {
        val currentState = _uiState.value
        if (currentState.modelBaseUrl.isEmpty() &&
            currentState.provider != ApiProfile.PROVIDER_GEMINI &&
            currentState.provider != ApiProfile.PROVIDER_GEMINI_DECISIONS &&
            currentState.provider != ApiProfile.PROVIDER_ANTHROPIC &&
            currentState.provider != ApiProfile.PROVIDER_TYPESAFE_JEV &&
            currentState.provider != ApiProfile.PROVIDER_OPENAI_DECISIONS &&
            currentState.provider != ApiProfile.PROVIDER_OPENAI_RESPONSES
        ) {
            _uiState.update { it.copy(error = "请填写 API 地址") }
            return
        }
        
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            val result = aiClassificationService.fetchModels(
                baseUrl = currentState.modelBaseUrl,
                apiKey = currentState.apiKey,
                provider = currentState.provider
            )
            
            if (result.isSuccess) {
                val models = result.getOrNull() ?: emptyList()
                if (models.isNotEmpty()) {
                    _uiState.update { it.copy(isSaving = false, models = models, message = "成功获取 ${models.size} 个模型") }
                    // 如果当前没有设置模型，自动选择第一个
                    if (currentState.modelName.isEmpty()) {
                        updateModelName(models.first())
                    }
                } else {
                    _uiState.update { it.copy(isSaving = false, message = "未找到可用模型") }
                }
            } else {
                _uiState.update { it.copy(isSaving = false, error = result.exceptionOrNull()?.message ?: "获取模型失败") }
            }
        }
    }

    /**
     * 协议连接自检：实测当前 Endpoint、API Key、模型与协议是否畅通
     */
    fun testAiConnection() {
        val state = _uiState.value
        if (state.isTestingConnection) return
        if (ApiProfile.isLocalOnnxProvider(state.provider)) {
            viewModelScope.launch {
                _uiState.update { it.copy(isTestingConnection = true, connectionProbe = null, error = null, message = null) }
                val probe = localOnnxClassifierService.verifyPackage(state.activeOnnxPackageId)
                _uiState.update {
                    it.copy(
                        isTestingConnection = false,
                        connectionProbe = probe,
                        message = if (probe.success) probe.summary else null,
                        error = if (!probe.success) "${probe.summary}${probe.detail?.let { d -> "：$d" } ?: ""}" else null
                    )
                }
            }
            return
        }
        if (state.apiKey.isBlank()) {
            _uiState.update { it.copy(error = "请先填写 API Key 再测试连接") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, connectionProbe = null, error = null, message = null) }
            val probe = aiClassificationService.testConnection(
                provider = state.provider,
                baseUrl = state.modelBaseUrl,
                apiKey = state.apiKey,
                modelName = state.modelName
            )
            _uiState.update {
                it.copy(
                    isTestingConnection = false,
                    connectionProbe = probe,
                    message = if (probe.success) probe.summary else null,
                    error = if (!probe.success) "${probe.summary}${probe.detail?.let { d -> "：$d" } ?: ""}" else null
                )
            }
        }
    }

    /**
     * 保留当前自定义地址和模型名，一键切换到对应的原生决策协议
     */
    fun adoptInferredDecisionProvider(inferredProvider: String) {
        _uiState.update {
            it.copy(
                provider = inferredProvider,
                connectionProbe = null,
                message = "已切换为 ${ApiProfile.displayNameFor(inferredProvider)}（保留当前地址与模型标识）"
            )
        }
        syncCurrentToActiveProfile()
        saveConfig(immediate = true)
    }

    // === 本地 ONNX 外置模型包管理 ===

    fun refreshOnnxPackages() {
        viewModelScope.launch {
            val pkgs = localOnnxClassifierService.listPackages()
            val cacheMap = localOnnxClassifierService.listPartialCacheBytes()
            _uiState.update { state ->
                val validActive = state.activeOnnxPackageId?.takeIf { id -> pkgs.any { it.id == id } }
                    ?: pkgs.firstOrNull()?.id
                state.copy(
                    onnxPackages = pkgs,
                    activeOnnxPackageId = validActive,
                    onnxPartialCacheBytes = cacheMap
                )
            }
        }
    }

    fun importOnnxModelUri(uri: android.net.Uri) {
        if (_uiState.value.isImportingOnnx) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingOnnx = true, error = null, message = null) }
            val result = localOnnxClassifierService.importModelUri(uri)
            if (result.isSuccess) {
                val pkg = result.getOrThrow()
                val pkgs = localOnnxClassifierService.listPackages()
                _uiState.update {
                    it.copy(
                        isImportingOnnx = false,
                        onnxPackages = pkgs,
                        activeOnnxPackageId = pkg.id,
                        message = "已导入模型「${pkg.name}」(${pkg.shapeSummary}，标签 ${pkg.tagCount} 项)"
                    )
                }
                saveConfig(immediate = true)
            } else {
                _uiState.update {
                    it.copy(
                        isImportingOnnx = false,
                        error = "导入 ONNX 失败：${result.exceptionOrNull()?.message}"
                    )
                }
            }
        }
    }

    fun attachOnnxLabelUri(packageId: String, uri: android.net.Uri) {
        if (_uiState.value.isImportingOnnx) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingOnnx = true, error = null, message = null) }
            val result = localOnnxClassifierService.attachLabelFile(packageId, uri)
            if (result.isSuccess) {
                val pkg = result.getOrThrow()
                val pkgs = localOnnxClassifierService.listPackages()
                _uiState.update {
                    it.copy(
                        isImportingOnnx = false,
                        onnxPackages = pkgs,
                        message = "已绑定标签表「${pkg.labelFileName}」（共 ${pkg.tagCount} 项）"
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isImportingOnnx = false,
                        error = "绑定标签表失败：${result.exceptionOrNull()?.message}"
                    )
                }
            }
        }
    }

    fun selectOnnxPackage(packageId: String) {
        _uiState.update { it.copy(activeOnnxPackageId = packageId, connectionProbe = null) }
        saveConfig(immediate = true)
    }

    fun deleteOnnxPackage(packageId: String) {
        viewModelScope.launch {
            localOnnxClassifierService.deletePackage(packageId)
            val pkgs = localOnnxClassifierService.listPackages()
            _uiState.update { state ->
                val nextActive = if (state.activeOnnxPackageId == packageId) pkgs.firstOrNull()?.id else state.activeOnnxPackageId
                state.copy(
                    onnxPackages = pkgs,
                    activeOnnxPackageId = nextActive,
                    enableLocalOnnxPreScreen = if (pkgs.isEmpty()) false else state.enableLocalOnnxPreScreen,
                    message = "已删除本地模型包"
                )
            }
            saveConfig(immediate = true)
        }
    }

    fun verifyOnnxPackage(packageId: String) {
        if (_uiState.value.isTestingConnection) return
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, connectionProbe = null, error = null, message = null) }
            val probe = localOnnxClassifierService.verifyPackage(packageId)
            _uiState.update {
                it.copy(
                    isTestingConnection = false,
                    connectionProbe = probe,
                    message = if (probe.success) probe.summary else null,
                    error = if (!probe.success) "${probe.summary}${probe.detail?.let { d -> "：$d" } ?: ""}" else null
                )
            }
        }
    }

    fun updateEnableLocalOnnxPreScreen(enabled: Boolean) {
        _uiState.update { it.copy(enableLocalOnnxPreScreen = enabled) }
        saveConfig()
    }

    fun updateTwoStageStrategy(strategy: String) {
        val normalized = com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(strategy)
        _uiState.update { it.copy(twoStageStrategy = normalized) }
        saveConfig(immediate = true)
    }

    fun updateOnnxTagRules(rules: com.example.albumassistant.data.service.OnnxTagRulesConfig) {
        _uiState.update { it.copy(onnxTagRules = rules) }
        saveConfig(immediate = true)
    }

    fun selectTagToolProfile(profileId: String) {
        _uiState.update { it.copy(selectedTagToolProfileId = profileId) }
    }

    fun openOnnxLabelTableInspector(packageId: String) {
        _uiState.update {
            it.copy(
                inspectingLabelPackageId = packageId,
                inspectingPackageLabels = emptyList(),
                isLoadingPackageLabels = true
            )
        }
        viewModelScope.launch {
            val labels = localOnnxClassifierService.loadPackageLabels(packageId)
            _uiState.update {
                if (it.inspectingLabelPackageId == packageId) {
                    it.copy(inspectingPackageLabels = labels, isLoadingPackageLabels = false)
                } else it
            }
        }
    }

    fun dismissOnnxLabelTableInspector() {
        _uiState.update {
            it.copy(
                inspectingLabelPackageId = null,
                inspectingPackageLabels = emptyList(),
                isLoadingPackageLabels = false
            )
        }
    }

    fun toggleTagInSharedPool(tag: String) {
        val clean = tag.trim()
        if (clean.isEmpty()) return
        val currentRules = _uiState.value.onnxTagRules
        val pool = currentRules.effectiveTagPool()
        val exists = pool.any { it.equals(clean, ignoreCase = true) }
        val nextPool = if (exists) {
            pool.filterNot { it.equals(clean, ignoreCase = true) }
        } else {
            (pool + clean).distinct().take(128)
        }
        updateOnnxTagRules(
            currentRules.copy(
                sharedTagPool = nextPool,
                decisionTagSource = if (!exists && nextPool.isNotEmpty()) {
                    com.example.albumassistant.data.service.OnnxTagRulesConfig.DECISION_TAGS_CUSTOM
                } else currentRules.decisionTagSource
            )
        )
    }

    fun generateTagVocabularyWithAi(requirement: String) {
        if (_uiState.value.isGeneratingTagVocab) return
        val chosenProfileId = _uiState.value.selectedTagToolProfileId
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGeneratingTagVocab = true,
                    lastTagVocabMessage = null,
                    error = null,
                    message = null
                )
            }
            val result = taskRepository.generateTagVocabularyWithLlm(
                requirement = requirement,
                selectedProfileId = chosenProfileId
            )
            if (result.isSuccess) {
                val vocab = result.getOrThrow()
                val nextRules = _uiState.value.onnxTagRules.copy(
                    sharedCategories = vocab.categories.takeIf { it.isNotEmpty() } ?: _uiState.value.onnxTagRules.sharedCategories,
                    sharedTagPool = vocab.tags.takeIf { it.isNotEmpty() } ?: _uiState.value.onnxTagRules.sharedTagPool,
                    decisionTagSource = if (vocab.tags.isNotEmpty()) {
                        com.example.albumassistant.data.service.OnnxTagRulesConfig.DECISION_TAGS_CUSTOM
                    } else {
                        _uiState.value.onnxTagRules.decisionTagSource
                    }
                )
                val summaryMsg = buildString {
                    append("已生成 ${vocab.categories.size} 个分类、${vocab.tags.size} 个共享标签")
                    if (vocab.summary.isNotBlank()) append(" · ${vocab.summary}")
                }
                _uiState.update {
                    it.copy(
                        isGeneratingTagVocab = false,
                        onnxTagRules = nextRules,
                        lastTagVocabMessage = summaryMsg,
                        message = summaryMsg
                    )
                }
                saveConfig(immediate = true)
            } else {
                val err = result.exceptionOrNull()?.message ?: "生成标签词表失败"
                _uiState.update {
                    it.copy(
                        isGeneratingTagVocab = false,
                        error = err
                    )
                }
            }
        }
    }

    fun startLibraryTagTransformTask(targetMode: String) {
        if (_uiState.value.isTranslatingDbTags) return
        val state = _uiState.value
        val modeLabel = when (targetMode) {
            com.example.albumassistant.data.service.TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN -> "还原原始标签"
            com.example.albumassistant.data.service.TaskManagerService.TAG_TRANSFORM_BILINGUAL -> "切换双语标签"
            else -> "全库标签中文化"
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTranslatingDbTags = true, error = null, message = null) }
            runCatching {
                taskRepository.startTagLanguageTransformTask(
                    targetMode = targetMode,
                    selectedProfileId = state.selectedTagToolProfileId,
                    filterNoiseTags = state.onnxTagRules.filterNoiseTags
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isTranslatingDbTags = false,
                        message = "已创建「$modeLabel」任务，可在底部「任务」页查看实时进度与变更明细"
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isTranslatingDbTags = false,
                        error = "启动$modeLabel 失败：${e.message}"
                    )
                }
            }
        }
    }

    fun updateThemePalette(paletteKey: String) {
        configRepository.updateThemeOptimistically(themePalette = paletteKey)
        _uiState.update { it.copy(themePalette = paletteKey) }
        saveConfig(immediate = true)
    }

    fun updateTileStreamDensity(densityKey: String) {
        val normalized = com.example.albumassistant.data.service.TileStreamDensity.fromKey(densityKey).key
        com.example.albumassistant.data.service.ViewerBaseBitmapCache.clear()
        _uiState.update { it.copy(tileStreamDensity = normalized) }
        saveConfig(immediate = true)
    }

    fun updateEnableTaxonomyNormalization(enabled: Boolean) {
        _uiState.update { it.copy(enableTaxonomyNormalization = enabled) }
        saveConfig()
    }

    fun updateUseOnnxMirror(useMirror: Boolean) {
        _uiState.update { it.copy(useOnnxMirror = useMirror) }
    }

    fun downloadOnnxPreset(preset: com.example.albumassistant.data.service.OnnxModelPreset) {
        if (_uiState.value.onnxDownloadProgress != null || _uiState.value.isImportingOnnx) return
        _uiState.update { it.copy(error = null, message = null) }
        localOnnxClassifierService.startPresetDownloadInBackground(
            preset = preset,
            useMirror = _uiState.value.useOnnxMirror
        )
    }

    fun cancelOnnxDownload() {
        localOnnxClassifierService.pauseActiveDownload()
    }

    fun clearOnnxPartialCache(presetId: String) {
        viewModelScope.launch {
            localOnnxClassifierService.clearPartialCache(presetId)
            val cacheMap = localOnnxClassifierService.listPartialCacheBytes()
            _uiState.update {
                it.copy(
                    onnxPartialCacheBytes = cacheMap,
                    message = "已清理该模型的断点下载缓存"
                )
            }
        }
    }

    // ==================== 本地 MNN 视觉大模型管理 ====================

    fun refreshMnnPackages() {
        viewModelScope.launch {
            val capability = runCatching { localMnnVlmService.inspectDeviceCapability() }.getOrNull()
            val pkgs = runCatching { localMnnVlmService.listPackages() }.getOrDefault(emptyList())
            val cacheMap = runCatching { localMnnVlmService.listPartialCacheBytes() }.getOrDefault(emptyMap())
            _uiState.update { state ->
                val validActive = state.activeMnnPackageId?.takeIf { id -> pkgs.any { it.id == id } }
                    ?: pkgs.firstOrNull()?.id
                state.copy(
                    mnnPackages = pkgs,
                    activeMnnPackageId = validActive,
                    mnnPartialCacheBytes = cacheMap,
                    mnnDeviceCapability = capability
                )
            }
        }
    }

    fun updateLocalOfflineEngine(engine: String) {
        val valid = when (engine) {
            ApiProfile.LOCAL_ENGINE_MNN,
            ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN -> engine
            else -> ApiProfile.LOCAL_ENGINE_ONNX
        }
        _uiState.update { it.copy(localOfflineEngine = valid) }
        saveConfig(immediate = true)
    }

    fun selectMnnPackage(packageId: String) {
        _uiState.update { it.copy(activeMnnPackageId = packageId) }
        saveConfig(immediate = true)
    }

    fun updateMnnBackend(backend: String) {
        val valid = if (backend == com.example.albumassistant.data.service.LocalMnnVlmService.BACKEND_OPENCL) {
            com.example.albumassistant.data.service.LocalMnnVlmService.BACKEND_OPENCL
        } else {
            com.example.albumassistant.data.service.LocalMnnVlmService.BACKEND_CPU
        }
        _uiState.update { it.copy(mnnBackend = valid) }
        saveConfig(immediate = true)
    }

    fun updateMnnImageSize(size: Int) {
        val valid = size.coerceIn(336, 672)
        _uiState.update { it.copy(mnnImageSize = valid) }
        saveConfig(immediate = true)
    }

    fun downloadMnnPreset(preset: com.example.albumassistant.data.service.MnnVlmPreset) {
        if (_uiState.value.mnnDownloadProgress != null || _uiState.value.isImportingMnn) return
        _uiState.update { it.copy(error = null, message = null) }
        localMnnVlmService.startPresetDownload(
            preset = preset,
            useDomesticSource = _uiState.value.useOnnxMirror
        )
    }

    fun cancelMnnDownload() {
        localMnnVlmService.pauseActiveDownload()
    }

    fun clearMnnPartialCache(presetId: String) {
        viewModelScope.launch {
            localMnnVlmService.clearPartialCache(presetId)
            val cacheMap = localMnnVlmService.listPartialCacheBytes()
            _uiState.update {
                it.copy(
                    mnnPartialCacheBytes = cacheMap,
                    message = "已清理该 MNN 模型的断点下载缓存"
                )
            }
        }
    }

    fun importMnnModelUri(uri: android.net.Uri) {
        if (_uiState.value.isImportingMnn || _uiState.value.mnnDownloadProgress != null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingMnn = true, error = null, message = null) }
            val result = localMnnVlmService.importModelZipFromUri(uri)
            if (result.isSuccess) {
                val pkg = result.getOrThrow()
                val pkgs = localMnnVlmService.listPackages()
                _uiState.update {
                    it.copy(
                        isImportingMnn = false,
                        mnnPackages = pkgs,
                        activeMnnPackageId = pkg.id,
                        message = "已导入并启用「${pkg.name}」(${pkg.sizeDisplayText}，${pkg.fileCount} 个文件)"
                    )
                }
                saveConfig(immediate = true)
            } else {
                _uiState.update {
                    it.copy(
                        isImportingMnn = false,
                        error = result.exceptionOrNull()?.message ?: "导入 MNN 模型 ZIP 失败"
                    )
                }
            }
        }
    }

    fun deleteMnnPackage(packageId: String) {
        viewModelScope.launch {
            localMnnVlmService.deletePackage(packageId)
            val pkgs = localMnnVlmService.listPackages()
            _uiState.update { state ->
                val nextActive = if (state.activeMnnPackageId == packageId) pkgs.firstOrNull()?.id else state.activeMnnPackageId
                state.copy(
                    mnnPackages = pkgs,
                    activeMnnPackageId = nextActive,
                    message = "已删除本地 MNN 模型包"
                )
            }
            saveConfig(immediate = true)
        }
    }

    fun verifyMnnPackage(packageId: String) {
        if (_uiState.value.isTestingMnn) return
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingMnn = true, error = null, message = null) }
            val state = _uiState.value
            val result = localMnnVlmService.verifyPackageWithTestInference(
                packageId = packageId,
                backend = state.mnnBackend,
                imageSize = state.thumbSize.coerceIn(336, 512)
            )
            if (result.isSuccess) {
                _uiState.update {
                    it.copy(
                        isTestingMnn = false,
                        message = result.getOrThrow()
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isTestingMnn = false,
                        error = result.exceptionOrNull()?.message ?: "MNN 测试推理失败"
                    )
                }
            }
        }
    }

    fun dismissNormalizationReport() {
        _uiState.update { it.copy(showNormalizationReport = false) }
    }

    fun runDatabaseTaxonomyNormalization() {
        if (_uiState.value.isNormalizingTaxonomy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isNormalizingTaxonomy = true, error = null, message = null) }
            runCatching {
                taskRepository.normalizeAllDatabaseTaxonomy()
            }.onSuccess { summary ->
                val msg = when {
                    summary.mergedRuleCount > 0 ->
                        "规范化完成：归并 ${summary.mergedRuleCount} 组路径，更新 ${summary.updatedImages} 张图片"
                    !summary.aiError.isNullOrBlank() ->
                        "确定性规则未命中合并，且 AI 仲裁调用失败（请查看详情报告）"
                    else ->
                        "已扫描 ${summary.uniquePathsBefore} 个路径，未发现需合并项（点击查看详情报告）"
                }
                _uiState.update {
                    it.copy(
                        isNormalizingTaxonomy = false,
                        lastNormalizationSummary = summary,
                        showNormalizationReport = true,
                        message = msg
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isNormalizingTaxonomy = false,
                        error = "分类规范化失败：${e.message}"
                    )
                }
            }
        }
    }
    
    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null) }
    }

    fun applyAlbumsRoot(value: String) {
        _uiState.update { it.copy(albumsRoot = value.trim()) }
        saveConfig(immediate = true)
    }

    fun updateAlbumsRoot(value: String) {
        _uiState.update { it.copy(albumsRoot = value) }
        saveConfig()
    }

    fun updateOutputAlbums(value: Boolean) {
        _uiState.update { it.copy(outputAlbums = value) }
        saveConfig()
    }

    fun updateMoveMode(value: String) {
        _uiState.update { it.copy(moveMode = value) }
        saveConfig()
    }

    // ==================== 存储体检、分项清理与数据导出 (v2.0) ====================

    fun refreshStorageHealth() {
        if (_uiState.value.isScanningStorage) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningStorage = true) }
            val snapshot = runCatching { storageMaintenanceService.inspectStorageAndHealth() }.getOrNull()
            _uiState.update {
                it.copy(
                    isScanningStorage = false,
                    storageHealth = snapshot ?: it.storageHealth
                )
            }
        }
    }

    fun runGranularCleanup(options: com.example.albumassistant.data.service.CleanupOptions) {
        if (_uiState.value.isRunningCleanup) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningCleanup = true, error = null, message = null) }
            runCatching {
                storageMaintenanceService.executeCleanup(options)
            }.onSuccess { report ->
                val updated = runCatching { storageMaintenanceService.inspectStorageAndHealth() }.getOrNull()
                _uiState.update {
                    it.copy(
                        isRunningCleanup = false,
                        storageHealth = updated ?: it.storageHealth,
                        message = report.toSummaryText()
                    )
                }
                refreshOnnxPackages()
                refreshMnnPackages()
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isRunningCleanup = false,
                        error = "分项清理失败: ${e.message}"
                    )
                }
            }
        }
    }

    fun updateCoilCacheLimitMb(limitMb: Int) {
        storageMaintenanceService.setCoilDiskCacheLimitMb(limitMb)
        _uiState.update { state ->
            state.copy(
                storageHealth = state.storageHealth?.copy(coilCacheLimitMb = limitMb),
                message = "缩略图磁盘缓存上限已设为 ${limitMb} MB（重启应用后生效）"
            )
        }
    }

    fun updateAutoCleanTempEnabled(enabled: Boolean) {
        storageMaintenanceService.setAutoCleanTempEnabled(enabled)
        _uiState.update { state ->
            state.copy(
                storageHealth = state.storageHealth?.copy(autoCleanStaleTempEnabled = enabled),
                message = if (enabled) "已开启启动时自动清理 7 天以上临时预览/解码残留" else "已关闭启动自动清理临时文件"
            )
        }
    }

    /**
     * 清除所有数据库结果（支持先自动备份一份 JSON 快照防误删）
     */
    fun clearAllResults(autoBackupFirst: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            try {
                var backupNote = ""
                if (autoBackupFirst) {
                    val downloadDir = android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS
                    )
                    val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault())
                        .format(java.util.Date())
                    val snapshotFile = java.io.File(downloadDir, "album_assistant_auto_snapshot_$stamp.json")
                    val snapResult = databaseBackupService.exportToLocal(
                        file = snapshotFile,
                        options = currentBackupExportOptions()
                    )
                    if (snapResult.isSuccess) {
                        backupNote = "（已自动备份快照：${snapshotFile.name}）"
                    }
                }
                fileRepository.deleteAllResults()
                val updated = runCatching { storageMaintenanceService.inspectStorageAndHealth() }.getOrNull()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        storageHealth = updated ?: it.storageHealth,
                        message = "已清除所有数据库记录$backupNote"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "清除失败: ${e.message}") }
            }
        }
    }

    /**
     * 清理无效记录 (文件不存在)
     */
    fun cleanupInvalidRecords() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                val count = fileRepository.cleanupInvalidRecords()
                val updated = runCatching { storageMaintenanceService.inspectStorageAndHealth() }.getOrNull()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        storageHealth = updated ?: it.storageHealth,
                        message = "已清理 $count 条无效记录"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = "清理失败: ${e.message}"
                    )
                }
            }
        }
    }
    
    /**
     * 重置所有文件的"已整理"状态 (organized = false)
     * 用于在删除整理后的文件后，重新触发整理
     */
    fun resetOrganizedStatus() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                fileRepository.resetOrganizedStatus()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        message = "已重置整理状态，现在可以重新运行整理任务"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = "重置失败: ${e.message}"
                    )
                }
            }
        }
    }

    fun backfillPhantomTankMainTag() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            try {
                val count = fileRepository.backfillPhantomTankTagFromMetadata()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        message = if (count > 0) "已为 $count 条历史记录补齐幻影坦克标签" else "未发现需要补齐的历史记录"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "补齐失败: ${e.message}") }
            }
        }
    }

    fun updateBackupLocalPath(value: String) {
        _uiState.update { it.copy(backupLocalPath = value) }
    }

    fun updateBackupIncludeTagRules(value: Boolean) {
        _uiState.update { it.copy(backupIncludeTagRules = value) }
    }

    fun updateBackupIncludeCustomSkills(value: Boolean) {
        _uiState.update { it.copy(backupIncludeCustomSkills = value) }
    }

    fun updateBackupIncludeAppConfig(value: Boolean) {
        _uiState.update { it.copy(backupIncludeAppConfig = value) }
    }

    fun updateBackupSanitizeSecrets(value: Boolean) {
        _uiState.update { it.copy(backupSanitizeSecrets = value) }
    }

    fun updateBackupImportMergeMode(merge: Boolean) {
        _uiState.update { it.copy(backupImportMergeMode = merge) }
    }

    private fun currentBackupExportOptions(): com.example.albumassistant.data.service.BackupExportOptions {
        val state = _uiState.value
        return com.example.albumassistant.data.service.BackupExportOptions(
            includeTagRules = state.backupIncludeTagRules,
            includeCustomSkills = state.backupIncludeCustomSkills,
            includeAppConfig = state.backupIncludeAppConfig,
            sanitizeSecrets = state.backupSanitizeSecrets,
            includeTagOriginBackup = true
        )
    }

    fun updateBackupFormat(value: String) {
        val next = if (value.equals("db", ignoreCase = true)) "db" else "json"
        _uiState.update { state ->
            val localPath = state.backupLocalPath.trim()
            val remotePath = state.webdavRemotePath.trim()
            state.copy(
                backupFormat = next,
                backupLocalPath = suggestPathWithExt(localPath, next),
                webdavRemotePath = suggestRemoteWithExt(remotePath, next)
            )
        }
    }

    fun updateWebDavUrl(value: String) {
        _uiState.update { it.copy(webdavUrl = value) }
    }

    fun updateWebDavUsername(value: String) {
        _uiState.update { it.copy(webdavUsername = value) }
    }

    fun updateWebDavPassword(value: String) {
        _uiState.update { it.copy(webdavPassword = value) }
    }

    fun updateWebDavRemotePath(value: String) {
        _uiState.update { it.copy(webdavRemotePath = value) }
    }

    fun exportDbBackupToLocal() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            try {
                val state = _uiState.value
                val path = state.backupLocalPath.trim()
                val file = if (path.isNotEmpty()) {
                    java.io.File(path)
                } else {
                    databaseBackupService.defaultBackupFile(state.backupFormat)
                }
                val result = if (state.backupFormat == "db") {
                    databaseBackupService.exportDbFileToLocal(file)
                } else {
                    databaseBackupService.exportToLocal(file, currentBackupExportOptions())
                }
                if (result.isSuccess) {
                    val sanitizeNote = if (state.backupFormat == "json" && state.backupIncludeAppConfig) {
                        if (state.backupSanitizeSecrets) "（已脱敏，不含密钥）" else "（含私密密钥，请妥善保管）"
                    } else ""
                    _uiState.update {
                        it.copy(isSaving = false, message = "备份已导出：${result.getOrNull()?.absolutePath}$sanitizeNote")
                    }
                } else {
                    _uiState.update { it.copy(isSaving = false, error = result.exceptionOrNull()?.message ?: "导出失败") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "导出失败: ${e.message}") }
            }
        }
    }

    fun exportDbBackupToUri(uri: android.net.Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            val result = databaseBackupService.exportToUri(uri, currentBackupExportOptions())
            if (result.isSuccess) {
                val info = result.getOrThrow()
                val sanitizeNote = if (info.hasAppConfig && info.sanitized) "（配置已脱敏）" else ""
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        message = "已导出 v${info.version} 备份：${info.imageCount} 张图片、${info.taskCount} 条任务$sanitizeNote"
                    )
                }
            } else {
                _uiState.update {
                    it.copy(isSaving = false, error = result.exceptionOrNull()?.message ?: "导出失败")
                }
            }
        }
    }

    fun importDbBackupFromLocal() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            try {
                val state = _uiState.value
                val path = state.backupLocalPath.trim()
                val file = if (path.isNotEmpty()) {
                    java.io.File(path)
                } else {
                    databaseBackupService.defaultBackupFile(state.backupFormat)
                }
                val result = databaseBackupService.importFromLocal(
                    file = file,
                    mergeMode = state.backupImportMergeMode,
                    restoreExtras = true
                )
                if (result.isSuccess) {
                    val report = result.getOrThrow()
                    if (report.restoredAppConfig || report.restoredTagRules) {
                        loadConfig()
                    }
                    refreshStorageHealth()
                    _uiState.update { it.copy(isSaving = false, message = report.toSummaryText()) }
                } else {
                    _uiState.update { it.copy(isSaving = false, error = result.exceptionOrNull()?.message ?: "导入失败") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "导入失败: ${e.message}") }
            }
        }
    }

    fun importDbBackupFromUri(uri: android.net.Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            val result = databaseBackupService.importFromUri(
                uri = uri,
                mergeMode = _uiState.value.backupImportMergeMode,
                restoreExtras = true
            )
            if (result.isSuccess) {
                val report = result.getOrThrow()
                if (report.restoredAppConfig || report.restoredTagRules) {
                    loadConfig()
                }
                refreshStorageHealth()
                _uiState.update { it.copy(isSaving = false, message = report.toSummaryText()) }
            } else {
                _uiState.update {
                    it.copy(isSaving = false, error = result.exceptionOrNull()?.message ?: "从文件恢复失败")
                }
            }
        }
    }

    fun exportCsvToUri(uri: android.net.Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            val result = databaseBackupService.exportCsvToUri(uri)
            if (result.isSuccess) {
                _uiState.update {
                    it.copy(isSaving = false, message = "已导出 Excel 兼容 CSV 表格（共 ${result.getOrThrow()} 条记录）")
                }
            } else {
                _uiState.update {
                    it.copy(isSaving = false, error = result.exceptionOrNull()?.message ?: "CSV 导出失败")
                }
            }
        }
    }

    fun exportMarkdownReportToUri(uri: android.net.Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            val result = databaseBackupService.exportMarkdownReportToUri(uri)
            if (result.isSuccess) {
                _uiState.update {
                    it.copy(isSaving = false, message = "已导出 Markdown 全库分析报告（.md）")
                }
            } else {
                _uiState.update {
                    it.copy(isSaving = false, error = result.exceptionOrNull()?.message ?: "Markdown 报告导出失败")
                }
            }
        }
    }

    fun uploadDbBackupToWebDav() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            try {
                val state = _uiState.value
                if (state.webdavUrl.isBlank() || state.webdavUsername.isBlank() || state.webdavPassword.isBlank() || state.webdavRemotePath.isBlank()) {
                    _uiState.update { it.copy(isSaving = false, error = "请填写完整 WebDAV 信息") }
                    return@launch
                }
                val result = if (state.backupFormat == "db") {
                    val tmp = databaseBackupService.exportDbFileToLocal(databaseBackupService.defaultBackupFile("db")).getOrThrow()
                    val bytes = tmp.readBytes()
                    webDavService.uploadBytes(
                        baseUrl = state.webdavUrl,
                        username = state.webdavUsername,
                        password = state.webdavPassword,
                        remotePath = state.webdavRemotePath,
                        content = bytes,
                        contentType = "application/octet-stream"
                    )
                } else {
                    val json = databaseBackupService.exportAsJsonText(currentBackupExportOptions())
                    webDavService.uploadText(
                        baseUrl = state.webdavUrl,
                        username = state.webdavUsername,
                        password = state.webdavPassword,
                        remotePath = state.webdavRemotePath,
                        content = json
                    )
                }
                if (result.isSuccess) {
                    _uiState.update { it.copy(isSaving = false, message = "已上传到 WebDAV：${state.webdavRemotePath}") }
                } else {
                    _uiState.update { it.copy(isSaving = false, error = result.exceptionOrNull()?.message ?: "WebDAV 上传失败") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "WebDAV 上传失败: ${e.message}") }
            }
        }
    }

    fun downloadDbBackupFromWebDav() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            try {
                val state = _uiState.value
                if (state.webdavUrl.isBlank() || state.webdavUsername.isBlank() || state.webdavPassword.isBlank() || state.webdavRemotePath.isBlank()) {
                    _uiState.update { it.copy(isSaving = false, error = "请填写完整 WebDAV 信息") }
                    return@launch
                }
                if (state.backupFormat == "db") {
                    val download = webDavService.downloadBytes(
                        baseUrl = state.webdavUrl,
                        username = state.webdavUsername,
                        password = state.webdavPassword,
                        remotePath = state.webdavRemotePath
                    )
                    if (download.isFailure) {
                        _uiState.update { it.copy(isSaving = false, error = download.exceptionOrNull()?.message ?: "WebDAV 下载失败") }
                        return@launch
                    }
                    val path = state.backupLocalPath.trim()
                    val target = if (path.isNotEmpty()) java.io.File(path) else databaseBackupService.defaultBackupFile("db")
                    target.parentFile?.mkdirs()
                    target.writeBytes(download.getOrThrow())
                    val report = databaseBackupService.restoreDbFileFromLocalDetailed(
                        file = target,
                        mergeMode = state.backupImportMergeMode
                    )
                    refreshStorageHealth()
                    _uiState.update {
                        it.copy(isSaving = false, message = "WebDAV DB 热恢复成功 · ${report.toSummaryText()}")
                    }
                } else {
                    val download = webDavService.downloadText(
                        baseUrl = state.webdavUrl,
                        username = state.webdavUsername,
                        password = state.webdavPassword,
                        remotePath = state.webdavRemotePath
                    )
                    if (download.isFailure) {
                        _uiState.update { it.copy(isSaving = false, error = download.exceptionOrNull()?.message ?: "WebDAV 下载失败") }
                        return@launch
                    }
                    val report = databaseBackupService.importFromJsonDetailed(
                        json = download.getOrThrow(),
                        mergeMode = state.backupImportMergeMode,
                        restoreExtras = true
                    )
                    if (report.restoredAppConfig || report.restoredTagRules) {
                        loadConfig()
                    }
                    refreshStorageHealth()
                    _uiState.update { it.copy(isSaving = false, message = "WebDAV ${report.toSummaryText()}") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "WebDAV 导入失败: ${e.message}") }
            }
        }
    }

    private fun suggestPathWithExt(path: String, format: String): String {
        val ext = if (format == "db") "db" else "json"
        if (path.isBlank()) {
            val downloadDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            return java.io.File(downloadDir, "album_assistant_db_backup.$ext").absolutePath
        }
        val file = java.io.File(path)
        val name = file.nameWithoutExtension
        val parent = file.parentFile ?: return path
        return java.io.File(parent, "$name.$ext").absolutePath
    }

    private fun suggestRemoteWithExt(path: String, format: String): String {
        val ext = if (format == "db") "db" else "json"
        if (path.isBlank()) return "album_assistant/album_assistant_db_backup.$ext"
        val slash = path.lastIndexOf('/')
        val dir = if (slash >= 0) path.substring(0, slash + 1) else ""
        val fileName = if (slash >= 0) path.substring(slash + 1) else path
        val stem = fileName.substringBeforeLast('.', fileName)
        return "$dir$stem.$ext"
    }
    
    /**
     * 加载配置
     */
    private fun loadConfig() {
        viewModelScope.launch {
            try {
                val config = configRepository.loadConfig()
                // 将配置组干净拆分为「大模型」与「决策模型」两个独立槽，兼容旧版无损迁移
                var profiles = config.apiProfiles
                val existingLlm = profiles.filter { ApiProfile.isGenerativeProvider(it.safeProvider) }
                val existingDecision = profiles.filter { ApiProfile.isDecisionProvider(it.safeProvider) }

                if (existingLlm.isEmpty()) {
                    val migratedLlm = if (ApiProfile.isGenerativeProvider(config.provider)) {
                        ApiProfile(
                            name = ApiProfile.shortBadgeFor(config.provider),
                            provider = config.provider,
                            baseUrl = config.modelBaseUrl.ifBlank { ApiProfile.defaultBaseUrlFor(config.provider) },
                            apiKey = config.apiKey,
                            modelName = config.modelName.ifBlank { ApiProfile.defaultModelFor(config.provider) }
                        )
                    } else {
                        ApiProfile.createForProvider(ApiProfile.PROVIDER_OPENAI)
                    }
                    profiles = profiles + migratedLlm
                }

                if (existingDecision.isEmpty()) {
                    val migratedDecision = if (ApiProfile.isDecisionProvider(config.provider)) {
                        ApiProfile(
                            name = ApiProfile.shortBadgeFor(config.provider),
                            provider = config.provider,
                            baseUrl = config.modelBaseUrl.ifBlank { ApiProfile.defaultBaseUrlFor(config.provider) },
                            apiKey = config.apiKey,
                            modelName = config.modelName.ifBlank { ApiProfile.defaultModelFor(config.provider) }
                        )
                    } else {
                        ApiProfile.createForProvider(ApiProfile.PROVIDER_GEMINI_DECISIONS)
                    }
                    profiles = profiles + migratedDecision
                }

                val activeLlm = profiles.find { it.id == config.activeProfileId && ApiProfile.isGenerativeProvider(it.safeProvider) }
                    ?: profiles.first { ApiProfile.isGenerativeProvider(it.safeProvider) }
                val activeDecision = profiles.find { it.id == config.decisionProfileId && ApiProfile.isDecisionProvider(it.safeProvider) }
                    ?: profiles.first { ApiProfile.isDecisionProvider(it.safeProvider) }
                
                _uiState.update {
                    it.copy(
                        serverUrl = config.serverUrl,
                        sourceMode = config.sourceMode,
                        alistUrl = config.alistUrl,
                        alistUsername = config.alistUsername,
                        alistPassword = config.alistPassword,
                        alistToken = config.alistToken,
                        aiRunMode = config.aiRunMode,
                        provider = activeLlm.safeProvider,
                        modelBaseUrl = activeLlm.safeBaseUrl,
                        apiKey = activeLlm.safeApiKey,
                        modelName = activeLlm.safeModelName,
                        decisionProvider = activeDecision.safeProvider,
                        decisionBaseUrl = activeDecision.safeBaseUrl,
                        decisionApiKey = activeDecision.safeApiKey,
                        decisionModelName = activeDecision.safeModelName,
                        customPrompt = config.customPrompt,
                        batchSize = config.batchSize,
                        concurrency = config.concurrency,
                        thumbSize = config.thumbSize,
                        skipProcessed = config.skipProcessed,
                        fastMode = config.fastMode,
                        taskMode = config.taskMode,
                        timeoutSeconds = config.timeoutSeconds,
                        maxRetries = config.maxRetries,
                        blurNsfw = config.blurNsfw,
                        nsfwThreshold = config.nsfwThreshold,
                        subcategoryDepth = config.subcategoryDepth,
                        enableSearchPoster = config.enableSearchPoster,
                        enableSlideshow = config.enableSlideshow,
                        slideshowInterval = config.slideshowInterval,
                        viewerBackground = config.viewerBackground,
                        themePalette = config.themePalette,
                        tileStreamDensity = config.tileStreamDensity,
                        appLanguage = config.appLanguage,
                        posterHideNsfw = config.posterHideNsfw,
                        posterIncludeAlist = config.posterIncludeAlist,
                        aiBackground = config.aiBackground,
                        gifSampleFps = config.gifSampleFps,
                        videoSampleFrames = com.example.albumassistant.data.service.VideoMediaHelper.normalizeFrameCount(config.videoSampleFrames),
                        videoSampleStrategy = com.example.albumassistant.data.service.VideoMediaHelper.normalizeStrategy(config.videoSampleStrategy),
                        albumsRoot = config.albumsRoot,
                        outputAlbums = config.outputAlbums,
                        moveMode = config.moveMode,
                        enablePhantomTankDetection = config.enablePhantomTankDetection,
                        viewMode = config.viewMode,
                        enableRenameByRules = config.enableRenameByRules,
                        renameIncludeCategory = config.renameIncludeCategory,
                        renameIncludeSubcategory = config.renameIncludeSubcategory,
                        renameIncludeTags = config.renameIncludeTags,
                        renameIncludeResolution = config.renameIncludeResolution,
                        renameIncludeNsfw = config.renameIncludeNsfw,
                        renameIncludeTime = config.renameIncludeTime,
                        renameSubcategoryLevels = config.renameSubcategoryLevels,
                        renameTagsMaxCount = config.renameTagsMaxCount,
                        renameOrder = config.renameOrder,
                        renamePhantomTagSource = config.renamePhantomTagSource,
                        rootEnabled = config.rootEnabled,
                        apiProfiles = profiles,
                        activeProfileId = activeLlm.id,
                        enableTwoStageRouting = config.aiRunMode == ApiProfile.AI_RUN_MODE_TWO_STAGE,
                        twoStageStrategy = com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(config.twoStageStrategy),
                        decisionProfileId = activeDecision.id,
                        detailCategories = config.detailCategories.ifEmpty {
                            com.example.albumassistant.data.service.DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES
                        },
                        activeOnnxPackageId = config.activeOnnxPackageId,
                        enableLocalOnnxPreScreen = config.enableLocalOnnxPreScreen,
                        onnxTagRules = config.onnxTagRules,
                        localOfflineEngine = config.localOfflineEngine,
                        activeMnnPackageId = config.activeMnnPackageId,
                        mnnBackend = config.mnnBackend,
                        mnnImageSize = config.mnnImageSize,
                        enableTaxonomyNormalization = config.enableTaxonomyNormalization
                    )
                }
                // 同步 RootUtils 的开关状态
                com.example.albumassistant.data.utils.RootUtils.isRootEnabled = _uiState.value.rootEnabled
            } catch (e: Exception) {
                // 使用默认值
            }
        }
    }
    
    /**
     * 主框架常驻保活期间，相册/搜索/隐私空间会直接修改 viewMode、viewerBackground 等配置；
     * 持续同步外部变更到 SettingsUiState，彻底防止在设置页改主题色时把旧状态写回覆盖！
     */
    private fun observeExternalConfigMutations() {
        viewModelScope.launch {
            configRepository.configFlow.collect { config ->
                if (pendingSaveJob?.isActive == true) return@collect
                _uiState.update { cur ->
                    if (cur.viewMode == config.viewMode &&
                        cur.viewerBackground == config.viewerBackground &&
                        cur.posterIncludeAlist == config.posterIncludeAlist &&
                        cur.nsfwThreshold == config.nsfwThreshold &&
                        cur.alistToken == config.alistToken
                    ) {
                        cur
                    } else {
                        cur.copy(
                            viewMode = config.viewMode,
                            viewerBackground = config.viewerBackground,
                            posterIncludeAlist = config.posterIncludeAlist,
                            nsfwThreshold = config.nsfwThreshold,
                            alistToken = config.alistToken
                        )
                    }
                }
            }
        }
    }

    /**
     * 保存配置
     */
    private fun saveConfig(immediate: Boolean = false) {
        pendingSaveJob?.cancel()
        pendingSaveJob = viewModelScope.launch {
            // 高频输入（文本框/滑块）场景下合并写入，减少 DataStore 抖动
            if (!immediate) delay(180)
            _uiState.update { it.copy(isSaving = true) }
            try {
                // 保留非设置页独占管理的字段（含 viewMode），避免改主题色/设置项把相册视图重置为旧状态
                val currentConfig = configRepository.loadConfig()
                val newConfig = _uiState.value.toConfig().copy(
                    viewMode = currentConfig.viewMode,
                    lastRunVersionCode = currentConfig.lastRunVersionCode,
                    favoriteFolders = currentConfig.favoriteFolders,
                    favoriteImages = currentConfig.favoriteImages,
                    gallerySortBy = currentConfig.gallerySortBy,
                    gallerySortOrder = currentConfig.gallerySortOrder
                )
                configRepository.saveConfig(newConfig)
                _uiState.update { it.copy(isSaving = false) }
            } catch (e: Exception) {
                if (e is CancellationException) {
                    // 防抖保存被新输入取消属于预期行为，不向 UI 抛错
                    _uiState.update { it.copy(isSaving = false) }
                    return@launch
                }
                _uiState.update { it.copy(isSaving = false, error = e.message) }
            }
        }
    }
    
    // 更新函数
    fun updateServerUrl(value: String) {
        _uiState.update { it.copy(serverUrl = value) }
        saveConfig()
    }
    
    fun updateSourceMode(value: String) {
        _uiState.update { it.copy(sourceMode = value) }
        alistAutoSyncService.setAlistSourceActive(value.equals("alist", ignoreCase = true))
        saveConfig()
    }
    
    fun updateAlistUrl(value: String) {
        _uiState.update { it.copy(alistUrl = value) }
        saveConfig()
    }
    
    fun updateAlistUsername(value: String) {
        _uiState.update { it.copy(alistUsername = value) }
        saveConfig()
    }
    
    fun updateAlistPassword(value: String) {
        _uiState.update { it.copy(alistPassword = value) }
        saveConfig()
    }
    
    fun updateAlistToken(value: String) {
        _uiState.update { it.copy(alistToken = value) }
        saveConfig()
    }
    
    // updateSourceMode removed (duplicate)
    
    fun updateModelBaseUrl(value: String) {
        _uiState.update { it.copy(modelBaseUrl = value, connectionProbe = null) }
        syncCurrentToActiveProfile()
        saveConfig()
    }
    
    fun updateApiKey(value: String) {
        _uiState.update { it.copy(apiKey = value, connectionProbe = null) }
        syncCurrentToActiveProfile()
        saveConfig()
    }
    
    fun updateModelName(value: String) {
        _uiState.update { it.copy(modelName = value, connectionProbe = null) }
        syncCurrentToActiveProfile()
        saveConfig()
    }
    
    fun updateCustomPrompt(value: String) {
        _uiState.update { it.copy(customPrompt = value) }
        saveConfig()
    }
    
    fun updateBatchSize(value: Int) {
        _uiState.update { it.copy(batchSize = value) }
        saveConfig()
    }
    
    fun updateConcurrency(value: Int) {
        _uiState.update { it.copy(concurrency = value) }
        saveConfig()
    }
    
    fun updateThumbSize(value: Int) {
        _uiState.update { it.copy(thumbSize = value) }
        saveConfig()
    }
    
    fun updateSkipProcessed(value: Boolean) {
        _uiState.update { it.copy(skipProcessed = value) }
        saveConfig()
    }
    
    fun updateFastMode(value: Boolean) {
        _uiState.update { it.copy(fastMode = value) }
        saveConfig()
    }
    
    fun updateTaskMode(value: String) {
        _uiState.update { it.copy(taskMode = value) }
        saveConfig()
    }
    
    fun updateBlurNsfw(value: Boolean) {
        _uiState.update { it.copy(blurNsfw = value) }
        saveConfig()
    }
    
    fun updateNsfwThreshold(value: Float) {
        _uiState.update { it.copy(nsfwThreshold = value) }
        saveConfig()
    }
    
    fun updateSubcategoryDepth(value: Int) {
        _uiState.update { it.copy(subcategoryDepth = value) }
        saveConfig()
    }
    
    fun updateTimeoutSeconds(value: Int) {
        _uiState.update { it.copy(timeoutSeconds = value) }
        saveConfig()
    }
    
    fun updateMaxRetries(value: Int) {
        _uiState.update { it.copy(maxRetries = value) }
        saveConfig()
    }

    fun updateEnableSearchPoster(value: Boolean) {
        _uiState.update { it.copy(enableSearchPoster = value) }
        saveConfig()
    }
    
    fun updateEnableSlideshow(value: Boolean) {
        _uiState.update { it.copy(enableSlideshow = value) }
        saveConfig()
    }
    
    fun updateSlideshowInterval(value: Long) {
        _uiState.update { it.copy(slideshowInterval = value) }
        saveConfig()
    }
    
    fun updateViewerBackground(value: String) {
        configRepository.updateThemeOptimistically(viewerBackground = value)
        _uiState.update { it.copy(viewerBackground = value) }
        saveConfig(immediate = true)
    }

    fun updateAppLanguage(value: String) {
        val normalized = com.example.albumassistant.ui.i18n.AppLanguage.normalize(value)
        configRepository.updateThemeOptimistically(appLanguage = normalized)
        _uiState.update { it.copy(appLanguage = normalized) }
        saveConfig(immediate = true)
    }
    
    fun updatePosterHideNsfw(value: Boolean) {
        _uiState.update { it.copy(posterHideNsfw = value) }
        saveConfig()
    }

    fun updatePosterIncludeAlist(value: Boolean) {
        _uiState.update { it.copy(posterIncludeAlist = value) }
        saveConfig()
    }

    fun updateAiBackground(value: String) {
        _uiState.update { it.copy(aiBackground = value) }
        saveConfig()
    }
    
    fun updateEnablePhantomTankDetection(value: Boolean) {
        _uiState.update { it.copy(enablePhantomTankDetection = value) }
        saveConfig()
    }

    fun updateGifSampleFps(value: Float) {
        _uiState.update { it.copy(gifSampleFps = value.coerceIn(0.5f, 12f)) }
        saveConfig()
    }

    fun updateVideoSampleFrames(value: Int) {
        val norm = com.example.albumassistant.data.service.VideoMediaHelper.normalizeFrameCount(value)
        _uiState.update { it.copy(videoSampleFrames = norm) }
        saveConfig()
    }

    fun updateVideoSampleStrategy(value: String) {
        val norm = com.example.albumassistant.data.service.VideoMediaHelper.normalizeStrategy(value)
        _uiState.update { it.copy(videoSampleStrategy = norm) }
        saveConfig()
    }

    fun updateEnableRenameByRules(value: Boolean) {
        _uiState.update { it.copy(enableRenameByRules = value) }
        saveConfig()
    }

    fun updateRenameIncludeCategory(value: Boolean) {
        _uiState.update { it.copy(renameIncludeCategory = value) }
        saveConfig()
    }

    fun updateRenameIncludeSubcategory(value: Boolean) {
        _uiState.update { it.copy(renameIncludeSubcategory = value) }
        saveConfig()
    }

    fun updateRenameIncludeTags(value: Boolean) {
        _uiState.update { it.copy(renameIncludeTags = value) }
        saveConfig()
    }

    fun updateRenameIncludeResolution(value: Boolean) {
        _uiState.update { it.copy(renameIncludeResolution = value) }
        saveConfig()
    }

    fun updateRenameIncludeNsfw(value: Boolean) {
        _uiState.update { it.copy(renameIncludeNsfw = value) }
        saveConfig()
    }

    fun updateRenameIncludeTime(value: Boolean) {
        _uiState.update { it.copy(renameIncludeTime = value) }
        saveConfig()
    }

    fun updateRenameSubcategoryLevels(value: Int) {
        _uiState.update { it.copy(renameSubcategoryLevels = value.coerceIn(1, 3)) }
        saveConfig()
    }

    fun updateRenameTagsMaxCount(value: Int) {
        _uiState.update { it.copy(renameTagsMaxCount = value.coerceIn(1, 12)) }
        saveConfig()
    }

    fun updateRenameOrder(value: List<String>) {
        _uiState.update { it.copy(renameOrder = value) }
        saveConfig()
    }

    fun updateRenamePhantomTagSource(value: String) {
        _uiState.update { it.copy(renamePhantomTagSource = if (value == "black") "black" else "white") }
        saveConfig()
    }

    fun updateRootEnabled(value: Boolean) {
        _uiState.update { it.copy(rootEnabled = value) }
        // 同步更新 RootUtils 的开关
        com.example.albumassistant.data.utils.RootUtils.isRootEnabled = value
        if (!value) {
            com.example.albumassistant.data.utils.RootUtils.clearCache()
        }
        saveConfig()
    }
    
    // === API 配置组管理 ===
    
    fun updateAiRunMode(mode: String) {
        _uiState.update {
            it.copy(
                aiRunMode = mode,
                enableTwoStageRouting = mode == ApiProfile.AI_RUN_MODE_TWO_STAGE
            )
        }
        saveConfig(immediate = true)
    }

    fun addProfile(profile: ApiProfile) {
        syncCurrentToActiveProfile()
        syncCurrentToDecisionProfile()
        val profiles = _uiState.value.apiProfiles + profile
        _uiState.update { it.copy(apiProfiles = profiles) }
        if (ApiProfile.isDecisionProvider(profile.safeProvider)) {
            selectDecisionProfile(profile.id)
        } else {
            selectProfile(profile.id)
        }
    }
    
    fun deleteProfile(profileId: String) {
        val current = _uiState.value
        val target = current.apiProfiles.find { it.id == profileId } ?: return
        val isDec = ApiProfile.isDecisionProvider(target.safeProvider)
        val sameBucket = current.apiProfiles.filter { ApiProfile.isDecisionProvider(it.safeProvider) == isDec }
        if (sameBucket.size <= 1) return // 每组至少保留 1 个配置

        val profiles = current.apiProfiles.filter { it.id != profileId }
        _uiState.update { it.copy(apiProfiles = profiles) }
        if (!isDec && current.activeProfileId == profileId) {
            profiles.firstOrNull { ApiProfile.isGenerativeProvider(it.safeProvider) }?.let { selectProfile(it.id) }
        } else if (isDec && current.decisionProfileId == profileId) {
            profiles.firstOrNull { ApiProfile.isDecisionProvider(it.safeProvider) }?.let { selectDecisionProfile(it.id) }
        } else {
            saveConfig(immediate = true)
        }
    }
    
    fun selectProfile(profileId: String) {
        syncCurrentToActiveProfile()

        val state = _uiState.value
        val profile = state.apiProfiles.find { it.id == profileId && ApiProfile.isGenerativeProvider(it.safeProvider) } ?: return
        _uiState.update {
            it.copy(
                activeProfileId = profileId,
                provider = profile.safeProvider,
                modelBaseUrl = profile.safeBaseUrl,
                apiKey = profile.safeApiKey,
                modelName = profile.safeModelName,
                models = emptyList(),
                connectionProbe = null
            )
        }
        saveConfig(immediate = true)
    }

    fun selectDecisionProfile(profileId: String) {
        syncCurrentToDecisionProfile()
        val state = _uiState.value
        val profile = state.apiProfiles.find { it.id == profileId && ApiProfile.isDecisionProvider(it.safeProvider) } ?: return
        _uiState.update {
            it.copy(
                decisionProfileId = profileId,
                decisionProvider = profile.safeProvider,
                decisionBaseUrl = profile.safeBaseUrl,
                decisionApiKey = profile.safeApiKey,
                decisionModelName = profile.safeModelName,
                decisionModels = emptyList(),
                decisionConnectionProbe = null
            )
        }
        saveConfig(immediate = true)
    }

    fun updateDecisionProvider(value: String) {
        _uiState.update { state ->
            val knownDefaultUrls = ApiProfile.CLOUD_DECISION_PROVIDERS.map { ApiProfile.defaultBaseUrlFor(it) }.toSet()
            val knownDefaultModels = ApiProfile.CLOUD_DECISION_PROVIDERS.map { ApiProfile.defaultModelFor(it) }.toSet()
            val nextBaseUrl = if (state.decisionBaseUrl.isBlank() || state.decisionBaseUrl in knownDefaultUrls) {
                ApiProfile.defaultBaseUrlFor(value)
            } else state.decisionBaseUrl
            val nextModelName = if (state.decisionModelName.isBlank() || state.decisionModelName in knownDefaultModels) {
                ApiProfile.defaultModelFor(value)
            } else state.decisionModelName
            state.copy(
                decisionProvider = value,
                decisionBaseUrl = nextBaseUrl,
                decisionModelName = nextModelName,
                decisionModels = emptyList(),
                decisionConnectionProbe = null
            )
        }
        syncCurrentToDecisionProfile()
        saveConfig(immediate = true)
    }

    fun updateDecisionBaseUrl(value: String) {
        _uiState.update { it.copy(decisionBaseUrl = value, decisionConnectionProbe = null) }
        syncCurrentToDecisionProfile()
        saveConfig()
    }

    fun updateDecisionApiKey(value: String) {
        _uiState.update { it.copy(decisionApiKey = value, decisionConnectionProbe = null) }
        syncCurrentToDecisionProfile()
        saveConfig()
    }

    fun updateDecisionModelName(value: String) {
        _uiState.update { it.copy(decisionModelName = value, decisionConnectionProbe = null) }
        syncCurrentToDecisionProfile()
        saveConfig()
    }

    fun fetchDecisionModels() {
        val state = _uiState.value
        if (state.decisionApiKey.isBlank()) {
            _uiState.update { it.copy(error = "请先填写决策模型的 API Key") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            val result = aiClassificationService.fetchModels(
                baseUrl = state.decisionBaseUrl,
                apiKey = state.decisionApiKey,
                provider = state.decisionProvider
            )
            if (result.isSuccess) {
                val models = result.getOrNull() ?: emptyList()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        decisionModels = models,
                        message = if (models.isNotEmpty()) "成功获取 ${models.size} 个模型" else "未找到可用模型"
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = result.exceptionOrNull()?.message ?: "获取模型失败"
                    )
                }
            }
        }
    }

    fun testDecisionConnection() {
        val state = _uiState.value
        if (state.isTestingDecisionConnection) return
        if (state.decisionApiKey.isBlank()) {
            _uiState.update { it.copy(error = "请先填写决策模型 API Key 再测试连接") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingDecisionConnection = true, decisionConnectionProbe = null, error = null, message = null) }
            val probe = aiClassificationService.testConnection(
                provider = state.decisionProvider,
                baseUrl = state.decisionBaseUrl,
                apiKey = state.decisionApiKey,
                modelName = state.decisionModelName
            )
            _uiState.update {
                it.copy(
                    isTestingDecisionConnection = false,
                    decisionConnectionProbe = probe,
                    message = if (probe.success) probe.summary else null,
                    error = if (!probe.success) "${probe.summary}${probe.detail?.let { d -> "：$d" } ?: ""}" else null
                )
            }
        }
    }

    private fun syncCurrentToDecisionProfile() {
        val state = _uiState.value
        val decId = state.decisionProfileId ?: return
        val updatedProfiles = state.apiProfiles.map { profile ->
            if (profile.id == decId) {
                profile.copy(
                    provider = state.decisionProvider,
                    baseUrl = state.decisionBaseUrl,
                    apiKey = state.decisionApiKey,
                    modelName = state.decisionModelName
                )
            } else profile
        }
        _uiState.update { it.copy(apiProfiles = updatedProfiles) }
    }
    
    /**
     * 同步当前 UI 的 API 设置到活跃的 profile
     */
    private fun syncCurrentToActiveProfile() {
        val state = _uiState.value
        val activeId = state.activeProfileId ?: return
        val updatedProfiles = state.apiProfiles.map { profile ->
            if (profile.id == activeId) {
                profile.copy(
                    provider = state.provider,
                    baseUrl = state.modelBaseUrl,
                    apiKey = state.apiKey,
                    modelName = state.modelName
                )
            } else profile
        }
        _uiState.update { it.copy(apiProfiles = updatedProfiles) }
    }
    
    fun updateProvider(value: String) {
        _uiState.update { state ->
            val knownDefaultUrls = ApiProfile.ALL_PROVIDERS.map { ApiProfile.defaultBaseUrlFor(it) }.toSet()
            val knownDefaultModels = ApiProfile.ALL_PROVIDERS.map { ApiProfile.defaultModelFor(it) }.toSet()
            val nextBaseUrl = if (state.modelBaseUrl.isBlank() || state.modelBaseUrl in knownDefaultUrls) {
                ApiProfile.defaultBaseUrlFor(value)
            } else {
                state.modelBaseUrl
            }
            val nextModelName = if (state.modelName.isBlank() || state.modelName in knownDefaultModels) {
                ApiProfile.defaultModelFor(value)
            } else {
                state.modelName
            }
            state.copy(
                provider = value,
                modelBaseUrl = nextBaseUrl,
                modelName = nextModelName,
                models = emptyList(),
                connectionProbe = null
            )
        }
        syncCurrentToActiveProfile()
        saveConfig(immediate = true)
    }

    fun updateEnableTwoStageRouting(enabled: Boolean) {
        _uiState.update { state ->
            val fallbackDecisionId = state.decisionProfileId ?: state.apiProfiles
                .firstOrNull { ApiProfile.isDecisionProvider(it.safeProvider) }?.id
            state.copy(
                enableTwoStageRouting = enabled,
                decisionProfileId = fallbackDecisionId
            )
        }
        saveConfig()
    }

    fun updateDecisionProfileId(profileId: String) {
        _uiState.update { it.copy(decisionProfileId = profileId) }
        saveConfig()
    }

    fun toggleDetailCategory(category: String) {
        _uiState.update { state ->
            val current = state.detailCategories
            val next = if (category in current) current - category else current + category
            state.copy(detailCategories = next)
        }
        saveConfig()
    }
    
    private fun SettingsUiState.toConfig(): AppConfig {
        val effectiveTopProvider = when (aiRunMode) {
            ApiProfile.AI_RUN_MODE_DECISION -> decisionProvider
            ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> if (localOfflineEngine == ApiProfile.LOCAL_ENGINE_ONNX) {
                ApiProfile.PROVIDER_LOCAL_ONNX
            } else {
                ApiProfile.PROVIDER_LOCAL_MNN
            }
            else -> provider
        }
        val effectiveTopBaseUrl = when (aiRunMode) {
            ApiProfile.AI_RUN_MODE_DECISION -> decisionBaseUrl
            ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> if (localOfflineEngine == ApiProfile.LOCAL_ENGINE_ONNX) "local://onnx" else "local://mnn"
            else -> modelBaseUrl
        }
        val effectiveTopApiKey = when (aiRunMode) {
            ApiProfile.AI_RUN_MODE_DECISION -> decisionApiKey
            ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> ""
            else -> apiKey
        }
        val effectiveTopModel = when (aiRunMode) {
            ApiProfile.AI_RUN_MODE_DECISION -> decisionModelName
            ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> if (localOfflineEngine == ApiProfile.LOCAL_ENGINE_ONNX) "local-onnx" else "local-mnn"
            else -> modelName
        }
        return AppConfig(
        serverUrl = serverUrl,
        aiRunMode = aiRunMode,
        modelBaseUrl = effectiveTopBaseUrl,
        apiKey = effectiveTopApiKey,
        modelName = effectiveTopModel,
        batchSize = batchSize,
        concurrency = concurrency,
        thumbSize = thumbSize,
        skipProcessed = skipProcessed,
        fastMode = fastMode,
        taskMode = taskMode,
        timeoutSeconds = timeoutSeconds,
        maxRetries = maxRetries,
        blurNsfw = blurNsfw,
        nsfwThreshold = nsfwThreshold,
        subcategoryDepth = subcategoryDepth,
        enableSearchPoster = enableSearchPoster,
        enableSlideshow = enableSlideshow,
        slideshowInterval = slideshowInterval,
        posterHideNsfw = posterHideNsfw,
        posterIncludeAlist = posterIncludeAlist,
        viewerBackground = viewerBackground,
        themePalette = themePalette,
        tileStreamDensity = tileStreamDensity,
        appLanguage = appLanguage,
        aiBackground = aiBackground,
        enablePhantomTankDetection = enablePhantomTankDetection,
        gifSampleFps = gifSampleFps,
        videoSampleFrames = videoSampleFrames,
        videoSampleStrategy = videoSampleStrategy,
        albumsRoot = albumsRoot,
        sourceMode = sourceMode,
        alistUrl = alistUrl,
        alistUsername = alistUsername,
        alistPassword = alistPassword,
        alistToken = alistToken,
        customPrompt = customPrompt,
        viewMode = viewMode,
        enableRenameByRules = enableRenameByRules,
        renameIncludeCategory = renameIncludeCategory,
        renameIncludeSubcategory = renameIncludeSubcategory,
        renameIncludeTags = renameIncludeTags,
        renameIncludeResolution = renameIncludeResolution,
        renameIncludeNsfw = renameIncludeNsfw,
        renameIncludeTime = renameIncludeTime,
        renameSubcategoryLevels = renameSubcategoryLevels,
        renameTagsMaxCount = renameTagsMaxCount,
        renameOrder = renameOrder,
        renamePhantomTagSource = renamePhantomTagSource,
        rootEnabled = rootEnabled,
        provider = effectiveTopProvider,
        apiProfiles = apiProfiles,
        activeProfileId = activeProfileId,
        enableTwoStageRouting = aiRunMode == ApiProfile.AI_RUN_MODE_TWO_STAGE,
        twoStageStrategy = twoStageStrategy,
        decisionProfileId = decisionProfileId,
        detailCategories = detailCategories,
        activeOnnxPackageId = activeOnnxPackageId,
        enableLocalOnnxPreScreen = enableLocalOnnxPreScreen,
        onnxTagRules = onnxTagRules,
        localOfflineEngine = localOfflineEngine,
        activeMnnPackageId = activeMnnPackageId,
        mnnBackend = mnnBackend,
        mnnImageSize = mnnImageSize,
        enableTaxonomyNormalization = enableTaxonomyNormalization
    )
    }

    // ==================== v3.0.2: AList 自动云同步备份 ====================

    fun updateAlistSyncConfig(
        transform: (com.example.albumassistant.data.service.AlistSyncConfig) -> com.example.albumassistant.data.service.AlistSyncConfig
    ) {
        alistAutoSyncService.updateConfig(transform)
    }

    fun triggerAlistSyncNow() {
        viewModelScope.launch {
            if (_uiState.value.sourceMode != "alist") {
                _uiState.update { it.copy(error = "请先在「照片来源」开启 AList 网盘") }
                return@launch
            }
            if (_uiState.value.alistUrl.isBlank()) {
                _uiState.update { it.copy(error = "请先在「照片来源」填写 AList 地址并登录") }
                return@launch
            }
            saveConfig(immediate = true)
            alistAutoSyncService.syncNow(manual = true)
        }
    }

    fun stopAlistSync() {
        alistAutoSyncService.stopSync()
    }

    fun retryFailedAlistUploads() {
        viewModelScope.launch {
            if (_uiState.value.sourceMode != "alist") {
                _uiState.update { it.copy(error = "请先在「照片来源」开启 AList 网盘") }
                return@launch
            }
            if (_uiState.value.alistUrl.isBlank()) {
                _uiState.update { it.copy(error = "请先在「照片来源」填写 AList 地址并登录") }
                return@launch
            }
            saveConfig(immediate = true)
            alistAutoSyncService.retryFailedUploads()
        }
    }

    fun refreshAlistSyncMetadata() {
        viewModelScope.launch {
            _isLoadingAlistSyncMeta.value = true
            try {
                runCatching { alistAutoSyncService.scanPendingStats() }
                runCatching {
                    _alistSyncLocalFolders.value = alistAutoSyncService.listLocalAlbumFolders()
                }
                if (_uiState.value.alistUrl.isNotBlank()) {
                    alistAutoSyncService.listRemoteRootMounts()
                        .onSuccess { mounts -> _alistSyncRemoteMounts.value = mounts }
                }
            } finally {
                _isLoadingAlistSyncMeta.value = false
            }
        }
    }

    fun measureAlistRemoteUsage() {
        viewModelScope.launch {
            if (_uiState.value.sourceMode != "alist") {
                _uiState.update { it.copy(error = "请先在「照片来源」开启 AList 网盘") }
                return@launch
            }
            if (_uiState.value.alistUrl.isBlank()) {
                _uiState.update { it.copy(error = "请先在「照片来源」配置 AList 服务") }
                return@launch
            }
            saveConfig(immediate = true)
            alistAutoSyncService.measureRemoteDeviceUsage()
                .onSuccess { (count, bytes) ->
                    val sizeText = com.example.albumassistant.data.service.AlistAutoSyncService.formatStorageBytes(bytes)
                    _uiState.update { it.copy(message = "云端本机备份实测：$count 项 · $sizeText") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(error = "测算云端占用失败：${err.message ?: "请检查 AList 连接"}") }
                }
        }
    }

    fun clearAlistSyncLedger() {
        viewModelScope.launch {
            alistAutoSyncService.clearSyncLedger()
            _uiState.update { it.copy(message = "已重置本机同步账本（云端备份文件保留）") }
        }
    }

    fun triggerAlistSyncBack(downloadMissingMedia: Boolean) {
        viewModelScope.launch {
            if (_uiState.value.sourceMode != "alist") {
                _uiState.update { it.copy(error = "请先在「照片来源」开启 AList 网盘") }
                return@launch
            }
            if (_uiState.value.alistUrl.isBlank()) {
                _uiState.update { it.copy(error = "请先在「照片来源」配置 AList 服务") }
                return@launch
            }
            saveConfig(immediate = true)
            alistAutoSyncService.syncBackFromCloud(downloadMissingMedia = downloadMissingMedia, silent = false)
                .onSuccess { summary ->
                    _uiState.update { it.copy(message = summary) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(error = "云端回传失败：${err.message ?: "请检查 AList 连接"}") }
                }
        }
    }
}

/**
 * 应用配置
 */
data class AppConfig(
    val serverUrl: String = "http://localhost:8000",
    val sourceMode: String = "local",
    val alistUrl: String = "",
    val alistUsername: String = "",
    val alistPassword: String = "",
    val alistToken: String = "",
    val aiRunMode: String = ApiProfile.AI_RUN_MODE_LLM,
    val provider: String = ApiProfile.PROVIDER_OPENAI,
    val modelBaseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val modelName: String = "gpt-4o",
    val customPrompt: String = "",
    val batchSize: Int = 16,
    val concurrency: Int = 3,
    val thumbSize: Int = 768,
    val skipProcessed: Boolean = true,
    val fastMode: Boolean = false,
    val taskMode: String = "full",
    val timeoutSeconds: Int = 120,
    val maxRetries: Int = 2,
    val blurNsfw: Boolean = true,
    val nsfwThreshold: Float = 0.7f,
    val subcategoryDepth: Int = 1,
    val albumsRoot: String = "",
    val outputAlbums: Boolean = false,
    val moveMode: String = "copy", // copy or move
    val viewMode: String = "timeline",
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
    val renamePhantomTagSource: String = "white",
    val rootEnabled: Boolean = false,
    val apiProfiles: List<ApiProfile> = emptyList(),
    val activeProfileId: String? = null,
    val enableTwoStageRouting: Boolean = false,
    val twoStageStrategy: String = com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_COLLABORATIVE,
    val decisionProfileId: String? = null,
    val detailCategories: Set<String> = com.example.albumassistant.data.service.DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES,
    val activeOnnxPackageId: String? = null,
    val enableLocalOnnxPreScreen: Boolean = false,
    val onnxTagRules: com.example.albumassistant.data.service.OnnxTagRulesConfig = com.example.albumassistant.data.service.OnnxTagRulesConfig(),
    val localOfflineEngine: String = ApiProfile.LOCAL_ENGINE_ONNX,
    val activeMnnPackageId: String? = null,
    val mnnBackend: String = com.example.albumassistant.data.service.LocalMnnVlmService.BACKEND_CPU,
    val mnnImageSize: Int = 448,
    val enableTaxonomyNormalization: Boolean = true,
    val enableSearchPoster: Boolean = true,
    val enableSlideshow: Boolean = true,
    val slideshowInterval: Long = 5000L,
    val viewerBackground: String = "white", // white, black, system, schedule
    val themePalette: String = "sky", // sky, cobalt, violet, emerald, sakura, amber, dynamic
    val tileStreamDensity: String = "auto", // auto, fast, balanced, fine
    val appLanguage: String = "system", // system, zh, en
    val posterHideNsfw: Boolean = true,
    val posterIncludeAlist: Boolean = false,
    val aiBackground: String = "white",
    val enablePhantomTankDetection: Boolean = false,
    val gifSampleFps: Float = 2f,
    val videoSampleFrames: Int = com.example.albumassistant.data.service.VideoMediaHelper.DEFAULT_FRAME_COUNT,
    val videoSampleStrategy: String = com.example.albumassistant.data.service.VideoMediaHelper.STRATEGY_UNIFORM,
    val lastRunVersionCode: Int = 0,
    val favoriteFolders: Set<String> = emptySet(),
    val favoriteImages: Set<String> = emptySet(),
    val gallerySortBy: String = "name",
    val gallerySortOrder: String = "asc"
)
