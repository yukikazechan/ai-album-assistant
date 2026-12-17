package com.example.albumassistant.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.albumassistant.data.repository.SearchRepository
import com.example.albumassistant.data.repository.FileRepository
import com.example.albumassistant.data.repository.TaskRepository
import com.example.albumassistant.domain.model.ImageAsset
import com.example.albumassistant.domain.model.SearchFilterMode
import com.example.albumassistant.domain.model.TagInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 搜索页面状态
 */
data class SearchUiState(
    val query: String = "",
    val selectedTags: Set<String> = emptySet(),
    val filterMode: SearchFilterMode = SearchFilterMode.ALL,
    val selectedPaths: Set<String> = emptySet(),
    val popularTags: List<TagInfo> = emptyList(),
    val results: List<ImageAsset> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 120,
    val isSearching: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val blurNsfw: Boolean = true,
    val nsfwThreshold: Float = 0.7f,
    // AList Auth (Needed for Poster)
    val alistUrl: String = "",
    val alistToken: String = "",
    val sourceMode: String = "local",
    val resolvedAlistMedia: Map<String, FileRepository.AlistResolvedMedia> = emptyMap(),
    // 随机轮播
    val enableSearchPoster: Boolean = true,
    val enableSlideshow: Boolean = true,
    val posterHideNsfw: Boolean = true,
    val posterIncludeAlist: Boolean = false,
    val randomImages: List<ImageAsset> = emptyList(),
    val currentSlideIndex: Int = 0,
    val slideshowInterval: Long = 5000L,
    // 搜索页 NSFW 切换
    val showNsfw: Boolean = false,
    val viewerBackground: String = "white"
)

/**
 * 搜索页面 ViewModel
 */
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val searchRepository: SearchRepository,
    private val fileRepository: FileRepository,
    private val taskRepository: TaskRepository,
    private val configRepository: com.example.albumassistant.data.repository.ConfigRepository,
    private val decisionStudioService: com.example.albumassistant.data.service.DecisionStudioService,
    private val localCloudGuardService: com.example.albumassistant.data.service.LocalCloudGuardService
) : ViewModel() {

    val aiFilterRunState: StateFlow<com.example.albumassistant.data.service.DecisionStudioRunState> =
        decisionStudioService.runState
    val cloudGuardConfig: StateFlow<com.example.albumassistant.data.service.LocalCloudGuardConfig> =
        localCloudGuardService.configFlow
    private val _aiFilterLastResult = MutableStateFlow<com.example.albumassistant.data.service.DecisionStudioRunResult?>(null)
    val aiFilterLastResult: StateFlow<com.example.albumassistant.data.service.DecisionStudioRunResult?> =
        _aiFilterLastResult.asStateFlow()
    private val _activeDecisionModelLabel = MutableStateFlow<String?>(null)
    val activeDecisionModelLabel: StateFlow<String?> = _activeDecisionModelLabel.asStateFlow()
    private var aiFilterJob: Job? = null
    
    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()
    
    private var searchJob: Job? = null
    private var slideshowJob: Job? = null
    private val inFlightAlistResolves = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    
    private var lastPosterConfigKey: String? = null

    init {
        loadConfig()
        loadPopularTags()
        observeMediaMutations()
        // 默认加载所有图片
        performSearch()
    }

    /**
     * 监听全局媒体变更（删除/移动/在看图器重识或改标签/转码），0 延迟热更新画报卡片与搜索结果
     */
    private fun observeMediaMutations() {
        viewModelScope.launch {
            fileRepository.mediaEvents.collect { event ->
                when (event) {
                    is com.example.albumassistant.data.repository.MediaMutationEvent.Deleted -> {
                        _uiState.update { state ->
                            val nextResults = state.results.filterNot { it.path == event.path }
                            val nextRandom = state.randomImages.filterNot { it.path == event.path }
                            state.copy(
                                results = nextResults,
                                total = if (nextResults.size != state.results.size) (state.total - 1).coerceAtLeast(0) else state.total,
                                randomImages = nextRandom,
                                selectedPaths = state.selectedPaths - event.path
                            )
                        }
                    }
                    is com.example.albumassistant.data.repository.MediaMutationEvent.Updated -> {
                        val fresh = runCatching { fileRepository.getFreshImageDetails(event.path) }.getOrNull() ?: return@collect
                        _uiState.update { state ->
                            state.copy(
                                results = state.results.map { if (it.path == event.path) fresh else it },
                                randomImages = state.randomImages.map { if (it.path == event.path) fresh else it }
                            )
                        }
                    }
                    is com.example.albumassistant.data.repository.MediaMutationEvent.Moved -> {
                        val fresh = runCatching { fileRepository.getFreshImageDetails(event.newPath) }.getOrNull()
                        _uiState.update { state ->
                            state.copy(
                                results = state.results.mapNotNull { img ->
                                    if (img.path == event.oldPath) fresh else img
                                },
                                randomImages = state.randomImages.mapNotNull { img ->
                                    if (img.path == event.oldPath) fresh else img
                                },
                                selectedPaths = state.selectedPaths - event.oldPath
                            )
                        }
                    }
                    is com.example.albumassistant.data.repository.MediaMutationEvent.BatchChanged -> {
                        refreshSearchAndPosterInPlace()
                    }
                }
            }
        }
        // 监听后台分类任务完成：画报/重识单图完成后自动原地更新卡片元数据（不重置页码，无需退出重进）
        viewModelScope.launch {
            var activeTaskId: String? = null
            var lastCompletedTaskId: String? = null
            taskRepository.getAllTasksFlow().collect { tasks ->
                val running = tasks.firstOrNull {
                    it.status == com.example.albumassistant.domain.model.TaskStatus.RUNNING ||
                        it.status == com.example.albumassistant.domain.model.TaskStatus.SCANNING
                }
                val latestCompleted = tasks.firstOrNull {
                    it.status == com.example.albumassistant.domain.model.TaskStatus.COMPLETED
                }?.id
                if (running != null) {
                    activeTaskId = running.id
                } else if (activeTaskId != null) {
                    activeTaskId = null
                    lastCompletedTaskId = latestCompleted
                    refreshSearchAndPosterInPlace()
                } else if (latestCompleted != null && lastCompletedTaskId != null && latestCompleted != lastCompletedTaskId) {
                    // 捕获极速 ONNX 单图重识（<200ms 跳过 RUNNING 直接 COMPLETED）
                    lastCompletedTaskId = latestCompleted
                    refreshSearchAndPosterInPlace()
                } else if (lastCompletedTaskId == null && latestCompleted != null) {
                    lastCompletedTaskId = latestCompleted
                }
            }
        }
    }

    /**
     * 供 SearchScreen 在 ON_RESUME（例如从看图器改完标签/重识返回画报）时调用，
     * 绕过缓存直读 Room 最新标签并原地更新画报卡片（不跳页、不洗牌）。
     */
    fun refreshVisiblePosterMetadata() {
        viewModelScope.launch {
            val state = _uiState.value
            if (state.randomImages.isNotEmpty()) {
                val refreshed = state.randomImages.mapNotNull { old ->
                    if (!fileRepository.isImagePathValid(old.path)) null
                    else runCatching { fileRepository.getFreshImageDetails(old.path) }.getOrNull() ?: old
                }
                _uiState.update { it.copy(randomImages = refreshed) }
            }
            if (state.results.isNotEmpty()) {
                val refreshedResults = state.results.mapNotNull { old ->
                    if (!fileRepository.isImagePathValid(old.path)) null
                    else runCatching { fileRepository.getFreshImageDetails(old.path) }.getOrNull() ?: old
                }
                _uiState.update { it.copy(results = refreshedResults) }
            }
        }
    }

    /**
     * 手动换一批随机画报照片（清空旧批重新随机抽取最多 30 张精选已打标照片）
     */
    fun shuffleRandomPoster() {
        loadRandomImages()
    }

    private suspend fun refreshSearchAndPosterInPlace() {
        val state = _uiState.value
        if (state.query.isNotEmpty() || state.selectedTags.isNotEmpty() || state.filterMode != SearchFilterMode.ALL) {
            performSearch()
        }
        if (state.enableSearchPoster) {
            if (state.randomImages.isEmpty()) {
                loadRandomImages()
            } else {
                // 原地刷新已有画报卡片的最新分类/标签/描述，保留当前翻阅页码，同时剔除已删图片
                val refreshed = state.randomImages.mapNotNull { old ->
                    if (!fileRepository.isImagePathValid(old.path)) null
                    else runCatching { fileRepository.getFreshImageDetails(old.path) }.getOrNull() ?: old
                }
                _uiState.update { it.copy(randomImages = refreshed) }
            }
        }
    }
    
    private fun loadConfig() {
        viewModelScope.launch {
            configRepository.configFlow.collect { config ->
                _uiState.update {
                    it.copy(
                        blurNsfw = config.blurNsfw,
                        nsfwThreshold = config.nsfwThreshold,
                        slideshowInterval = config.slideshowInterval,
                        enableSearchPoster = config.enableSearchPoster,
                        enableSlideshow = config.enableSlideshow,
                        posterHideNsfw = config.posterHideNsfw,
                        posterIncludeAlist = config.posterIncludeAlist,
                        alistUrl = config.alistUrl,
                        alistToken = config.alistToken,
                        sourceMode = config.sourceMode,
                        viewerBackground = config.viewerBackground
                    )
                }

                // 仅在画报相关配置变化时重载随机图，避免切页/无关配置更新导致卡顿
                val posterConfigKey = listOf(
                    config.enableSearchPoster,
                    config.enableSlideshow,
                    config.posterHideNsfw,
                    config.posterIncludeAlist,
                    config.nsfwThreshold,
                    config.sourceMode,
                    config.alistUrl,
                    config.alistToken
                ).joinToString("|")

                if (posterConfigKey != lastPosterConfigKey) {
                    lastPosterConfigKey = posterConfigKey
                    if (config.enableSearchPoster) {
                        loadRandomImages()
                        if (config.enableSlideshow) {
                            if (slideshowJob?.isActive != true) startSlideshow()
                        } else {
                            stopSlideshow()
                        }
                    } else {
                        stopSlideshow()
                    }
                }
            }
        }
    }
    
    /**
     * 加载全部标签
     */
    private fun loadPopularTags() {
        viewModelScope.launch {
            searchRepository.getPopularTagsFlow(limit = Int.MAX_VALUE).collect { tags ->
                _uiState.update { it.copy(popularTags = tags) }
            }
        }
    }
    
    /**
     * 加载随机图片用于轮播
     */
    private fun loadRandomImages() {
        viewModelScope.launch {
            try {
                val includeAlist = _uiState.value.posterIncludeAlist
                val allImages = searchRepository.getRandomImages(50, includeAlist = includeAlist)
                val validImages = allImages.filter { img ->
                    fileRepository.isImagePathValid(img.path)
                }
                val state = _uiState.value
                val images = if (state.posterHideNsfw) {
                    validImages.filter { img ->
                        val nsfw = img.label?.nsfw ?: 0f
                        nsfw < state.nsfwThreshold
                    }.take(30)
                } else {
                    validImages.take(30)
                }
                _uiState.update { it.copy(randomImages = images, currentSlideIndex = 0) }
                startSlideshow()
            } catch (e: Exception) {
                // 忽略错误，轮播不影响主功能
            }
        }
    }
    
    /**
     * 启动自动轮播
     */
    private fun startSlideshow() {
        // Slideshow logic moved to UI (HorizontalPager)
        slideshowJob?.cancel()
    }

    private fun stopSlideshow() {
        slideshowJob?.cancel()
        slideshowJob = null
    }
    
    /**
     * 切换 NSFW 可见性
     */
    fun toggleShowNsfw() {
        _uiState.update { it.copy(showNsfw = !it.showNsfw) }
    }

    fun toggleViewerBackground(isCurrentlyDark: Boolean? = null) {
        val currentIsDark = isCurrentlyDark ?: _uiState.value.viewerBackground.equals("black", ignoreCase = true)
        val next = if (currentIsDark) "white" else "black"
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
     * 切换搜索页画报是否包含 AList 远程图库（默认仅本机，避免海量 AList 远程加载卡顿）
     */
    fun togglePosterIncludeAlist() {
        val next = !_uiState.value.posterIncludeAlist
        _uiState.update { it.copy(posterIncludeAlist = next) }
        loadRandomImages()
        viewModelScope.launch {
            runCatching {
                val cfg = configRepository.loadConfig()
                configRepository.saveConfig(cfg.copy(posterIncludeAlist = next))
            }
        }
    }
    
    /**
     * 更新搜索关键词
     */
    fun updateQuery(query: String) {
        _uiState.update { it.copy(query = query, page = 1) }
        debounceSearch()
    }
    
    /**
     * 清除搜索关键词
     */
    fun clearQuery() {
        _uiState.update { it.copy(query = "", page = 1) }
        performSearch()
    }
    
    /**
     * 切换标签选中状态（即时更新 UI 选中态，防抖合并快速多选触发的数据库查询避免卡顿）
     */
    fun toggleTag(tag: String) {
        _uiState.update {
            val filters = com.example.albumassistant.domain.model.SearchFilters(it.query, it.selectedTags).toggle(tag)
            it.copy(selectedTags = filters.tags, page = 1)
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(110)
            performSearch()
        }
    }
    
    /**
     * 清除所有已选标签
     */
    fun openSearchLink(link: String) {
        searchJob?.cancel()
        _uiState.update {
            val filters = com.example.albumassistant.domain.model.SearchFilters(it.query, it.selectedTags).openLink(link)
            it.copy(query = filters.query, selectedTags = filters.tags, page = 1)
        }
        performSearch()
    }

    fun clearSelectedTags() {
        _uiState.update { it.copy(selectedTags = emptySet(), page = 1) }
        performSearch()
    }

    fun setFilterMode(mode: SearchFilterMode) {
        searchJob?.cancel()
        _uiState.update { it.copy(filterMode = mode, page = 1, selectedPaths = emptySet()) }
        performSearch()
    }

    fun toggleSelection(path: String) {
        _uiState.update { state ->
            val next = if (path in state.selectedPaths) state.selectedPaths - path else state.selectedPaths + path
            state.copy(selectedPaths = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedPaths = emptySet()) }
    }

    fun selectAllLoaded() {
        _uiState.update { state ->
            val allPaths = state.results.map { it.path }.toSet()
            val next = if (allPaths.isNotEmpty() && state.selectedPaths.containsAll(allPaths)) emptySet() else allPaths
            state.copy(selectedPaths = next)
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null) }
    }

    fun classifySelectedSearchImages() {
        val selected = _uiState.value.selectedPaths.toList()
        if (selected.isEmpty()) return
        viewModelScope.launch {
            try {
                val baseDir = selected.first().substringBeforeLast('/', "")
                taskRepository.startClassification(
                    paths = selected,
                    outputBasePath = baseDir,
                    forceReprocess = true
                )
                _uiState.update {
                    it.copy(
                        selectedPaths = emptySet(),
                        message = "已开始处理选中的 ${selected.size} 张图片"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "启动任务失败: ${e.message}") }
            }
        }
    }

    fun favoriteSelectedSearchImages() {
        val selected = _uiState.value.selectedPaths
        if (selected.isEmpty()) return
        viewModelScope.launch {
            try {
                val config = configRepository.loadConfig()
                val storagePaths = selected.map { p ->
                    if (p.startsWith("alist://")) "alist:${p.removePrefix("alist://").trimStart('/')}"
                    else if (p.startsWith("local:") || p.startsWith("alist:")) p
                    else "local:$p"
                }.toSet()
                configRepository.saveConfig(config.copy(favoriteImages = config.favoriteImages + storagePaths))
                _uiState.update {
                    it.copy(
                        selectedPaths = emptySet(),
                        message = "已收藏 ${selected.size} 张图片"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "收藏失败: ${e.message}") }
            }
        }
    }

    fun clearSelectedSearchMetadata() {
        val selected = _uiState.value.selectedPaths.toList()
        if (selected.isEmpty()) return
        viewModelScope.launch {
            try {
                fileRepository.clearResults(selected)
                _uiState.update {
                    it.copy(
                        selectedPaths = emptySet(),
                        message = "已清除 ${selected.size} 张图片的分类数据",
                        page = 1
                    )
                }
                performSearch()
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "清除失败: ${e.message}") }
            }
        }
    }
    
    /**
     * 防抖搜索
     */
    private fun debounceSearch() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(300) // 300ms 防抖
            performSearch()
        }
    }
    
    /**
     * 执行搜索
     */
    private var resultJob: kotlinx.coroutines.Job? = null

    private fun performSearch() {
        resultJob?.cancel()
        val state = _uiState.value
        if (state.query.isEmpty() && state.selectedTags.isEmpty() && state.filterMode == SearchFilterMode.ALL) {
            _uiState.update { it.copy(results = emptyList(), total = 0, isSearching = false, isLoadingMore = false) }
            return
        }
        
        resultJob = viewModelScope.launch {
            _uiState.update {
                if (state.page > 1) {
                    it.copy(isLoadingMore = true, error = null)
                } else {
                    it.copy(isSearching = true, error = null)
                }
            }
            
            try {
                val result = searchRepository.search(
                    query = state.query,
                    tags = state.selectedTags.toList(),
                    page = state.page,
                    pageSize = state.pageSize,
                    filterMode = state.filterMode,
                    nsfwThreshold = state.nsfwThreshold,
                    viewerBackground = state.viewerBackground
                )
                _uiState.update {
                    val merged = if (state.page > 1) {
                        (it.results + result.items).distinctBy { item -> item.id }
                    } else {
                        result.items
                    }
                    it.copy(
                        isSearching = false,
                        isLoadingMore = false,
                        results = merged,
                        total = result.total
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSearching = false, isLoadingMore = false, error = e.message)
                }
            }
        }
    }
    
    /**
     * 加载更多结果（防重复并发与超界请求）
     */
    fun loadMore() {
        val state = _uiState.value
        if (state.isSearching || state.isLoadingMore || state.results.size >= state.total) return
        
        _uiState.update { it.copy(page = it.page + 1) }
        performSearch()
    }

    /**
     * 搜索结果切至画报轮播时，后台一次性补全剩余结果元数据（上限 500 张，Room 仅耗时 <15ms），
     * 确保首张向左回绕直接落到真实最后一张（如 1/75 → 75/75），绝不出现 1→30→31 的分段错乱！
     */
    fun ensurePosterFullResults(maxItems: Int = 500) {
        val state = _uiState.value
        if (state.isSearching || state.isLoadingMore) return
        if (state.total <= 0 || state.results.size >= state.total || state.results.size >= maxItems) return
        val targetCap = minOf(state.total, maxItems)
        resultJob?.cancel()
        resultJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            try {
                var acc = state.results
                var curPage = state.page
                while (acc.size < targetCap) {
                    curPage += 1
                    val next = searchRepository.search(
                        query = state.query,
                        tags = state.selectedTags.toList(),
                        page = curPage,
                        pageSize = state.pageSize,
                        filterMode = state.filterMode,
                        nsfwThreshold = state.nsfwThreshold,
                        viewerBackground = state.viewerBackground
                    )
                    if (next.items.isEmpty()) break
                    val merged = (acc + next.items).distinctBy { it.id }
                    if (merged.size == acc.size) break
                    acc = merged
                }
                _uiState.update {
                    it.copy(
                        isLoadingMore = false,
                        page = curPage,
                        results = acc
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoadingMore = false, error = e.message) }
            }
        }
    }

    fun resolveAlistMediaForPath(path: String, forceRefresh: Boolean = false) {
        if (!path.startsWith("alist://")) return
        if (!forceRefresh && _uiState.value.resolvedAlistMedia.containsKey(path)) return
        val lockKey = if (forceRefresh) "force:$path" else path
        if (!inFlightAlistResolves.add(lockKey)) return
        viewModelScope.launch {
            try {
                val resolved = runCatching {
                    fileRepository.resolveAlistMedia(path, forceRefresh = forceRefresh)
                }.getOrNull()
                if (resolved != null) {
                    _uiState.update { state ->
                        state.copy(resolvedAlistMedia = state.resolvedAlistMedia + (path to resolved))
                    }
                }
            } finally {
                inFlightAlistResolves.remove(lockKey)
            }
        }
    }

    /**
     * 点击图片时设置查看列表上下文
     * @param path 点击图片的路径
     * @param contextList 当前展示的图片列表 (可选，默认为搜索结果)
     */
    fun onImageClick(path: String, contextList: List<ImageAsset>? = null) {
        val targetList = contextList ?: uiState.value.results
        fileRepository.cacheAssets(targetList)
        val paths = targetList.map { it.path }
        fileRepository.setViewerImageList(paths)
    }

    fun refreshAiFilterEngineMeta() {
        viewModelScope.launch {
            val ep = runCatching { decisionStudioService.resolveActiveDecisionEndpoint() }.getOrNull()
            _activeDecisionModelLabel.value = ep?.let {
                "${com.example.albumassistant.data.model.ApiProfile.shortBadgeFor(it.provider)} / ${it.modelName}"
            }
        }
    }

    fun runAiRuleFilter(
        mode: com.example.albumassistant.data.service.DecisionModelCodec.StudioMode,
        maxPhotos: Int,
        customRules: List<String>,
        customBuckets: List<String>
    ) {
        if (aiFilterJob?.isActive == true) return
        aiFilterJob = viewModelScope.launch {
            runCatching {
                decisionStudioService.runStudioScan(
                    mode = mode,
                    maxPhotos = maxPhotos,
                    customRules = customRules,
                    customBuckets = customBuckets
                )
            }.onSuccess { result ->
                _aiFilterLastResult.value = result
                if (!result.error.isNullOrBlank()) {
                    _uiState.update { it.copy(error = result.error) }
                }
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    _uiState.update { it.copy(error = "智能规则筛图失败：${err.message}") }
                }
            }
        }
    }

    fun cancelAiRuleFilter() {
        aiFilterJob?.cancel()
        aiFilterJob = null
    }

    fun aiFilterBatchFavorite(paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val cfg = configRepository.loadConfig()
            configRepository.saveConfig(cfg.copy(favoriteImages = cfg.favoriteImages + paths))
            _uiState.update { it.copy(message = "已收藏 ${paths.size} 张图片") }
        }
    }

    fun aiFilterBatchTag(paths: List<String>, tag: String) {
        if (paths.isEmpty() || tag.isBlank()) return
        viewModelScope.launch {
            val count = decisionStudioService.applyTagToImages(paths, tag)
            fileRepository.notifyBatchChanged()
            _uiState.update { it.copy(message = "已为 $count 张图片追加标签「$tag」") }
        }
    }

    fun aiFilterBatchMoveToAlbum(paths: List<String>, albumName: String) {
        if (paths.isEmpty() || albumName.isBlank()) return
        viewModelScope.launch {
            val count = decisionStudioService.moveImagesToAlbum(paths, albumName)
            fileRepository.notifyBatchChanged()
            _uiState.update { it.copy(message = "已移入相册「$albumName」($count 张)") }
        }
    }

    fun aiFilterBatchDelete(paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val count = decisionStudioService.deleteClutterImages(paths)
            fileRepository.notifyBatchChanged()
            _uiState.update { it.copy(message = "已清理 $count 张图片") }
        }
    }
}
