package com.example.albumassistant.ui.screens.search

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.absoluteValue
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import com.example.albumassistant.domain.model.ImageAsset
import com.example.albumassistant.domain.model.SearchFilterMode
import com.example.albumassistant.domain.model.TagInfo
import com.example.albumassistant.domain.model.resolvePosterPresentation
import com.example.albumassistant.domain.model.userVisibleTags



/**
 * 搜索页面
 * 
 * 包含：
 * - 可隐藏的搜索栏
 * - 全部标签（分页）
 * - 随机图片轮播（空闲时）
 * - NSFW 切换
 * - 搜索结果网格
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    isActivePage: Boolean = true,
    initialQuery: String? = null,
    onNavigateToViewer: (ImageAsset) -> Unit,
    onOpenAssistant: () -> Unit = {},
    onHideBottomBar: (Boolean) -> Unit = {},
    pendingSearchAction: String? = null,
    onPendingSearchActionConsumed: () -> Unit = {},
    viewModel: SearchViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val hasSelection = uiState.selectedPaths.isNotEmpty()
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

    // 从看图器改完标签或重新识别返回画报页时，立即原地直读 Room 刷新最新标签，杜绝旧标签残留
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.refreshVisiblePosterMetadata()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    androidx.compose.runtime.LaunchedEffect(hasSelection) {
        onHideBottomBar(hasSelection)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onHideBottomBar(false) }
    }

    // 搜索面板默认收起（进入搜索页直接聚焦画报，点击顶栏放大镜以悬浮层展开，绝不挤压下方画报）
    var searchBarVisible by remember { mutableStateOf(false) }
    val searchContext = androidx.compose.ui.platform.LocalContext.current
    val showFormatBadges = remember(searchContext, uiState.results.size) {
        searchContext.getSharedPreferences("gallery_display", android.content.Context.MODE_PRIVATE)
            .getBoolean("show_format_badges", true)
    }
    // 遵从设置中的「搜索画报」开关：已启用画报时默认优先画报展示，仍支持右上角一键切网格
    var preferPosterForResults by remember(uiState.enableSearchPoster) {
        mutableStateOf(uiState.enableSearchPoster)
    }
    // 全部标签抽屉状态 & AI 智能规则筛图弹窗（v3.1.0 回归搜索页边界）
    var showAllTagsSheet by remember { mutableStateOf(false) }
    var showAiRuleFilterSheet by remember { mutableStateOf(false) }
    val aiFilterRunState by viewModel.aiFilterRunState.collectAsState()
    val aiFilterLastResult by viewModel.aiFilterLastResult.collectAsState()
    val activeDecisionModelLabel by viewModel.activeDecisionModelLabel.collectAsState()
    val cloudGuardConfig by viewModel.cloudGuardConfig.collectAsState()

    androidx.compose.runtime.LaunchedEffect(pendingSearchAction) {
        val raw = pendingSearchAction ?: return@LaunchedEffect
        when (raw.substringBefore('#')) {
            "open_bar" -> searchBarVisible = true
            "all_tags" -> showAllTagsSheet = true
        }
        onPendingSearchActionConsumed()
    }

    BackHandler(enabled = isActivePage && (hasSelection || searchBarVisible)) {
        when {
            searchBarVisible -> searchBarVisible = false
            hasSelection -> viewModel.clearSelection()
        }
    }

    // 顶缘下拉直接展开悬浮搜索栏，上滑收起（补全搜索页纵向快捷手势）
    val searchDensity = androidx.compose.ui.platform.LocalDensity.current
    val searchPullThresholdPx = with(searchDensity) { 46.dp.toPx() }
    var searchPullDownAcc by remember { mutableStateOf(0f) }
    val searchPullNestedScroll = remember(searchPullThresholdPx) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                if (source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.Drag) {
                    return androidx.compose.ui.geometry.Offset.Zero
                }
                if (available.y > 0f && !searchBarVisible && !hasSelection) {
                    searchPullDownAcc += available.y
                    if (searchPullDownAcc >= searchPullThresholdPx) {
                        searchPullDownAcc = 0f
                        searchBarVisible = true
                    }
                } else if (consumed.y < -10f || available.y < -10f) {
                    searchPullDownAcc = 0f
                    if (searchBarVisible) {
                        searchBarVisible = false
                    }
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }

            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                searchPullDownAcc = 0f
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }

    val searchFeedback = remember(uiState.message, uiState.error) {
        listOfNotNull(uiState.message, uiState.error).joinToString("\n").takeIf { it.isNotEmpty() }
    }
    com.example.albumassistant.ui.components.TransientSnackbarEffect(
        message = searchFeedback,
        onConsumed = { viewModel.clearMessage() },
        hostState = snackbarHostState
    )
    
    // Handle initial query
    androidx.compose.runtime.LaunchedEffect(initialQuery) {
        if (!initialQuery.isNullOrBlank()) {
            viewModel.openSearchLink(initialQuery)
        }
    }
    
    val hasQuery = uiState.query.isNotEmpty() || uiState.selectedTags.isNotEmpty() || uiState.filterMode != SearchFilterMode.ALL
    val hasResults = uiState.results.isNotEmpty()
    // 判断是否使用搜索页面的 showNsfw 来控制模糊
    val effectiveBlurNsfw = if (uiState.showNsfw) false else uiState.blurNsfw
    // 画报列表过滤采用与明暗主题无关的稳定判定，确保白底与黑底下的画报总数、顺序与页码 100% 一致
    // （幻影坦克在黑底若触发敏感阈值仍留在原位置并由卡片模糊层保护，不再凭空消失导致页码从 24 跳到 20）
    val shouldFilterPosterNsfw = uiState.posterHideNsfw && !uiState.showNsfw
    val posterResults = remember(uiState.results, shouldFilterPosterNsfw, uiState.nsfwThreshold) {
        if (shouldFilterPosterNsfw) {
            uiState.results.filter { (it.label?.nsfw ?: 0f) < uiState.nsfwThreshold }
        } else {
            uiState.results
        }
    }
    val posterRandomImages = remember(uiState.randomImages, shouldFilterPosterNsfw, uiState.nsfwThreshold) {
        if (shouldFilterPosterNsfw) {
            uiState.randomImages.filter { (it.label?.nsfw ?: 0f) < uiState.nsfwThreshold }
        } else {
            uiState.randomImages
        }
    }
    
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                modifier = Modifier.background(MaterialTheme.colorScheme.background),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                ),
                title = {
                    if (hasSelection) {
                        Text("已选 ${uiState.selectedPaths.size} 项")
                    } else {
                        Text("搜索")
                    }
                },
                actions = {
                    if (hasSelection) {
                        IconButton(onClick = { viewModel.selectAllLoaded() }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "全选")
                        }
                        IconButton(onClick = { viewModel.clearSelection() }) {
                            Icon(Icons.Default.Close, contentDescription = "取消选择")
                        }
                    }
                    val isDarkCanvasNow = com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current
                    SearchHeaderActionPill(
                        showAssistantButton = !hasSelection,
                        onOpenAssistant = onOpenAssistant,
                        showNsfw = uiState.showNsfw,
                        onToggleNsfw = { viewModel.toggleShowNsfw() },
                        isDark = isDarkCanvasNow,
                        onToggleTheme = { viewModel.toggleViewerBackground(isCurrentlyDark = isDarkCanvasNow) },
                        searchBarVisible = searchBarVisible,
                        onToggleSearchBar = { searchBarVisible = !searchBarVisible }
                    )
                }
            )
        },
        bottomBar = {
            if (hasSelection) {
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SearchSelectionBarAction(
                            icon = Icons.Default.SelectAll,
                            label = "全选",
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.selectAllLoaded() }
                        )
                        SearchSelectionBarAction(
                            icon = Icons.Default.AutoAwesome,
                            label = "AI分类",
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.classifySelectedSearchImages() }
                        )
                        SearchSelectionBarAction(
                            icon = Icons.Default.Star,
                            label = "收藏",
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.favoriteSelectedSearchImages() }
                        )
                        SearchSelectionBarAction(
                            icon = Icons.Default.Close,
                            label = "清标签",
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.clearSelectedSearchMetadata() }
                        )
                    }
                }
            }
        }
    ) { paddingValues ->

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // 按视口可用高度精确计算画报卡高度：为卡片下方的「随机 X/N · 分页点 · 换一批」操作条与悬浮胶囊底栏留足安全净距
            val idlePosterCardHeight = (maxHeight - 156.dp).coerceIn(340.dp, 700.dp)
            val resultPosterCardHeight = (maxHeight - 192.dp).coerceIn(320.dp, 660.dp)
            val isIdlePosterOnly = uiState.results.isEmpty() && !uiState.isSearching && !hasQuery &&
                uiState.enableSearchPoster && posterRandomImages.isNotEmpty()

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 116.dp),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = if (isIdlePosterOnly) 4.dp else 8.dp,
                    bottom = if (isIdlePosterOnly) 104.dp else 112.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(searchPullNestedScroll)
            ) {
                // 仅当有激活的搜索/筛选条件时，顶部展示精简单行状态栏（绝不挤压闲置画报）
                if (hasQuery) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "找到 ${uiState.total} 张",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (uiState.filterMode != SearchFilterMode.ALL) {
                                    Surface(
                                        onClick = { viewModel.setFilterMode(SearchFilterMode.ALL) },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = uiState.filterMode.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Icon(Icons.Default.Close, contentDescription = "清除", modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                        }
                                    }
                                }
                                if (uiState.query.isNotBlank()) {
                                    Surface(
                                        onClick = { viewModel.clearQuery() },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = uiState.query,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Icon(Icons.Default.Close, contentDescription = "清除", modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                        }
                                    }
                                }
                                uiState.selectedTags.forEach { tag ->
                                    Surface(
                                        onClick = { viewModel.toggleTag(tag) },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = "#$tag",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Icon(Icons.Default.Close, contentDescription = "移除", modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                        }
                                    }
                                }
                            }
                            if (uiState.enableSearchPoster && uiState.results.isNotEmpty() && !hasSelection) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    onClick = { preferPosterForResults = !preferPosterForResults },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                ) {
                                    Text(
                                        text = if (preferPosterForResults) "切网格" else "切画报",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                
                // ITEMS: Results
                if (uiState.results.isNotEmpty()) {
                    if (uiState.enableSearchPoster && preferPosterForResults && !hasSelection) {
                        // Search Results Poster View：后台静默补全全部搜索结果元数据（≤500张）+ 真正首尾循环（1 ↔ 75），
                        // 且仅在正向临近末尾时触发超大容量分页，彻底杜绝首张反向滑触发 1→30→31 的错乱！
                         item(span = { GridItemSpan(maxLineSpan) }) {
                            val resultResetKey = "${uiState.query}|${uiState.selectedTags.sorted().joinToString(",")}|${uiState.filterMode.name}"
                            androidx.compose.runtime.LaunchedEffect(resultResetKey, uiState.total, uiState.results.size) {
                                if (uiState.results.isNotEmpty() && uiState.results.size < uiState.total && uiState.results.size < 500) {
                                    viewModel.ensurePosterFullResults(maxItems = 500)
                                }
                            }
                            var lastSeenResultPage by remember(resultResetKey) { androidx.compose.runtime.mutableIntStateOf(0) }
                            PosterSlideshow(
                                images = posterResults,
                                currentSlideIndex = 0,
                                cardHeight = resultPosterCardHeight,
                                blurNsfw = effectiveBlurNsfw,
                                nsfwThreshold = uiState.nsfwThreshold,
                                viewerBackground = uiState.viewerBackground,
                                slideshowInterval = uiState.slideshowInterval,
                                autoPlay = uiState.enableSlideshow,
                                isInfinite = true,
                                totalCountHint = if (!shouldFilterPosterNsfw) uiState.total.coerceAtLeast(posterResults.size) else null,
                                hasMoreHint = uiState.results.size < uiState.total,
                                resetKey = resultResetKey,
                                alistUrl = uiState.alistUrl,
                                alistToken = uiState.alistToken,
                                resolvedAlistMedia = uiState.resolvedAlistMedia,
                                onResolveAlist = { path, force -> viewModel.resolveAlistMediaForPath(path, force) },
                                onToggleBackground = { viewModel.toggleViewerBackground() },
                                onImageClick = { image ->
                                    viewModel.onImageClick(image.path, posterResults)
                                    onNavigateToViewer(image)
                                },
                                onPageChanged = { page ->
                                    // 仅正向向前浏览临近末尾时加载更多；从第 1 张反向回绕到末尾（0 → lastIndex）绝不误触分页
                                    val movedForward = page > lastSeenResultPage && (page - lastSeenResultPage) <= 12
                                    lastSeenResultPage = page
                                    if (movedForward && uiState.results.size < uiState.total && page >= posterResults.size - 15) {
                                        viewModel.loadMore()
                                    }
                                }
                            )
                        }
                    } else {
                        // Classic Grid View (筛选结果默认呈现干净多列网格)
                        items(uiState.results, key = { it.id }) { image ->
                            SearchResultCard(
                                image = image,
                                isSelected = uiState.selectedPaths.contains(image.path),
                                blurNsfw = effectiveBlurNsfw,
                                nsfwThreshold = uiState.nsfwThreshold,
                                alistUrl = uiState.alistUrl,
                                alistToken = uiState.alistToken,
                                resolvedAlist = uiState.resolvedAlistMedia[image.path],
                                showFormatBadges = showFormatBadges,
                                onResolveAlist = { force -> viewModel.resolveAlistMediaForPath(image.path, force) },
                                viewerBackground = uiState.viewerBackground,
                                onClick = { 
                                    if (hasSelection) {
                                        viewModel.toggleSelection(image.path)
                                    } else {
                                        viewModel.onImageClick(image.path, uiState.results)
                                        onNavigateToViewer(image)
                                    }
                                },
                                onLongClick = { viewModel.toggleSelection(image.path) }
                            )
                        }
                    }

                    if (uiState.isLoadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                } else if (uiState.isSearching) {
                     item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                     }
                } else if (!hasResults && hasQuery) {
                     item(span = { GridItemSpan(maxLineSpan) }) {
                        val isEnEmpty = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                        Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                             Text(
                                text = if (isEnEmpty) "No matching photos found" else "未找到匹配的图片",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                     }
                } else {
                     // Empty Query / Idle State -> 沉浸全幅画报
                     item(span = { GridItemSpan(maxLineSpan) }) {
                        val isEnIdle = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                        if (uiState.enableSearchPoster && posterRandomImages.isNotEmpty()) {
                            PosterSlideshow(
                                images = posterRandomImages,
                                currentSlideIndex = 0,
                                cardHeight = idlePosterCardHeight,
                                blurNsfw = uiState.blurNsfw,
                                nsfwThreshold = uiState.nsfwThreshold,
                                viewerBackground = uiState.viewerBackground,
                                slideshowInterval = uiState.slideshowInterval,
                                autoPlay = uiState.enableSlideshow, // Use auto-play setting
                                isInfinite = true, // 首张向左可自由循环到末尾，底栏与顶栏随时支持全局横滑切页
                                isRandomDeck = true,
                                posterIncludeAlist = uiState.posterIncludeAlist,
                                alistUrl = uiState.alistUrl,
                                alistToken = uiState.alistToken,
                                resolvedAlistMedia = uiState.resolvedAlistMedia,
                                onResolveAlist = { path, force -> viewModel.resolveAlistMediaForPath(path, force) },
                                onToggleBackground = { viewModel.toggleViewerBackground() },
                                onShuffle = { viewModel.shuffleRandomPoster() },
                                onToggleIncludeAlist = { viewModel.togglePosterIncludeAlist() },
                                onImageClick = { image ->
                                    viewModel.onImageClick(image.path, posterRandomImages)
                                    onNavigateToViewer(image)
                                }
                            )
                        } else {
                            Box(modifier = Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null,
                                        modifier = Modifier.height(64.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text(
                                        text = if (isEnIdle) "Tap the top-right search icon to find photos by keyword or tag"
                                        else "点击右上角搜索图标，按关键词或标签检索图片",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (uiState.enableSearchPoster && !uiState.posterIncludeAlist) {
                                        Spacer(modifier = Modifier.height(14.dp))
                                        OutlinedButton(
                                            onClick = { viewModel.togglePosterIncludeAlist() },
                                            shape = CircleShape
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Cloud,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (isEnIdle) "Include AList Images in Poster" else "允许画报包含 AList 图片"
                                            )
                                        }
                                    }
                                }
                            }
                        }
                     }
                }
            }

            // 独立悬浮搜索与筛选抽屉（覆盖在画报上方，点击空白处收起，绝不挤压/裁切下方画报）
            AnimatedVisibility(
                visible = searchBarVisible,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.26f),
                                0.72f to Color.Black.copy(alpha = 0.14f),
                                1.0f to Color.Transparent
                            )
                        )
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) { searchBarVisible = false }
                )
            }

            AnimatedVisibility(
                visible = searchBarVisible,
                enter = slideInVertically(tween(220)) { -it / 3 } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(180)) { -it / 3 } + fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 12.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.query,
                            onValueChange = { viewModel.updateQuery(it) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = {
                                Text(
                                    "搜索关键词、标签或 MD5",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = {
                                if (uiState.query.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.clearQuery() }) {
                                        Icon(Icons.Default.Clear, contentDescription = "清除", modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(20.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            )
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        val isEnSearch = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 搜索页专属：AI 智能规则筛图入口（自然语言条件 + 多路分桶）
                            Surface(
                                onClick = {
                                    searchBarVisible = false
                                    viewModel.refreshAiFilterEngineMeta()
                                    showAiRuleFilterSheet = true
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (isEnSearch) "AI Rule Filter" else "AI 规则筛图",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            SearchFilterMode.entries.forEach { mode ->
                                val selected = uiState.filterMode == mode
                                val modeLabel = if (isEnSearch) {
                                    when (mode) {
                                        SearchFilterMode.ALL -> "All"
                                        SearchFilterMode.PHANTOM_TANK -> "Mirage Tank"
                                        SearchFilterMode.GIF_ONLY -> "Animated"
                                        SearchFilterMode.NSFW_SAFE -> "Safe Only"
                                        SearchFilterMode.NSFW_HIGH -> "High NSFW"
                                        SearchFilterMode.UNORGANIZED -> "Unsorted"
                                    }
                                } else mode.label
                                Surface(
                                    onClick = {
                                        viewModel.setFilterMode(mode)
                                        if (mode != SearchFilterMode.ALL) {
                                            searchBarVisible = false
                                        }
                                    },
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                    )
                                ) {
                                    Text(
                                        text = modeLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        if (uiState.popularTags.isNotEmpty() || uiState.selectedTags.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (isEnSearch) "Tag Filters" else "标签筛选",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (uiState.selectedTags.isNotEmpty()) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = if (isEnSearch) "${uiState.selectedTags.size} selected" else "已选 ${uiState.selectedTags.size}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (uiState.selectedTags.isNotEmpty()) {
                                        TextButton(
                                            onClick = { viewModel.clearSelectedTags() },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Text(if (isEnSearch) "Clear" else "清空", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    if (uiState.popularTags.isNotEmpty()) {
                                        Surface(
                                            onClick = {
                                                searchBarVisible = false
                                                showAllTagsSheet = true
                                            },
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Tune,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(13.dp),
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    text = if (isEnSearch) "All (${uiState.popularTags.size})" else "全部 (${uiState.popularTags.size})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            val hotUnselected = remember(uiState.popularTags, uiState.selectedTags) {
                                uiState.popularTags
                                    .filter { it.name !in uiState.selectedTags }
                                    .take(16)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                uiState.selectedTags.forEach { tag ->
                                    Surface(
                                        onClick = { viewModel.toggleTag(tag) },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = tag,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "移除",
                                                modifier = Modifier.size(13.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                                hotUnselected.forEach { tag ->
                                    Surface(
                                        onClick = { viewModel.toggleTag(tag.name) },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text(
                                                text = tag.name,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "${tag.count}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (hasQuery) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "已匹配 ${uiState.total} 张图片",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Surface(
                                    onClick = { searchBarVisible = false },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "查看结果",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            com.example.albumassistant.ui.components.CompactToastSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.TopCenter),
                topPadding = 8.dp
            )
        }
    }

    if (showAllTagsSheet) {
        AllTagsBottomSheet(
            allTags = uiState.popularTags,
            selectedTags = uiState.selectedTags,
            onToggleTag = { viewModel.toggleTag(it) },
            onClearSelected = { viewModel.clearSelectedTags() },
            onDismiss = { showAllTagsSheet = false }
        )
    }

    if (showAiRuleFilterSheet) {
        com.example.albumassistant.ui.components.DecisionStudioBottomSheet(
            lockedMode = com.example.albumassistant.data.service.DecisionModelCodec.StudioMode.CUSTOM_FILTER,
            runState = aiFilterRunState,
            lastResult = aiFilterLastResult,
            localCloudGuardEnabled = cloudGuardConfig.enabled,
            activeDecisionModelLabel = activeDecisionModelLabel,
            onDismiss = { showAiRuleFilterSheet = false },
            onRunScan = { mode, maxPhotos, rules, buckets ->
                viewModel.runAiRuleFilter(mode, maxPhotos, rules, buckets)
            },
            onCancelScan = { viewModel.cancelAiRuleFilter() },
            onBatchFavorite = { viewModel.aiFilterBatchFavorite(it) },
            onBatchTag = { paths, tag -> viewModel.aiFilterBatchTag(paths, tag) },
            onBatchMoveToAlbum = { paths, album -> viewModel.aiFilterBatchMoveToAlbum(paths, album) },
            onBatchDelete = { viewModel.aiFilterBatchDelete(it) }
        )
    }
}


/**
 * 通用画报轮播组件 (Unified Poster Slideshow)
 * Supports both Infinite (Random) and Finite (Search Results) modes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterSlideshow(
    images: List<ImageAsset> = emptyList(),
    currentSlideIndex: Int = 0,
    cardHeight: androidx.compose.ui.unit.Dp? = null,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    viewerBackground: String,
    slideshowInterval: Long = 5000L,
    autoPlay: Boolean = true,
    isInfinite: Boolean = true,
    isRandomDeck: Boolean = false,
    totalCountHint: Int? = null,
    hasMoreHint: Boolean = false,
    resetKey: Any? = null,
    posterIncludeAlist: Boolean = false,
    alistUrl: String,
    alistToken: String,
    resolvedAlistMedia: Map<String, com.example.albumassistant.data.repository.FileRepository.AlistResolvedMedia> = emptyMap(),
    onResolveAlist: (String, Boolean) -> Unit = { _, _ -> },
    onToggleBackground: () -> Unit = {},
    onShuffle: (() -> Unit)? = null,
    onToggleIncludeAlist: (() -> Unit)? = null,
    onImageClick: (ImageAsset) -> Unit,
    onPageChanged: ((Int) -> Unit)? = null
) {
    if (images.isEmpty()) return

    val effectiveInfinite = isInfinite && images.size > 1
    // For infinite mode, use large page count with base aligned to exact multiple of images.size so initial index is always 0 (1 / N)
    val pageCount = if (effectiveInfinite) 10000 else images.size
    val initialPage = remember(effectiveInfinite, images.size) {
        if (effectiveInfinite) (5000 / images.size.coerceAtLeast(1)) * images.size.coerceAtLeast(1) else 0
    }
    
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { pageCount }
    )

    // 锚定当前展示图片路径：即使列表因加载更多或筛选变更长度，依然自动锁在当前图片不跳页
    var anchoredPath by remember { mutableStateOf<String?>(null) }

    // 新搜索条件生效时自动复位到第 1 张，避免停留在上一次搜索的页码
    var lastResetKey by remember { mutableStateOf(resetKey) }
    androidx.compose.runtime.LaunchedEffect(resetKey) {
        if (resetKey != lastResetKey) {
            lastResetKey = resetKey
            anchoredPath = null
            pagerState.scrollToPage(initialPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)))
        }
    }

    androidx.compose.runtime.LaunchedEffect(images) {
        val targetPath = anchoredPath ?: return@LaunchedEffect
        val targetIdx = images.indexOfFirst { it.path == targetPath }
        if (targetIdx >= 0) {
            val curMod = if (effectiveInfinite) pagerState.currentPage % images.size else pagerState.currentPage
            if (curMod != targetIdx) {
                val alignedPage = if (effectiveInfinite) {
                    val base = (pagerState.currentPage / images.size) * images.size
                    (base + targetIdx).coerceIn(0, pageCount - 1)
                } else {
                    targetIdx
                }
                pagerState.scrollToPage(alignedPage)
            }
        }
    }
    
    // Auto-play logic
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()
    
    androidx.compose.runtime.LaunchedEffect(isDragged, autoPlay, hasMoreHint) {
        if (!isDragged && autoPlay) {
            while (true) {
                kotlinx.coroutines.delay(slideshowInterval)
                try {
                    if (pageCount > 1) {
                        if (!effectiveInfinite && hasMoreHint && pagerState.currentPage >= pageCount - 1) {
                            // 还有后续页正在加载时暂不回跳第 1 张，等待下一页追加后顺滑继续
                            continue
                        }
                        val nextPage = if (effectiveInfinite) {
                            pagerState.currentPage + 1
                        } else {
                            (pagerState.currentPage + 1) % pageCount
                        }
                        pagerState.animateScrollToPage(nextPage)
                    }
                } catch (e: Exception) {
                    // Ignore cancellation
                }
            }
        }
    }
    
    val slideshowContext = androidx.compose.ui.platform.LocalContext.current

    // Page change callback + update anchor + proactively resolve AList signed links for current & neighbor slides
    androidx.compose.runtime.LaunchedEffect(pagerState.currentPage, images) {
        val actualIndex = if (effectiveInfinite) pagerState.currentPage % images.size else pagerState.currentPage
        anchoredPath = images.getOrNull(actualIndex)?.path
        onPageChanged?.invoke(actualIndex)
        if (images.isNotEmpty()) {
            // 提前预解析当前页、后两页与前一页的 AList 签名直链，滑动切卡片时直接命中原图零等待
            val prefetchIndices = listOf(
                actualIndex,
                (actualIndex + 1) % images.size,
                (actualIndex + 2) % images.size,
                (actualIndex - 1 + images.size) % images.size
            ).distinct()
            prefetchIndices.forEach { idx ->
                val p = images.getOrNull(idx)?.path
                if (p != null && p.startsWith("alist://") &&
                    com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(p) == null
                ) {
                    onResolveAlist(p, false)
                }
            }
        }
    }

    // 静默预热下一张画报的 Coil 缓存（复用与 PosterCard 完全一致的 memoryCacheKey，切卡首帧即清零等待）
    androidx.compose.runtime.LaunchedEffect(pagerState.currentPage, images, resolvedAlistMedia, alistUrl, alistToken) {
        if (images.size <= 1) return@LaunchedEffect
        val actualIndex = if (effectiveInfinite) pagerState.currentPage % images.size else pagerState.currentPage
        val nextImg = images.getOrNull((actualIndex + 1) % images.size) ?: return@LaunchedEffect
        val loader = coil.Coil.imageLoader(slideshowContext)
        val nextSyncedLocal = if (nextImg.path.startsWith("alist://")) {
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(nextImg.path)
        } else null
        val nextIsAlist = nextSyncedLocal == null && nextImg.path.startsWith("alist://")
        val nextResolved = resolvedAlistMedia[nextImg.path]
        val nextThumb = nextImg.thumbUrl?.takeIf { it.isNotBlank() }
        if (nextIsAlist && nextThumb != null) {
            loader.enqueue(
                coil.request.ImageRequest.Builder(slideshowContext)
                    .data(nextThumb)
                    .memoryCacheKey("poster_thumb:$nextThumb")
                    .size(768)
                    .apply {
                        if (alistToken.isNotEmpty() && com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, nextThumb)) {
                            addHeader("Authorization", alistToken)
                        }
                        if (com.example.albumassistant.data.service.AlistService.isBaiduHost(nextThumb)) {
                            addHeader("User-Agent", "pan.baidu.com")
                        }
                    }
                    .build()
            )
        }
        val nextFull = if (nextIsAlist) {
            nextResolved?.rawUrl?.takeIf { it.isNotBlank() }
                ?: nextResolved?.signedDownloadUrl?.takeIf { it.isNotBlank() }
        } else {
            nextSyncedLocal ?: nextImg.path
        }
        if (!nextFull.isNullOrBlank()) {
            loader.enqueue(
                coil.request.ImageRequest.Builder(slideshowContext)
                    .data(nextFull)
                    .memoryCacheKey("poster_full:$nextFull")
                    .size(2048, 2048)
                    .precision(coil.size.Precision.INEXACT)
                    .apply {
                        if (nextIsAlist && alistToken.isNotEmpty() && com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, nextFull)) {
                            addHeader("Authorization", alistToken)
                        }
                        if (com.example.albumassistant.data.service.AlistService.isBaiduHost(nextFull)) {
                            addHeader("User-Agent", "pan.baidu.com")
                        }
                    }
                    .build()
            )
        }
    }
    
    val currentRealIndex = if (effectiveInfinite) pagerState.currentPage % images.size else pagerState.currentPage
    val displayTotalCount = (totalCountHint ?: images.size).coerceAtLeast(images.size)
    val totalCountSuffix = if (totalCountHint == null && hasMoreHint) "+" else ""
    val posterFlingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(10),
        highVelocityAnimationSpec = androidx.compose.animation.core.exponentialDecay(
            frictionMultiplier = 0.48f
        ),
        snapPositionalThreshold = 0.16f,
        snapAnimationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.90f,
            stiffness = 580f
        )
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = images.size > 1,
            beyondBoundsPageCount = 2,
            pageSpacing = 12.dp,
            contentPadding = PaddingValues(horizontal = 24.dp),
            flingBehavior = posterFlingBehavior,
            verticalAlignment = Alignment.CenterVertically
        ) { page ->
            val index = if (effectiveInfinite) page % images.size else page
            val image = images.getOrNull(index)

            if (image != null) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                            .absoluteValue
                            .coerceIn(0f, 1.25f)
                        val cardScale = 1f - (pageOffset * 0.065f)
                        val cardAlpha = (1f - (pageOffset * 0.22f)).coerceIn(0.62f, 1f)
                        scaleX = cardScale
                        scaleY = cardScale
                        alpha = cardAlpha
                    }
                ) {
                    val isEnPoster = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                    PosterCard(
                        image = image,
                        indexLabel = if (isRandomDeck) {
                            if (isEnPoster) "Random ${index + 1}/$displayTotalCount" else "随机画报 ${index + 1}/$displayTotalCount"
                        } else {
                            "${index + 1} / $displayTotalCount$totalCountSuffix"
                        },
                        cardHeight = cardHeight,
                        blurNsfw = blurNsfw,
                        nsfwThreshold = nsfwThreshold,
                        interval = slideshowInterval,
                        viewerBackground = viewerBackground,
                        alistUrl = alistUrl,
                        alistToken = alistToken,
                        resolvedAlist = resolvedAlistMedia[image.path],
                        onResolveAlist = { force -> onResolveAlist(image.path, force) },
                        onToggleBackground = onToggleBackground,
                        onShuffle = if (isRandomDeck) onShuffle else null,
                        onClick = { onImageClick(image) }
                    )
                }
            }
        }

        if (images.size > 1 || isRandomDeck) {
            val isEnDeck = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = if (isRandomDeck) {
                            if (isEnDeck) "Random ${currentRealIndex + 1}/$displayTotalCount"
                            else "随机 ${currentRealIndex + 1}/$displayTotalCount"
                        } else {
                            "${currentRealIndex + 1} / $displayTotalCount$totalCountSuffix"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (images.size > 1) {
                        val dotCount = minOf(images.size, if (isRandomDeck) 4 else 7)
                        val activeDot = currentRealIndex % dotCount
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(dotCount) { idx ->
                                val active = idx == activeDot
                                Box(
                                    modifier = Modifier
                                        .height(5.dp)
                                        .width(if (active) 16.dp else 5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (active) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                        )
                                )
                            }
                        }
                    }
                }

                if (isRandomDeck && (onShuffle != null || onToggleIncludeAlist != null)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onToggleIncludeAlist != null) {
                            Surface(
                                onClick = onToggleIncludeAlist,
                                shape = CircleShape,
                                color = if (posterIncludeAlist) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
                                },
                                border = BorderStroke(
                                    0.75.dp,
                                    if (posterIncludeAlist) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (posterIncludeAlist) {
                                            Icons.Default.Cloud
                                        } else {
                                            Icons.Default.CloudOff
                                        },
                                        contentDescription = null,
                                        tint = if (posterIncludeAlist) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = when {
                                            isEnDeck && posterIncludeAlist -> "AList"
                                            isEnDeck -> "Local"
                                            posterIncludeAlist -> "含 AList"
                                            else -> "仅本机"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (posterIncludeAlist) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        if (onShuffle != null) {
                            Surface(
                                onClick = onShuffle,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = androidx.compose.material.icons.Icons.Default.Shuffle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = if (isEnDeck) "Shuffle" else "换一批",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.width(56.dp))
                }
            }
        }
    }
}

/**
 * 2026 美术馆画册风画报卡片（支持幻影坦克纯白/纯黑双底切换与双套元数据同步）
 */
@Composable
internal fun PosterCard(
    image: ImageAsset,
    indexLabel: String,
    cardHeight: androidx.compose.ui.unit.Dp? = null,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    interval: Long,
    viewerBackground: String,
    alistUrl: String,
    alistToken: String,
    resolvedAlist: com.example.albumassistant.data.repository.FileRepository.AlistResolvedMedia? = null,
    onResolveAlist: (Boolean) -> Unit = {},
    onToggleBackground: () -> Unit = {},
    onShuffle: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val isDarkCanvas = com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current
    val effectiveViewerBg = if (isDarkCanvas) "black" else "white"
    val presentation = remember(image, effectiveViewerBg) {
        resolvePosterPresentation(image, effectiveViewerBg)
    }
    val isDark = isDarkCanvas
    val isPhantomTank = presentation.isPhantomTank
    val nsfwScore = presentation.nsfwScore
    val shouldBlur = blurNsfw && nsfwScore > nsfwThreshold
    val context = androidx.compose.ui.platform.LocalContext.current

    val syncedLocalPath = remember(image.path) {
        if (image.path.startsWith("alist://")) {
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(image.path)
        } else null
    }
    val effectivePath = syncedLocalPath ?: image.path
    val isAlist = effectivePath.startsWith("alist://")

    // 主动为未同步到本机的 AList 卡片解析新鲜签名直链（防止 Room 缓存里缺失/过期 sign 导致原图加载 401/403 后变白）
    var alistResolveTimedOut by remember(image.path) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(image.path, isAlist, resolvedAlist) {
        if (isAlist && resolvedAlist == null) {
            onResolveAlist(false)
            // 最多等待 650ms 让 /api/fs/get 返回新鲜直链再发原图请求，避免先请求已过期 rawUrl 导致 403 重试与二次刷新
            kotlinx.coroutines.delay(650L)
            alistResolveTimedOut = true
        }
    }

    // 锁定缩略图 URL：一旦缓存 thumbUrl 有效，即使 resolvedAlist 后续带回不同签名的 thumbUrl 也绝不替换，
    // 彻底消除“缩略图 → 白屏 → 缩略图 → 原图”的二次重载闪白！仅当原 thumbUrl 为空或报错时才切到 fresh thumbUrl。
    var cachedThumbFailed by remember(image.path) { mutableStateOf(false) }
    val cachedThumbUrl = if (syncedLocalPath != null) null else image.thumbUrl?.takeIf { it.isNotBlank() }
    val freshThumbUrl = if (syncedLocalPath != null) null else resolvedAlist?.thumbUrl?.takeIf { it.isNotBlank() }
    val effectiveThumbUrl = when {
        cachedThumbUrl != null && !cachedThumbFailed -> cachedThumbUrl
        freshThumbUrl != null -> freshThumbUrl
        else -> cachedThumbUrl
    }

    // 有序容灾候选链：本机已同步副本优先直读 -> fresh rawUrl -> fresh signedDownloadUrl -> cached rawUrl -> signed /d/ -> thumbUrl
    val candidateFullUrls = remember(effectivePath, isAlist, image.path, image.rawUrl, image.alistSign, image.thumbUrl, alistUrl, resolvedAlist) {
        if (isAlist) {
            listOfNotNull(
                resolvedAlist?.rawUrl?.takeIf { it.isNotBlank() },
                resolvedAlist?.signedDownloadUrl?.takeIf { it.isNotBlank() },
                image.rawUrl?.takeIf { it.isNotBlank() },
                if (alistUrl.isNotEmpty()) {
                    com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                        alistUrl, image.path, image.alistSign
                    ).takeIf { it.isNotBlank() }
                } else null,
                resolvedAlist?.thumbUrl?.takeIf { it.isNotBlank() },
                image.thumbUrl?.takeIf { it.isNotBlank() }
            ).distinct().ifEmpty { listOf(image.path) }
        } else {
            listOf(effectivePath)
        }
    }

    var candidateIndex by remember(image.path, candidateFullUrls) { androidx.compose.runtime.mutableIntStateOf(0) }
    var requestedForceRefresh by remember(image.path) { mutableStateOf(false) }
    // 一旦某条原图 URL 加载成功，锁定该 URL，防止后续 resolvedAlist 更新再次触发整图重载
    var lockedFullUrl by remember(image.path) { mutableStateOf<String?>(null) }

    // 对于有缩略图托底的 AList 卡片，若 /api/fs/get 仍在解析中（<650ms），暂缓发起可能已过期的旧 rawUrl 请求，
    // 等新鲜直链到达后一次性加载原图，直接“缩略图 → 原图”单次丝滑淡入！
    val shouldDeferStaleAlistFull = isAlist &&
        resolvedAlist == null &&
        !alistResolveTimedOut &&
        !effectiveThumbUrl.isNullOrBlank() &&
        lockedFullUrl == null

    val fullImageUrl = lockedFullUrl ?: if (shouldDeferStaleAlistFull) {
        null
    } else {
        candidateFullUrls.getOrElse(candidateIndex) { candidateFullUrls.last() }
    }

    val fullRequest = remember(fullImageUrl, alistUrl, alistToken, isAlist) {
        if (fullImageUrl.isNullOrBlank()) null
        else coil.request.ImageRequest.Builder(context)
            .data(fullImageUrl)
            .memoryCacheKey("poster_full:$fullImageUrl")
            .size(2048, 2048)
            .precision(coil.size.Precision.INEXACT)
            .apply {
                if (isAlist && alistToken.isNotEmpty() &&
                    com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, fullImageUrl)
                ) {
                    addHeader("Authorization", alistToken)
                }
                if (com.example.albumassistant.data.service.AlistService.isBaiduHost(fullImageUrl)) {
                    addHeader("User-Agent", "pan.baidu.com")
                }
            }
            .crossfade(false)
            .build()
    }

    // 仅当存在与原图 URL 不同的独立缩略图时才构造 thumbRequest，关闭 Coil 自带 crossfade 避免叠加闪白
    val thumbRequest = remember(effectiveThumbUrl, fullImageUrl, alistUrl, alistToken, isAlist) {
        val t = effectiveThumbUrl?.takeIf { it != fullImageUrl }
        if (t != null) {
            coil.request.ImageRequest.Builder(context)
                .data(t)
                .memoryCacheKey("poster_thumb:$t")
                .size(768)
                .apply {
                    if (isAlist && alistToken.isNotEmpty() &&
                        com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, t)
                    ) {
                        addHeader("Authorization", alistToken)
                    }
                    if (com.example.albumassistant.data.service.AlistService.isBaiduHost(t)) {
                        addHeader("User-Agent", "pan.baidu.com")
                    }
                }
                .crossfade(false)
                .build()
        } else {
            null
        }
    }

    // 舞台底色严格跟随主题切换：
    // - 幻影坦克强制使用纯白 (#FFFFFF) 或纯黑 (#000000)，并关闭一切背景虚化/暗幕遮罩，确保表里图 100% 精准显影
    // - 普通图片采用柔和画廊展纸底色（浅色柔灰 / 暗色深曜石），配合内嵌圆角画框消除窄竖图四周死白空洞
    val targetStageColor = when {
        isPhantomTank && isDark -> Color.Black
        isPhantomTank && !isDark -> Color.White
        isDark -> Color(0xFF0E1117)
        else -> Color(0xFFF3F4F8)
    }
    val stageBgColor = targetStageColor

    val cardBgColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.surface
    }
    val cardBorderColor = if (isDark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
    }
    val innerFrameBorderColor = if (isDark) {
        Color.White.copy(alpha = 0.11f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }

    // 顶部悬浮徽章：高对比磨砂胶囊，稳稳锚定在内嵌圆角画框右上角，不骑边、不割裂
    val badgeBg = if (isDark) Color(0xCC11141C) else Color(0xE0FFFFFF)
    val badgeBorder = if (isDark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.11f)
    val badgeFg = if (isDark) Color.White.copy(alpha = 0.94f) else Color(0xFF1F2937)

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (cardHeight != null) Modifier.height(cardHeight)
                else Modifier.aspectRatio(0.62f)
            )
            .shadow(
                elevation = if (isDark) 10.dp else 12.dp,
                shape = RoundedCornerShape(28.dp),
                spotColor = if (isDark) Color.Black.copy(alpha = 0.48f) else Color.Black.copy(alpha = 0.14f)
            ),
        shape = RoundedCornerShape(28.dp),
        color = cardBgColor,
        border = BorderStroke(1.dp, cardBorderColor)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 上部内嵌美术馆圆角画框（统一限制边界并美化双层边框，彻底解决窄竖图/横图裸露直角与刺眼白边）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(20.dp))
                        .background(stageBgColor)
                        .border(1.dp, innerFrameBorderColor, RoundedCornerShape(20.dp))
                ) {
                    PosterFullFitImage(
                        imageKey = image.path,
                        thumbModel = thumbRequest,
                        fullModel = fullRequest,
                        contentDescription = image.name,
                        shouldBlur = shouldBlur,
                        isPhantomTank = isPhantomTank,
                        isDarkTheme = isDark,
                        stageColor = stageBgColor,
                        onThumbError = {
                            if (!cachedThumbFailed && freshThumbUrl != null && freshThumbUrl != cachedThumbUrl) {
                                cachedThumbFailed = true
                            }
                        },
                        onFullSuccess = {
                            if (lockedFullUrl == null && fullImageUrl != null) {
                                lockedFullUrl = fullImageUrl
                            }
                        },
                        onFullError = {
                            if (lockedFullUrl != null) {
                                lockedFullUrl = null
                            }
                            if (candidateIndex + 1 < candidateFullUrls.size) {
                                candidateIndex += 1
                            }
                            if (isAlist && !requestedForceRefresh) {
                                requestedForceRefresh = true
                                onResolveAlist(true)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // 画面画布保持极简干净：仅按需显示 NSFW 提示或动图/视频角标
                    val posterMediaKind = com.example.albumassistant.ui.components.rememberMediaKindBadge(
                        path = image.path,
                        name = image.name,
                        isVideo = image.isVideo,
                        size = image.size,
                        modified = image.modified
                    )
                    if (posterMediaKind != com.example.albumassistant.data.service.MediaKindBadge.STATIC) {
                        com.example.albumassistant.ui.components.MediaKindBadgePill(
                            kind = posterMediaKind,
                            compact = false,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        )
                    }
                    if (nsfwScore > 0.3f) {
                        Surface(
                            color = if (nsfwScore >= 0.7f) Color(0xD9DC2626) else Color(0xD9D97706),
                            shape = CircleShape,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "NSFW ${(nsfwScore * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // 下部杂志级图文脚注区（精致留白、层级分明，幻影坦克随底色实时切文案）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cardBgColor)
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!presentation.categoryTitle.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.weight(1f, fill = false),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.75f else 0.85f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = presentation.categoryTitle,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    val formatBadge = image.format.takeIf { it.isNotBlank() }?.uppercase()
                    if (formatBadge != null) {
                        Text(
                            text = formatBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }

                Text(
                    text = presentation.headlineText,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (presentation.visibleTags.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presentation.visibleTags.take(5).forEach { tag ->
                            Surface(
                                color = if (tag == "幻影坦克") {
                                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f)
                                },
                                shape = CircleShape
                            ) {
                                Text(
                                    text = "#$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (tag == "幻影坦克") {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 画报图片展示层（持久帧零闪烁架构）：
 * - 按 [imageKey] 持久化保留已加载成功的缩略图帧与原图帧，即使 AList 签名刷新或候选 URL 切换也绝不回退白屏；
 * - 幻影坦克：严格纯色画布（#FFFFFF 白底 / #000000 黑底），绝不叠加虚化背景层，完整保留双底透明显影效果；
 * - 普通图片：复用已解码帧作为氛围衬底（零额外网络请求），原图就绪后 160ms 平滑淡入覆盖缩略图，彻底杜绝“缩略图→白屏→缩略图→原图”。
 */
@Composable
private fun PosterFullFitImage(
    imageKey: String,
    thumbModel: Any?,
    fullModel: Any?,
    contentDescription: String?,
    shouldBlur: Boolean,
    isPhantomTank: Boolean,
    isDarkTheme: Boolean,
    stageColor: Color,
    onThumbError: () -> Unit = {},
    onFullSuccess: () -> Unit = {},
    onFullError: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var retainedThumbPainter by remember(imageKey) { mutableStateOf<androidx.compose.ui.graphics.painter.Painter?>(null) }
    var retainedFullPainter by remember(imageKey) { mutableStateOf<androidx.compose.ui.graphics.painter.Painter?>(null) }

    // 若原图已成功保留，不再拉取缩略图；否则持续加载缩略图托底
    val thumbPainter = coil.compose.rememberAsyncImagePainter(
        model = if (retainedFullPainter == null) thumbModel else null
    )
    val thumbState = thumbPainter.state
    androidx.compose.runtime.LaunchedEffect(thumbState, thumbModel) {
        when (thumbState) {
            is coil.compose.AsyncImagePainter.State.Success -> {
                retainedThumbPainter = thumbState.painter
            }
            is coil.compose.AsyncImagePainter.State.Error -> {
                onThumbError()
            }
            else -> Unit
        }
    }

    val fullPainter = coil.compose.rememberAsyncImagePainter(model = fullModel)
    val fullState = fullPainter.state
    androidx.compose.runtime.LaunchedEffect(fullState, fullModel) {
        when (fullState) {
            is coil.compose.AsyncImagePainter.State.Success -> {
                retainedFullPainter = fullState.painter
                onFullSuccess()
            }
            is coil.compose.AsyncImagePainter.State.Error -> {
                onFullError()
            }
            else -> Unit
        }
    }

    val fullReady = retainedFullPainter != null
    val fullAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (fullReady) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 160),
        label = "posterFullReveal"
    )

    val foregroundModifier = Modifier
        .fillMaxSize()
        .then(if (isPhantomTank) Modifier else Modifier.padding(6.dp).clip(RoundedCornerShape(14.dp)))
        .then(if (shouldBlur) Modifier.blur(24.dp) else Modifier)

    Box(
        modifier = modifier.background(stageColor),
        contentAlignment = Alignment.Center
    ) {
        // 复用已成功解码的 Painter 作为轻柔氛围衬底，彻底消除第 3 路重复请求与衬底闪白
        val backdropPainter = retainedFullPainter ?: retainedThumbPainter
        if (!isPhantomTank && backdropPainter != null) {
            androidx.compose.foundation.Image(
                painter = backdropPainter,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(28.dp),
                contentScale = ContentScale.Crop,
                alpha = if (isDarkTheme) 0.34f else 0.24f
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (isDarkTheme) Color(0xFF0A0D14).copy(alpha = 0.46f)
                        else Color(0xFFF6F7FB).copy(alpha = 0.62f)
                    )
            )
        }

        // 驱动 Coil 状态机的轻量隐形挂载点（避免保留旧帧渲染时阻塞新请求回调）
        if (retainedThumbPainter == null && thumbModel != null && !fullReady) {
            androidx.compose.foundation.Image(
                painter = thumbPainter,
                contentDescription = null,
                modifier = Modifier.size(1.dp),
                alpha = 0f
            )
        }
        if (fullModel != null && retainedFullPainter == null) {
            androidx.compose.foundation.Image(
                painter = fullPainter,
                contentDescription = null,
                modifier = Modifier.size(1.dp),
                alpha = 0f
            )
        }

        // 持久缩略图托底层：只要原图尚未 100% 淡入完成，始终牢牢托底不卸载、不闪白
        val thumbToRender = retainedThumbPainter
        if (!isPhantomTank && thumbToRender != null && fullAlpha < 0.99f) {
            androidx.compose.foundation.Image(
                painter = thumbToRender,
                contentDescription = contentDescription,
                modifier = foregroundModifier,
                contentScale = ContentScale.Fit
            )
        }

        // 完整清晰前景层：原图就绪后 160ms 丝滑覆盖在缩略图之上
        val fullToRender = retainedFullPainter
        if (fullToRender != null) {
            androidx.compose.foundation.Image(
                painter = fullToRender,
                contentDescription = contentDescription,
                modifier = foregroundModifier,
                contentScale = ContentScale.Fit,
                alpha = fullAlpha
            )
        }

        // 分块渐进加载层（取代转圈加载器）：仅在缩略图与原图都未就绪时呈现精致单色分块推进，就绪后逐格揭示
        val isStillLoading = retainedThumbPainter == null && retainedFullPainter == null &&
            (thumbState is coil.compose.AsyncImagePainter.State.Loading ||
                fullState is coil.compose.AsyncImagePainter.State.Loading ||
                fullModel == null)
        if (isStillLoading) {
            com.example.albumassistant.ui.components.LiquidWaveLoadingBackdrop(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp)
                    .clip(RoundedCornerShape(14.dp)),
                tintColor = if (stageColor == Color.Black) Color.White else MaterialTheme.colorScheme.onSurface
            )
        } else if (retainedThumbPainter == null && retainedFullPainter == null &&
            fullState is coil.compose.AsyncImagePainter.State.Error &&
            (thumbModel == null || thumbState is coil.compose.AsyncImagePainter.State.Error)
        ) {
            Icon(
                imageVector = Icons.Default.BrokenImage,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(36.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllTagsBottomSheet(
    allTags: List<TagInfo>,
    selectedTags: Set<String>,
    onToggleTag: (String) -> Unit,
    onClearSelected: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tagSearch by remember { mutableStateOf("") }
    var sortByCount by remember { mutableStateOf(true) }

    // 关键性能优化：不再把 selectedTags 放进全量排序依赖！
    // 点击单个标签时列表零重排、零跳动，已选标签独立置顶在轻量横排区展示；
    // 列表本体使用预分行虚拟化 LazyColumn，即使 2000+ 标签打开与点击也保持 60-120fps 丝滑无卡顿。
    val sortedTags = remember(allTags, tagSearch, sortByCount) {
        val q = tagSearch.trim().lowercase()
        val base = if (q.isEmpty()) allTags else allTags.filter { it.name.lowercase().contains(q) }
        if (sortByCount) {
            base.sortedWith(compareByDescending<TagInfo> { it.count }.thenBy { it.name })
        } else {
            base.sortedBy { it.name.lowercase() }
        }
    }

    val tagRows = remember(sortedTags) {
        chunkTagsForLazyFlow(sortedTags, maxUnitsPerRow = 26)
    }
    val selectedList = remember(selectedTags) { selectedTags.toList() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "全部标签",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "共 ${allTags.size} 个标签 · 已选 ${selectedTags.size} 个",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (selectedTags.isNotEmpty()) {
                        TextButton(onClick = onClearSelected) {
                            Text("清空")
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("完成")
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = tagSearch,
                    onValueChange = { tagSearch = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("过滤标签名...", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (tagSearch.isNotEmpty()) {
                            IconButton(onClick = { tagSearch = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "清除", modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                )
                Surface(
                    onClick = { sortByCount = !sortByCount },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = if (sortByCount) "按热度" else "按名称",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                    )
                }
            }

            if (selectedList.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                androidx.compose.foundation.lazy.LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(selectedList.size, key = { idx -> "sel_${selectedList[idx]}" }) { idx ->
                        val name = selectedList[idx]
                        Surface(
                            onClick = { onToggleTag(name) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "移除",
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Spacer(modifier = Modifier.height(8.dp))

            if (tagRows.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "没有匹配的标签",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        count = tagRows.size,
                        key = { rowIdx -> tagRows[rowIdx].first().name }
                    ) { rowIdx ->
                        val rowTags = tagRows[rowIdx]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            rowTags.forEach { tag ->
                                AllTagPillItem(
                                    tag = tag,
                                    selected = tag.name in selectedTags,
                                    onClick = { onToggleTag(tag.name) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AllTagPillItem(
    tag: TagInfo,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (selected) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = tag.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${tag.count}",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 将海量标签按视觉宽度预先分行为稳定行列表，配合 LazyColumn 实现真正的流式虚拟化渲染
 */
private fun chunkTagsForLazyFlow(tags: List<TagInfo>, maxUnitsPerRow: Int = 26): List<List<TagInfo>> {
    if (tags.isEmpty()) return emptyList()
    val rows = ArrayList<List<TagInfo>>(tags.size / 3 + 1)
    var currentRow = ArrayList<TagInfo>(4)
    var currentUnits = 0
    for (tag in tags) {
        var nameUnits = 0
        for (ch in tag.name) {
            nameUnits += if (ch.code >= 0x2E80) 2 else 1
        }
        val countUnits = tag.count.toString().length
        val chipUnits = (nameUnits + countUnits + 5).coerceAtMost(maxUnitsPerRow)
        if (currentRow.isNotEmpty() && currentUnits + chipUnits > maxUnitsPerRow) {
            rows.add(currentRow)
            currentRow = ArrayList(4)
            currentUnits = 0
        }
        currentRow.add(tag)
        currentUnits += chipUnits
    }
    if (currentRow.isNotEmpty()) rows.add(currentRow)
    return rows
}


/**
 * 标签 Chip
 */
@Composable
private fun TagChip(
    tag: TagInfo,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        selected = isSelected,
        shape = MaterialTheme.shapes.small,
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${tag.name} (${tag.count})",
                style = MaterialTheme.typography.labelSmall,
                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * 搜索结果卡片
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun SearchResultCard(
    image: ImageAsset,
    isSelected: Boolean = false,
    blurNsfw: Boolean,
    nsfwThreshold: Float,
    alistUrl: String,
    alistToken: String,
    resolvedAlist: com.example.albumassistant.data.repository.FileRepository.AlistResolvedMedia? = null,
    showFormatBadges: Boolean = true,
    onResolveAlist: (Boolean) -> Unit = {},
    viewerBackground: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val nsfwScore = effectiveNsfwForTheme(image, viewerBackground)
    val shouldBlur = blurNsfw && nsfwScore > nsfwThreshold
    val context = androidx.compose.ui.platform.LocalContext.current

    val syncedLocalPath = remember(image.path) {
        if (image.path.startsWith("alist://")) {
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(image.path)
        } else null
    }
    val effectivePath = syncedLocalPath ?: image.path
    val isAlist = effectivePath.startsWith("alist://")

    val candidateUrls = remember(effectivePath, isAlist, image.path, image.thumbUrl, image.rawUrl, image.alistSign, alistUrl, resolvedAlist) {
        if (isAlist) {
            listOfNotNull(
                resolvedAlist?.thumbUrl?.takeIf { it.isNotBlank() },
                image.thumbUrl?.takeIf { it.isNotBlank() },
                resolvedAlist?.rawUrl?.takeIf { it.isNotBlank() },
                resolvedAlist?.signedDownloadUrl?.takeIf { it.isNotBlank() },
                image.rawUrl?.takeIf { it.isNotBlank() },
                if (alistUrl.isNotEmpty()) {
                    com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                        alistUrl, image.path, image.alistSign
                    ).takeIf { it.isNotBlank() }
                } else null
            ).distinct().ifEmpty { listOf(image.path) }
        } else {
            listOf(effectivePath)
        }
    }
    var candidateIndex by remember(image.path, candidateUrls) { androidx.compose.runtime.mutableIntStateOf(0) }
    var requestedRefresh by remember(image.path) { mutableStateOf(false) }
    val effectiveModel = candidateUrls.getOrElse(candidateIndex) { candidateUrls.last() }

    val request = remember(effectiveModel, alistUrl, alistToken, isAlist) {
        coil.request.ImageRequest.Builder(context)
            .data(effectiveModel)
            .memoryCacheKey("search_thumb:$effectiveModel")
            .size(360)
            .apply {
                if (alistToken.isNotEmpty() && isAlist &&
                    com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, effectiveModel)
                ) {
                    addHeader("Authorization", alistToken)
                }
                if (com.example.albumassistant.data.service.AlistService.isBaiduHost(effectiveModel)) {
                    addHeader("User-Agent", "pan.baidu.com")
                }
            }
            .crossfade(true)
            .build()
    }
    
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(
                        if (com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
                    )
            ) {
                var searchThumbState by remember(effectiveModel) { mutableStateOf(0) } // 0=loading, 1=loaded, 2=error
                if (searchThumbState == 0) {
                    com.example.albumassistant.ui.components.LiquidWaveLoadingBackdrop(
                        modifier = Modifier.clip(MaterialTheme.shapes.medium)
                    )
                }
                AsyncImage(
                    model = request,
                    contentDescription = image.name,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.medium)
                        .then(if (shouldBlur) Modifier.blur(20.dp) else Modifier),
                    contentScale = ContentScale.Crop,
                    onSuccess = { searchThumbState = 1 },
                    onError = {
                        if (candidateIndex + 1 < candidateUrls.size) {
                            candidateIndex += 1
                        } else {
                            searchThumbState = 2
                        }
                        if (isAlist && !requestedRefresh) {
                            requestedRefresh = true
                            onResolveAlist(true)
                        }
                    }
                )
                if (searchThumbState == 2) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.BrokenImage,
                            contentDescription = image.name,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                val searchMediaKind = com.example.albumassistant.ui.components.rememberMediaKindBadge(
                    path = image.path,
                    name = image.name,
                    isVideo = image.isVideo,
                    size = image.size,
                    modified = image.modified
                )
                if (showFormatBadges && !isSelected) {
                    val searchFormatLabel = com.example.albumassistant.ui.components.resolveCompactFormatLabel(
                        name = image.name,
                        path = image.path,
                        formatHint = image.format
                    )
                    com.example.albumassistant.ui.components.MediaFormatBadgePill(
                        formatLabel = searchFormatLabel,
                        kind = searchMediaKind,
                        compact = true,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    )
                }
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "已选中",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    )
                }
            }
            
            // Info Area
            image.label?.let { label ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (label.safeCategory.isNotEmpty()) {
                            Text(
                                text = label.safeCategory,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        
                        val percentage = (nsfwScore * 100).toInt()
                        val nsfwColor = when {
                            nsfwScore >= 0.7f -> MaterialTheme.colorScheme.error
                            nsfwScore >= 0.3f -> androidx.compose.ui.graphics.Color(0xFFFF9800)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            text = com.example.albumassistant.domain.model.analysisNsfwText(image, viewerBackground).orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = nsfwColor
                        )
                    }
                    
                    val displayTags = userVisibleTags(label.safeTags).take(4)

                    if (displayTags.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            displayTags.forEach { tag ->
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall
                                ) {
                                    Text(
                                        text = tag,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Ken Burns 效果图片组件
 */
@Composable
private fun KenBurnsImage(
    thumbModel: Any?,
    fullModel: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    durationMs: Long,
    enableAnimation: Boolean = true
) {
    val scale = remember { androidx.compose.animation.core.Animatable(1f) }
    
    // 简单的缩放效果
    androidx.compose.runtime.LaunchedEffect(enableAnimation, durationMs) {
        if (enableAnimation) {
            scale.animateTo(
                targetValue = 1.15f,
                animationSpec = tween(durationMillis = durationMs.toInt(), easing = LinearEasing)
            )
        }
    }
    
    Box(modifier = modifier) {
        // 1. Thumbnail Layer (Blurred Background)
        if (thumbModel != null) {
            AsyncImage(
                model = thumbModel,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
                    .blur(20.dp),
                contentScale = ContentScale.Crop,
                alpha = 0.8f
            )
        }
        
        // 2. Full Image Layer
        SubcomposeAsyncImage(
            model = fullModel,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
            contentScale = ContentScale.Crop,
            loading = {
                // Do not show loading spinner if thumb is present, just transparent -> fade in
                if (thumbModel == null) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.width(20.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
            }
        )
    }
}

@Composable
private fun SearchHeaderActionPill(
    showAssistantButton: Boolean,
    onOpenAssistant: () -> Unit,
    showNsfw: Boolean,
    onToggleNsfw: () -> Unit,
    isDark: Boolean,
    onToggleTheme: () -> Unit,
    searchBarVisible: Boolean,
    onToggleSearchBar: () -> Unit
) {
    Surface(
        modifier = Modifier.padding(end = 10.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (showAssistantButton) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                        .clickable(onClick = onOpenAssistant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "AI 助手",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 1.dp)
                        .width(1.dp)
                        .height(14.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                )
            }
            // NSFW 模糊/显示
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (showNsfw) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                        else androidx.compose.ui.graphics.Color.Transparent
                    )
                    .clickable(onClick = onToggleNsfw),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (showNsfw) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = if (showNsfw) "隐藏敏感内容" else "显示敏感内容",
                    tint = if (showNsfw) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }

            // 明暗主题切换
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleTheme),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                    contentDescription = if (isDark) "切换浅色主题" else "切换深色主题",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }

            // 收起/展开搜索面板
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (searchBarVisible) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        else androidx.compose.ui.graphics.Color.Transparent
                    )
                    .clickable(onClick = onToggleSearchBar),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (searchBarVisible) Icons.Default.KeyboardArrowUp else Icons.Default.Search,
                    contentDescription = if (searchBarVisible) "收起搜索栏" else "展开搜索栏",
                    tint = if (searchBarVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

private fun effectiveNsfwForTheme(image: ImageAsset, viewerBackground: String): Float {
    val safeTags = image.label?.safeTags.orEmpty()
    val black = safeTags.firstOrNull { it.startsWith("PT黑底NSFW:") }
        ?.substringAfter(':')
        ?.trim()
        ?.toFloatOrNull()
    val white = safeTags.firstOrNull { it.startsWith("PT白底NSFW:") }
        ?.substringAfter(':')
        ?.trim()
        ?.toFloatOrNull()
    return if (viewerBackground.equals("black", ignoreCase = true)) {
        black ?: image.label?.nsfw ?: 0f
    } else {
        white ?: image.label?.nsfw ?: 0f
    }
}

@Composable
private fun SearchSelectionBarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    val effectiveTint = if (enabled) tint else tint.copy(alpha = 0.38f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = effectiveTint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = effectiveTint,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}


