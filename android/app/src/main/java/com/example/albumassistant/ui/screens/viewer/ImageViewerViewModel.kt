package com.example.albumassistant.ui.screens.viewer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.albumassistant.data.repository.ConfigRepository
import com.example.albumassistant.data.repository.FileRepository
import com.example.albumassistant.data.repository.SearchRepository
import com.example.albumassistant.data.repository.TaskRepository
import com.example.albumassistant.data.service.AlistService
import com.example.albumassistant.domain.model.ImageAsset
import com.example.albumassistant.domain.model.ImageLabel
import com.example.albumassistant.domain.model.mergeEditedTagsWithPtMetadata
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder
import javax.inject.Inject

data class ImageViewerUiState(
    val image: ImageAsset? = null,
    val isLoading: Boolean = false,
    val isReclassifying: Boolean = false,
    val isPreparingExternal: Boolean = false,
    val isTransforming: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val nsfwThreshold: Float = 0.7f,
    val viewerBackground: String = "white", // black or white
    val tileStreamDensity: String = "auto",
    val isFavorite: Boolean = false,
    
    // AList Auth
    val sourceMode: String = "local",
    val alistUrl: String = "",
    val alistToken: String = "",
    val resolvedAlistMedia: Map<String, FileRepository.AlistResolvedMedia> = emptyMap(),

    // 隐私空间统一看图模式（当查看路径属于隐私安全舱条目时自动激活，复用完全一致的原生看图体验）
    val vaultEntry: com.example.albumassistant.data.service.VaultEntry? = null,
    val vaultDefaultTempSec: Int = 60,
    val vaultPreventScreenshots: Boolean = true
)

@HiltViewModel
class ImageViewerViewModel @Inject constructor(
    private val fileRepository: FileRepository,
    private val searchRepository: SearchRepository,
    private val configRepository: ConfigRepository,
    private val taskRepository: TaskRepository,
    private val alistService: AlistService,
    private val imageTransformService: com.example.albumassistant.data.service.ImageTransformService,
    private val privacyVaultService: com.example.albumassistant.data.service.PrivacyVaultService,
    private val database: com.example.albumassistant.data.local.AppDatabase,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ImageViewerUiState(viewerBackground = configRepository.getLatestViewerBackground())
    )
    val uiState: StateFlow<ImageViewerUiState> = _uiState.asStateFlow()

    // 图片列表上下文
    private val _imageList = MutableStateFlow<List<String>>(emptyList())
    val imageList: StateFlow<List<String>> = _imageList.asStateFlow()
    
    // 初始索引 (仅在初始化时使用)
    var initialIndex: Int = 0
        private set

    init {
        loadConfig()
        observeVaultUpdates()
        // 从导航参数获取路径
        val encodedPath: String? = savedStateHandle["path"]
        if (encodedPath != null) {
            val path = URLDecoder.decode(encodedPath, "UTF-8")
            val rawList = fileRepository.getViewerImageList()
            val list = if (path in rawList) rawList else listOf(path)
            _imageList.value = list
            
            // 计算初始索引
            initialIndex = list.indexOf(path).coerceAtLeast(0)
            // 同步首帧预填缓存元数据，彻底消除进入看图器时底栏延迟弹出导致的图片上下位移跳动
            fileRepository.getCachedAsset(path)?.let { cached ->
                _uiState.update { it.copy(image = cached) }
            }
            
            loadImage(path)
        } else {
            _uiState.update { it.copy(error = "未提供图片路径") }
        }
    }

    private fun loadConfig() {
        viewModelScope.launch {
            configRepository.configFlow.collect { config ->
                val currentPath = _uiState.value.image?.path
                _uiState.update { 
                    it.copy(
                        nsfwThreshold = config.nsfwThreshold,
                        viewerBackground = config.viewerBackground,
                        tileStreamDensity = config.tileStreamDensity,
                        isFavorite = if (currentPath != null) config.favoriteImages.contains(currentPath) else it.isFavorite,
                        
                        sourceMode = config.sourceMode,
                        alistUrl = config.alistUrl,
                        alistToken = config.alistToken
                    ) 
                }
            }
        }
    }

    private var loadJob: kotlinx.coroutines.Job? = null

    private fun observeVaultUpdates() {
        viewModelScope.launch {
            privacyVaultService.configFlow.collect { cfg ->
                _uiState.update {
                    it.copy(
                        vaultDefaultTempSec = cfg.defaultTempReleaseSec,
                        vaultPreventScreenshots = cfg.preventScreenshots
                    )
                }
            }
        }
        viewModelScope.launch {
            privacyVaultService.entriesFlow.collect { list ->
                val curVaultId = _uiState.value.vaultEntry?.id ?: return@collect
                val fresh = list.firstOrNull { it.id == curVaultId }
                if (fresh != null) {
                    val freshLabel = com.example.albumassistant.ui.screens.vault.PrivacyVaultViewModel.resolveEntryLabel(fresh, null)
                    _uiState.update { state ->
                        val curImg = state.image
                        state.copy(
                            vaultEntry = fresh,
                            image = if (curImg != null && freshLabel != null) {
                                curImg.copy(
                                    label = freshLabel,
                                    status = com.example.albumassistant.domain.model.ImageStatus.LABELED
                                )
                            } else curImg
                        )
                    }
                }
            }
        }
    }

    private fun loadImage(path: String) {
        loadJob?.cancel()
        resolveAlistMediaForPath(path)
        loadJob = viewModelScope.launch {
            val matchedVault = withContext(Dispatchers.IO) {
                privacyVaultService.findEntryByVaultPath(path)
            }
            if (matchedVault != null) {
                val hydratedLabel = withContext(Dispatchers.IO) {
                    val dao = database.imageResultDao()
                    val roomRow = runCatching { dao.getResultByPath(matchedVault.originalPath) }.getOrNull()
                        ?: matchedVault.savedMd5?.takeIf { it.isNotBlank() }?.let { md5 ->
                            runCatching { dao.getResultsByMd5(md5).firstOrNull() }.getOrNull()
                        }
                    com.example.albumassistant.ui.screens.vault.PrivacyVaultViewModel.resolveEntryLabel(matchedVault, roomRow)
                }
                val vf = privacyVaultService.getVaultFile(matchedVault)
                val vaultAsset = ImageAsset(
                    id = matchedVault.id,
                    path = vf.absolutePath,
                    name = matchedVault.displayName,
                    size = matchedVault.originalSize.takeIf { it > 0L } ?: vf.length(),
                    format = matchedVault.displayName.substringAfterLast('.', "").uppercase(),
                    modified = matchedVault.effectiveOriginalTimestampMs().toString(),
                    status = if (hydratedLabel != null) com.example.albumassistant.domain.model.ImageStatus.LABELED
                    else com.example.albumassistant.domain.model.ImageStatus.NEW,
                    label = hydratedLabel,
                    md5 = matchedVault.savedMd5
                )
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = null,
                        image = vaultAsset,
                        vaultEntry = matchedVault
                    )
                }
                return@launch
            }
            _uiState.update { it.copy(isLoading = true, error = null, vaultEntry = null) }
            try {
                fileRepository.getImageDetailsFlow(path).collect { image ->
                    if (image != null) {
                        _uiState.update { it.copy(isLoading = false, image = image, vaultEntry = null) }
                    } else {
                        // 如果获取不到详情，至少显示基本图片
                        // 但这里可能是 path 错误。
                         _uiState.update { it.copy(isLoading = false, error = "无法加载图片信息") }
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    fun resolveAlistMediaForPath(path: String, forceRefresh: Boolean = false) {
        if (!path.startsWith("alist://")) return
        if (!forceRefresh && com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(path) != null) return
        if (!forceRefresh && _uiState.value.resolvedAlistMedia.containsKey(path)) return
        viewModelScope.launch {
            val resolved = runCatching {
                fileRepository.resolveAlistMedia(path, forceRefresh = forceRefresh)
            }.getOrNull()
            if (resolved != null) {
                _uiState.update { state ->
                    state.copy(resolvedAlistMedia = state.resolvedAlistMedia + (path to resolved))
                }
            }
        }
    }

    /**
     * 加载指定索引的图片详情
     */
    fun onPageChanged(page: Int) {
        val list = _imageList.value
        if (page in list.indices) {
            val path = list[page]
            loadImage(path)
            // 预解析相邻两页的 AList 原图直链（如 PikPak 官方 WebDAV），确保滑动即秒开原图
            list.getOrNull(page - 1)?.let { resolveAlistMediaForPath(it) }
            list.getOrNull(page + 1)?.let { resolveAlistMediaForPath(it) }
            
            // Check favorite status for new page
            viewModelScope.launch {
                val config = configRepository.loadConfig()
                _uiState.update { 
                    it.copy(isFavorite = config.favoriteImages.contains(path))
                }
            }
        }
    }
    
    // Remove manual next/prev logic as Pager handles it.
    // Or keep them for buttons overlay if needed.

    
    /**
     * 保存编辑后的元数据
     */
    fun saveMetadata(editData: MetadataEditData) {
        val currentImage = _uiState.value.image ?: return
        val activeVaultEntry = _uiState.value.vaultEntry

        viewModelScope.launch {
            try {
                // 解析标签并保留内部 PT*: 元数据
                val tagsList = mergeEditedTagsWithPtMetadata(
                    editedInput = editData.tags,
                    existingTags = currentImage.label?.safeTags.orEmpty()
                )

                if (activeVaultEntry != null) {
                    privacyVaultService.updateEntryMetadata(
                        entryId = activeVaultEntry.id,
                        category = editData.category,
                        subcategory = editData.subcategory,
                        tags = tagsList,
                        nsfw = editData.nsfw,
                        description = editData.description
                    ).getOrThrow()
                } else {
                    // 更新数据库
                    searchRepository.updateMetadata(
                        path = currentImage.path,
                        category = editData.category,
                        subcategory = editData.subcategory,
                        tags = tagsList,
                        nsfw = editData.nsfw,
                        description = editData.description
                    )
                }

                // 更新UI状态
                val updatedLabel = ImageLabel(
                    category = editData.category,
                    subcategory = editData.subcategory.takeIf { it.isNotEmpty() },
                    tags = tagsList,
                    nsfw = editData.nsfw,
                    description = editData.description.takeIf { it.isNotEmpty() }
                )

                _uiState.update { state ->
                    state.copy(
                        image = state.image?.copy(label = updatedLabel),
                        message = "已保存图片信息"
                    )
                }
                if (activeVaultEntry == null) {
                    fileRepository.notifyMediaUpdated(currentImage.path)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "保存失败: ${e.message}") }
            }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null) }
    }

    /**
     * 将 AList 远程图片下载到应用临时缓存目录（自动携带鉴权并在失效时续期 Token），
     * 以便通过 FileProvider 与图片 MIME 交给任意本机相册/修图/看图应用打开或直接分享文件。
     */
    fun prepareRemoteImageFile(
        cacheDir: File,
        image: ImageAsset,
        onReady: (File) -> Unit
    ) {
        if (_uiState.value.isPreparingExternal) return
        viewModelScope.launch {
            _uiState.update { it.copy(isPreparingExternal = true, error = null) }
            try {
                val config = configRepository.loadConfig()
                val relPath = image.path.removePrefix("alist://")
                var result = withContext(Dispatchers.IO) {
                    alistService.downloadFile(config.alistUrl, config.alistToken, relPath)
                }
                if (result.isFailure && AlistService.isAuthError(result.exceptionOrNull()?.message)) {
                    val refreshed = configRepository.refreshAlistTokenIfPossible(alistService)
                    if (!refreshed.isNullOrBlank()) {
                        result = withContext(Dispatchers.IO) {
                            alistService.downloadFile(config.alistUrl, refreshed, relPath)
                        }
                    }
                }
                val bytes = result.getOrElse { throw it }
                val outFile = withContext(Dispatchers.IO) {
                    val dir = File(cacheDir, "external_preview").apply { mkdirs() }
                    // 清理过旧缓存（仅保留近期少量文件，避免缓存膨胀）
                    dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(12)?.forEach { it.delete() }
                    val safeName = image.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "preview.jpg" }
                    val target = File(dir, safeName)
                    target.writeBytes(bytes)
                    target
                }
                _uiState.update { it.copy(isPreparingExternal = false) }
                onReady(outFile)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPreparingExternal = false,
                        error = "下载远程图片失败: ${e.message}"
                    )
                }
            }
        }
    }

    fun reclassifyCurrentImage() {
        val path = _uiState.value.image?.path ?: return
        if (_uiState.value.isReclassifying) return
        viewModelScope.launch {
            _uiState.update { it.copy(isReclassifying = true, error = null) }
            try {
                taskRepository.startClassification(
                    paths = listOf(path),
                    outputBasePath = path.substringBeforeLast('/', ""),
                    forceReprocess = true,
                    overrideTaskMode = "tag_only"
                )
                _uiState.update {
                    it.copy(
                        isReclassifying = false,
                        message = "已提交 AI 重新识别（仅打标签）"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isReclassifying = false,
                        error = "启动识别失败: ${e.message}"
                    )
                }
            }
        }
    }

    fun deleteCurrentImage(onEmpty: () -> Unit) {
        val path = _uiState.value.image?.path ?: return
        val activeVault = _uiState.value.vaultEntry
        viewModelScope.launch {
            try {
                val deleted = if (activeVault != null) {
                    privacyVaultService.deleteFromVaultPermanently(activeVault.id).isSuccess
                } else {
                    fileRepository.deleteFile(path)
                }
                if (!deleted) {
                    _uiState.update { it.copy(error = "删除失败，请检查文件权限或 AList 写入权限") }
                    return@launch
                }
                if (activeVault != null) fileRepository.notifyBatchChanged()
                advanceAfterRemovingPath(path, if (activeVault != null) "已从隐私空间彻底删除" else "已删除图片", onEmpty)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "删除失败: ${e.message}") }
            }
        }
    }

    private fun advanceAfterRemovingPath(removedPath: String, successMsg: String, onEmpty: () -> Unit) {
        val oldList = _imageList.value
        val currentIdx = oldList.indexOf(removedPath).coerceAtLeast(0)
        val newList = oldList.filterNot { it == removedPath }
        _imageList.value = newList
        fileRepository.setViewerImageList(newList)
        if (newList.isEmpty()) {
            onEmpty()
        } else {
            val nextIdx = currentIdx.coerceAtMost(newList.lastIndex)
            val nextPath = newList[nextIdx]
            loadImage(nextPath)
            _uiState.update { it.copy(message = successMsg) }
        }
    }

    fun temporarilyReleaseCurrentVaultEntry(durationSec: Int) {
        val entry = _uiState.value.vaultEntry ?: return
        val clampedSec = durationSec.coerceIn(
            com.example.albumassistant.data.service.PrivacyVaultService.MIN_TEMP_RELEASE_SEC,
            com.example.albumassistant.data.service.PrivacyVaultService.MAX_TEMP_RELEASE_SEC
        )
        viewModelScope.launch {
            privacyVaultService.temporarilyReleaseImage(entry.id, clampedSec * 1000L)
                .onSuccess {
                    fileRepository.notifyBatchChanged()
                    val label = com.example.albumassistant.data.service.PrivacyVaultService.formatDurationZh(clampedSec)
                    _uiState.update { it.copy(message = "已临时显示（$label 后自动隐藏）") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(error = "临时显示失败：${err.message}") }
                }
        }
    }

    fun relockCurrentVaultEntry() {
        val entry = _uiState.value.vaultEntry ?: return
        viewModelScope.launch {
            privacyVaultService.relockTemporaryRelease(entry.id)
                .onSuccess {
                    fileRepository.notifyBatchChanged()
                    _uiState.update { it.copy(message = "已重新隐藏") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(error = "收回失败：${err.message}") }
                }
        }
    }

    fun restoreCurrentVaultEntry(onEmpty: () -> Unit) {
        val entry = _uiState.value.vaultEntry ?: return
        val path = _uiState.value.image?.path ?: return
        viewModelScope.launch {
            privacyVaultService.restoreImage(entry.id)
                .onSuccess {
                    fileRepository.notifyBatchChanged()
                    advanceAfterRemovingPath(path, "已移出至原相册", onEmpty)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(error = "移出失败：${err.message}") }
                }
        }
    }

    fun toggleFavorite() {
        val path = _uiState.value.image?.path ?: return
        val newIsFavorite = !_uiState.value.isFavorite
        // Update UI immediately
        _uiState.update { it.copy(isFavorite = newIsFavorite) }
        viewModelScope.launch {
            val config = configRepository.loadConfig()
            val currentFavorites = config.favoriteImages
            val newFavorites = if (newIsFavorite) {
                currentFavorites + path
            } else {
                currentFavorites - path
            }
            configRepository.saveConfig(config.copy(favoriteImages = newFavorites))
        }
    }

    fun toggleViewerBackground(isCurrentlyDark: Boolean? = null) {
        val currentIsDark = isCurrentlyDark ?: _uiState.value.viewerBackground.equals("black", ignoreCase = true)
        val newBg = if (currentIsDark) "white" else "black"
        setViewerBackground(newBg)
    }

    fun setViewerBackground(background: String) {
        val normalized = if (background == "white") "white" else "black"
        if (_uiState.value.viewerBackground == normalized) return

        // Update UI and global theme synchronously on Frame 0
        configRepository.updateThemeOptimistically(viewerBackground = normalized)
        _uiState.update { it.copy(viewerBackground = normalized) }

        // Persist
        viewModelScope.launch {
            try {
                val currentConfig = configRepository.loadConfig()
                val newConfig = currentConfig.copy(viewerBackground = normalized)
                configRepository.saveConfig(newConfig)
            } catch (e: Exception) {
                // Ignore save error
            }
        }
    }

    fun transformCurrentImage(
        targetFormat: com.example.albumassistant.data.service.TargetImageFormat,
        quality: Int,
        lossless: Boolean,
        edit: com.example.albumassistant.data.service.ImageEditSpec,
        replaceOriginal: Boolean,
        videoAnimOptions: com.example.albumassistant.data.service.AnimatedImageTranscoder.VideoToAnimatedOptions =
            com.example.albumassistant.data.service.AnimatedImageTranscoder.VideoToAnimatedOptions(),
        onComplete: () -> Unit = {}
    ) {
        val currentPath = _uiState.value.image?.path ?: return
        if (_uiState.value.isTransforming) return
        val isVideo = com.example.albumassistant.data.service.SupportedImageFormats.isVideoName(currentPath)
        val srcExt = File(currentPath).extension.lowercase()
        val resolvedFmt = if (isVideo && targetFormat == com.example.albumassistant.data.service.TargetImageFormat.KEEP_ORIGINAL) {
            com.example.albumassistant.data.service.TargetImageFormat.JXL
        } else {
            com.example.albumassistant.data.service.TargetImageFormat.resolveForSource(targetFormat, srcExt)
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTransforming = true, error = null) }
            try {
                taskRepository.startSingleMediaTransformTask(
                    sourcePath = currentPath,
                    targetFormat = targetFormat,
                    quality = quality,
                    lossless = lossless,
                    edit = edit,
                    replaceOriginal = replaceOriginal,
                    videoAnimOptions = videoAnimOptions,
                    onFinished = { result ->
                        viewModelScope.launch {
                            result.onSuccess { res ->
                                val beforeStr = com.example.albumassistant.data.service.ImageTransformService.formatBytesShort(res.beforeBytes)
                                val afterStr = com.example.albumassistant.data.service.ImageTransformService.formatBytesShort(res.afterBytes)
                                val deltaText = if (res.savedBytes >= 0L) {
                                    "省 ${String.format(java.util.Locale.US, "%.0f", res.savedPercent.coerceAtLeast(0f))}%"
                                } else {
                                    afterStr
                                }
                                if (res.replacedOriginal) {
                                    val updatedList = _imageList.value.map { if (it == currentPath) res.outputPath else it }
                                    _imageList.value = updatedList
                                    fileRepository.setViewerImageList(updatedList)
                                    loadImage(res.outputPath)
                                }
                                fileRepository.notifyBatchChanged()
                                val fileName = File(res.outputPath).name
                                val msg = if (res.skippedNotSmaller) {
                                    "未变小，已保留原文件（$beforeStr）"
                                } else {
                                    "已导出 $fileName（$beforeStr → $afterStr，$deltaText）"
                                }
                                _uiState.update { it.copy(isTransforming = false, message = msg) }
                            }.onFailure { err ->
                                _uiState.update {
                                    it.copy(
                                        isTransforming = false,
                                        error = "转换失败：${err.message ?: "未知错误"}"
                                    )
                                }
                            }
                        }
                    }
                )
                // 立即关闭弹窗并放行前台操作，用户可随时前往「任务」页查看进度或停止
                val submittedLabel = if (isVideo) "视频转动图 → 动态 ${resolvedFmt.shortLabel}" else "转换 → ${resolvedFmt.shortLabel}"
                _uiState.update {
                    it.copy(
                        isTransforming = false,
                        message = "已提交任务：$submittedLabel（可在「任务」页查看进度）"
                    )
                }
                onComplete()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isTransforming = false,
                        error = "提交任务失败：${e.message ?: "未知错误"}"
                    )
                }
            }
        }
    }
}

