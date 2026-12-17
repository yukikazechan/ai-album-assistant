package com.example.albumassistant.ui.screens.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.repository.ConfigRepository
import com.example.albumassistant.data.repository.FileRepository
import com.example.albumassistant.data.repository.TaskRepository
import com.example.albumassistant.data.service.FastScreenLogEntry
import com.example.albumassistant.data.service.LocalOnnxClassifierService
import com.example.albumassistant.data.service.OnnxDownloadEvent
import com.example.albumassistant.data.service.OnnxDownloadProgress
import com.example.albumassistant.data.service.OnnxModelPackage
import com.example.albumassistant.data.service.PhantomTankHidePolicy
import com.example.albumassistant.data.service.PrivacyShieldConfig
import com.example.albumassistant.data.service.PrivacyVaultService
import com.example.albumassistant.data.service.VaultEntry
import com.example.albumassistant.data.service.VaultIsolationMode
import com.example.albumassistant.domain.model.ImageAsset
import com.example.albumassistant.domain.model.ImageLabel
import com.example.albumassistant.domain.model.ImageStatus
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class PrivacyVaultUiState(
    val config: PrivacyShieldConfig = PrivacyShieldConfig(),
    val galleryNsfwThreshold: Float = 0.75f,
    val entries: List<VaultEntry> = emptyList(),
    val labelsByEntryId: Map<String, ImageLabel> = emptyMap(),
    val installedOnnxPackages: List<OnnxModelPackage> = emptyList(),
    val activeAppOnnxId: String? = null,
    val onnxDownloadProgress: OnnxDownloadProgress? = null,
    val recentScreenLogs: List<FastScreenLogEntry> = emptyList(),
    val isBusy: Boolean = false,
    val message: String? = null
) {
    val effectiveThreshold: Float
        get() = if (config.followGalleryThreshold) galleryNsfwThreshold else config.nsfwThreshold

    val activeScreenerPackage: OnnxModelPackage?
        get() = LocalOnnxClassifierService.resolveBestNsfwScreenerPackage(
            packages = installedOnnxPackages,
            preferredId = config.preferredScreenerPkgId,
            activeAppOnnxId = activeAppOnnxId
        )

    val hasDedicatedFastNsfwModel: Boolean
        get() = installedOnnxPackages.any { it.isNsfwFast }
}

@HiltViewModel
class PrivacyVaultViewModel @Inject constructor(
    private val privacyVaultService: PrivacyVaultService,
    private val fileRepository: FileRepository,
    private val configRepository: ConfigRepository,
    private val taskRepository: TaskRepository,
    private val database: AppDatabase,
    private val localOnnxClassifierService: LocalOnnxClassifierService
) : ViewModel() {

    companion object {
        private val gson = Gson()
        private val stringListType = object : TypeToken<List<String>>() {}.type

        /**
         * 纯 Kotlin 元数据回填解析（优先使用 Room 最新记录，缺失时回退安全舱 JSON 快照，便于 JVM 单测）。
         */
        internal fun resolveEntryLabel(
            entry: VaultEntry,
            roomEntity: ImageResultEntity?
        ): ImageLabel? {
            val evidenceSummary = com.example.albumassistant.data.service.LocalCloudGuardService
                .parseGuardEvidence(entry.guardEvidenceJson)
                ?.conciseSummary()
                ?.takeIf { it.isNotBlank() }
            if (roomEntity != null && (!roomEntity.category.isNullOrBlank() || !roomEntity.tagsJson.isNullOrBlank() || !roomEntity.description.isNullOrBlank())) {
                val parsedTags = runCatching {
                    if (roomEntity.tagsJson.isNullOrBlank()) emptyList()
                    else gson.fromJson(roomEntity.tagsJson, Array<String>::class.java)?.filterNotNull().orEmpty()
                }.getOrDefault(emptyList())
                val mergedDesc = listOfNotNull(
                    evidenceSummary?.let { "入舱判定：$it" },
                    roomEntity.description?.takeIf { it.isNotBlank() && it != evidenceSummary }
                ).joinToString("\n").takeIf { it.isNotBlank() }
                return ImageLabel(
                    category = roomEntity.category ?: "未分类",
                    subcategory = roomEntity.subcategory,
                    tags = parsedTags,
                    description = mergedDesc,
                    confidence = roomEntity.confidence,
                    nsfw = roomEntity.nsfw ?: entry.nsfwScore
                )
            }
            val safeTags = entry.safeSavedTags
            if (!entry.savedCategory.isNullOrBlank() || safeTags.isNotEmpty() || !entry.savedDescription.isNullOrBlank() || evidenceSummary != null) {
                val mergedDesc = listOfNotNull(
                    evidenceSummary?.let { "入舱判定：$it" },
                    entry.savedDescription?.takeIf { it.isNotBlank() && it != evidenceSummary }
                ).joinToString("\n").takeIf { it.isNotBlank() }
                return ImageLabel(
                    category = entry.savedCategory ?: when (entry.effectiveBucket) {
                        com.example.albumassistant.data.service.VaultBucket.IMPORTANT_DOC -> "重要文件"
                        com.example.albumassistant.data.service.VaultBucket.PRIVACY_NSFW -> "隐私保护"
                        com.example.albumassistant.data.service.VaultBucket.MANUAL -> "未分类"
                    },
                    subcategory = entry.savedSubcategory,
                    tags = safeTags,
                    description = mergedDesc,
                    confidence = 1f,
                    nsfw = entry.nsfwScore
                )
            }
            return null
        }
    }

    private val _uiState = MutableStateFlow(
        PrivacyVaultUiState(
            config = privacyVaultService.currentConfig(),
            entries = privacyVaultService.entriesFlow.value,
            recentScreenLogs = privacyVaultService.recentScreenLogsFlow.value
        )
    )
    val uiState: StateFlow<PrivacyVaultUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val appCfg = runCatching { configRepository.loadConfig() }.getOrNull()
            if (appCfg != null) {
                _uiState.update {
                    it.copy(
                        galleryNsfwThreshold = appCfg.nsfwThreshold.coerceIn(0.10f, 0.98f),
                        activeAppOnnxId = appCfg.activeOnnxPackageId
                    )
                }
            }
            refreshOnnxPackages()
        }
        viewModelScope.launch {
            privacyVaultService.configFlow.collect { cfg ->
                _uiState.update { it.copy(config = cfg) }
            }
        }
        viewModelScope.launch {
            privacyVaultService.entriesFlow.collect { list ->
                _uiState.update { it.copy(entries = list) }
                hydrateLabelsForEntries(list)
            }
        }
        viewModelScope.launch {
            privacyVaultService.recentScreenLogsFlow.collect { logs ->
                _uiState.update { it.copy(recentScreenLogs = logs) }
            }
        }
        viewModelScope.launch {
            localOnnxClassifierService.downloadProgressFlow.collect { prog ->
                _uiState.update { it.copy(onnxDownloadProgress = prog) }
            }
        }
        viewModelScope.launch {
            localOnnxClassifierService.packagesVersionFlow.collect {
                refreshOnnxPackages()
            }
        }
        viewModelScope.launch {
            localOnnxClassifierService.downloadEventFlow.collect { evt ->
                when (evt) {
                    is OnnxDownloadEvent.Completed -> {
                        refreshOnnxPackages()
                        if (evt.pkg.isNsfwFast) {
                            privacyVaultService.updateConfig(preferredScreenerPkgId = evt.pkg.id)
                        }
                        _uiState.update { it.copy(message = "首筛模型已就绪：${evt.pkg.name}") }
                    }
                    is OnnxDownloadEvent.Paused -> {
                        _uiState.update { it.copy(message = "已暂停下载（保留断点续传缓存）") }
                    }
                    is OnnxDownloadEvent.Failed -> {
                        _uiState.update { it.copy(message = "下载中断：${evt.error}") }
                    }
                }
            }
        }
        refresh()
    }

    private suspend fun refreshOnnxPackages() {
        val pkgs = runCatching { localOnnxClassifierService.listPackages() }.getOrDefault(emptyList())
        _uiState.update { it.copy(installedOnnxPackages = pkgs) }
    }

    private fun hydrateLabelsForEntries(entries: List<VaultEntry>) {
        if (entries.isEmpty()) {
            _uiState.update { it.copy(labelsByEntryId = emptyMap()) }
            return
        }
        viewModelScope.launch {
            val resolvedMap = withContext(Dispatchers.IO) {
                runCatching {
                    val dao = database.imageResultDao()
                    val byPath = HashMap<String, ImageResultEntity>(entries.size)
                    entries.mapNotNull { it.originalPath.takeIf { p -> p.isNotBlank() } }
                        .distinct()
                        .chunked(400)
                        .forEach { chunk ->
                            runCatching { dao.getByPaths(chunk) }.getOrDefault(emptyList()).forEach { row ->
                                byPath[row.imagePath] = row
                            }
                        }
                    val out = HashMap<String, ImageLabel>(entries.size)
                    for (entry in entries) {
                        var roomRow = byPath[entry.originalPath]
                        if (roomRow == null && !entry.savedMd5.isNullOrBlank()) {
                            roomRow = runCatching { dao.getResultsByMd5(entry.savedMd5).firstOrNull() }.getOrNull()
                        }
                        runCatching { resolveEntryLabel(entry, roomRow) }.getOrNull()?.let { label ->
                            out[entry.id] = label
                        }
                    }
                    out
                }.getOrDefault(emptyMap())
            }
            _uiState.update { it.copy(labelsByEntryId = resolvedMap) }
        }
    }

    fun getVaultFile(entry: VaultEntry): File = privacyVaultService.getVaultFile(entry)

    /** 将当前安全舱有序列表预载入 FileRepository 查看器上下文，无缝复用原生 ImageViewerScreen */
    fun prepareViewerForEntries(
        entries: List<VaultEntry> = _uiState.value.entries,
        labelsByEntryId: Map<String, ImageLabel> = _uiState.value.labelsByEntryId
    ) {
        val assets = toAlbumAssets(entries, labelsByEntryId)
        fileRepository.cacheAssets(assets)
        fileRepository.setViewerImageList(assets.map { it.path })
    }

    fun toAlbumAssets(
        entries: List<VaultEntry>,
        labelsByEntryId: Map<String, ImageLabel> = _uiState.value.labelsByEntryId
    ): List<ImageAsset> {
        return entries.map { entry ->
            val vf = privacyVaultService.getVaultFile(entry)
            val ts = entry.effectiveOriginalTimestampMs()
            val label = labelsByEntryId[entry.id]
            ImageAsset(
                id = entry.id,
                path = vf.absolutePath,
                name = entry.displayName,
                size = entry.originalSize.takeIf { it > 0L } ?: vf.length(),
                format = entry.displayName.substringAfterLast('.', "").uppercase(),
                modified = ts.toString(),
                status = if (label != null) ImageStatus.LABELED else ImageStatus.NEW,
                label = label,
                md5 = entry.savedMd5
            )
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val appCfg = runCatching { configRepository.loadConfig() }.getOrNull()
            if (appCfg != null) {
                _uiState.update {
                    it.copy(
                        galleryNsfwThreshold = appCfg.nsfwThreshold.coerceIn(0.10f, 0.98f),
                        activeAppOnnxId = appCfg.activeOnnxPackageId
                    )
                }
            }
            refreshOnnxPackages()
            val latest = privacyVaultService.refreshVaultList()
            hydrateLabelsForEntries(latest)
        }
    }

    fun setShieldEnabled(enabled: Boolean) {
        privacyVaultService.updateConfig(enabled = enabled)
        _uiState.update {
            it.copy(message = if (enabled) "已开启自动隔离" else "已关闭自动隔离")
        }
    }

    fun setPreferredScreenerPackage(pkgId: String?) {
        privacyVaultService.updateConfig(preferredScreenerPkgId = pkgId)
    }

    fun downloadFastNsfwScreener(useMirror: Boolean = true) {
        val preset = LocalOnnxClassifierService.BUILTIN_PRESETS.firstOrNull {
            it.id == LocalOnnxClassifierService.PRESET_ID_NSFW_FAST
        } ?: return
        localOnnxClassifierService.startPresetDownloadInBackground(preset, useMirror = useMirror)
    }

    fun pauseFastNsfwDownload() {
        localOnnxClassifierService.pauseActiveDownload()
    }

    fun setIsolationMode(mode: VaultIsolationMode) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, message = null) }
            val migrated = runCatching {
                privacyVaultService.applyIsolationModeToExistingEntries(mode)
            }.getOrDefault(0)
            if (migrated > 0) fileRepository.notifyBatchChanged()
            val modeName = if (mode == VaultIsolationMode.SEAMLESS_ISOLATION) "彻底隐藏" else "占位替换"
            _uiState.update {
                it.copy(
                    isBusy = false,
                    message = if (migrated > 0) "已切换为$modeName，同步更新 $migrated 项" else "已切换为$modeName"
                )
            }
        }
    }

    fun setFollowGalleryThreshold(follow: Boolean) {
        privacyVaultService.updateConfig(followGalleryThreshold = follow)
        if (follow) {
            viewModelScope.launch {
                val appCfg = runCatching { configRepository.loadConfig() }.getOrNull()
                if (appCfg != null) {
                    _uiState.update { it.copy(galleryNsfwThreshold = appCfg.nsfwThreshold.coerceIn(0.10f, 0.98f)) }
                }
            }
        }
    }

    fun setThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(0.10f, 0.98f)
        if (_uiState.value.config.followGalleryThreshold) {
            _uiState.update { it.copy(galleryNsfwThreshold = clamped) }
            privacyVaultService.updateConfig(nsfwThreshold = clamped)
            viewModelScope.launch {
                runCatching {
                    val current = configRepository.loadConfig()
                    configRepository.saveConfig(current.copy(nsfwThreshold = clamped))
                }
            }
        } else {
            privacyVaultService.updateConfig(nsfwThreshold = clamped)
        }
    }

    fun setWatchNewMedia(watch: Boolean) {
        privacyVaultService.updateConfig(watchNewMedia = watch)
    }

    fun setDefaultTempReleaseSec(seconds: Int) {
        privacyVaultService.updateConfig(defaultTempReleaseSec = seconds)
    }

    fun setPhantomTankPolicy(policy: PhantomTankHidePolicy) {
        privacyVaultService.updateConfig(phantomTankPolicy = policy)
    }

    fun setPreventScreenshots(prevent: Boolean) {
        privacyVaultService.updateConfig(preventScreenshots = prevent)
    }

    fun updateEntryMetadata(
        entry: VaultEntry,
        category: String,
        subcategory: String,
        tags: List<String>,
        nsfw: Float,
        description: String
    ) {
        viewModelScope.launch {
            privacyVaultService.updateVaultEntryMetadata(
                entryId = entry.id,
                category = category,
                subcategory = subcategory,
                tags = tags,
                nsfw = nsfw,
                description = description
            ).onSuccess {
                hydrateLabelsForEntries(_uiState.value.entries)
                _uiState.update { it.copy(message = "已保存标签与描述") }
            }.onFailure { err ->
                _uiState.update { it.copy(message = "保存失败：${err.message}") }
            }
        }
    }

    fun quarantineAllDetectedNow() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, message = null) }
            val count = runCatching { privacyVaultService.quarantineAllDetectedNsfw() }.getOrDefault(0)
            if (count > 0) fileRepository.notifyBatchChanged()
            _uiState.update {
                it.copy(
                    isBusy = false,
                    message = if (count > 0) "已移入 $count 张图片" else "未发现符合条件的敏感图片"
                )
            }
        }
    }

    fun temporarilyRelease(entryIds: List<String>, durationSec: Int = _uiState.value.config.defaultTempReleaseSec) {
        if (entryIds.isEmpty()) return
        val clampedSec = durationSec.coerceIn(
            PrivacyVaultService.MIN_TEMP_RELEASE_SEC,
            PrivacyVaultService.MAX_TEMP_RELEASE_SEC
        )
        viewModelScope.launch {
            var okCount = 0
            for (id in entryIds) {
                if (privacyVaultService.temporarilyReleaseImage(id, clampedSec * 1000L).isSuccess) {
                    okCount++
                }
            }
            if (okCount > 0) fileRepository.notifyBatchChanged()
            val durLabel = PrivacyVaultService.formatDurationZh(clampedSec)
            _uiState.update {
                it.copy(
                    message = if (okCount > 0) "已临时显示 $okCount 项（$durLabel 后自动隐藏）" else "临时显示失败"
                )
            }
        }
    }

    fun relockNow(entryId: String) {
        viewModelScope.launch {
            privacyVaultService.relockTemporaryRelease(entryId)
                .onSuccess {
                    fileRepository.notifyBatchChanged()
                    _uiState.update { it.copy(message = "已重新隐藏") }
                }
        }
    }

    fun relockAllTemporary() {
        viewModelScope.launch {
            val count = runCatching { privacyVaultService.relockAllTemporaryReleases() }.getOrDefault(0)
            if (count > 0) fileRepository.notifyBatchChanged()
            _uiState.update {
                it.copy(message = if (count > 0) "已收回 $count 项临时显示" else "当前无临时显示项")
            }
        }
    }

    fun restorePermanently(entryIds: List<String>) {
        if (entryIds.isEmpty()) return
        viewModelScope.launch {
            var okCount = 0
            for (id in entryIds) {
                if (privacyVaultService.restoreImage(id).isSuccess) okCount++
            }
            if (okCount > 0) fileRepository.notifyBatchChanged()
            _uiState.update {
                it.copy(message = if (okCount > 0) "已移出 $okCount 项至原相册" else "移出失败")
            }
        }
    }

    fun deletePermanently(entryIds: List<String>) {
        if (entryIds.isEmpty()) return
        viewModelScope.launch {
            var okCount = 0
            for (id in entryIds) {
                if (privacyVaultService.deleteFromVaultPermanently(id).isSuccess) okCount++
            }
            if (okCount > 0) fileRepository.notifyBatchChanged()
            _uiState.update {
                it.copy(message = if (okCount > 0) "已彻底删除 $okCount 项" else "删除失败")
            }
        }
    }

    fun tagSelectedEntries(entryIds: List<String>) {
        if (entryIds.isEmpty()) return
        val idSet = entryIds.toSet()
        val vaultPaths = _uiState.value.entries
            .filter { it.id in idSet }
            .mapNotNull { entry ->
                privacyVaultService.getVaultFile(entry).takeIf { it.isFile }?.absolutePath
            }
        if (vaultPaths.isEmpty()) {
            _uiState.update { it.copy(message = "未找到可打标的隐藏图片") }
            return
        }
        viewModelScope.launch {
            try {
                taskRepository.startClassification(
                    paths = vaultPaths,
                    outputBasePath = "",
                    forceReprocess = true,
                    overrideTaskMode = "tag_only"
                )
                _uiState.update {
                    it.copy(message = "已提交 ${vaultPaths.size} 项隐藏照片的 AI 打标任务")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(message = "启动 AI 打标失败：${e.message}")
                }
            }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }
}
