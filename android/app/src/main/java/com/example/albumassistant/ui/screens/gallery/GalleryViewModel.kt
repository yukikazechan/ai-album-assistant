package com.example.albumassistant.ui.screens.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.albumassistant.data.repository.ConfigRepository
import com.example.albumassistant.data.repository.FileRepository
import com.example.albumassistant.data.repository.TaskRepository
import com.example.albumassistant.data.service.TaskProgressInfo
import com.example.albumassistant.data.local.entity.TaskStatus
import com.example.albumassistant.domain.model.FolderNode
import com.example.albumassistant.domain.model.ImageAsset
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.example.albumassistant.domain.model.TaskInfo
import com.example.albumassistant.domain.model.TaskStatus as ModelTaskStatus

/**
 * 视图模式（5 视图架构：时间轴 / 网格 / 瀑布流 / 沉浸图墙 / 列表）
 */
enum class ViewMode {
    TIMELINE,  // 全相册时间轴 - 年/月分组 + 智能 Hero Mosaic + 右缘快速滚动
    GRID,      // 网格视图 - 文件夹卡片 + 图片缩略图
    WATERFALL, // 瀑布流视图 - 保持原生纵横比不强裁
    GALLERY,   // 沉浸图墙 - 紧凑纯图墙
    LIST       // 列表视图 - 紧凑详情列表
}

/**
 * 排序方式
 */
enum class SortBy(val label: String) {
    NAME("名称"),
    SIZE("大小"),
    TIME("时间"),
    NSFW("NSFW 程度")
}

/**
 * 排序顺序
 */
enum class SortOrder(val label: String) {
    ASC("正序"),
    DESC("倒序")
}

/**
 * 相册页面状态
 */
data class GalleryUiState(
    val currentPath: String = "",
    val folders: List<FolderNode> = emptyList(),
    val images: List<ImageAsset> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val selectedFolderPaths: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val isStartingTask: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val blurNsfw: Boolean = true,
    val nsfwThreshold: Float = 0.7f,
    val taskProgress: TaskProgress? = null,
    val page: Int = 1,
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    // 粘贴模式
    val isPasteMode: Boolean = false,
    val itemsToPaste: List<String> = emptyList(),
    val pasteOp: String = "copy", // copy or move
    // 视图模式（默认照片时间轴，告别旧版默认宫格）
    val viewMode: ViewMode = ViewMode.TIMELINE,
    // 文件夹内是否递归展平全部子目录（仅本地文件夹生效）
    val includeSubfoldersInFolder: Boolean = false,
    // 任务模式 (用于提示)
    val taskMode: String = "full",
    val moveMode: String = "copy",
    val skipProcessed: Boolean = true,
    // 跨目录统一整理 & 跨目录批量打标
    val showCrossFolderSheet: Boolean = false,
    val isLoadingFolderGroups: Boolean = false,
    val isLaunchingCrossFolder: Boolean = false,
    val labeledFolderGroups: List<com.example.albumassistant.data.service.LabeledFolderGroup> = emptyList(),
    val showCrossFolderTagSheet: Boolean = false,
    val isLoadingPhotoFolderGroups: Boolean = false,
    val isLaunchingCrossFolderTag: Boolean = false,
    val photoFolderGroups: List<com.example.albumassistant.data.service.PhotoFolderGroup> = emptyList(),
    val activeEngineSummary: String = "",
    // 滚动到指定图片
    val scrollToImageName: String? = null,
    
    // 收藏文件夹
    val favoriteFolders: Set<String> = emptySet(),
    // 收藏图片
    val favoriteImages: Set<String> = emptySet(),
    // 排序
    val sortBy: SortBy = SortBy.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val sortRevision: Int = 0,
    val scrollToTopEventId: Int = 0,
    
    // AList Auth
    val sourceMode: String = "local",
    val albumsRoot: String = "",
    val classificationDepth: Int = 1,
    val alistUrl: String = "",
    val alistToken: String = "",
    val viewerBackground: String = "white",
    val showFolderConvertSheet: Boolean = false,
    val batchConvertSelectedPaths: List<String> = emptyList(),
    val isBatchConvertingFolder: Boolean = false,
    val batchConvertProgressText: String? = null,
    val timelineMonthIndex: List<com.example.albumassistant.domain.model.TimelineMonthIndexItem> = emptyList()
) {
    val selectedCount: Int get() = selectedIds.size + selectedFolderPaths.size
    val hasSelection: Boolean get() = selectedIds.isNotEmpty() || selectedFolderPaths.isNotEmpty()
}

/**
 * 相册页面 ViewModel
 */
@HiltViewModel
class GalleryViewModel @Inject constructor(
    private val fileRepository: FileRepository,
    private val taskRepository: TaskRepository,
    private val configRepository: ConfigRepository,
    private val imageTransformService: com.example.albumassistant.data.service.ImageTransformService,
    private val privacyVaultService: com.example.albumassistant.data.service.PrivacyVaultService,
    private val alistAutoSyncService: com.example.albumassistant.data.service.AlistAutoSyncService
) : ViewModel() {

    val alistSyncConfig = alistAutoSyncService.configFlow
    val alistSyncState = alistAutoSyncService.stateFlow
    
    private val _uiState = MutableStateFlow(GalleryUiState())
    val uiState: StateFlow<GalleryUiState> = _uiState.asStateFlow()
    
    // 路径历史栈
    private val pathStack = mutableListOf<String>()
    private val navigationGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var directoryLoadJob: kotlinx.coroutines.Job? = null
    private var loadMoreJob: kotlinx.coroutines.Job? = null

    private var activeTaskId: String? = null
    
    init {
        loadConfig()
        loadRootFolder()
        observeActiveTasks()
        observeMediaMutations()
        observeAlistSyncEvents()
    }

    private fun observeAlistSyncEvents() {
        viewModelScope.launch {
            alistAutoSyncService.syncEvents.collect { eventMsg ->
                if (eventMsg.isNotBlank()) {
                    _uiState.update { it.copy(message = eventMsg) }
                }
            }
        }
        viewModelScope.launch {
            alistAutoSyncService.mediaDownloadedEvents.collect {
                if (hasCompletedInitialLoad) {
                    refresh(silent = true)
                }
            }
        }
    }

    fun triggerAlistSyncNow() {
        alistAutoSyncService.syncNow(manual = true)
    }

    fun triggerAlistPullFromCloud() {
        viewModelScope.launch {
            alistAutoSyncService.syncBackFromCloud()
        }
    }

    fun stopAlistSync() {
        alistAutoSyncService.stopSync()
    }

    private fun observeMediaMutations() {
        viewModelScope.launch {
            fileRepository.mediaEvents.collect { event ->
                when (event) {
                    is com.example.albumassistant.data.repository.MediaMutationEvent.Deleted -> {
                        _uiState.update { state ->
                            state.copy(
                                images = state.images.filterNot { it.path == event.path },
                                selectedIds = state.selectedIds - event.path,
                                favoriteImages = state.favoriteImages - event.path
                            )
                        }
                    }
                    is com.example.albumassistant.data.repository.MediaMutationEvent.Updated -> {
                        val fresh = runCatching { fileRepository.getImageDetails(event.path) }.getOrNull() ?: return@collect
                        _uiState.update { state ->
                            state.copy(
                                images = state.images.map { if (it.path == event.path) fresh else it }
                            )
                        }
                    }
                    is com.example.albumassistant.data.repository.MediaMutationEvent.Moved,
                    is com.example.albumassistant.data.repository.MediaMutationEvent.BatchChanged -> {
                        if (!isBatchDeleting.get()) {
                            refresh(silent = true)
                        }
                    }
                }
            }
        }
    }
    
    private var lastLoadedFlatMode: Boolean? = null
    private var hasCompletedInitialLoad: Boolean = false

    fun toggleIncludeSubfoldersInFolder() {
        val next = !_uiState.value.includeSubfoldersInFolder
        _uiState.update { it.copy(includeSubfoldersInFolder = next) }
        navigateTo(_uiState.value.currentPath, addToStack = false)
    }

    /**
     * App 返回前台（相机拍完照、或从隐私空间收回返回）时调用：
     * 1. 触发隐私盾增量补扫（防止退后台期间拍的新图漏检）；
     * 2. 若当前位于本机相册或根目录照片流，静默无感刷新（绝不闪 Loading 转圈）。
     */
    fun onScreenResumed() {
        viewModelScope.launch {
            runCatching { privacyVaultService.screenPendingNewImagesOnResume() }
        }
        val state = _uiState.value
        if (hasCompletedInitialLoad && !state.isLoading && !state.currentPath.startsWith("alist://")) {
            refresh(silent = true)
        }
    }

    private fun loadConfig() {
        viewModelScope.launch {
            configRepository.configFlow.collect { config ->
                val currentMode = config.sourceMode
                
                // 收藏在本地/AList 可并存展示，不再按 sourceMode 互斥过滤
                val filteredFavorites = config.favoriteFolders
                    .mapNotNull { storagePathToUiPath(it) }
                    .toSet()

                // 图片收藏同理（保证 AList 下保持 alist:// 语义）
                val filteredFavImages = config.favoriteImages
                    .mapNotNull { storagePathToUiPath(it) }
                    .toSet()

                val resolvedViewMode = when (config.viewMode) {
                    "timeline" -> ViewMode.TIMELINE
                    "waterfall" -> ViewMode.WATERFALL
                    "list" -> ViewMode.LIST
                    "gallery" -> ViewMode.GALLERY
                    // 旧版遗留的 "grid" 兜底迁移到照片时间轴，防止任何路径把用户退回旧宫格
                    else -> ViewMode.TIMELINE
                }
                val wantFlat = shouldUseFlatLocalStream(
                    path = _uiState.value.currentPath,
                    viewMode = resolvedViewMode,
                    includeSubfolders = _uiState.value.includeSubfoldersInFolder
                )
                val needModeReload = lastLoadedFlatMode != null && lastLoadedFlatMode != wantFlat

                _uiState.update {
                    val cfgSortBy = when (config.gallerySortBy.lowercase()) {
                        "size" -> SortBy.SIZE
                        "time" -> SortBy.TIME
                        "nsfw" -> SortBy.NSFW
                        else -> SortBy.NAME
                    }
                    val cfgSortOrder = if (config.gallerySortOrder.equals("desc", ignoreCase = true)) {
                        SortOrder.DESC
                    } else {
                        SortOrder.ASC
                    }
                    val sortedImages = if (wantFlat) it.images else sortImages(it.images, cfgSortBy, cfgSortOrder)
                    it.copy(
                        blurNsfw = config.blurNsfw,
                        nsfwThreshold = config.nsfwThreshold,
                        viewMode = resolvedViewMode,
                        taskMode = config.taskMode,
                        moveMode = config.moveMode,
                        skipProcessed = config.skipProcessed,

                        favoriteFolders = filteredFavorites,
                        favoriteImages = filteredFavImages,

                        albumsRoot = config.albumsRoot,
                        classificationDepth = config.subcategoryDepth,
                        alistUrl = config.alistUrl,
                        alistToken = config.alistToken,
                        sourceMode = currentMode,
                        viewerBackground = config.viewerBackground,
                        sortBy = cfgSortBy,
                        sortOrder = cfgSortOrder,
                        images = sortedImages
                    )
                }
                if (needModeReload || (lastLoadedFlatMode == null && wantFlat)) {
                    navigateTo(_uiState.value.currentPath, addToStack = false)
                }
            }
        }
    }
    
    /**
     * 加载根目录
     */
    companion object {
        const val FAVORITE_IMAGES_PATH = "favorites://images"

        /**
         * 统一判定当前路径与视图是否应走扁平媒体流（navigateTo / loadNextPage / refresh 三处严格共用，彻底根除刷新走错分支）：
         * - 根目录 (`""`) + 时间轴/瀑布流 → 拉平全机本地照片流；
         * - 本地文件夹 (`currentPath.isNotEmpty()`) + 开启「含子目录」→ 拉平该目录及子目录；
         * - 本地文件夹 + 关闭「含子目录」→ 严格按当前目录加载（保留子文件夹入口 + 当前目录照片，可自由切网格/图墙/瀑布流/时间轴/列表）。
         */
        fun shouldUseFlatLocalStream(
            path: String,
            viewMode: ViewMode,
            includeSubfolders: Boolean
        ): Boolean {
            if (path.startsWith("alist://") || path == FAVORITE_IMAGES_PATH) return false
            if (path.isEmpty()) return viewMode == ViewMode.TIMELINE || viewMode == ViewMode.WATERFALL
            return includeSubfolders
        }

        // Helper to handle legacy paths (assume local) and prefixed paths
        private fun getSourceModeFromPath(path: String): String {
            return when {
                path.startsWith("alist:") || path.startsWith("alist://") -> "alist"
                path.startsWith("local:") -> "local"
                else -> "local"
            }
        }

        /**
         * 存储层路径（local:/alist: 前缀） -> UI 路径（本地绝对路径 / alist://）
         * 并按当前源模式过滤。
         */
        private fun storagePathToUiPath(storagePath: String): String? {
            // 兼容历史无前缀数据：按本地路径处理
            if (!storagePath.startsWith("alist:") && !storagePath.startsWith("local:")) {
                return storagePath
            }

            return when {
                storagePath.startsWith("alist://") -> storagePath
                storagePath.startsWith("alist:") -> {
                    val raw = storagePath.removePrefix("alist:").trimStart('/')
                    "alist://$raw"
                }
                storagePath.startsWith("local:") -> storagePath.removePrefix("local:")
                else -> storagePath
            }
        }

        /** UI 路径 -> 存储层路径（带 local:/alist: 前缀） */
        private fun uiPathToStoragePath(uiPath: String): String {
            return when {
                uiPath.startsWith("alist://") -> "alist:${uiPath.removePrefix("alist://").trimStart('/')}"
                uiPath.startsWith("local:") || uiPath.startsWith("alist:") -> uiPath
                else -> "local:$uiPath"
            }
        }
    }

    private fun loadRootFolder() {
        navigateTo("", addToStack = false)
    }
    
    /**
     * 导航到指定路径
     */
    fun navigateTo(path: String, addToStack: Boolean = true, scrollToImage: String? = null) {
        if (addToStack && path != _uiState.value.currentPath) {
            // 保存当前路径到历史栈
            pathStack.add(_uiState.value.currentPath)
        }
        val requestToken = navigationGeneration.incrementAndGet()
        directoryLoadJob?.cancel()
        loadMoreJob?.cancel()
        
        directoryLoadJob = viewModelScope.launch {
            _uiState.update { 
                it.copy(
                    isLoading = true, 
                    isLoadingMore = false,
                    error = null, 
                    selectedIds = emptySet(),
                    selectedFolderPaths = emptySet(),
                    currentPath = path,
                    page = 1,
                    images = emptyList(), // Clear images to avoid showing old ones
                    folders = emptyList(),
                    hasMore = false,
                    scrollToImageName = null
                ) 
            }
            
            try {
                val activeMode = _uiState.value.viewMode
                val flatLocalStream = shouldUseFlatLocalStream(
                    path = path,
                    viewMode = activeMode,
                    includeSubfolders = _uiState.value.includeSubfoldersInFolder
                )
                lastLoadedFlatMode = flatLocalStream

                val shouldLoadAll = shouldLoadAllForSort(_uiState.value.sortBy, _uiState.value.sortOrder)
                val firstPageSize = if (shouldLoadAll) 0 else 60
                val contents = when {
                    path == FAVORITE_IMAGES_PATH -> fileRepository.listFavoriteImages(
                        favoritePaths = _uiState.value.favoriteImages,
                        page = 1,
                        pageSize = if (shouldLoadAll) 0 else 50
                    )
                    flatLocalStream -> fileRepository.listFlattenedMedia(
                        scopePath = path,
                        page = 1,
                        pageSize = 480,
                        forceRefresh = true
                    )
                    else -> fileRepository.listFolder(path, page = 1, pageSize = firstPageSize, targetImageName = scrollToImage)
                }

                // 防止慢速 AList 异步返回覆盖用户已经切走的新路径
                if (requestToken != navigationGeneration.get()) return@launch
                hasCompletedInitialLoad = true
                
                _uiState.update {
                    val orderedImages = if (flatLocalStream) {
                        contents.images // 已按拍摄/修改时间倒序，时间轴与瀑布流直接呈现最新照片
                    } else {
                        sortImages(contents.images, it.sortBy, it.sortOrder)
                    }
                    it.copy(
                        isLoading = false,
                        folders = if (flatLocalStream) emptyList() else contents.folders,
                        images = orderedImages,
                        page = contents.page,
                        hasMore = contents.images.size < contents.totalCount,
                        currentPath = path,
                        scrollToImageName = scrollToImage,
                        timelineMonthIndex = contents.timelineMonthIndex
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestToken != navigationGeneration.get()) return@launch
                if (addToStack && path.isNotEmpty()) pathStack.removeLastOrNull()
                _uiState.update {
                    it.copy(isLoading = false, error = e.message)
                }
            }
        }
    }

    /**
     * 清除滚动目标
     */
    fun clearScrollTarget() {
        _uiState.update { it.copy(scrollToImageName = null) }
    }
    
    /**
     * 加载下一页
     */
    fun loadNextPage() {
        val currentState = _uiState.value
        if (currentState.isLoading || currentState.isLoadingMore || !currentState.hasMore) return
        val requestToken = navigationGeneration.get()
        val expectedPath = currentState.currentPath

        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }

            try {
                val flatLocalStream = shouldUseFlatLocalStream(
                    path = currentState.currentPath,
                    viewMode = currentState.viewMode,
                    includeSubfolders = currentState.includeSubfoldersInFolder
                )
                val shouldLoadAll = !flatLocalStream && shouldLoadAllForSort(currentState.sortBy, currentState.sortOrder)
                if (shouldLoadAll) {
                    _uiState.update { it.copy(isLoadingMore = false, hasMore = false) }
                    return@launch
                }

                val nextPage = currentState.page + 1
                val contents = when {
                    currentState.currentPath == FAVORITE_IMAGES_PATH ->
                        fileRepository.listFavoriteImages(favoritePaths = currentState.favoriteImages, page = nextPage, pageSize = 50)
                    flatLocalStream ->
                        fileRepository.listFlattenedMedia(scopePath = currentState.currentPath, page = nextPage, pageSize = 480, forceRefresh = false)
                    else ->
                        fileRepository.listFolder(currentState.currentPath, page = nextPage, pageSize = 60)
                }

                if (requestToken != navigationGeneration.get() || _uiState.value.currentPath != expectedPath) {
                    return@launch
                }

                _uiState.update {
                    val merged = it.images + contents.images
                    it.copy(
                        isLoadingMore = false,
                        images = if (flatLocalStream) merged else sortImages(merged, it.sortBy, it.sortOrder),
                        page = nextPage,
                        hasMore = if (contents.pageSize <= 0) false else merged.size < contents.totalCount
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestToken != navigationGeneration.get()) return@launch
                _uiState.update {
                    it.copy(isLoadingMore = false, error = "加载更多失败: ${e.message}")
                }
            }
        }
    }

    /**
     * 按时间轴快速跳转月份自动预取后续分页，确保 2025 / 更早年份月份可一步精准到达。
     */
    suspend fun ensureTimelineMonthLoaded(targetMonthKey: String): Boolean {
        if (targetMonthKey.isBlank()) return false
        val cal = java.util.Calendar.getInstance()
        fun containsMonth(images: List<ImageAsset>): Boolean {
            return images.any { img ->
                val epoch = com.example.albumassistant.domain.model.parseTimelineEpochMs(img.modified)
                val key = if (epoch <= 0L) {
                    "0000-00"
                } else {
                    cal.timeInMillis = epoch
                    String.format(
                        java.util.Locale.US,
                        "%04d-%02d",
                        cal.get(java.util.Calendar.YEAR),
                        cal.get(java.util.Calendar.MONTH) + 1
                    )
                }
                key == targetMonthKey || key.startsWith(targetMonthKey)
            }
        }

        val initial = _uiState.value
        if (containsMonth(initial.images)) return true
        if (!initial.hasMore) return false

        loadMoreJob?.cancel()
        val requestToken = navigationGeneration.get()
        val expectedPath = initial.currentPath
        var safetyIterations = 0
        while (safetyIterations < 40) {
            safetyIterations++
            val state = _uiState.value
            if (requestToken != navigationGeneration.get() || state.currentPath != expectedPath) return false
            if (containsMonth(state.images)) return true
            if (!state.hasMore) return false

            val flatLocalStream = shouldUseFlatLocalStream(
                path = state.currentPath,
                viewMode = state.viewMode,
                includeSubfolders = state.includeSubfoldersInFolder
            )
            val nextPage = state.page + 1
            _uiState.update { it.copy(isLoadingMore = true) }
            val contents = try {
                when {
                    state.currentPath == FAVORITE_IMAGES_PATH ->
                        fileRepository.listFavoriteImages(favoritePaths = state.favoriteImages, page = nextPage, pageSize = 50)
                    flatLocalStream ->
                        fileRepository.listFlattenedMedia(scopePath = state.currentPath, page = nextPage, pageSize = 240, forceRefresh = false)
                    else ->
                        fileRepository.listFolder(state.currentPath, page = nextPage, pageSize = 60)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingMore = false) }
                return false
            }

            if (requestToken != navigationGeneration.get() || _uiState.value.currentPath != expectedPath) {
                _uiState.update { it.copy(isLoadingMore = false) }
                return false
            }
            if (contents.images.isEmpty()) {
                _uiState.update { it.copy(isLoadingMore = false, hasMore = false) }
                return containsMonth(_uiState.value.images)
            }
            var foundNow = false
            _uiState.update { cur ->
                val existingIds = cur.images.asSequence().map { it.path }.toHashSet()
                val appended = cur.images + contents.images.filter { it.path !in existingIds }
                val finalImages = if (flatLocalStream) appended else sortImages(appended, cur.sortBy, cur.sortOrder)
                foundNow = containsMonth(finalImages)
                cur.copy(
                    isLoadingMore = false,
                    images = finalImages,
                    page = nextPage,
                    hasMore = if (contents.pageSize <= 0) false else finalImages.size < contents.totalCount
                )
            }
            if (foundNow) return true
        }
        return containsMonth(_uiState.value.images)
    }

    /**
     * 返回上级目录
     */
    fun navigateUp() {
        val previousPath = pathStack.removeLastOrNull() ?: return
        navigateTo(previousPath, addToStack = false)
    }
    
    // REDO navigateUp to just call load with page 1
    /*
    fun navigateUp() {
        val previousPath = pathStack.removeLastOrNull() ?: return
        viewModelScope.launch {
            _uiState.update { 
                it.copy(
                    isLoading = true, 
                    error = null, 
                    selectedIds = emptySet(),
                    currentPath = previousPath,
                    page = 1,
                    images = emptyList(),
                    folders = emptyList()
                ) 
            }
            
            try {
                val contents = fileRepository.listFolder(previousPath, page = 1)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        folders = contents.folders,
                        images = contents.images,
                        currentPath = previousPath,
                        page = 1,
                        hasMore = contents.images.size >= contents.pageSize
                    )
                }
            } catch (e: Exception) {
                 _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }
    */
    
    /**
     * 刷新当前视图（严格与 navigateTo 共用扁平流判定，修复照片流下点刷新/收回临时显示失效的核心 Bug）。
     * @param silent 为 true 时后台无感刷新并原位替换数据，绝不清空画面闪 Loading 转圈。
     */
    fun refresh(silent: Boolean = false) {
        val snapshot = _uiState.value
        val currentPath = snapshot.currentPath
        val flatLocalStream = shouldUseFlatLocalStream(
            path = currentPath,
            viewMode = snapshot.viewMode,
            includeSubfolders = snapshot.includeSubfoldersInFolder
        )
        lastLoadedFlatMode = flatLocalStream

        val requestToken = navigationGeneration.incrementAndGet()
        directoryLoadJob?.cancel()
        loadMoreJob?.cancel()
        directoryLoadJob = viewModelScope.launch {
            if (!silent) {
                _uiState.update { it.copy(isLoading = true, isLoadingMore = false, error = null) }
            }

            try {
                val shouldLoadAll = !flatLocalStream && shouldLoadAllForSort(snapshot.sortBy, snapshot.sortOrder)
                val targetFlatSize = maxOf(240, snapshot.images.size)
                val targetFolderSize = if (shouldLoadAll) 0 else maxOf(60, snapshot.images.size)
                val contents = when {
                    currentPath == FAVORITE_IMAGES_PATH -> fileRepository.listFavoriteImages(
                        favoritePaths = snapshot.favoriteImages,
                        page = 1,
                        pageSize = if (shouldLoadAll) 0 else maxOf(50, snapshot.images.size)
                    )
                    flatLocalStream -> fileRepository.listFlattenedMedia(
                        scopePath = currentPath,
                        page = 1,
                        pageSize = targetFlatSize,
                        forceRefresh = true
                    )
                    else -> fileRepository.listFolder(currentPath, page = 1, pageSize = targetFolderSize)
                }

                if (requestToken != navigationGeneration.get()) return@launch
                hasCompletedInitialLoad = true

                _uiState.update { state ->
                    val orderedImages = if (flatLocalStream) {
                        contents.images
                    } else {
                        sortImages(contents.images, state.sortBy, state.sortOrder)
                    }
                    val computedPage = if (flatLocalStream) {
                        ((orderedImages.size + 239) / 240).coerceAtLeast(1)
                    } else 1
                    state.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        error = null,
                        folders = if (flatLocalStream) emptyList() else contents.folders,
                        images = orderedImages,
                        page = computedPage,
                        hasMore = if (contents.pageSize <= 0) false else orderedImages.size < contents.totalCount,
                        timelineMonthIndex = if (contents.timelineMonthIndex.isNotEmpty()) contents.timelineMonthIndex else state.timelineMonthIndex
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestToken != navigationGeneration.get()) return@launch
                _uiState.update {
                    it.copy(isLoading = false, error = if (silent) it.error else e.message)
                }
            }
        }
    }

    /**
     * 清除当前路径下的所有分类数据
     */
    fun clearCurrentPathData() {
        val currentPath = _uiState.value.currentPath
        if (currentPath.isEmpty()) return

        viewModelScope.launch {
            try {
                _uiState.update { it.copy(isLoading = true) }
                fileRepository.clearResultsByPathPrefix(currentPath)
                // Refresh to show updated state (no tags)
                refresh()
            } catch (e: Exception) {
                 _uiState.update { it.copy(isLoading = false, error = "清除数据失败: ${e.message}") }
            }
        }
    }
    
    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null) }
    }
    
    fun toggleFavorite(path: String) {
        viewModelScope.launch {
            val config = configRepository.loadConfig()
            val fullFavorites = config.favoriteFolders
            
            val isCurrentlyFavorite = _uiState.value.favoriteFolders.contains(path)
            
            val storagePath = uiPathToStoragePath(path)
            val newFavorites = if (isCurrentlyFavorite) {
                fullFavorites.filter { it != storagePath }.toSet()
            } else {
                fullFavorites + storagePath
            }
            
            configRepository.saveConfig(config.copy(favoriteFolders = newFavorites))
        }
    }

    /**
     * 切换选中文件夹的收藏状态
     */
    fun toggleSelectionFavorites() {
        val selectedPaths = _uiState.value.selectedFolderPaths
        if (selectedPaths.isEmpty()) return

        viewModelScope.launch {
            val config = configRepository.loadConfig()
            val fullFavorites = config.favoriteFolders
            
            val currentModeFavorites = _uiState.value.favoriteFolders
            val allSelectedAreFavorites = selectedPaths.all { currentModeFavorites.contains(it) }
            
            val selectedStoragePaths = selectedPaths.map { uiPathToStoragePath(it) }.toSet()
            val newFavorites = if (allSelectedAreFavorites) {
                fullFavorites - selectedStoragePaths
            } else {
                fullFavorites + selectedStoragePaths
            }
            
            configRepository.saveConfig(config.copy(favoriteFolders = newFavorites))
            
            // 退出选择模式
            _uiState.update { it.copy(selectedFolderPaths = emptySet(), selectedIds = emptySet()) }
        }
    }
    
    fun isFavorite(path: String): Boolean {
        return _uiState.value.favoriteFolders.contains(path)
    }

    // === Image Favorites ===

    fun toggleImageFavorite(path: String) {
        viewModelScope.launch {
            val config = configRepository.loadConfig()
            val fullFavorites = config.favoriteImages

            val storagePath = uiPathToStoragePath(path)
            val isCurrentlyFavorite = _uiState.value.favoriteImages.contains(path) ||
                fullFavorites.contains(storagePath) ||
                fullFavorites.contains(path)

            val newFavorites = if (isCurrentlyFavorite) {
                fullFavorites.filterNot { it == storagePath || it == path }.toSet()
            } else {
                fullFavorites + storagePath
            }

            configRepository.saveConfig(config.copy(favoriteImages = newFavorites))
            _uiState.update { state ->
                val nextFavs = if (isCurrentlyFavorite) state.favoriteImages - path else state.favoriteImages + path
                val nextImages = if (isCurrentlyFavorite && state.currentPath == FAVORITE_IMAGES_PATH) {
                    state.images.filterNot { it.path == path }
                } else state.images
                val nextSel = if (isCurrentlyFavorite && state.currentPath == FAVORITE_IMAGES_PATH) {
                    state.selectedIds - path
                } else state.selectedIds
                state.copy(
                    favoriteImages = nextFavs,
                    images = nextImages,
                    selectedIds = nextSel,
                    message = if (isCurrentlyFavorite) "已取消收藏" else "已加入收藏"
                )
            }
        }
    }

    /**
     * 切换选中图片的收藏状态
     */
    fun toggleSelectionImageFavorites() {
        val selectedIds = _uiState.value.selectedIds
        if (selectedIds.isEmpty()) return

        viewModelScope.launch {
            val config = configRepository.loadConfig()
            val fullFavorites = config.favoriteImages

            val currentModeFavorites = _uiState.value.favoriteImages
            val allSelectedAreFavorites = selectedIds.all { currentModeFavorites.contains(it) }

            val selectedStoragePaths = selectedIds.map { uiPathToStoragePath(it) }.toSet()
            val newFavorites = if (allSelectedAreFavorites) {
                fullFavorites - selectedStoragePaths
            } else {
                fullFavorites + selectedStoragePaths
            }

            configRepository.saveConfig(config.copy(favoriteImages = newFavorites))

            // 退出选择模式
            _uiState.update { it.copy(selectedIds = emptySet(), selectedFolderPaths = emptySet()) }
        }
    }

    /**
     * 同时切换“选中文件夹 + 选中图片”的收藏状态
     */
    fun toggleSelectionAllFavorites() {
        val state = _uiState.value
        val selectedFolderPaths = state.selectedFolderPaths
        val selectedIds = state.selectedIds
        if (selectedFolderPaths.isEmpty() && selectedIds.isEmpty()) return

        viewModelScope.launch {
            val config = configRepository.loadConfig()

            val folderStoragePaths = selectedFolderPaths.map { uiPathToStoragePath(it) }.toSet()
            val imageStoragePaths = selectedIds.map { uiPathToStoragePath(it) }.toSet()

            val allFoldersFavorited = selectedFolderPaths.all { state.favoriteFolders.contains(it) }
            val allImagesFavorited = selectedIds.all { state.favoriteImages.contains(it) }

            val newFolderFavorites = if (allFoldersFavorited) {
                config.favoriteFolders - folderStoragePaths - selectedFolderPaths
            } else {
                config.favoriteFolders + folderStoragePaths
            }

            val newImageFavorites = if (allImagesFavorited) {
                config.favoriteImages - imageStoragePaths - selectedIds
            } else {
                config.favoriteImages + imageStoragePaths
            }

            configRepository.saveConfig(
                config.copy(
                    favoriteFolders = newFolderFavorites,
                    favoriteImages = newImageFavorites
                )
            )

            _uiState.update { cur ->
                val nextImages = if (allImagesFavorited && cur.currentPath == FAVORITE_IMAGES_PATH) {
                    cur.images.filterNot { it.path in selectedIds || it.id in selectedIds }
                } else cur.images
                val nextFavImgs = if (allImagesFavorited) cur.favoriteImages - selectedIds else cur.favoriteImages + selectedIds
                val nextFavDirs = if (allFoldersFavorited) cur.favoriteFolders - selectedFolderPaths else cur.favoriteFolders + selectedFolderPaths
                cur.copy(
                    images = nextImages,
                    favoriteImages = nextFavImgs,
                    favoriteFolders = nextFavDirs,
                    selectedIds = emptySet(),
                    selectedFolderPaths = emptySet(),
                    message = if (allFoldersFavorited && allImagesFavorited) "已取消收藏" else "已加入收藏"
                )
            }
        }
    }

    fun isImageFavorite(path: String): Boolean {
        return _uiState.value.favoriteImages.contains(path)
    }

    /**
     * 切换图片选中状态
     */
    fun toggleSelection(imageId: String) {
        _uiState.update { state ->
            val newSelectedIds = if (state.selectedIds.contains(imageId)) {
                state.selectedIds - imageId
            } else {
                state.selectedIds + imageId
            }
            state.copy(selectedIds = newSelectedIds)
        }
    }
    
    /**
     * 切换文件夹选中状态
     */
    fun toggleFolderSelection(folderPath: String) {
        _uiState.update { state ->
            val newSelectedPaths = if (state.selectedFolderPaths.contains(folderPath)) {
                state.selectedFolderPaths - folderPath
            } else {
                state.selectedFolderPaths + folderPath
            }
            state.copy(selectedFolderPaths = newSelectedPaths)
        }
    }
    
    /**
     * 全选/取消全选
     */
    fun toggleSelectAll() {
        viewModelScope.launch {
            val state = _uiState.value
            val allImagesSelected = state.selectedIds.size == state.images.size && !state.hasMore
            val allFoldersSelected = state.selectedFolderPaths.size == state.folders.size
            if (allImagesSelected && allFoldersSelected) {
                // 取消全选
                _uiState.update { it.copy(selectedIds = emptySet(), selectedFolderPaths = emptySet()) }
            } else {
                if (state.hasMore) {
                    // 加载所有图片（不分页）以获取完整 ID 列表
                    try {
                        val allContents = if (state.currentPath == FAVORITE_IMAGES_PATH) {
                            fileRepository.listFavoriteImages(
                                favoritePaths = state.favoriteImages,
                                page = 1,
                                pageSize = 0
                            )
                        } else {
                            fileRepository.listFolder(state.currentPath, page = 1, pageSize = 0)
                        }
                        _uiState.update {
                            val fullImages = sortImages(allContents.images, it.sortBy, it.sortOrder)
                            it.copy(
                                selectedIds = fullImages.map { img -> img.id }.toSet(),
                                selectedFolderPaths = it.folders.map { f -> f.path }.toSet(),
                                images = fullImages,
                                hasMore = false
                            )
                        }
                    } catch (e: Exception) {
                        // 回退：仅选择已加载的图片
                        _uiState.update {
                            it.copy(
                                selectedIds = it.images.map { img -> img.id }.toSet(),
                                selectedFolderPaths = it.folders.map { f -> f.path }.toSet()
                            )
                        }
                    }
                } else {
                    // 全选已加载的图片
                    _uiState.update {
                        it.copy(
                            selectedIds = it.images.map { img -> img.id }.toSet(),
                            selectedFolderPaths = it.folders.map { f -> f.path }.toSet()
                        )
                    }
                }
            }
        }
    }
    
    /**
     * 切换 NSFW 模糊
     */
    fun toggleBlurNsfw() {
        // Toggle locally, typically we might want to save this to config too? 
        // For now just local toggle as per previous implementation logic, 
        // but arguably it should update config. 
        // Since we injected configRepository, let's keep it simple for now and just update state.
        _uiState.update { it.copy(blurNsfw = !it.blurNsfw) }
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
     * 开始复制选中项
     */
    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet(), selectedFolderPaths = emptySet()) }
    }

    fun startCopySelected() {
        val selectedImages = _uiState.value.selectedIds.toList()
        val selectedFolders = _uiState.value.selectedFolderPaths.toList()
        val allSelected = selectedImages + selectedFolders
        if (allSelected.isEmpty()) return
        
        _uiState.update { 
            it.copy(
                isPasteMode = true,
                itemsToPaste = allSelected,
                pasteOp = "copy",
                selectedIds = emptySet(),
                selectedFolderPaths = emptySet()
            ) 
        }
    }

    /**
     * 开始移动选中项
     */
    fun startMoveSelected() {
        val selectedImages = _uiState.value.selectedIds.toList()
        val selectedFolders = _uiState.value.selectedFolderPaths.toList()
        val allSelected = selectedImages + selectedFolders
        if (allSelected.isEmpty()) return
        
        _uiState.update { 
            it.copy(
                isPasteMode = true,
                itemsToPaste = allSelected,
                pasteOp = "move",
                selectedIds = emptySet(),
                selectedFolderPaths = emptySet()
            ) 
        }
    }

    /**
     * 取消粘贴模式
     */
    fun cancelPaste() {
        _uiState.update { 
            it.copy(
                isPasteMode = false,
                itemsToPaste = emptyList(),
                pasteOp = "copy"
            ) 
        }
    }

    /**
     * 执行粘贴（全面支持 本地↔本地、AList↔AList、本地→AList 流式上传、AList→本地 下载，自动复制或迁移 AI 标签）
     */
    fun pasteHere() {
        val currentState = _uiState.value
        val items = currentState.itemsToPaste
        val op = currentState.pasteOp
        val destDir = currentState.currentPath
        
        if (items.isEmpty() || destDir.isEmpty()) return
        if (destDir == "alist://" || destDir == "alist:///") {
            _uiState.update { it.copy(error = "请先进入具体的 AList 网盘存储目录后再点击「粘贴到此处」") }
            return
        }
        
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, isPasteMode = false, error = null) }
            try {
                var successCount = 0
                val failedItems = mutableListOf<String>()
                val failureReasons = mutableListOf<String>()
                items.forEachIndexed { idx, srcPath ->
                     val fileName = srcPath.trimEnd('/').substringAfterLast("/")
                     val destPath = if (destDir.endsWith("/")) "$destDir$fileName" else "$destDir/$fileName"
                     if (items.size > 1 || (srcPath.startsWith("alist://") != destDir.startsWith("alist://"))) {
                         val verb = when {
                             !srcPath.startsWith("alist://") && destDir.startsWith("alist://") -> if (op == "move") "上传并移动" else "上传到 AList"
                             srcPath.startsWith("alist://") && !destDir.startsWith("alist://") -> if (op == "move") "下载并移动" else "下载到本地"
                             op == "move" -> "移动"
                             else -> "复制"
                         }
                         _uiState.update { it.copy(message = "正在${verb} (${idx + 1}/${items.size})：$fileName") }
                     }
                     val result = try {
                         if (op == "move") fileRepository.moveFile(srcPath, destPath)
                         else fileRepository.copyFile(srcPath, destPath)
                     } catch (e: kotlinx.coroutines.CancellationException) {
                         throw e
                     } catch (e: Exception) {
                         failureReasons.add("$fileName：${e.message}")
                         false
                     }
                     if (result) successCount++ else failedItems.add(srcPath)
                }
                
                // Refresh
                refresh()
                val crossToAlist = destDir.startsWith("alist://") && items.any { !it.startsWith("alist://") }
                val actionLabel = when {
                    crossToAlist && op == "move" -> "上传并移动到 AList"
                    crossToAlist -> "复制到 AList"
                    op == "move" -> "移动"
                    else -> "复制"
                }
                _uiState.update {
                    it.copy(
                        isPasteMode = failedItems.isNotEmpty(),
                        itemsToPaste = failedItems,
                        message = "成功$actionLabel $successCount 项" +
                            if (failedItems.isEmpty()) "" else "；${failedItems.size} 项失败，失败项已保留。${failureReasons.take(3).joinToString("；")}"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { 
                     it.copy(isLoading = false, isPasteMode = true, error = "粘贴失败: ${e.message}") 
                }
            }
        }
    }

    /**
     * 将选中的本地照片/视频手动移入隐私空间
     */
    fun quarantineSelectedImages() {
        val localPaths = _uiState.value.selectedIds.filterNot { it.startsWith("alist://") }
        if (localPaths.isEmpty()) return
        val localPathSet = localPaths.toSet()
        val scoreMap = _uiState.value.images.associate { it.path to (it.label?.nsfw ?: 0f) }
        // 乐观即时移除并退出多选，避免闪烁加载圈
        _uiState.update { state ->
            state.copy(
                images = state.images.filterNot { it.path in localPathSet || it.id in localPathSet },
                selectedIds = emptySet(),
                selectedFolderPaths = emptySet()
            )
        }
        viewModelScope.launch {
            var moved = 0
            for (path in localPaths) {
                val res = privacyVaultService.quarantineImage(path, scoreMap[path] ?: 0f)
                if (res.isSuccess) moved++
            }
            if (moved > 0) {
                fileRepository.notifyBatchChanged()
            }
            if (moved < localPaths.size) {
                refresh(silent = true)
            }
            _uiState.update {
                it.copy(
                    message = if (moved > 0) "已隐藏 $moved 项" else "移入隐私空间失败"
                )
            }
        }
    }

    private val isBatchDeleting = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * 删除选中项（同时支持本地存储与 AList 网盘文件/文件夹删除）：
     * - 乐观即时移除选中项，绝不切 `isLoading = true` 或误走 `listFolder("")` 导致照片模式先闪出文件夹；
     * - 后台静默完成批量删除后仅针对当前视图模式（时间轴/瀑布流扁平流或目录）做一次静默同步。
     */
    fun deleteSelectedItems() {
        val selectedImages = _uiState.value.selectedIds.toList()
        val selectedFolders = _uiState.value.selectedFolderPaths.toList()
        val allSelected = selectedImages + selectedFolders
        if (allSelected.isEmpty()) return

        val selectedImageSet = selectedImages.toSet()
        val selectedFolderSet = selectedFolders.toSet()

        // 1. 立即乐观移除 UI 条目并退出多选态（0 闪屏、0 切文件夹）
        _uiState.update { state ->
            state.copy(
                images = state.images.filterNot { it.id in selectedImageSet || it.path in selectedImageSet },
                folders = state.folders.filterNot { it.path in selectedFolderSet },
                selectedIds = emptySet(),
                selectedFolderPaths = emptySet(),
                error = null
            )
        }

        viewModelScope.launch {
            isBatchDeleting.set(true)
            try {
                val deletedPaths = mutableListOf<String>()
                val failReasons = mutableListOf<String>()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    allSelected.forEach { path ->
                        val ok = try {
                            fileRepository.deleteFile(path)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failReasons.add("${path.substringAfterLast('/')}：${e.message}")
                            false
                        }
                        if (ok) deletedPaths.add(path)
                    }
                }

                val failedCount = allSelected.size - deletedPaths.size
                _uiState.update { state ->
                    state.copy(
                        message = if (deletedPaths.isNotEmpty()) "已删除 ${deletedPaths.size} 项" else null,
                        error = if (failedCount <= 0) null else {
                            val detail = failReasons.take(2).joinToString("；")
                            "$failedCount 项删除失败${if (detail.isNotBlank()) "（$detail）" else "，请检查权限"}"
                        }
                    )
                }
                // 仅在有失败项或删除了文件夹时需要静默校对列表（严格沿用 shouldUseFlatLocalStream，绝不闪出文件夹）
                if (failedCount > 0 || selectedFolders.isNotEmpty()) {
                    refresh(silent = true)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(error = "删除失败: ${e.message}")
                }
                refresh(silent = true)
            } finally {
                isBatchDeleting.set(false)
            }
        }
    }

    /**
     * 清除选中的图片数据
     */
    fun clearSelectedImagesData() {
        val selectedIds = _uiState.value.selectedIds.toList()
        val selectedFolders = _uiState.value.selectedFolderPaths.toList()
        if (selectedIds.isEmpty() && selectedFolders.isEmpty()) return
        if (selectedFolders.isEmpty()) {
            clearImagesData(selectedIds)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                if (selectedIds.isNotEmpty()) {
                    fileRepository.clearResults(selectedIds)
                }
                selectedFolders.forEach { folderPath ->
                    fileRepository.clearResultsByPathPrefix(folderPath)
                }
                _uiState.update {
                    it.copy(
                        selectedIds = emptySet(),
                        selectedFolderPaths = emptySet()
                    )
                }
                refresh()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        message = "已清除 ${selectedIds.size + selectedFolders.size} 项的分类数据"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = "清除数据失败: ${e.message}")
                }
            }
        }
    }

    /**
     * 清除图片数据
     */
    fun clearImagesData(ids: List<String>) {
        if (ids.isEmpty()) return
        
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                fileRepository.clearResults(ids)
                
                // Clear selection if any of the cleared images were selected
                if (_uiState.value.selectedIds.any { it in ids }) {
                     _uiState.update { 
                         it.copy(
                             selectedIds = it.selectedIds - ids.toSet(),
                             selectedFolderPaths = it.selectedFolderPaths // Keep folder selection?
                         ) 
                     }
                }
                
                // Refresh list
                refresh()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        message = "已清除 ${ids.size} 项的数据"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { 
                     it.copy(isLoading = false, error = "清除数据失败: ${e.message}") 
                }
            }
        }
    }

    /**
     * 开始分类任务
     */
    fun startClassification(
        overrideTaskMode: String? = null,
        overrideSkipProcessed: Boolean? = null
    ) {
        val currentPath = _uiState.value.currentPath
        
        // 防止重复点击
        if (currentPath.isEmpty() || _uiState.value.isStartingTask) return
        
        viewModelScope.launch {
            _uiState.update { it.copy(isStartingTask = true) }
            try {
                // 启动分类任务（使用当前目录）
                val taskId = taskRepository.startClassification(
                    paths = listOf(currentPath),
                    outputBasePath = currentPath,
                    overrideTaskMode = overrideTaskMode,
                    overrideSkipProcessed = overrideSkipProcessed,
                    onProgress = { progress ->
                        updateTaskProgress(progress)
                    }
                )
                // 清除选择
                _uiState.update { 
                    it.copy(
                        selectedIds = emptySet(), 
                        isStartingTask = false,
                        message = "已开始分类任务"
                    ) 
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(error = "启动任务失败: ${e.message}", isStartingTask = false)
                }
            }
        }
    }

    /**
     * 分类选中的图片
     */
    fun classifySelectedImages(
        overrideTaskMode: String? = null,
        overrideSkipProcessed: Boolean? = null
    ) {
        val currentPath = _uiState.value.currentPath
        val selectedPaths = com.example.albumassistant.domain.model.selectedClassificationPaths(
            _uiState.value.selectedIds,
            _uiState.value.selectedFolderPaths
        )
        
        if (selectedPaths.isEmpty() || _uiState.value.isStartingTask) return
        val outputBasePath = currentPath.ifEmpty {
            selectedPaths.first().substringBeforeLast('/', "")
        }
        
        viewModelScope.launch {
            _uiState.update { it.copy(isStartingTask = true) }
            try {
                // 启动分类任务（支持选中图片 + 选中文件夹混合）
                val taskId = taskRepository.startClassification(
                    paths = selectedPaths,
                    outputBasePath = outputBasePath,
                    overrideTaskMode = overrideTaskMode,
                    overrideSkipProcessed = overrideSkipProcessed,
                    onProgress = { progress ->
                        updateTaskProgress(progress)
                    }
                )
                // 清除选择并退出选择模式
                _uiState.update { 
                    it.copy(
                        selectedIds = emptySet(), 
                        selectedFolderPaths = emptySet(),
                        isStartingTask = false,
                        message = "已开始分类选中项 (${selectedPaths.size})"
                    ) 
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(error = "启动任务失败: ${e.message}", isStartingTask = false)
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
                    overrideSkipProcessed = skipProcessed,
                    onProgress = { progress -> updateTaskProgress(progress) }
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        isLaunchingCrossFolderTag = false,
                        showCrossFolderTagSheet = false,
                        message = "已开始跨目录批量打标（${selectedFolderPaths.size} 个目录），可在「任务」页查看进度"
                    )
                }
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
                        message = "已创建跨目录统一整理任务$normNote，可在「任务」页查看进度"
                    )
                }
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
    
    private fun updateTaskProgress(info: TaskProgressInfo) {
        _uiState.update { 
            val updatedProgress = if (info.status == TaskStatus.COMPLETED || info.status == TaskStatus.ERROR) {
                null
            } else {
                TaskProgress(
                    taskId = info.taskId,
                    status = info.status,
                    total = info.total,
                    processed = info.processed,
                    percentage = info.percentage
                )
            }
            
            // Only update message if completed/error to avoid spamming
            val msg = if (info.status == TaskStatus.COMPLETED) "任务已完成" 
                      else if (info.status == TaskStatus.ERROR) "任务出错: ${info.error}"
                      else it.message
            
            it.copy(
                taskProgress = updatedProgress,
                message = msg
            )
        }
    }
    
    fun pauseTask(taskId: String) {
        taskRepository.pauseTask(taskId)
    }
    
    fun resumeTask(taskId: String) {
        taskRepository.resumeTask(taskId)
    }
    
    fun stopTask(taskId: String) {
        taskRepository.stopTask(taskId)
        _uiState.update { it.copy(taskProgress = null, message = "任务已停止") }
    }

    /**
     * 准备查看器数据 (设置上下文)
     */
    fun prepareViewerData() {
        val currentImages = _uiState.value.images.map { it.path }
        fileRepository.setViewerImageList(currentImages)
    }
    
    /**
     * 刷新当前目录
     */
    fun refreshCurrentFolder() {
        navigateTo(_uiState.value.currentPath, addToStack = false)
    }

    /**
     * 快速返回根目录
     */
    fun navigateToRoot() {
        pathStack.clear()
        navigateTo("", addToStack = false)
    }
    
    /**
     * 设置视图模式
     */
    fun setViewMode(mode: ViewMode) {
        val state = _uiState.value
        val prevFlat = shouldUseFlatLocalStream(state.currentPath, state.viewMode, state.includeSubfoldersInFolder)
        val nextFlat = shouldUseFlatLocalStream(state.currentPath, mode, state.includeSubfoldersInFolder)
        _uiState.update { it.copy(viewMode = mode) }
        if (prevFlat != nextFlat) {
            navigateTo(state.currentPath, addToStack = false)
        }
        viewModelScope.launch {
            try {
                val currentConfig = configRepository.loadConfig()
                configRepository.saveConfig(
                    currentConfig.copy(
                        viewMode = when (mode) {
                            ViewMode.TIMELINE -> "timeline"
                            ViewMode.WATERFALL -> "waterfall"
                            ViewMode.LIST -> "list"
                            ViewMode.GALLERY -> "gallery"
                            ViewMode.GRID -> "grid"
                        }
                    )
                )
            } catch (_: Exception) {
            }
        }
    }
    
    /**
     * 设置排序方式
     */
    fun setSortBy(sortBy: SortBy) {
        val prevState = _uiState.value
        val prevShouldLoadAll = shouldLoadAllForSort(prevState.sortBy, prevState.sortOrder)
        val newShouldLoadAll = shouldLoadAllForSort(sortBy, prevState.sortOrder)

        _uiState.update { state ->
            val sorted = sortImages(state.images, sortBy, state.sortOrder)
            state.copy(
                sortBy = sortBy,
                images = sorted,
                sortRevision = state.sortRevision + 1,
                scrollToTopEventId = state.scrollToTopEventId + 1
            )
        }
        persistSortPreference(sortBy, _uiState.value.sortOrder)

        if (!prevShouldLoadAll && newShouldLoadAll && prevState.hasMore) {
            refreshForSortConsistency()
        }
    }
    
    /**
     * 切换排序顺序
     */
    fun toggleSortOrder() {
        val prevState = _uiState.value
        val prevShouldLoadAll = shouldLoadAllForSort(prevState.sortBy, prevState.sortOrder)
        val newOrder = if (prevState.sortOrder == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
        val newShouldLoadAll = shouldLoadAllForSort(prevState.sortBy, newOrder)

        _uiState.update { state ->
            val sorted = sortImages(state.images, state.sortBy, newOrder)
            state.copy(
                sortOrder = newOrder,
                images = sorted,
                sortRevision = state.sortRevision + 1,
                scrollToTopEventId = state.scrollToTopEventId + 1
            )
        }
        persistSortPreference(_uiState.value.sortBy, newOrder)

        if (!prevShouldLoadAll && newShouldLoadAll && prevState.hasMore) {
            refreshForSortConsistency()
        }
    }

    fun consumeScrollToTopEvent() {
        _uiState.update { state ->
            if (state.scrollToTopEventId == 0) state else state.copy(scrollToTopEventId = 0)
        }
    }
    
    /**
     * 对图片列表排序
     */
    private fun sortImages(images: List<ImageAsset>, sortBy: SortBy, sortOrder: SortOrder): List<ImageAsset> {
        val bg = _uiState.value.viewerBackground
        val comparator: Comparator<ImageAsset> = when (sortBy) {
            SortBy.NAME -> compareBy { it.name.lowercase() }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.TIME -> compareBy<ImageAsset> { parseModifiedToEpoch(it.modified) }
                .thenBy { it.name.lowercase() }
            SortBy.NSFW -> compareBy { effectiveNsfw(it, bg) }
        }
        return if (sortOrder == SortOrder.ASC) {
            images.sortedWith(comparator)
        } else {
            images.sortedWith(comparator.reversed())
        }
    }

    private fun parseModifiedToEpoch(modified: String): Long {
        val raw = modified.trim()
        if (raw.isEmpty()) return 0L

        raw.toLongOrNull()?.let { value ->
            return when {
                value > 1_000_000_000_000L -> value
                value > 1_000_000_000L -> value * 1000L
                else -> value
            }
        }

        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy/MM/dd HH:mm:ss",
            "yyyy/MM/dd HH:mm",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
        )

        for (pattern in patterns) {
            try {
                val sdf = java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
                if (pattern.endsWith("'Z'")) {
                    sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
                }
                val date = sdf.parse(raw)
                if (date != null) return date.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    private fun effectiveNsfw(image: ImageAsset, viewerBackground: String): Float {
        val label = image.label ?: return 0f
        val tags = label.safeTags
        val black = tags.firstOrNull { it.startsWith("PT黑底NSFW:") }
            ?.substringAfter(':')?.trim()?.toFloatOrNull()
        val white = tags.firstOrNull { it.startsWith("PT白底NSFW:") }
            ?.substringAfter(':')?.trim()?.toFloatOrNull()
        val hasDual = black != null || white != null
        if (!hasDual) return label.nsfw ?: 0f
        return if (viewerBackground == "black") (black ?: label.nsfw ?: 0f)
        else (white ?: label.nsfw ?: 0f)
    }
    
    private fun shouldLoadAllForSort(sortBy: SortBy, sortOrder: SortOrder): Boolean {
        return sortBy != SortBy.NAME || sortOrder != SortOrder.ASC
    }

    private fun persistSortPreference(sortBy: SortBy, sortOrder: SortOrder) {
        viewModelScope.launch {
            try {
                val current = configRepository.loadConfig()
                configRepository.saveConfig(
                    current.copy(
                        gallerySortBy = when (sortBy) {
                            SortBy.NAME -> "name"
                            SortBy.SIZE -> "size"
                            SortBy.TIME -> "time"
                            SortBy.NSFW -> "nsfw"
                        },
                        gallerySortOrder = if (sortOrder == SortOrder.DESC) "desc" else "asc"
                    )
                )
            } catch (_: Exception) {
            }
        }
    }

    fun navigateToRawPath(rawInput: String) {
        val target = rawInput.trim().removeSuffix("/")
        if (target.isEmpty()) {
            _uiState.update { it.copy(error = "请输入有效路径") }
            return
        }
        val normalized = if (target.startsWith("alist://") || target.startsWith("/") || target.startsWith("content://")) {
            target
        } else {
            "/$target"
        }
        navigateTo(normalized)
    }

    private fun refreshForSortConsistency() {
        val currentPath = _uiState.value.currentPath
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, page = 1, images = emptyList()) }

            try {
                val contents = if (currentPath == FAVORITE_IMAGES_PATH) {
                    fileRepository.listFavoriteImages(
                        favoritePaths = _uiState.value.favoriteImages,
                        page = 1,
                        pageSize = 0
                    )
                } else {
                    fileRepository.listFolder(currentPath, page = 1, pageSize = 0)
                }

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        folders = contents.folders,
                        images = sortImages(contents.images, it.sortBy, it.sortOrder),
                        page = 1,
                        hasMore = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = e.message)
                }
            }
        }
    }

    /**
     * 循环切换视图模式: TIMELINE -> WATERFALL -> GALLERY -> LIST -> TIMELINE
     */
    fun cycleViewMode() {
        val nextMode = when (_uiState.value.viewMode) {
            ViewMode.TIMELINE -> ViewMode.WATERFALL
            ViewMode.WATERFALL -> ViewMode.GALLERY
            ViewMode.GALLERY, ViewMode.GRID -> ViewMode.LIST
            ViewMode.LIST -> ViewMode.TIMELINE
        }
        setViewMode(nextMode)
    }

    /**
     * 更新移动模式 (move/copy)
     */
    fun updateMoveMode(mode: String) {
        viewModelScope.launch {
            try {
                val currentConfig = configRepository.loadConfig()
                configRepository.saveConfig(
                    currentConfig.copy(moveMode = mode)
                )
                // UI state will be updated via loadConfig flow collection
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "保存配置失败: ${e.message}") }
            }
        }
    }
    
    private fun observeActiveTasks() {
        viewModelScope.launch {
            taskRepository.getAllTasksFlow().collect { tasks ->
                // Check for any active task (Scanning, Running, Paused)
                val runningTask = tasks.find {
                    it.status == ModelTaskStatus.RUNNING ||
                    it.status == ModelTaskStatus.SCANNING ||
                    it.status == ModelTaskStatus.PAUSED
                }

                if (runningTask != null) {
                    activeTaskId = runningTask.id

                    // Update UI with progress from the source of truth
                    // Mapping ModelTaskStatus back to Entity TaskStatus to match UI state expectation
                    val entityStatus = try {
                        TaskStatus.valueOf(runningTask.status.name)
                    } catch (e: Exception) {
                        TaskStatus.RUNNING
                    }

                    _uiState.update {
                        it.copy(
                            taskProgress = TaskProgress(
                                taskId = runningTask.id,
                                status = entityStatus,
                                total = runningTask.total,
                                processed = runningTask.processed,
                                percentage = if (runningTask.total > 0) runningTask.processed.toFloat() / runningTask.total else 0f
                            )
                        )
                    }
                } else {
                    // No running task
                    if (activeTaskId != null) {
                        // A task just finished!
                        activeTaskId = null

                        // Clear progress and refresh gallery to show new results
                        _uiState.update {
                            it.copy(
                                taskProgress = null,
                                message = "任务已完成"
                            )
                        }
                        refresh()
                    }
                }
            }
        }
    }

    fun openFolderConvertSheet() {
        val path = _uiState.value.currentPath
        if (path.isBlank() || path.startsWith("alist://")) {
            _uiState.update { it.copy(message = "请先进入某个本机相册文件夹再批量转换格式") }
            return
        }
        _uiState.update {
            it.copy(
                showFolderConvertSheet = true,
                batchConvertSelectedPaths = emptyList(),
                batchConvertProgressText = null
            )
        }
    }

    fun openSelectedConvertSheet() {
        val state = _uiState.value
        val localMediaPaths = state.selectedIds
            .asSequence()
            .filter { !it.startsWith("alist://") }
            .filter { com.example.albumassistant.data.service.SupportedImageFormats.isSupportedMediaName(it) }
            .distinct()
            .toList()
        if (localMediaPaths.isEmpty()) {
            _uiState.update { it.copy(message = "请先勾选至少 1 个本机图片或视频再执行批量转格式") }
            return
        }
        _uiState.update {
            it.copy(
                showFolderConvertSheet = true,
                batchConvertSelectedPaths = localMediaPaths,
                batchConvertProgressText = null
            )
        }
    }

    fun dismissFolderConvertSheet() {
        if (_uiState.value.isBatchConvertingFolder) return
        _uiState.update {
            it.copy(
                showFolderConvertSheet = false,
                batchConvertSelectedPaths = emptyList(),
                batchConvertProgressText = null
            )
        }
    }

    fun startBatchConvertCurrentFolder(
        targetFormat: com.example.albumassistant.data.service.TargetImageFormat,
        quality: Int,
        maxSide: Int,
        replaceOriginal: Boolean,
        recursive: Boolean,
        skipIfNotSmaller: Boolean = true
    ) {
        val folderPath = _uiState.value.currentPath
        if (folderPath.isBlank() || folderPath.startsWith("alist://") || _uiState.value.isBatchConvertingFolder) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBatchConvertingFolder = true,
                    batchConvertProgressText = "正在扫描目录并提交至任务栏..."
                )
            }
            try {
                val (_, count) = taskRepository.startFormatConvertFolderTask(
                    folderPath = folderPath,
                    targetFormat = targetFormat,
                    quality = quality,
                    maxSide = maxSide,
                    replaceOriginal = replaceOriginal,
                    recursive = recursive,
                    skipIfNotSmaller = skipIfNotSmaller,
                    imageTransformService = imageTransformService
                )
                _uiState.update {
                    it.copy(
                        isBatchConvertingFolder = false,
                        showFolderConvertSheet = false,
                        batchConvertSelectedPaths = emptyList(),
                        batchConvertProgressText = null,
                        message = if (count > 0) {
                            "已提交批量转 ${targetFormat.shortLabel} 任务（共 $count 张），请在「任务」页查看实时进度与省空间明细"
                        } else {
                            "当前目录未发现可转换的本地图片"
                        }
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isBatchConvertingFolder = false,
                        batchConvertProgressText = null,
                        error = "提交批量转换任务失败：${e.message ?: "未知错误"}"
                    )
                }
            }
        }
    }

    fun startBatchConvertSelectedImages(
        targetFormat: com.example.albumassistant.data.service.TargetImageFormat,
        quality: Int,
        maxSide: Int,
        replaceOriginal: Boolean,
        skipIfNotSmaller: Boolean = true
    ) {
        val paths = _uiState.value.batchConvertSelectedPaths
        if (paths.isEmpty() || _uiState.value.isBatchConvertingFolder) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBatchConvertingFolder = true,
                    batchConvertProgressText = "正在提交已选的 ${paths.size} 张图片至任务栏..."
                )
            }
            try {
                taskRepository.startFormatConvertPathsTask(
                    sourcePaths = paths,
                    labelPath = _uiState.value.currentPath,
                    targetFormat = targetFormat,
                    quality = quality,
                    maxSide = maxSide,
                    replaceOriginal = replaceOriginal,
                    skipIfNotSmaller = skipIfNotSmaller
                )
                _uiState.update {
                    it.copy(
                        isBatchConvertingFolder = false,
                        showFolderConvertSheet = false,
                        batchConvertSelectedPaths = emptyList(),
                        batchConvertProgressText = null,
                        selectedIds = emptySet(),
                        selectedFolderPaths = emptySet(),
                        message = "已提交 ${paths.size} 张转 ${targetFormat.shortLabel} 任务，请在「任务」页查看实时进度与省空间明细"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isBatchConvertingFolder = false,
                        batchConvertProgressText = null,
                        error = "提交多选转换任务失败：${e.message ?: "未知错误"}"
                    )
                }
            }
        }
    }
}


