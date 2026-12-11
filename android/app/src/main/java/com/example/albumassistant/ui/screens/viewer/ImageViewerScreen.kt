package com.example.albumassistant.ui.screens.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.nativeCanvas
import com.example.albumassistant.ui.components.liquidRippleReveal
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import android.content.ClipData
import android.content.ClipboardManager
import android.util.Log
import android.widget.Toast
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import com.example.albumassistant.domain.model.ImageAsset
import com.example.albumassistant.domain.model.ImageLabel
import kotlinx.coroutines.launch

/**
 * 图片查看器页面
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ImageViewerScreen(
    onBack: () -> Unit,
    onNavigateToPath: ((String) -> Unit)? = null,
    onNavigateToSearch: ((String) -> Unit)? = null,
    viewModel: ImageViewerViewModel = androidx.hilt.navigation.compose.hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val imageList by viewModel.imageList.collectAsState()
    var isFullscreen by remember { mutableStateOf(false) }
    var isCarouselStripMode by remember { mutableStateOf(false) }
    var showFullscreenControls by remember { mutableStateOf(true) }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }
    var detailsSheetInitialTab by remember { mutableIntStateOf(0) }
    var showRemoteOpenDialog by remember { mutableStateOf(false) }
    var showRemoteShareDialog by remember { mutableStateOf(false) }
    var showVaultTempDurationDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    // 查看隐私空间文件时自动启用与隐私空间一致的防截屏保护，退出后自动恢复
    androidx.compose.runtime.DisposableEffect(uiState.vaultEntry != null, uiState.vaultPreventScreenshots) {
        val window = (context as? android.app.Activity)?.window
        val secureOn = uiState.vaultEntry != null && uiState.vaultPreventScreenshots
        if (secureOn) {
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (secureOn) {
                window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    BackHandler(enabled = isCarouselStripMode || isFullscreen) {
        when {
            isCarouselStripMode -> isCarouselStripMode = false
            isFullscreen -> isFullscreen = false
        }
    }

    // 全屏工具栏（收藏 / 切换背景 / 缩放 / 1:1 / 旋转）展示 2.8 秒后自动隐藏，操作按钮自动续期，单击图片随时切换显隐
    androidx.compose.runtime.LaunchedEffect(isFullscreen, showFullscreenControls, controlsInteractionTick) {
        if (isFullscreen && showFullscreenControls) {
            kotlinx.coroutines.delay(2800L)
            showFullscreenControls = false
        }
    }

    val viewerFeedback = remember(uiState.message, uiState.error, imageList.size) {
        if (imageList.isEmpty()) null
        else listOfNotNull(uiState.message, uiState.error).joinToString("\n").takeIf { it.isNotEmpty() }
    }
    com.example.albumassistant.ui.components.TransientSnackbarEffect(
        message = viewerFeedback,
        onConsumed = { viewModel.clearMessage() },
        hostState = snackbarHostState
    )
    
    val currentImage = uiState.image
    var showTransformSheet by remember { mutableStateOf(false) }
    val isDarkCanvas = com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current
    val viewerBackgroundColor = if (isDarkCanvas) Color.Black else Color.White
    
    // Pager 状态
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = viewModel.initialIndex,
        pageCount = { imageList.size }
    )
    
    // 监听页码变化，通知 ViewModel 加载当前图片详情
    androidx.compose.runtime.LaunchedEffect(pagerState.currentPage) {
        viewModel.onPageChanged(pagerState.currentPage)
    }
    
    // 监听 imageList 变化，如果当前页面超出范围则重置 (防止 crash)
    androidx.compose.runtime.LaunchedEffect(imageList) {
        if (pagerState.currentPage >= imageList.size && imageList.isNotEmpty()) {
            pagerState.scrollToPage(imageList.size - 1)
        }
    }

    if (uiState.isLoading && imageList.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    
    if (uiState.error != null && imageList.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("无法加载图片: ${uiState.error}", color = MaterialTheme.colorScheme.error)
                Spacer(modifier = Modifier.height(16.dp))
                androidx.compose.material3.Button(onClick = onBack) {
                    Text("返回")
                }
            }
        }
        return
    }
    
    // 协程作用域用于按钮翻页
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    // 全屏模式下的缩放/旋转状态 (提升到外层以便工具栏控制)
    var fsScale by remember { mutableStateOf(1f) }
    var fsOffsetX by remember { mutableStateOf(0f) }
    var fsOffsetY by remember { mutableStateOf(0f) }
    var fsRotation by remember { mutableStateOf(0f) }
    var isZoomed by remember { mutableStateOf(false) }
    var splitZoomed by remember { mutableStateOf(false) }

    // 当前页媒体分辨率与分块超清状态（供顶栏副标题、全屏右下角极简角标与详情页文件信息共享）
    val currentPagePath = imageList.getOrNull(pagerState.currentPage).orEmpty()
    val currentSyncedLocalPath = remember(currentPagePath) {
        if (currentPagePath.startsWith("alist://")) {
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(currentPagePath)
        } else null
    }
    val currentEffectiveProbePath = currentSyncedLocalPath ?: currentPagePath
    val isCurrentPageVideo = com.example.albumassistant.data.service.SupportedImageFormats.isVideoName(currentPagePath)
    var currentResolution by remember(currentPagePath) {
        mutableStateOf<com.example.albumassistant.data.service.MediaResolutionInfo?>(null)
    }
    var activeTileStatus by remember(currentPagePath) {
        mutableStateOf<ViewerTileStatus?>(null)
    }
    androidx.compose.runtime.LaunchedEffect(currentPagePath, currentEffectiveProbePath, isCurrentPageVideo) {
        activeTileStatus = null
        if (currentEffectiveProbePath.isNotBlank() && !currentEffectiveProbePath.startsWith("alist://")) {
            currentResolution = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.example.albumassistant.data.service.MediaDimensionProber.probe(
                    path = currentEffectiveProbePath,
                    isVideo = isCurrentPageVideo
                )
            }
        } else {
            currentResolution = null
        }
    }
    // 全屏角落微标 1.8s 后静默淡出（不遮挡画面）
    var showFsCornerTileStatus by remember(currentPagePath) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(activeTileStatus) {
        if (activeTileStatus != null) {
            showFsCornerTileStatus = true
            if (activeTileStatus?.isDecoding == false) {
                kotlinx.coroutines.delay(1800L)
                showFsCornerTileStatus = false
            }
        } else {
            showFsCornerTileStatus = false
        }
    }
    
    // 缩小三图速览模式（双指捏小 < 0.80x 自动进入，无下冲 tween 杜绝退回 0.dp 负内边距崩溃，支持低阻尼连翻 24 张）
    val stripHorizontalPadRaw by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (isCarouselStripMode) 88.dp else 0.dp,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 220,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
        label = "viewer_strip_hpad"
    )
    val stripPageSpacingRaw by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (isCarouselStripMode) 10.dp else 0.dp,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 220,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
        label = "viewer_strip_spacing"
    )
    val stripHorizontalPad = stripHorizontalPadRaw.coerceAtLeast(0.dp)
    val stripPageSpacing = stripPageSpacingRaw.coerceAtLeast(0.dp)
    val viewerPagerFlingBehavior = if (isCarouselStripMode) {
        androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
            state = pagerState,
            pagerSnapDistance = androidx.compose.foundation.pager.PagerSnapDistance.atMost(24),
            highVelocityAnimationSpec = androidx.compose.animation.core.exponentialDecay(
                frictionMultiplier = 0.42f
            ),
            snapPositionalThreshold = 0.14f,
            snapAnimationSpec = androidx.compose.animation.core.spring(
                dampingRatio = 0.92f,
                stiffness = 620f
            )
        )
    } else {
        androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
            state = pagerState,
            snapPositionalThreshold = 0.28f,
            snapAnimationSpec = com.example.albumassistant.ui.components.GestureMotionPhysics.horizontalSpring()
        )
    }
    val viewerHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val enterCarouselStrip: () -> Unit = {
        if (imageList.size > 1 && !isCarouselStripMode) {
            viewerHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            isCarouselStripMode = true
            isZoomed = false
            splitZoomed = false
            fsScale = 1f
            fsOffsetX = 0f
            fsOffsetY = 0f
        }
    }
    val exitCarouselStrip: () -> Unit = {
        if (isCarouselStripMode) {
            viewerHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            isCarouselStripMode = false
        }
    }

    // 三图速览配合轻量 720px 预览解码，可安全预热前后各 4 页实现零卡顿高速甩滑
    val beyondBoundsPageCount = if (isCarouselStripMode) 4 else 2

    if (isFullscreen) {
        // 全屏模式
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(viewerBackgroundColor)
        ) {
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = stripHorizontalPad),
                pageSpacing = stripPageSpacing,
                userScrollEnabled = isCarouselStripMode || !isZoomed,
                flingBehavior = viewerPagerFlingBehavior,
                beyondBoundsPageCount = beyondBoundsPageCount,
                key = { page -> imageList.getOrNull(page) ?: page } // 使用路径作为 Key，提高稳定性
            ) { page ->
                val path = imageList.getOrNull(page) ?: return@HorizontalPager
                val isCurrentPage = page == pagerState.currentPage
                
                // 全屏下同时完整支持本地及 AList 远程视频原生流式播放与超高清大图 16x 焦点缩放
                val resolvedMedia = uiState.resolvedAlistMedia[path]
                val pageAsset = currentImage?.takeIf { it.path == path }
                val isVideoMedia = com.example.albumassistant.data.service.SupportedImageFormats.isVideoName(path)
                ViewerMediaGestureStage(
                    page = page,
                    pagerState = pagerState,
                    mediaKey = path,
                    isCarouselStripMode = isCarouselStripMode,
                    verticalGestureEnabled = !isCarouselStripMode && (isVideoMedia || !isZoomed),
                    excludeBottomControlZone = isVideoMedia,
                    onVerticalDismiss = { isFullscreen = false },
                    onSwipeUpDetails = {
                        isFullscreen = false
                        detailsSheetInitialTab = if (currentImage?.label != null) 0 else 1
                        showDetailsSheet = true
                    }
                ) {
                if (isVideoMedia) {
                    val syncedLocalVideo = remember(path) {
                        if (path.startsWith("alist://")) {
                            com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(path)
                        } else null
                    }
                    val effectiveVideoPath = syncedLocalVideo ?: path
                    val isAlistVideo = effectiveVideoPath.startsWith("alist://")
                    val videoCandidates = remember(effectiveVideoPath, isAlistVideo, uiState.alistUrl, resolvedMedia, pageAsset) {
                        if (!isAlistVideo) listOf(effectiveVideoPath)
                        else listOfNotNull(
                            resolvedMedia?.rawUrl?.takeIf { it.isNotBlank() },
                            pageAsset?.rawUrl?.takeIf { it.isNotBlank() },
                            resolvedMedia?.signedDownloadUrl?.takeIf { it.isNotBlank() },
                            if (uiState.alistUrl.isNotBlank()) {
                                com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                                    uiState.alistUrl, path, pageAsset?.alistSign
                                ).takeIf { it.isNotBlank() }
                            } else null,
                            if (uiState.alistUrl.isNotBlank()) {
                                com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                                    uiState.alistUrl, path, null
                                ).takeIf { it.isNotBlank() }
                            } else null
                        ).distinct()
                    }
                    com.example.albumassistant.ui.components.NativeVideoPlayer(
                        videoPath = effectiveVideoPath,
                        isCurrentPage = isCurrentPage,
                        isFullscreen = true,
                        onToggleFullscreen = { isFullscreen = false },
                        onOpenExternal = {
                            val asset = (pageAsset ?: ImageAsset(
                                id = path,
                                path = effectiveVideoPath,
                                name = path.substringAfterLast('/'),
                                format = path.substringAfterLast('.', "").uppercase()
                            )).copy(
                                path = effectiveVideoPath,
                                rawUrl = if (syncedLocalVideo != null) null else (resolvedMedia?.rawUrl ?: pageAsset?.rawUrl)
                            )
                            openImageExternally(context, asset, uiState.alistUrl)
                        },
                        streamCandidates = videoCandidates,
                        rawHeaders = if (syncedLocalVideo != null) emptyMap() else resolvedMedia?.rawHeaders.orEmpty(),
                        posterUrl = if (syncedLocalVideo != null) null else (resolvedMedia?.thumbUrl ?: pageAsset?.thumbUrl),
                        alistUrl = uiState.alistUrl,
                        alistToken = uiState.alistToken,
                        onRequestRefreshAlist = if (isAlistVideo) {
                            { viewModel.resolveAlistMediaForPath(path, forceRefresh = true) }
                        } else null
                    )
                } else {
                    ZoomableImagePage(
                        path = path,
                        thumbUrl = resolvedMedia?.thumbUrl ?: pageAsset?.thumbUrl,
                        rawUrl = resolvedMedia?.rawUrl ?: pageAsset?.rawUrl,
                        signedDownloadUrl = resolvedMedia?.signedDownloadUrl,
                        alistSign = pageAsset?.alistSign,
                        maxScale = 16f,
                        scale = if (isCurrentPage) fsScale else 1f,
                        offsetX = if (isCurrentPage) fsOffsetX else 0f,
                        offsetY = if (isCurrentPage) fsOffsetY else 0f,
                        rotation = if (isCurrentPage) fsRotation else 0f,
                        onScaleChange = { if (isCurrentPage) fsScale = it },
                        onOffsetChange = { x, y ->
                            if (isCurrentPage) {
                                fsOffsetX = x
                                fsOffsetY = y
                            }
                        },
                        onZoomChange = { zoomed -> if (isCurrentPage) isZoomed = zoomed },
                        isStripMode = isCarouselStripMode,
                        onEnterStripMode = enterCarouselStrip,
                        onExitStripMode = exitCarouselStrip,
                        onTap = {
                            if (isCarouselStripMode) {
                                if (isCurrentPage) {
                                    exitCarouselStrip()
                                } else {
                                    scope.launch { pagerState.animateScrollToPage(page) }
                                }
                            } else {
                                showFullscreenControls = !showFullscreenControls
                                if (showFullscreenControls) controlsInteractionTick++
                            }
                        },
                        onRequestRefreshAlist = { viewModel.resolveAlistMediaForPath(path, forceRefresh = true) },
                        onTileStatusChange = { status -> if (isCurrentPage) activeTileStatus = status },
                        tileStreamDensity = uiState.tileStreamDensity,
                        alistUrl = uiState.alistUrl,
                        alistToken = uiState.alistToken
                    )
                }
                }
            }
            
            // 切换页面时重置缩放/旋转
            androidx.compose.runtime.LaunchedEffect(pagerState.currentPage) {
                fsScale = 1f
                fsOffsetX = 0f
                fsOffsetY = 0f
                fsRotation = 0f
                isZoomed = false
                splitZoomed = false
            }
            
            // 全屏模式：仅图片页面显示缩放/1:1/旋转浮条，本地与 AList 视频均使用原生视频播放器的专属顶底栏
            val currentFullscreenPath = imageList.getOrNull(pagerState.currentPage).orEmpty()
            val isCurrentFullscreenVideo = com.example.albumassistant.data.service.SupportedImageFormats.isVideoName(currentFullscreenPath)

            // 导航按钮 (控制 Pager)，进入/操作后 2.8 秒自动平滑隐去
            AnimatedVisibility(
                visible = showFullscreenControls && !isCurrentFullscreenVideo,
                enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 4 },
                exit = fadeOut(tween(240)) + slideOutVertically(tween(220)) { -it / 4 },
                modifier = Modifier.fillMaxSize()
            ) {
            Box(modifier = Modifier.fillMaxSize()) {
            // 顶部一体化悬浮胶囊工具栏（把关闭按钮收进同一胶囊并采用 40dp 紧凑触控区，360dp 窄屏绝不重叠，2.8 秒后自动隐藏）
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 12.dp, end = 12.dp)
                    .background(Color.Black.copy(alpha = 0.56f), CircleShape)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    modifier = Modifier.size(40.dp),
                    onClick = {
                        controlsInteractionTick++
                        viewModel.toggleFavorite()
                    }
                ) {
                    Icon(
                        imageVector = if (uiState.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "收藏",
                        tint = if (uiState.isFavorite) androidx.compose.ui.graphics.Color(0xFFFFB300) else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(
                    modifier = Modifier.size(40.dp),
                    onClick = {
                        controlsInteractionTick++
                        viewModel.toggleViewerBackground(isCurrentlyDark = isDarkCanvas)
                    }
                ) {
                    Icon(Icons.Default.InvertColors, "切换背景", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                // 放大（支持最高 16x 高清大图细节查看）
                IconButton(
                    modifier = Modifier.size(40.dp),
                    onClick = {
                        controlsInteractionTick++
                        val next = (fsScale * 1.5f).coerceAtMost(16f)
                        fsScale = if (fsScale < 1f && next >= 0.94f) 1f else next
                        if (fsScale <= 1f) {
                            fsOffsetX = 0f
                            fsOffsetY = 0f
                            isZoomed = false
                        } else {
                            val maxOffsetX = (fsScale - 1f) * 2000f
                            fsOffsetX = fsOffsetX.coerceIn(-maxOffsetX, maxOffsetX)
                            val maxOffsetY = (fsScale - 1f) * 2000f
                            fsOffsetY = fsOffsetY.coerceIn(-maxOffsetY, maxOffsetY)
                            isZoomed = true
                        }
                    }
                ) {
                    Icon(Icons.Default.ZoomIn, "放大", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                // 缩小（支持缩至 0.35x 方便查看整图构图与留白）
                IconButton(
                    modifier = Modifier.size(40.dp),
                    onClick = {
                        controlsInteractionTick++
                        fsScale = (fsScale / 1.4f).coerceAtLeast(0.35f)
                        if (fsScale <= 1f) {
                             fsOffsetX = 0f
                             fsOffsetY = 0f
                             isZoomed = false
                        }
                    }
                ) {
                    Icon(Icons.Default.ZoomOut, "缩小", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                // 重置 (1:1)
                IconButton(
                    modifier = Modifier.size(40.dp),
                    onClick = {
                        controlsInteractionTick++
                        fsScale = 1f
                        fsOffsetX = 0f
                        fsOffsetY = 0f
                        fsRotation = 0f
                        isZoomed = false
                    }
                ) {
                    Text(
                        text = "1:1",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                // 旋转 90°
                IconButton(
                    modifier = Modifier.size(40.dp),
                    onClick = {
                        controlsInteractionTick++
                        fsRotation = (fsRotation + 90f) % 360f
                    }
                ) {
                    Icon(Icons.Default.Rotate90DegreesCw, "旋转", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .width(1.dp)
                        .height(16.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                )
                IconButton(
                    modifier = Modifier.size(40.dp),
                    onClick = { isFullscreen = false }
                ) {
                    Icon(Icons.Default.Close, "关闭", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
            }
            }

            // 全屏模式右下角极简角落状态（远离画面主体，显示分辨率或短暂分块耗时）
            val fsCornerStatus = activeTileStatus
            val fsIsEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
            val fsCornerText = when {
                showFsCornerTileStatus && fsCornerStatus != null -> {
                    if (fsCornerStatus.isDecoding) {
                        if (fsIsEn) "Tiling…" else "分块中…"
                    } else {
                        val tag = if (fsIsEn) fsCornerStatus.engineTagEn else fsCornerStatus.engineTag
                        "$tag ${fsCornerStatus.decodeMs}ms"
                    }
                }
                showFullscreenControls && !isCurrentFullscreenVideo && currentResolution != null -> {
                    currentResolution!!.shortLabel
                }
                else -> null
            }
            AnimatedVisibility(
                visible = fsCornerText != null,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 10.dp, bottom = 6.dp),
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(240))
            ) {
                fsCornerText?.let { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = Color.White.copy(alpha = 0.62f),
                        modifier = Modifier
                            .background(Color.Black.copy(alpha = 0.36f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    } else {
        // ... existing scaffold ...
        Scaffold(
            snackbarHost = {
                com.example.albumassistant.ui.components.CompactToastSnackbarHost(
                    hostState = snackbarHostState,
                    bottomPadding = 12.dp
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    modifier = Modifier.background(MaterialTheme.colorScheme.background),
                    title = {
                        val name = uiState.vaultEntry?.displayName
                            ?: currentImage?.name?.takeIf { it.isNotBlank() }
                            ?: if (pagerState.currentPage in imageList.indices) {
                                imageList[pagerState.currentPage].substringAfterLast('/')
                            } else ""
                        val isEnTop = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                        val resShort = currentResolution?.shortLabel
                        val tileMetaText = activeTileStatus?.let { st ->
                            if (st.isDecoding) {
                                if (isEnTop) "Tiling…" else "分块中…"
                            } else {
                                val tag = if (isEnTop) st.engineTagEn else st.engineTag
                                "$tag ${st.decodeMs}ms"
                            }
                        }
                        val currentPathTop = if (pagerState.currentPage in imageList.indices) {
                            imageList[pagerState.currentPage]
                        } else currentImage?.path.orEmpty()
                        val topMediaKind = com.example.albumassistant.ui.components.rememberMediaKindBadge(
                            path = currentPathTop,
                            name = name,
                            isVideo = currentImage?.isVideo == true ||
                                com.example.albumassistant.data.service.SupportedImageFormats.isVideoName(currentPathTop),
                            size = currentImage?.size ?: 0L,
                            modified = currentImage?.modified.orEmpty()
                        )
                        val subParts = buildList {
                            if (imageList.size > 1) {
                                add("${pagerState.currentPage + 1} / ${imageList.size}")
                            }
                            if (topMediaKind != com.example.albumassistant.data.service.MediaKindBadge.STATIC) {
                                add(topMediaKind.badgeLabel(isEnTop))
                            }
                            if (!resShort.isNullOrBlank()) {
                                add(resShort)
                            }
                            if (currentPagePath.startsWith("alist://") && currentSyncedLocalPath != null) {
                                add("本地直读")
                            }
                        }
                        Column {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (subParts.isNotEmpty() || !tileMetaText.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (subParts.isNotEmpty()) {
                                        Text(
                                            text = subParts.joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                    }
                                    if (!tileMetaText.isNullOrBlank()) {
                                        Text(
                                            text = tileMetaText,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                    },
                    actions = {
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
                                if (uiState.vaultEntry == null) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .clickable { viewModel.toggleFavorite() },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (uiState.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                            contentDescription = "收藏",
                                            tint = if (uiState.isFavorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable { viewModel.toggleViewerBackground(isCurrentlyDark = isDarkCanvas) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.InvertColors,
                                        contentDescription = "切换背景",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            showFullscreenControls = true
                                            controlsInteractionTick++
                                            isFullscreen = true
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Fullscreen,
                                        contentDescription = "全屏查看",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    )
                )
            }
        ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // 全画幅主图区域（零上下滚动，完整占据中部视野）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(viewerBackgroundColor)
            ) {
                androidx.compose.foundation.pager.HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = stripHorizontalPad),
                    pageSpacing = stripPageSpacing,
                    userScrollEnabled = isCarouselStripMode || !splitZoomed,
                    flingBehavior = viewerPagerFlingBehavior,
                    beyondBoundsPageCount = beyondBoundsPageCount,
                    key = { page -> imageList.getOrNull(page) ?: page }
                ) { page ->
                    val path = imageList.getOrNull(page) ?: return@HorizontalPager
                    val isCurrentPage = page == pagerState.currentPage
                    val resolvedMedia = uiState.resolvedAlistMedia[path]
                    val pageAsset = currentImage?.takeIf { it.path == path }
                    val isVideoMedia = com.example.albumassistant.data.service.SupportedImageFormats.isVideoName(path)
                    ViewerMediaGestureStage(
                        page = page,
                        pagerState = pagerState,
                        mediaKey = path,
                        isCarouselStripMode = isCarouselStripMode,
                        verticalGestureEnabled = !isCarouselStripMode && (isVideoMedia || !splitZoomed),
                        excludeBottomControlZone = isVideoMedia,
                        onVerticalDismiss = onBack,
                        onSwipeUpDetails = {
                            detailsSheetInitialTab = if (currentImage?.label != null) 0 else 1
                            showDetailsSheet = true
                        }
                    ) {
                    if (isVideoMedia) {
                        val syncedLocalVideo = remember(path) {
                            if (path.startsWith("alist://")) {
                                com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(path)
                            } else null
                        }
                        val effectiveVideoPath = syncedLocalVideo ?: path
                        val isAlistVideo = effectiveVideoPath.startsWith("alist://")
                        val videoCandidates = remember(effectiveVideoPath, isAlistVideo, uiState.alistUrl, resolvedMedia, pageAsset) {
                            if (!isAlistVideo) listOf(effectiveVideoPath)
                            else listOfNotNull(
                                resolvedMedia?.rawUrl?.takeIf { it.isNotBlank() },
                                pageAsset?.rawUrl?.takeIf { it.isNotBlank() },
                                resolvedMedia?.signedDownloadUrl?.takeIf { it.isNotBlank() },
                                if (uiState.alistUrl.isNotBlank()) {
                                    com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                                        uiState.alistUrl, path, pageAsset?.alistSign
                                    ).takeIf { it.isNotBlank() }
                                } else null,
                                if (uiState.alistUrl.isNotBlank()) {
                                    com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                                        uiState.alistUrl, path, null
                                    ).takeIf { it.isNotBlank() }
                                } else null
                            ).distinct()
                        }
                        com.example.albumassistant.ui.components.NativeVideoPlayer(
                            videoPath = effectiveVideoPath,
                            isCurrentPage = isCurrentPage,
                            isFullscreen = false,
                            onToggleFullscreen = {
                                showFullscreenControls = true
                                isFullscreen = true
                            },
                            onOpenExternal = {
                                val asset = (pageAsset ?: ImageAsset(
                                    id = path,
                                    path = effectiveVideoPath,
                                    name = path.substringAfterLast('/'),
                                    format = path.substringAfterLast('.', "").uppercase()
                                )).copy(
                                    path = effectiveVideoPath,
                                    rawUrl = if (syncedLocalVideo != null) null else (resolvedMedia?.rawUrl ?: pageAsset?.rawUrl)
                                )
                                openImageExternally(context, asset, uiState.alistUrl)
                            },
                            streamCandidates = videoCandidates,
                            rawHeaders = if (syncedLocalVideo != null) emptyMap() else resolvedMedia?.rawHeaders.orEmpty(),
                            posterUrl = if (syncedLocalVideo != null) null else (resolvedMedia?.thumbUrl ?: pageAsset?.thumbUrl),
                            alistUrl = uiState.alistUrl,
                            alistToken = uiState.alistToken,
                            onRequestRefreshAlist = if (isAlistVideo) {
                                { viewModel.resolveAlistMediaForPath(path, forceRefresh = true) }
                            } else null
                        )
                    } else {
                        ZoomableImagePage(
                            path = path,
                            thumbUrl = resolvedMedia?.thumbUrl ?: pageAsset?.thumbUrl,
                            rawUrl = resolvedMedia?.rawUrl ?: pageAsset?.rawUrl,
                            signedDownloadUrl = resolvedMedia?.signedDownloadUrl,
                            alistSign = pageAsset?.alistSign,
                            maxScale = 16f,
                            onZoomChange = { zoomed -> if (isCurrentPage) splitZoomed = zoomed },
                            isStripMode = isCarouselStripMode,
                            onEnterStripMode = enterCarouselStrip,
                            onExitStripMode = exitCarouselStrip,
                            onTap = {
                                if (isCarouselStripMode) {
                                    if (isCurrentPage) {
                                        exitCarouselStrip()
                                    } else {
                                        scope.launch { pagerState.animateScrollToPage(page) }
                                    }
                                } else {
                                    showFullscreenControls = true
                                    isFullscreen = true
                                }
                            },
                            onRequestRefreshAlist = { viewModel.resolveAlistMediaForPath(path, forceRefresh = true) },
                            onTileStatusChange = { status -> if (isCurrentPage) activeTileStatus = status },
                            tileStreamDensity = uiState.tileStreamDensity,
                            alistUrl = uiState.alistUrl,
                            alistToken = uiState.alistToken
                        )
                    }
                    }
                }

                // 缩小三图速览模式浮标提示（轻点立即展开回 1x 单图）
                androidx.compose.animation.AnimatedVisibility(
                    visible = isCarouselStripMode,
                    enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
                    exit = fadeOut(tween(150)) + slideOutVertically(tween(160)) { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp)
                ) {
                    val isEnStrip = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                    Surface(
                        onClick = exitCarouselStrip,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        shadowElevation = 4.dp
                    ) {
                        Text(
                            text = if (isEnStrip) {
                                "3-Up Strip · ${pagerState.currentPage + 1}/${imageList.size} · Tap to open"
                            } else {
                                "三图速览 · ${pagerState.currentPage + 1}/${imageList.size} · 轻点展开"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // 底部一体化简洁交互栏：始终预留等高容器位，杜绝刚打开时 currentImage 尚未返回导致的图片垂直跳动
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (currentImage != null) {
                    val hasRecognizedLabel = currentImage.label != null && (
                        !currentImage.label.category.isNullOrBlank() ||
                            currentImage.label.safeTags.isNotEmpty()
                        )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ViewerQuickSummaryBar(
                                image = currentImage,
                                viewerBackground = uiState.viewerBackground,
                                onOpenDetails = { tab ->
                                    detailsSheetInitialTab = tab
                                    showDetailsSheet = true
                                }
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            val activeVaultEntry = uiState.vaultEntry
                            val vaultIsTemp = activeVaultEntry?.isTemporarilyUnfrozen() == true
                            ViewerActionDock(
                                isRemoteAlist = currentImage.path.startsWith("alist://"),
                                isVideo = currentImage.isVideo,
                                isVaultEntry = activeVaultEntry != null,
                                isVaultTempReleased = vaultIsTemp,
                                hasExistingLabel = hasRecognizedLabel,
                                isReclassifying = uiState.isReclassifying,
                                isPreparingExternal = uiState.isPreparingExternal,
                                onReclassify = { viewModel.reclassifyCurrentImage() },
                                onEdit = { showEditDialog = true },
                                onTransformEdit = { showTransformSheet = true },
                                onShare = {
                                    if (currentImage.path.startsWith("alist://")) {
                                        showRemoteShareDialog = true
                                    } else {
                                        shareImageAsset(context, currentImage, uiState.alistUrl)
                                    }
                                },
                                onOpenExternal = {
                                    if (currentImage.path.startsWith("alist://")) {
                                        showRemoteOpenDialog = true
                                    } else {
                                        openImageExternally(context, currentImage, uiState.alistUrl)
                                    }
                                },
                                onVaultTempOrRelock = {
                                    if (vaultIsTemp) viewModel.relockCurrentVaultEntry()
                                    else showVaultTempDurationDialog = true
                                },
                                onVaultRestore = { viewModel.restoreCurrentVaultEntry(onEmpty = onBack) },
                                onDelete = { showDeleteConfirmDialog = true }
                            )
                        }
                    }
                } else {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(104.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {}
                }
            }
        }
        }
    }

    // 详情弹窗同步传入当前页分辨率元信息
    if (showDetailsSheet && currentImage != null) {
        ImageDetailsBottomSheet(
            image = currentImage,
            resolutionInfo = currentResolution,
            initialTab = detailsSheetInitialTab,
            nsfwThreshold = uiState.nsfwThreshold,
            viewerBackground = uiState.viewerBackground,
            alistUrl = uiState.alistUrl,
            isFavorite = uiState.isFavorite,
            isReclassifying = uiState.isReclassifying,
            onDismiss = { showDetailsSheet = false },
            onEdit = {
                showDetailsSheet = false
                showEditDialog = true
            },
            onReclassify = { viewModel.reclassifyCurrentImage() },
            onPhantomBackgroundChange = { bg -> viewModel.setViewerBackground(bg) },
            onNavigateToSearch = { link ->
                showDetailsSheet = false
                onNavigateToSearch?.invoke(link)
            },
            onNavigateToPath = { path ->
                showDetailsSheet = false
                onNavigateToPath?.invoke(path)
            },
            onRequestOpenRemote = {
                showDetailsSheet = false
                showRemoteOpenDialog = true
            },
            onToggleFavorite = { viewModel.toggleFavorite() }
        )
    }
    
    // 编辑对话框
    if (showEditDialog && currentImage != null) {
        EditMetadataDialog(
            currentLabel = currentImage.label,
            onDismiss = { showEditDialog = false },
            onSave = { editData ->
                viewModel.saveMetadata(editData)
                showEditDialog = false
            }
        )
    }

    if (showTransformSheet && currentImage != null && !currentImage.path.startsWith("alist://")) {
        com.example.albumassistant.ui.components.ImageEditConvertSheet(
            sourcePath = currentImage.path,
            sourceName = currentImage.name,
            sourceSizeBytes = currentImage.size,
            isProcessing = uiState.isTransforming,
            onDismiss = { showTransformSheet = false },
            onApply = { targetFormat, quality, lossless, edit, replaceOriginal, videoAnimOptions ->
                viewModel.transformCurrentImage(
                    targetFormat = targetFormat,
                    quality = quality,
                    lossless = lossless,
                    edit = edit,
                    replaceOriginal = replaceOriginal,
                    videoAnimOptions = videoAnimOptions,
                    onComplete = { showTransformSheet = false }
                )
            }
        )
    }

    if (showDeleteConfirmDialog && currentImage != null) {
        val isEnDel = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
        val isRemoteDel = currentImage.path.startsWith("alist://")
        val isVaultDel = uiState.vaultEntry != null
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = {
                Text(
                    when {
                        isEnDel && isVaultDel -> "Delete From Vault"
                        isVaultDel -> "彻底删除隐藏文件"
                        isEnDel && isRemoteDel -> "Delete AList File"
                        isEnDel -> "Delete Media"
                        isRemoteDel -> "删除 AList 远程文件"
                        else -> "删除图片"
                    }
                )
            },
            text = {
                Text(
                    when {
                        isEnDel && isVaultDel -> "Permanently delete \"${currentImage.name}\" from Privacy Vault? This cannot be undone."
                        isVaultDel -> "确定要从隐私空间彻底删除「${currentImage.name}」吗？此操作无法撤销。"
                        isEnDel && isRemoteDel -> "Permanently delete \"${currentImage.name}\" from your AList server? This cannot be undone."
                        isEnDel -> "Permanently delete \"${currentImage.name}\" from local storage? This cannot be undone."
                        isRemoteDel -> "确定要从 AList 网盘永久删除「${currentImage.name}」吗？此操作无法撤销。"
                        else -> "确定要从本地存储删除「${currentImage.name}」吗？此操作无法撤销。"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        viewModel.deleteCurrentImage(onEmpty = onBack)
                    }
                ) {
                    Text(if (isEnDel) "Delete" else "删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text(if (isEnDel) "Cancel" else "取消")
                }
            }
        )
    }

    if (showVaultTempDurationDialog && uiState.vaultEntry != null) {
        val isEnTemp = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
        val presets = listOf(15, 30, 60, 180, 300, 600)
        AlertDialog(
            onDismissRequest = { showVaultTempDurationDialog = false },
            title = { Text(if (isEnTemp) "Temporary Show Duration" else "选择临时显示时长") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isEnTemp) "Will automatically hide again after the selected duration."
                        else "到期后将自动收回隐藏，原拍摄/创建时间保持不变。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        presets.forEach { sec ->
                            val selected = sec == uiState.vaultDefaultTempSec
                            Surface(
                                onClick = {
                                    showVaultTempDurationDialog = false
                                    viewModel.temporarilyReleaseCurrentVaultEntry(sec)
                                },
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            ) {
                                Text(
                                    text = com.example.albumassistant.data.service.PrivacyVaultService.formatDurationZh(sec),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVaultTempDurationDialog = false }) {
                    Text(if (isEnTemp) "Close" else "取消")
                }
            }
        )
    }

    if (showRemoteOpenDialog && currentImage != null) {
        val isEnOpen = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
        AlertDialog(
            onDismissRequest = { showRemoteOpenDialog = false },
            title = { Text(if (isEnOpen) "Choose Open Method" else "选择打开方式") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RemoteChoiceRow(
                        icon = Icons.Default.PhotoLibrary,
                        title = if (isEnOpen) "Open in Local Image App (Recommended)" else "用本机图片应用打开（推荐）",
                        subtitle = if (isEnOpen) "Cache temporarily and launch a system gallery/editor with AList auth" else "下载到临时缓存后调用系统相册、看图或修图应用（自动携带 AList 鉴权）",
                        onClick = {
                            showRemoteOpenDialog = false
                            viewModel.prepareRemoteImageFile(context.cacheDir, currentImage) { file ->
                                openLocalFileWithChooser(context, file, currentImage.format)
                            }
                        }
                    )
                    RemoteChoiceRow(
                        icon = Icons.Default.Language,
                        title = if (isEnOpen) "Open Direct Link in Browser" else "在浏览器中打开直链",
                        subtitle = if (isEnOpen) "Open remote URL using browser or download manager" else "拉起系统应用选择器，在浏览器或下载器中打开远程地址",
                        onClick = {
                            showRemoteOpenDialog = false
                            openImageExternally(context, currentImage, uiState.alistUrl)
                        }
                    )
                    RemoteChoiceRow(
                        icon = Icons.Default.ContentCopy,
                        title = if (isEnOpen) "Copy Direct Link" else "复制直链地址",
                        subtitle = if (isEnOpen) "Copy AList direct URL to clipboard" else "复制当前 AList 文件访问地址到剪贴板",
                        onClick = {
                            showRemoteOpenDialog = false
                            val uri = buildExternalUri(context, currentImage, uiState.alistUrl)
                            if (uri != null) {
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                clipboard?.setPrimaryClip(ClipData.newPlainText("alist_url", uri.toString()))
                                Toast.makeText(context, if (isEnOpen) "Direct link copied" else "已复制直链地址", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, if (isEnOpen) "Please configure AList URL first" else "请先配置 AList 地址", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showRemoteOpenDialog = false }) { Text(if (isEnOpen) "Close" else "关闭") }
            }
        )
    }

    if (showRemoteShareDialog && currentImage != null) {
        val isEnShare = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
        AlertDialog(
            onDismissRequest = { showRemoteShareDialog = false },
            title = { Text(if (isEnShare) "Share Remote Media" else "分享远程图片") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RemoteChoiceRow(
                        icon = Icons.Default.PhotoLibrary,
                        title = if (isEnShare) "Share Media File (Recommended)" else "分享图片文件（推荐）",
                        subtitle = if (isEnShare) "Download to temp cache and send file to another app" else "下载到临时缓存后作为图片文件发送给其他应用",
                        onClick = {
                            showRemoteShareDialog = false
                            viewModel.prepareRemoteImageFile(context.cacheDir, currentImage) { file ->
                                shareLocalFile(context, file, currentImage.format)
                            }
                        }
                    )
                    RemoteChoiceRow(
                        icon = Icons.Default.Share,
                        title = if (isEnShare) "Share Direct Link Only" else "仅分享直链地址",
                        subtitle = if (isEnShare) "Send AList direct URL text" else "发送 AList 直链文本",
                        onClick = {
                            showRemoteShareDialog = false
                            shareImageAsset(context, currentImage, uiState.alistUrl)
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showRemoteShareDialog = false }) { Text(if (isEnShare) "Cancel" else "取消") }
            }
        )
    }
}

private data class DockActionSpec(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String,
    val tint: Color,
    val isLoading: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

@Composable
private fun ViewerActionDock(
    isRemoteAlist: Boolean,
    isVideo: Boolean = false,
    isVaultEntry: Boolean = false,
    isVaultTempReleased: Boolean = false,
    hasExistingLabel: Boolean,
    isReclassifying: Boolean,
    isPreparingExternal: Boolean,
    onReclassify: () -> Unit,
    onEdit: () -> Unit,
    onTransformEdit: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit,
    onVaultTempOrRelock: () -> Unit = {},
    onVaultRestore: () -> Unit = {},
    onDelete: () -> Unit
) {
    val strings = com.example.albumassistant.ui.i18n.LocalAppStrings.current
    val isEn = strings.isEnglish
    val defaultTint = MaterialTheme.colorScheme.onSurface
    val errorTint = MaterialTheme.colorScheme.error

    val actions = buildList {
        if (isVaultEntry) {
            add(
                DockActionSpec(
                    icon = Icons.Default.AutoAwesome,
                    label = when {
                        isReclassifying -> if (isEn) "Tagging" else "识别中"
                        hasExistingLabel -> if (isEn) "Re-tag" else "重识"
                        else -> if (isEn) "Tag" else "识图"
                    },
                    tint = if (isReclassifying) MaterialTheme.colorScheme.primary else defaultTint,
                    enabled = !isReclassifying,
                    onClick = onReclassify
                )
            )
            add(
                DockActionSpec(
                    icon = if (isVaultTempReleased) Icons.Default.Refresh else Icons.Default.Visibility,
                    label = if (isVaultTempReleased) {
                        if (isEn) "Hide" else "收回"
                    } else {
                        if (isEn) "Temp" else "临时显"
                    },
                    tint = if (isVaultTempReleased) MaterialTheme.colorScheme.primary else defaultTint,
                    onClick = onVaultTempOrRelock
                )
            )
            add(
                DockActionSpec(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    label = if (isEn) "Unhide" else "移出",
                    tint = defaultTint,
                    onClick = onVaultRestore
                )
            )
            add(
                DockActionSpec(
                    icon = Icons.Default.Edit,
                    label = if (isEn) "Metadata" else "改标",
                    tint = defaultTint,
                    onClick = onEdit
                )
            )
            add(
                DockActionSpec(
                    icon = if (isVideo) Icons.Default.Transform else Icons.Default.Tune,
                    label = if (isVideo) {
                        if (isEn) "To Anim" else "转动图"
                    } else {
                        if (isEn) "Edit" else "修图"
                    },
                    tint = defaultTint,
                    onClick = onTransformEdit
                )
            )
            add(
                DockActionSpec(
                    icon = Icons.Default.Delete,
                    label = if (isEn) "Delete" else "删除",
                    tint = errorTint,
                    onClick = onDelete
                )
            )
        } else {
            add(
                DockActionSpec(
                    icon = Icons.Default.AutoAwesome,
                    label = when {
                        isReclassifying -> if (isEn) "Tagging" else "识别中"
                        hasExistingLabel -> if (isEn) "Re-tag" else "重识"
                        isVideo -> if (isEn) "Frames" else "抽帧"
                        else -> if (isEn) "AI Tag" else "识图"
                    },
                    tint = defaultTint,
                    isLoading = isReclassifying,
                    enabled = !isReclassifying,
                    onClick = onReclassify
                )
            )
            add(
                DockActionSpec(
                    icon = Icons.Default.Edit,
                    label = if (isEn) "Metadata" else "改标",
                    tint = defaultTint,
                    onClick = onEdit
                )
            )
            if (!isRemoteAlist) {
                add(
                    DockActionSpec(
                        icon = if (isVideo) Icons.Default.Transform else Icons.Default.Tune,
                        label = if (isVideo) {
                            if (isEn) "To Anim" else "转动图"
                        } else {
                            if (isEn) "Edit" else "修图"
                        },
                        tint = defaultTint,
                        onClick = onTransformEdit
                    )
                )
            }
            add(
                DockActionSpec(
                    icon = Icons.Default.Share,
                    label = if (isEn) "Share" else "分享",
                    tint = defaultTint,
                    isLoading = isPreparingExternal,
                    enabled = !isPreparingExternal,
                    onClick = onShare
                )
            )
            add(
                DockActionSpec(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    label = if (isEn) "Open" else "打开",
                    tint = defaultTint,
                    isLoading = isPreparingExternal,
                    enabled = !isPreparingExternal,
                    onClick = onOpenExternal
                )
            )
            add(
                DockActionSpec(
                    icon = Icons.Default.Delete,
                    label = if (isEn) "Delete" else "删除",
                    tint = errorTint,
                    onClick = onDelete
                )
            )
        }
    }

    // 图片与视频（抽帧→改标→分享→打开→删除，5~6 项）统一采用顺滑横向滑动胶囊栏，避免窄屏挤压与体验割裂
    if (actions.size <= 3) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            actions.forEach { action ->
                DockActionItem(
                    icon = action.icon,
                    label = action.label,
                    tint = action.tint,
                    isLoading = action.isLoading,
                    enabled = action.enabled,
                    onClick = action.onClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        return
    }

    val scrollState = rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val dockSurfaceColor = MaterialTheme.colorScheme.surfaceContainerLow

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState)
                    .padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                actions.forEach { action ->
                    DockActionItem(
                        icon = action.icon,
                        label = action.label,
                        tint = action.tint,
                        isLoading = action.isLoading,
                        enabled = action.enabled,
                        onClick = action.onClick,
                        tonalPill = true,
                        modifier = Modifier.width(74.dp)
                    )
                }
            }

            if (scrollState.canScrollBackward) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(34.dp)
                        .height(54.dp)
                        .background(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                listOf(dockSurfaceColor, dockSurfaceColor.copy(alpha = 0.78f), Color.Transparent)
                            )
                        )
                        .clickable {
                            scope.launch { scrollState.animateScrollTo(0) }
                        },
                    contentAlignment = Alignment.CenterStart
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .size(14.dp)
                    )
                }
            }

            if (scrollState.canScrollForward) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(34.dp)
                        .height(54.dp)
                        .background(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                listOf(Color.Transparent, dockSurfaceColor.copy(alpha = 0.78f), dockSurfaceColor)
                            )
                        )
                        .clickable {
                            scope.launch { scrollState.animateScrollTo(scrollState.maxValue) }
                        },
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(14.dp)
                    )
                }
            }
        }

        if (scrollState.maxValue > 0) {
            val fraction = (scrollState.value.toFloat() / scrollState.maxValue.toFloat()).coerceIn(0f, 1f)
            val trackWidthDp = 40.dp
            val thumbWidthDp = 20.dp
            val offsetDp = (trackWidthDp - thumbWidthDp) * fraction
            Spacer(modifier = Modifier.height(5.dp))
            Box(
                modifier = Modifier
                    .width(trackWidthDp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = offsetDp)
                        .width(thumbWidthDp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
                )
            }
        }
    }
}

@Composable
private fun DockActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    isLoading: Boolean = false,
    enabled: Boolean = true,
    tonalPill: Boolean = false,
    onClick: () -> Unit
) {
    val pillBg = if (tonalPill) {
        if (tint == MaterialTheme.colorScheme.error) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.62f)
        }
    } else {
        Color.Transparent
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(pillBg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(19.dp),
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) tint else tint.copy(alpha = 0.4f),
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) tint else tint.copy(alpha = 0.4f),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RemoteChoiceRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 统一图片 + 视频全场景 120Hz 四向物理手势舞台：
 * - 左右滑：与 HorizontalPager 同步输出纯 GPU 3D Y 轴微倾与入场景深缩放（图片与视频一致）
 * - 下滑：零协程竞争同步 1:1 跟随 + 动态圆角（0dp -> 28dp）+ 背景透明度衰减，达阈值或快滑直接退场
 * - 上滑：零延迟弹性托举，越过阈值直接唤出 AI 标签与 EXIF 详情面板
 * - 视频页自动避让底部 92dp 进度条控区，绝不误触进度拖动
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ViewerMediaGestureStage(
    page: Int,
    pagerState: androidx.compose.foundation.pager.PagerState,
    mediaKey: String,
    isCarouselStripMode: Boolean = false,
    verticalGestureEnabled: Boolean,
    excludeBottomControlZone: Boolean,
    onVerticalDismiss: () -> Unit,
    onSwipeUpDetails: () -> Unit,
    content: @Composable () -> Unit
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val settleYAnim = remember(mediaKey) { androidx.compose.animation.core.Animatable(0f) }
    var isDraggingVertical by remember(mediaKey) { mutableStateOf(false) }
    var liveDragY by remember(mediaKey) { androidx.compose.runtime.mutableFloatStateOf(0f) }

    val currentEnabled by androidx.compose.runtime.rememberUpdatedState(verticalGestureEnabled)
    val currentExcludeBottom by androidx.compose.runtime.rememberUpdatedState(excludeBottomControlZone)
    val currentOnDismiss by androidx.compose.runtime.rememberUpdatedState(onVerticalDismiss)
    val currentOnDetails by androidx.compose.runtime.rememberUpdatedState(onSwipeUpDetails)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                    .coerceIn(-1f, 1f)
                val horizScale = com.example.albumassistant.ui.components.GestureMotionPhysics.horizontalScale(
                    normalizedOffset = pageOffset,
                    maxShrink = if (isCarouselStripMode) 0.10f else 0.08f
                )
                val dy = if (isDraggingVertical) liveDragY else settleYAnim.value
                val hPx = size.height.coerceAtLeast(1f)

                var finalScale = horizScale
                var finalAlpha = if (isCarouselStripMode) {
                    (1f - kotlin.math.abs(pageOffset) * 0.24f).coerceIn(0.65f, 1f)
                } else 1f
                if (isCarouselStripMode) {
                    shape = RoundedCornerShape(16.dp)
                    clip = true
                } else if (dy > 0f) {
                    finalScale *= com.example.albumassistant.ui.components.GestureMotionPhysics.pullDownScale(
                        deltaY = dy,
                        viewportHeight = hPx,
                        minScale = 0.86f
                    )
                    finalAlpha = com.example.albumassistant.ui.components.GestureMotionPhysics.pullDownBackdropAlpha(
                        deltaY = dy,
                        viewportHeight = hPx
                    )
                    val cornerDp = com.example.albumassistant.ui.components.GestureMotionPhysics.pullDownCornerRadiusDp(
                        deltaY = dy,
                        viewportHeight = hPx,
                        maxRadiusDp = 28f
                    )
                    if (cornerDp > 0.5f) {
                        shape = RoundedCornerShape(cornerDp.dp)
                        clip = true
                    }
                } else if (dy < 0f) {
                    val upProgress = (kotlin.math.abs(dy) / (hPx * 0.25f)).coerceIn(0f, 1f)
                    finalScale *= (1f - upProgress * 0.03f)
                }

                translationY = if (isCarouselStripMode) 0f else dy
                scaleX = finalScale
                scaleY = finalScale
                alpha = finalAlpha
                rotationY = if (isCarouselStripMode) {
                    0f
                } else {
                    com.example.albumassistant.ui.components.GestureMotionPhysics.horizontalRotationY(
                        normalizedOffset = pageOffset,
                        maxDeg = 8.5f
                    )
                }
                cameraDistance = 14f * this.density
            }
            .pointerInput(mediaKey) {
                val slopPx = 6.dp.toPx()
                val bottomExcludePx = 92.dp.toPx()
                val upDetailsTriggerPx = 44.dp.toPx()
                val dismissVelPx = 360.dp.toPx()
                val upDetailsVelPx = 320.dp.toPx()
                val dismissContinuePx = 180.dp.toPx()
                val logCPx = com.example.albumassistant.ui.components.GestureMotionPhysics.LOG_RESISTANCE_C_DP.dp.toPx()
                val logDPx = com.example.albumassistant.ui.components.GestureMotionPhysics.LOG_RESISTANCE_D_DP.dp.toPx()

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!currentEnabled) return@awaitEachGesture
                    if (currentExcludeBottom && size.height > 0 && down.position.y > size.height - bottomExcludePx) {
                        return@awaitEachGesture
                    }

                    val velocityTracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    velocityTracker.addPosition(down.uptimeMillis, down.position)
                    var totalDx = 0f
                    var totalDy = 0f
                    var verticalLocked = false
                    var hapticFired = false
                    var lastMappedY = 0f

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1 || !currentEnabled) {
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (change.isConsumed && !verticalLocked) break

                            val pan = change.positionChange()
                            if (pan != androidx.compose.ui.geometry.Offset.Zero) {
                                totalDx += pan.x
                                totalDy += pan.y
                                velocityTracker.addPosition(change.uptimeMillis, change.position)

                                if (!verticalLocked) {
                                    val ax = kotlin.math.abs(totalDx)
                                    val ay = kotlin.math.abs(totalDy)
                                    if (ax > slopPx || ay > slopPx) {
                                        if (ay > ax * 1.15f) {
                                            verticalLocked = true
                                            liveDragY = 0f
                                            isDraggingVertical = true
                                        } else if (ax > ay * 1.15f) {
                                            // 水平滑动立即放行给 HorizontalPager，零干涉
                                            break
                                        }
                                    }
                                }

                                if (verticalLocked) {
                                    change.consume()
                                    val mappedY = if (totalDy >= 0f) {
                                        totalDy
                                    } else {
                                        val rawUp = -totalDy
                                        val damped = if (rawUp <= upDetailsTriggerPx) {
                                            rawUp
                                        } else {
                                            upDetailsTriggerPx + com.example.albumassistant.ui.components.GestureMotionPhysics.applyLogResistance(
                                                deltaPx = rawUp - upDetailsTriggerPx,
                                                cPx = logCPx * 0.72f,
                                                dPx = logDPx
                                            )
                                        }
                                        -damped
                                    }
                                    lastMappedY = mappedY
                                    liveDragY = mappedY

                                    val hPx = size.height.toFloat().coerceAtLeast(1f)
                                    val armed = (totalDy > 0f && totalDy >= hPx * 0.14f) ||
                                        (totalDy < 0f && -totalDy >= upDetailsTriggerPx)
                                    if (armed && !hapticFired) {
                                        hapticFired = true
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                    } else if (!armed) {
                                        hapticFired = false
                                    }
                                }
                            }
                        }
                    } finally {
                        if (verticalLocked) {
                            val vel = velocityTracker.calculateVelocity()
                            val hPx = size.height.toFloat().coerceAtLeast(1f)
                            val shouldDismiss = totalDy > 0f && (totalDy >= hPx * 0.14f || vel.y >= dismissVelPx)
                            val shouldOpenDetails = totalDy < 0f && (-totalDy >= upDetailsTriggerPx || vel.y <= -upDetailsVelPx)
                            val snapY = lastMappedY
                            isDraggingVertical = false

                            if (shouldDismiss) {
                                // 保持当前位置顺势向下滑出，彻底杜绝退出瞬间弹回屏幕中央 1 帧闪烁
                                scope.launch {
                                    settleYAnim.snapTo(snapY)
                                    settleYAnim.animateTo(
                                        targetValue = snapY + dismissContinuePx,
                                        animationSpec = androidx.compose.animation.core.spring(
                                            dampingRatio = 0.92f,
                                            stiffness = 520f
                                        ),
                                        initialVelocity = vel.y.coerceAtLeast(0f)
                                    )
                                }
                                currentOnDismiss()
                            } else if (shouldOpenDetails) {
                                currentOnDetails()
                                scope.launch {
                                    settleYAnim.snapTo(snapY)
                                    settleYAnim.animateTo(
                                        targetValue = 0f,
                                        animationSpec = androidx.compose.animation.core.spring(
                                            dampingRatio = 0.88f,
                                            stiffness = 540f
                                        ),
                                        initialVelocity = vel.y * 0.25f
                                    )
                                }
                            } else {
                                scope.launch {
                                    settleYAnim.snapTo(snapY)
                                    settleYAnim.animateTo(
                                        targetValue = 0f,
                                        animationSpec = androidx.compose.animation.core.spring(
                                            dampingRatio = 0.88f,
                                            stiffness = 540f
                                        ),
                                        initialVelocity = vel.y
                                    )
                                }
                            }
                        } else {
                            isDraggingVertical = false
                        }
                    }
                }
            }
    ) {
        content()
    }
}

/**
 * 高清顺滑双指焦点缩放图片页（最高 16x 放大 + 焦点跟手缩放 + 弹簧双击三段缩放 1x→2.8x→6.5x→1x + 边缘自动让渡 HorizontalPager + 长图/超清图智能高分辨率解码）
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ZoomableImagePage(
    path: String,
    thumbUrl: String? = null,
    rawUrl: String? = null,
    signedDownloadUrl: String? = null,
    alistSign: String? = null,
    minScale: Float = 0.5f,
    maxScale: Float = 16f,
    scale: Float = 1f,
    offsetX: Float = 0f,
    offsetY: Float = 0f,
    rotation: Float = 0f,
    onScaleChange: ((Float) -> Unit)? = null,
    onOffsetChange: ((Float, Float) -> Unit)? = null,
    onZoomChange: (Boolean) -> Unit,
    isStripMode: Boolean = false,
    onEnterStripMode: (() -> Unit)? = null,
    onExitStripMode: (() -> Unit)? = null,

    onTap: () -> Unit,
    onRequestRefreshAlist: (() -> Unit)? = null,
    onTileStatusChange: ((ViewerTileStatus?) -> Unit)? = null,
    tileStreamDensity: String = "auto",
    
    alistUrl: String = "",
    alistToken: String = ""
) {
    val scaleAnim = remember(path) { androidx.compose.animation.core.Animatable(scale) }
    val offsetXAnim = remember(path) { androidx.compose.animation.core.Animatable(offsetX) }
    val offsetYAnim = remember(path) { androidx.compose.animation.core.Animatable(offsetY) }
    val gestureScope = androidx.compose.runtime.rememberCoroutineScope()
    val currentOnTap by androidx.compose.runtime.rememberUpdatedState(onTap)
    val currentOnZoomChange by androidx.compose.runtime.rememberUpdatedState(onZoomChange)
    val currentIsStripMode by androidx.compose.runtime.rememberUpdatedState(isStripMode)
    val currentOnEnterStripMode by androidx.compose.runtime.rememberUpdatedState(onEnterStripMode)
    val currentOnExitStripMode by androidx.compose.runtime.rememberUpdatedState(onExitStripMode)
    var isFingerDown by remember(path) { mutableStateOf(false) }
    var predictedZoomTarget by remember(path) { mutableStateOf<ViewerZoomTarget?>(null) }

    val syncedLocalPath = remember(path) {
        if (path.startsWith("alist://")) {
            com.example.albumassistant.data.service.AlistAutoSyncService.resolveSyncedLocalPath(path)
        } else null
    }
    val effectivePath = syncedLocalPath ?: path
    val isAlist = effectivePath.startsWith("alist://")
    val isLocalJxl = remember(effectivePath, isAlist) { !isAlist && effectivePath.endsWith(".jxl", ignoreCase = true) }
    val isLocalAvif = remember(effectivePath, isAlist) { !isAlist && effectivePath.endsWith(".avif", ignoreCase = true) }
    val isLocalTiledFormat = isLocalJxl || isLocalAvif

    // 极速探测本地图片原图分辨率与分块能力（LRU 缓存，< 0.2ms，覆盖 JXL / AVIF HEIF Grid / HEIC / JPG / PNG / WebP）
    var mediaResInfo by remember(effectivePath, isAlist) {
        mutableStateOf<com.example.albumassistant.data.service.MediaResolutionInfo?>(null)
    }
    var mediaResProbed by remember(effectivePath, isAlist) {
        mutableStateOf(isAlist)
    }
    androidx.compose.runtime.LaunchedEffect(effectivePath, isAlist) {
        if (!isAlist && effectivePath.isNotBlank()) {
            mediaResProbed = false
            try {
                mediaResInfo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.example.albumassistant.data.service.MediaDimensionProber.probe(effectivePath, isVideo = false)
                }
            } finally {
                mediaResProbed = true
            }
        } else {
            mediaResInfo = null
            mediaResProbed = true
        }
    }

    // 记录本页主动上报给父层的缩放/偏移，避免父层状态回流打断双击/双指/滑行动画导致瞬间跳帧
    var lastReportedScale by remember(path) { mutableStateOf(scale) }
    var lastReportedOffsetX by remember(path) { mutableStateOf(offsetX) }
    var lastReportedOffsetY by remember(path) { mutableStateOf(offsetY) }

    fun reportScale(v: Float) {
        lastReportedScale = v
        onScaleChange?.invoke(v)
    }

    fun reportOffset(x: Float, y: Float) {
        lastReportedOffsetX = x
        lastReportedOffsetY = y
        onOffsetChange?.invoke(x, y)
    }

    // 仅响应外部工具栏按钮（+/- / 1:1）对缩放/偏移的真实变化，绝不与内部手势动画互相打架
    androidx.compose.runtime.LaunchedEffect(scale, offsetX, offsetY) {
        val isExternalScale = kotlin.math.abs(scale - lastReportedScale) > 0.01f
        val isExternalOffset = kotlin.math.abs(offsetX - lastReportedOffsetX) > 1f ||
            kotlin.math.abs(offsetY - lastReportedOffsetY) > 1f
        if (isExternalScale) {
            lastReportedScale = scale
            if (kotlin.math.abs(scaleAnim.value - scale) > 0.01f) {
                scaleAnim.animateTo(
                    scale.coerceIn(minScale, maxScale),
                    androidx.compose.animation.core.spring(
                        dampingRatio = 0.86f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                    )
                )
            }
        }
        if (isExternalOffset) {
            lastReportedOffsetX = offsetX
            lastReportedOffsetY = offsetY
            if (kotlin.math.abs(offsetXAnim.value - offsetX) > 1f) {
                offsetXAnim.snapTo(offsetX)
            }
            if (kotlin.math.abs(offsetYAnim.value - offsetY) > 1f) {
                offsetYAnim.snapTo(offsetY)
            }
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        val maxWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val maxHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        var intrinsicW by remember(path) { mutableStateOf(0f) }
        var intrinsicH by remember(path) { mutableStateOf(0f) }

        fun computeBounds(targetScale: Float): Pair<Float, Float> {
            if (targetScale <= 1f) return 0f to 0f
            val fitW: Float
            val fitH: Float
            if (intrinsicW > 0f && intrinsicH > 0f) {
                val imgAspect = intrinsicW / intrinsicH
                val boxAspect = maxWidthPx / maxHeightPx
                if (imgAspect > boxAspect) {
                    fitW = maxWidthPx
                    fitH = maxWidthPx / imgAspect
                } else {
                    fitH = maxHeightPx
                    fitW = maxHeightPx * imgAspect
                }
            } else {
                fitW = maxWidthPx
                fitH = maxHeightPx
            }
            val bx = ((fitW * targetScale - maxWidthPx) / 2f).coerceAtLeast(0f)
            val by = ((fitH * targetScale - maxHeightPx) / 2f).coerceAtLeast(0f)
            return bx to by
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(path, maxWidthPx, maxHeightPx, maxScale) {
                    detectTapGestures(
                        onTap = { currentOnTap() },
                        onDoubleTap = { tapOffset ->
                            if (currentIsStripMode) {
                                currentOnExitStripMode?.invoke()
                                return@detectTapGestures
                            }
                            val cur = scaleAnim.value
                            val info = mediaResInfo
                            val isUltraHighMp = (info?.megapixels ?: 0.0) >= 80.0
                            // 根据画幅与屏幕纵横比动态计算首双击倍率：确保横屏/竖屏 2 亿像素图首次双击即可直接落入 1:1 ROI 分块预算！
                            val firstZoom = if (isUltraHighMp && info != null && info.width > 0 && info.height > 0) {
                                val fitScale = kotlin.math.min(maxWidthPx / info.width.toFloat(), maxHeightPx / info.height.toFloat())
                                val minRoiScale = if (fitScale > 0f) {
                                    kotlin.math.sqrt((maxWidthPx * maxHeightPx) / (15_500_000f * fitScale * fitScale))
                                } else 4.2f
                                kotlin.math.max(4.2f, minRoiScale).coerceIn(4.2f, 6.4f)
                            } else if (isUltraHighMp) {
                                4.6f
                            } else {
                                2.8f
                            }
                            val secondZoom = if (isUltraHighMp) {
                                kotlin.math.max(8.5f, firstZoom * 1.8f).coerceAtMost(maxScale)
                            } else {
                                6.5f
                            }
                            val targetScale = when {
                                cur < 1.35f -> firstZoom.coerceAtMost(maxScale)
                                cur < (firstZoom + 1.5f) -> secondZoom.coerceAtMost(maxScale)
                                else -> 1f
                            }
                            val (bx, by) = computeBounds(targetScale)
                            val targetX: Float
                            val targetY: Float
                            if (targetScale <= 1.01f) {
                                targetX = 0f
                                targetY = 0f
                            } else {
                                val dxFromCenter = tapOffset.x - maxWidthPx / 2f
                                val dyFromCenter = tapOffset.y - maxHeightPx / 2f
                                val ratio = targetScale / cur.coerceAtLeast(0.01f)
                                targetX = (offsetXAnim.value + (dxFromCenter - offsetXAnim.value) * (1f - ratio)).coerceIn(-bx, bx)
                                targetY = (offsetYAnim.value + (dyFromCenter - offsetYAnim.value) * (1f - ratio)).coerceIn(-by, by)
                            }
                            // 零延迟预判：双击 t=0 瞬间提前发射目标视口分块解码，与 220ms 缩放动画并发执行，落定即 1:1 清晰！
                            predictedZoomTarget = if (targetScale > 1.55f) {
                                ViewerZoomTarget(targetScale, targetX, targetY)
                            } else {
                                null
                            }
                            val animSpec = androidx.compose.animation.core.spring<Float>(
                                dampingRatio = 0.88f,
                                stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                            )
                            reportScale(targetScale)
                            reportOffset(targetX, targetY)
                            currentOnZoomChange(targetScale > 1.01f)
                            gestureScope.launch {
                                launch { scaleAnim.animateTo(targetScale, animSpec) }
                                launch { offsetXAnim.animateTo(targetX, animSpec) }
                                launch { offsetYAnim.animateTo(targetY, animSpec) }
                            }
                        }
                    )
                }
                .pointerInput(path, maxWidthPx, maxHeightPx, maxScale) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        isFingerDown = true
                        predictedZoomTarget = null
                        val velocityTracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                        var wasMultiTouch = false
                        var didPan = false

                        try {
                        do {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.count { it.pressed }
                            if (activePointers >= 2) {
                                wasMultiTouch = true
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                if (zoomChange != 1f || panChange != androidx.compose.ui.geometry.Offset.Zero) {
                                    val oldScale = scaleAnim.value
                                    val effMin = if (currentIsStripMode) 0.85f else minScale
                                    val effMax = if (currentIsStripMode) 1.55f else maxScale
                                    val newScale = (oldScale * zoomChange).coerceIn(effMin, effMax)
                                    val ratio = newScale / oldScale.coerceAtLeast(0.01f)
                                    val cx = centroid.x - maxWidthPx / 2f
                                    val cy = centroid.y - maxHeightPx / 2f
                                    val (bx, by) = computeBounds(newScale)
                                    val newX = if (!currentIsStripMode && newScale > 1f) {
                                        (offsetXAnim.value + panChange.x + (cx - offsetXAnim.value) * (1f - ratio)).coerceIn(-bx, bx)
                                    } else 0f
                                    val newY = if (!currentIsStripMode && newScale > 1f) {
                                        (offsetYAnim.value + panChange.y + (cy - offsetYAnim.value) * (1f - ratio)).coerceIn(-by, by)
                                    } else 0f

                                    gestureScope.launch {
                                        scaleAnim.snapTo(newScale)
                                        offsetXAnim.snapTo(newX)
                                        offsetYAnim.snapTo(newY)
                                    }
                                    reportScale(newScale)
                                    reportOffset(newX, newY)
                                    currentOnZoomChange(!currentIsStripMode && newScale > 1.01f)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } else if (activePointers == 1 && !currentIsStripMode && scaleAnim.value > 1.02f) {
                                val change = event.changes.firstOrNull() ?: continue
                                val pan = change.positionChange()
                                if (pan != androidx.compose.ui.geometry.Offset.Zero) {
                                    val (bx, by) = computeBounds(scaleAnim.value)
                                    val curX = offsetXAnim.value
                                    val curY = offsetYAnim.value
                                    val atLeftEdge = bx <= 1f || (curX >= bx - 2f && pan.x > 0f)
                                    val atRightEdge = bx <= 1f || (curX <= -bx + 2f && pan.x < 0f)
                                    val mostlyHorizontal = kotlin.math.abs(pan.x) > kotlin.math.abs(pan.y) * 1.4f
                                    // 拖到图片左右边缘且继续横滑时，自动放行给 HorizontalPager 丝滑切下一张
                                    if (!wasMultiTouch && mostlyHorizontal && (atLeftEdge || atRightEdge)) {
                                        currentOnZoomChange(false)
                                    } else {
                                        didPan = true
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        val nextX = (curX + pan.x).coerceIn(-bx, bx)
                                        val nextY = (curY + pan.y).coerceIn(-by, by)
                                        gestureScope.launch {
                                            offsetXAnim.snapTo(nextX)
                                            offsetYAnim.snapTo(nextY)
                                        }
                                        reportOffset(nextX, nextY)
                                        currentOnZoomChange(true)
                                        change.consume()
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        } finally {
                            isFingerDown = false
                        }

                        // 松手：三图速览模式双指张开 > 1.12x 平滑展开回单图；单图双指捏小 < 0.80x 锁入三图速览；其余轻度缩小弹性回 1x
                        if (currentIsStripMode) {
                            val shouldExitStrip = scaleAnim.value > 1.12f
                            reportScale(1f)
                            reportOffset(0f, 0f)
                            currentOnZoomChange(false)
                            gestureScope.launch {
                                val rebound = androidx.compose.animation.core.spring<Float>(
                                    dampingRatio = 0.86f,
                                    stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                                )
                                launch { scaleAnim.animateTo(1f, rebound) }
                                launch { offsetXAnim.animateTo(0f, rebound) }
                                launch { offsetYAnim.animateTo(0f, rebound) }
                            }
                            if (shouldExitStrip) {
                                currentOnExitStripMode?.invoke()
                            }
                        } else if (scaleAnim.value < 0.80f && currentOnEnterStripMode != null) {
                            reportScale(1f)
                            reportOffset(0f, 0f)
                            currentOnZoomChange(false)
                            gestureScope.launch {
                                val settle = androidx.compose.animation.core.spring<Float>(
                                    dampingRatio = 0.88f,
                                    stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                                )
                                launch { scaleAnim.animateTo(1f, settle) }
                                launch { offsetXAnim.animateTo(0f, settle) }
                                launch { offsetYAnim.animateTo(0f, settle) }
                            }
                            currentOnEnterStripMode?.invoke()
                        } else if (scaleAnim.value < 1f) {
                            val rebound = androidx.compose.animation.core.spring<Float>(
                                dampingRatio = 0.85f,
                                stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                            )
                            reportScale(1f)
                            reportOffset(0f, 0f)
                            currentOnZoomChange(false)
                            gestureScope.launch {
                                launch { scaleAnim.animateTo(1f, rebound) }
                                launch { offsetXAnim.animateTo(0f, rebound) }
                                launch { offsetYAnim.animateTo(0f, rebound) }
                            }
                        } else if (didPan && scaleAnim.value > 1.02f) {
                            val vel = velocityTracker.calculateVelocity()
                            val (bx, by) = computeBounds(scaleAnim.value)
                            val decay = androidx.compose.animation.core.exponentialDecay<Float>(frictionMultiplier = 2.2f)
                            gestureScope.launch {
                                offsetXAnim.updateBounds(-bx, bx)
                                offsetYAnim.updateBounds(-by, by)
                                launch {
                                    offsetXAnim.animateDecay(vel.x, decay)
                                    offsetXAnim.updateBounds(null, null)
                                    reportOffset(offsetXAnim.value, offsetYAnim.value)
                                }
                                launch {
                                    offsetYAnim.animateDecay(vel.y, decay)
                                    offsetYAnim.updateBounds(null, null)
                                    reportOffset(offsetXAnim.value, offsetYAnim.value)
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
        // 全格式统一秒开基底 + 1:1 视口分块超清策略：
        // - 本地超清 JXL / AVIF（>2048px）基底限定 2048px 秒开；
        // - 其他本地超高像素格式（>=24MP JPG / HEIC / PNG / WebP）同样秒开 2560px 基底，避免首帧解 18MP 巨图卡顿，
        //   双指缩放或双击时全部由统一零抖动 ROI 分块层按需解码当前视口 1:1 超清像素！
        val targetDecodeSize = remember(path, isAlist, isLocalTiledFormat, mediaResInfo, isStripMode) {
            if (isStripMode) {
                // 三图速览卡片宽度约 210dp，采用 720px 轻量快速解码（提速 15~20 倍），保证高速连续甩滑不掉帧！
                coil.size.Size(720, 720)
            } else if (isAlist) {
                coil.size.Size(4096, 4096)
            } else if (isLocalTiledFormat) {
                val info = mediaResInfo
                if (info != null && info.width <= 2048 && info.height <= 2048) {
                    coil.size.Size(info.width, info.height)
                } else {
                    coil.size.Size(2048, 2048)
                }
            } else {
                val info = mediaResInfo
                if (info != null && info.width > 0 && info.height > 0) {
                    val pixels = info.width.toDouble() * info.height.toDouble()
                    if (pixels >= 24_000_000.0) {
                        coil.size.Size(2560, 2560)
                    } else {
                        val maxPixels = 16_000_000.0
                        val scaleDown = if (pixels > maxPixels) kotlin.math.sqrt(maxPixels / pixels) else 1.0
                        val tw = (info.width * scaleDown).toInt().coerceIn(512, 6144)
                        val th = (info.height * scaleDown).toInt().coerceIn(512, 6144)
                        coil.size.Size(tw, th)
                    }
                } else {
                    coil.size.Size(3072, 3072)
                }
            }
        }

        // 构建有序原图候选链：已同步到本机的 alist:// 直接走本地副本零流量秒开，其余走 raw_url / 带签名 /d/ 直链
        val candidateFullUrls = remember(effectivePath, isAlist, path, alistUrl, rawUrl, signedDownloadUrl, alistSign) {
            if (!isAlist) {
                listOf(effectivePath)
            } else {
                val directDownload = if (alistUrl.isNotBlank()) {
                    com.example.albumassistant.data.service.AlistService.buildDownloadUrl(alistUrl, path, alistSign)
                } else null
                val unsignedDownload = if (alistUrl.isNotBlank()) {
                    com.example.albumassistant.data.service.AlistService.buildDownloadUrl(alistUrl, path, null)
                } else null
                listOfNotNull(
                    rawUrl?.takeIf { it.isNotBlank() },
                    signedDownloadUrl?.takeIf { it.isNotBlank() },
                    directDownload?.takeIf { it.isNotBlank() },
                    unsignedDownload?.takeIf { it.isNotBlank() }
                ).distinct()
            }
        }

        var candidateIndex by remember(path, candidateFullUrls) { mutableIntStateOf(0) }
        var didRequestRefresh by remember(path) { mutableStateOf(false) }

        val activeFullUrl = candidateFullUrls.getOrNull(candidateIndex)
        val hasDistinctThumb = remember(syncedLocalPath, thumbUrl, activeFullUrl, candidateFullUrls) {
            syncedLocalPath == null && !thumbUrl.isNullOrBlank() && thumbUrl != activeFullUrl && thumbUrl !in candidateFullUrls
        }

        // 阶段 3：真分块中心优先流式解码 + 64MB 共享基底缓存 + 统一 120Hz 流畅液态水波
        val resolvedDensity = com.example.albumassistant.data.service.TileStreamDensity.AUTO
        val waveSpanMs = 175f
        val waveFadeMs = 155f
        var realBaseTilingEnabled by remember(path) { mutableStateOf<Boolean?>(if (isAlist) false else null) }
        var realBaseSlots by remember(path) { mutableStateOf<List<com.example.albumassistant.data.service.ProgressiveTileSlot>>(emptyList()) }
        val decodedBaseTiles = remember(path) { androidx.compose.runtime.mutableStateListOf<com.example.albumassistant.data.service.ProgressiveTileChunk>() }
        var cachedBaseBitmap by remember(path) { mutableStateOf<android.graphics.Bitmap?>(null) }
        var realBaseComplete by remember(path) { mutableStateOf(false) }
        var waveStartNanos by remember(path) { androidx.compose.runtime.mutableLongStateOf(0L) }
        var waveElapsedMs by remember(path) { androidx.compose.runtime.mutableFloatStateOf(0f) }
        var firstTileArrivedRelMs by remember(path) { androidx.compose.runtime.mutableFloatStateOf(-1f) }
        val chunkArrivedRelMs = remember(path) { mutableMapOf<Int, Float>() }

        // 120Hz 浮点帧时钟：平滑驱动全局径向水波，落定后自动合成单张紧凑基底写入 ViewerBaseBitmapCache 供二次秒开
        androidx.compose.runtime.LaunchedEffect(path, realBaseTilingEnabled, realBaseComplete, decodedBaseTiles.size, cachedBaseBitmap) {
            if (realBaseTilingEnabled != true || cachedBaseBitmap != null || decodedBaseTiles.isEmpty()) return@LaunchedEffect
            val startNanos = waveStartNanos
            if (startNanos <= 0L) return@LaunchedEffect
            val newestRel = chunkArrivedRelMs.values.maxOrNull() ?: 0f
            val firstRel = if (firstTileArrivedRelMs >= 0f) firstTileArrivedRelMs else 0f
            val settleTargetMs = maxOf(newestRel, firstRel + waveSpanMs) + waveFadeMs + 24f
            while (true) {
                val elapsed = androidx.compose.runtime.withFrameNanos { frameNanos ->
                    ((frameNanos - startNanos) / 1_000_000.0).toFloat().coerceAtLeast(0f)
                }
                waveElapsedMs = elapsed
                if (realBaseComplete && elapsed >= settleTargetMs) {
                    val infoSnapshot = mediaResInfo
                    val chunksSnapshot = decodedBaseTiles.toList()
                    val maxSideSnapshot = maxOf(maxWidthPx, maxHeightPx).toInt().coerceIn(1440, 2240)
                    if (infoSnapshot != null && chunksSnapshot.isNotEmpty()) {
                        val merged = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            com.example.albumassistant.data.service.MediaRegionDecoder.compositeBaseTilesToBitmap(
                                info = infoSnapshot,
                                chunks = chunksSnapshot,
                                targetMaxSide = maxSideSnapshot
                            )
                        }
                        if (merged != null) {
                            // Stage 1 GPU 纹理预热：切入主线程绘制前预上传 GPU，零上传卡顿
                            runCatching { merged.prepareToDraw() }
                            com.example.albumassistant.data.service.ViewerBaseBitmapCache.put(effectivePath, maxSideSnapshot, merged)
                            cachedBaseBitmap = merged
                            decodedBaseTiles.clear()
                        }
                    }
                    break
                }
                if (!realBaseComplete && elapsed - newestRel > 8000f) break
            }
        }

        androidx.compose.runtime.LaunchedEffect(effectivePath, isAlist, mediaResProbed, mediaResInfo, resolvedDensity, isStripMode) {
            if (isAlist || isStripMode) {
                realBaseTilingEnabled = false
                return@LaunchedEffect
            }
            if (!mediaResProbed) return@LaunchedEffect
            val info = mediaResInfo
            if (info == null) {
                realBaseTilingEnabled = false
                return@LaunchedEffect
            }
            val canTile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val kind = com.example.albumassistant.data.service.SupportedImageFormats.detectMediaKindFast(effectivePath)
                !kind.isAnimated && com.example.albumassistant.data.service.MediaRegionDecoder.supportsProgressiveBaseTiling(effectivePath, info)
            }
            if (!canTile) {
                realBaseTilingEnabled = false
                return@LaunchedEffect
            }

            // 命中 64MB 真分块共享内存缓存：二次点开 2 亿像素 AVIF / JPG 直接 <1ms 秒出并预热 GPU 纹理
            val targetMaxSide = maxOf(maxWidthPx, maxHeightPx).toInt().coerceIn(1440, 2240)
            val hitCached = com.example.albumassistant.data.service.ViewerBaseBitmapCache.get(effectivePath, targetMaxSide)
            if (hitCached != null) {
                runCatching { hitCached.prepareToDraw() }
                cachedBaseBitmap = hitCached
                decodedBaseTiles.clear()
                chunkArrivedRelMs.clear()
                realBaseSlots = emptyList()
                realBaseComplete = true
                realBaseTilingEnabled = true
                intrinsicW = info.width.toFloat()
                intrinsicH = info.height.toFloat()
                onTileStatusChange?.invoke(null)
                return@LaunchedEffect
            }

            val slots = com.example.albumassistant.data.service.MediaRegionDecoder.planProgressiveBaseTiles(info, resolvedDensity)
            if (slots.size <= 1) {
                realBaseTilingEnabled = false
                return@LaunchedEffect
            }
            cachedBaseBitmap = null
            decodedBaseTiles.clear()
            chunkArrivedRelMs.clear()
            firstTileArrivedRelMs = -1f
            waveStartNanos = System.nanoTime()
            waveElapsedMs = 0f
            realBaseSlots = slots
            realBaseComplete = false
            realBaseTilingEnabled = true
            intrinsicW = info.width.toFloat()
            intrinsicH = info.height.toFloat()

            val tStart = android.os.SystemClock.elapsedRealtime()
            var lastTag = info.format.uppercase()
            var lastTagEn = info.format.uppercase()
            try {
                com.example.albumassistant.data.service.MediaRegionDecoder
                    .streamProgressiveBaseTiles(effectivePath, info, targetCanvasMaxSide = targetMaxSide, density = resolvedDensity)
                    .collect { chunk ->
                        runCatching { chunk.bitmap.prepareToDraw() }
                        val relMs = ((System.nanoTime() - waveStartNanos) / 1_000_000.0).toFloat().coerceAtLeast(0f)
                        if (firstTileArrivedRelMs < 0f) firstTileArrivedRelMs = relMs
                        chunkArrivedRelMs[chunk.orderIndex] = relMs
                        decodedBaseTiles.add(chunk)
                        lastTag = chunk.engineTag
                        lastTagEn = chunk.engineTagEn
                        val elapsed = android.os.SystemClock.elapsedRealtime() - tStart
                        val done = decodedBaseTiles.size
                        onTileStatusChange?.invoke(
                            ViewerTileStatus(
                                isDecoding = done < chunk.totalSlots,
                                engineTag = "$lastTag $done/${chunk.totalSlots}",
                                engineTagEn = "$lastTagEn $done/${chunk.totalSlots}",
                                decodeMs = elapsed
                            )
                        )
                    }
            } finally {
                if (decodedBaseTiles.isEmpty() && cachedBaseBitmap == null) {
                    realBaseTilingEnabled = false
                } else {
                    realBaseComplete = true
                    val totalMs = android.os.SystemClock.elapsedRealtime() - tStart
                    android.util.Log.i(
                        "JxlPerf",
                        "[STREAM-BASE:$lastTagEn] ${info.width}x${info.height} tiles=${decodedBaseTiles.size}/${slots.size} ms=$totalMs"
                    )
                }
            }
        }

        val fullRequest = remember(activeFullUrl, alistUrl, alistToken, isAlist, targetDecodeSize, realBaseTilingEnabled, isStripMode) {
            if (activeFullUrl.isNullOrBlank() || realBaseTilingEnabled != false) null
            else coil.request.ImageRequest.Builder(context)
                .data(activeFullUrl)
                // 三图速览采用独立轻量预览键，展开回 1x 后自动无缝升级至 viewer_hd 超清键
                .memoryCacheKey(if (isStripMode) "viewer_strip:$activeFullUrl" else "viewer_hd:$activeFullUrl")
                .size(targetDecodeSize)
                .precision(coil.size.Precision.INEXACT)
                .apply {
                    if (isAlist && alistToken.isNotEmpty() &&
                        com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, activeFullUrl)
                    ) {
                        addHeader("Authorization", alistToken)
                    }
                    if (com.example.albumassistant.data.service.AlistService.isBaiduHost(activeFullUrl)) {
                        addHeader("User-Agent", "pan.baidu.com")
                    }
                }
                .crossfade(false)
                .build()
        }

        val fullPainter = rememberAsyncImagePainter(model = fullRequest)
        val fullState = fullPainter.state
        val fullLoaded = fullState is AsyncImagePainter.State.Success
        var retainedFullPainter by remember(path) { mutableStateOf<androidx.compose.ui.graphics.painter.Painter?>(null) }
        var retainedThumbPainter by remember(path) { mutableStateOf<androidx.compose.ui.graphics.painter.Painter?>(null) }

        androidx.compose.runtime.LaunchedEffect(fullState) {
            if (fullState is AsyncImagePainter.State.Success) {
                retainedFullPainter = fullState.painter
                val sz = fullState.painter.intrinsicSize
                if (sz.width > 0f && sz.height > 0f) {
                    intrinsicW = sz.width
                    intrinsicH = sz.height
                }
            }
        }

        // 当某一原图候选链接失败（如 PikPak WebDAV 无签名 /d/ 失败或旧 raw_url 过期）时，自动切到下一个候选或刷新 /api/fs/get
        androidx.compose.runtime.LaunchedEffect(fullState, candidateIndex, candidateFullUrls) {
            if (fullState is AsyncImagePainter.State.Error) {
                if (candidateIndex < candidateFullUrls.lastIndex) {
                    candidateIndex += 1
                } else if (isAlist && !didRequestRefresh) {
                    didRequestRefresh = true
                    onRequestRefreshAlist?.invoke()
                }
            }
        }

        // 仅当存在与原图不同的独立缩略图 URL 且原图尚未成功加载时才构造缩略图请求（并锁定首帧防止 AList URL 刷新闪白）
        val thumbRequest = remember(thumbUrl, hasDistinctThumb, alistUrl, alistToken, isAlist) {
            if (!hasDistinctThumb) null
            else coil.request.ImageRequest.Builder(context)
                .data(thumbUrl)
                .memoryCacheKey("viewer_thumb:$thumbUrl")
                .apply {
                    if (isAlist && alistToken.isNotEmpty() && thumbUrl != null &&
                        com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, thumbUrl)
                    ) {
                        addHeader("Authorization", alistToken)
                    }
                    if (thumbUrl != null && com.example.albumassistant.data.service.AlistService.isBaiduHost(thumbUrl)) {
                        addHeader("User-Agent", "pan.baidu.com")
                    }
                    size(768)
                }
                .crossfade(false)
                .build()
        }
        val thumbPainter = rememberAsyncImagePainter(
            model = if (retainedFullPainter == null) thumbRequest else null
        )
        val thumbState = thumbPainter.state
        androidx.compose.runtime.LaunchedEffect(thumbState) {
            if (thumbState is AsyncImagePainter.State.Success) {
                retainedThumbPainter = thumbState.painter
            }
        }

        // 阶段 3.5：零抖动双缓冲 + 中心优先逐块流式 1:1 ROI 超清叠加层
        // - 与底层画布共享同一 GPU graphicsLayer 变换矩阵，缩放/拖动全程 0.00px 抖动；
        // - 放大视口自动拆分为中心优先子块（2×2 / 2×3），中心核心块 ~150ms 率先 1:1 清晰呈现，外围块紧随流式补齐！
        var activeRoiCoverage by remember(path) { mutableStateOf<com.example.albumassistant.ui.components.JxlTileCropRegion?>(null) }
        val activeRoiSubTiles = remember(path) { androidx.compose.runtime.mutableStateListOf<ViewerTiledRoiOverlay>() }
        var previousRoiSubTiles by remember(path) { mutableStateOf<List<ViewerTiledRoiOverlay>>(emptyList()) }

        val isAnimating by remember {
            androidx.compose.runtime.derivedStateOf {
                scaleAnim.isRunning || offsetXAnim.isRunning || offsetYAnim.isRunning
            }
        }
        val isMotionSettled = !isFingerDown && !isAnimating
        val canDecodeNow = predictedZoomTarget != null || isMotionSettled

        val effectiveTargetScale = predictedZoomTarget?.scale ?: scaleAnim.value
        val effectiveTargetOffsetX = predictedZoomTarget?.offsetX ?: offsetXAnim.value
        val effectiveTargetOffsetY = predictedZoomTarget?.offsetY ?: offsetYAnim.value

        // 仅在彻底退回低倍率（<1.35x 且动画结束）或旋转时才清理分块；拖拽/滑行中持续保留当前超清分块
        androidx.compose.runtime.LaunchedEffect(path, isAlist, rotation, effectiveTargetScale, isAnimating) {
            if (isAlist || (rotation % 360f) != 0f || (effectiveTargetScale < 1.35f && !isAnimating)) {
                activeRoiCoverage = null
                activeRoiSubTiles.clear()
                previousRoiSubTiles = emptyList()
                if (realBaseTilingEnabled != true || realBaseComplete) {
                    onTileStatusChange?.invoke(null)
                }
            }
        }

        // 仅在停稳或双击预判时量化目标视口坐标，运动中恒定为 (-1, 0, 0) 避免无效重启
        val qScale = if (canDecodeNow) (effectiveTargetScale * 20f).toInt() else -1
        val qOffX = if (canDecodeNow) (effectiveTargetOffsetX / 24f).toInt() else 0
        val qOffY = if (canDecodeNow) (effectiveTargetOffsetY / 24f).toInt() else 0

        androidx.compose.runtime.LaunchedEffect(
            path,
            isAlist,
            mediaResInfo,
            qScale,
            qOffX,
            qOffY,
            rotation,
            maxWidthPx,
            maxHeightPx
        ) {
            if (!canDecodeNow) return@LaunchedEffect
            val info = mediaResInfo
            if (isAlist || info == null || (rotation % 360f) != 0f || effectiveTargetScale < 1.55f) {
                return@LaunchedEffect
            }
            val existingCov = activeRoiCoverage
            if (existingCov != null && activeRoiSubTiles.isNotEmpty() &&
                com.example.albumassistant.ui.components.JxlTileRoiViewportCalculator.isViewportCoveredBy(
                    cached = existingCov,
                    srcW = info.width,
                    srcH = info.height,
                    boxW = maxWidthPx,
                    boxH = maxHeightPx,
                    scale = effectiveTargetScale,
                    offsetX = effectiveTargetOffsetX,
                    offsetY = effectiveTargetOffsetY
                )
            ) {
                return@LaunchedEffect
            }
            val crop = com.example.albumassistant.ui.components.JxlTileRoiViewportCalculator.computeVisibleJxlCrop(
                srcW = info.width,
                srcH = info.height,
                boxW = maxWidthPx,
                boxH = maxHeightPx,
                scale = effectiveTargetScale,
                offsetX = effectiveTargetOffsetX,
                offsetY = effectiveTargetOffsetY
            ) ?: return@LaunchedEffect

            val debounceMs = if (predictedZoomTarget != null) 0L else 35L
            if (debounceMs > 0L) {
                kotlinx.coroutines.delay(debounceMs)
            }
            onTileStatusChange?.invoke(
                ViewerTileStatus(isDecoding = true, engineTag = info.format.uppercase(), engineTagEn = info.format.uppercase(), decodeMs = 0L)
            )
            val tStart = android.os.SystemClock.elapsedRealtime()
            val maxOutW = (maxWidthPx * 1.25f).toInt().coerceIn(720, 2048)
            val maxOutH = (maxHeightPx * 1.25f).toInt().coerceIn(720, 2048)

            // 锁定旧子块组作为 100% 不透明垫底，新子块中心优先逐块盖入，绝不回退模糊！
            if (activeRoiSubTiles.isNotEmpty()) {
                previousRoiSubTiles = activeRoiSubTiles.toList()
            }
            activeRoiSubTiles.clear()
            activeRoiCoverage = null

            var lastEngine = info.format.uppercase()
            var lastEngineEn = info.format.uppercase()
            var receivedAny = false
            com.example.albumassistant.data.service.MediaRegionDecoder.streamProgressiveRoiSubTiles(
                path = effectivePath,
                info = info,
                crop = crop,
                maxOutW = maxOutW,
                maxOutH = maxOutH
            ).collect { chunk ->
                runCatching { chunk.bitmap.prepareToDraw() }
                receivedAny = true
                lastEngine = chunk.engineTag
                lastEngineEn = chunk.engineTagEn
                val elapsed = android.os.SystemClock.elapsedRealtime() - tStart
                activeRoiSubTiles.add(
                    ViewerTiledRoiOverlay(
                        crop = chunk.crop,
                        bitmap = chunk.bitmap,
                        decodeMs = elapsed
                    )
                )
                val done = activeRoiSubTiles.size
                onTileStatusChange?.invoke(
                    ViewerTileStatus(
                        isDecoding = done < chunk.totalSlots,
                        engineTag = if (chunk.totalSlots > 1 && done < chunk.totalSlots) "$lastEngine $done/${chunk.totalSlots}" else lastEngine,
                        engineTagEn = if (chunk.totalSlots > 1 && done < chunk.totalSlots) "$lastEngineEn $done/${chunk.totalSlots}" else lastEngineEn,
                        decodeMs = elapsed
                    )
                )
            }

            if (receivedAny) {
                // 所有子块流式解码完毕后，在后台合成为单张无缝 ROI 位图，彻底根治高倍率放大时的分块分割线！
                if (activeRoiSubTiles.size > 1) {
                    val snapshot = activeRoiSubTiles.map { it.crop to it.bitmap }
                    val mergedRoi = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        com.example.albumassistant.data.service.MediaRegionDecoder.compositeRoiSubTilesToBitmap(
                            unionCrop = crop,
                            chunks = snapshot,
                            maxOutW = maxOutW,
                            maxOutH = maxOutH
                        )
                    }
                    if (mergedRoi != null) {
                        runCatching { mergedRoi.prepareToDraw() }
                        val mergedElapsed = android.os.SystemClock.elapsedRealtime() - tStart
                        activeRoiSubTiles.clear()
                        activeRoiSubTiles.add(
                            ViewerTiledRoiOverlay(
                                crop = crop,
                                bitmap = mergedRoi,
                                decodeMs = mergedElapsed
                            )
                        )
                    }
                }
                val totalElapsed = android.os.SystemClock.elapsedRealtime() - tStart
                activeRoiCoverage = crop
                previousRoiSubTiles = emptyList()
                android.util.Log.i(
                    "JxlPerf",
                    "[ROI-STREAM:$lastEngineEn] crop=${crop.left},${crop.top} ${crop.width}x${crop.height} subTiles=${activeRoiSubTiles.size} ms=$totalElapsed"
                )
            } else {
                onTileStatusChange?.invoke(null)
            }
        }

        // 单一共享 GPU 变换层：真实逐块流式基底 + 双缓冲中心优先 1:1 ROI 子块在同一 RenderNode 矩阵下同帧渲染
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                    translationX = offsetXAnim.value
                    translationY = offsetYAnim.value
                    rotationZ = rotation
                },
            contentAlignment = Alignment.Center
        ) {
            // 严格仅启用 FILTER_BITMAP_FLAG（关闭 ANTI_ALIAS_FLAG），防止 Skia 在高倍缩放分块边界混入底色形成细线！
            val bitmapPaint = remember {
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            }
            val drawRectF = remember { android.graphics.RectF() }

            val isDarkPageCanvas = com.example.albumassistant.ui.theme.LocalIsDarkCanvas.current
            val pageBackdropColor = if (isDarkPageCanvas) Color.Black else Color.White

            if (realBaseTilingEnabled == true && mediaResInfo != null) {
                val baseInfo = mediaResInfo!!
                val srcSubRect = remember { android.graphics.Rect() }
                val dstSubRectF = remember { android.graphics.RectF() }
                val screenDensityPx = androidx.compose.ui.platform.LocalDensity.current.density
                val mergedReady = cachedBaseBitmap
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    if (w <= 1f || h <= 1f) return@Canvas
                    val native = drawContext.canvas.nativeCanvas
                    val fullRect = com.example.albumassistant.ui.components.JxlTileRoiViewportCalculator.computeStaticBaseRect(
                        crop = com.example.albumassistant.ui.components.JxlTileCropRegion(0, 0, baseInfo.width, baseInfo.height),
                        srcW = baseInfo.width,
                        srcH = baseInfo.height,
                        boxW = w,
                        boxH = h
                    )

                    // Stage 1 永久锁死底层画布：命中缓存或全部水波落定后，单次 GPU drawBitmap 以 alpha=1.0 持久垫底，
                    // 彻底杜绝 Stage 2 1:1 ROI 放大拖动过程中的白底闪烁！
                    if (mergedReady != null && !mergedReady.isRecycled) {
                        bitmapPaint.alpha = 255
                        drawRectF.set(
                            fullRect.leftPx,
                            fullRect.topPx,
                            fullRect.leftPx + fullRect.widthPx,
                            fullRect.topPx + fullRect.heightPx
                        )
                        native.drawBitmap(mergedReady, null, drawRectF, bitmapPaint)
                        return@Canvas
                    }

                    val imgCenterX = fullRect.leftPx + fullRect.widthPx * 0.5f
                    val imgCenterY = fullRect.topPx + fullRect.heightPx * 0.5f
                    val imgMaxRadius = kotlin.math.hypot(fullRect.widthPx * 0.5, fullRect.heightPx * 0.5).toFloat().coerceAtLeast(1f)
                    val firstRel = if (firstTileArrivedRelMs >= 0f) firstTileArrivedRelMs else 0f
                    val nowElapsed = waveElapsedMs
                    // 80ms 时间滞后直出：整图在 80ms 内即已全部解码完成时直接满不透明落定
                    val fastCutInstant = realBaseComplete &&
                        (chunkArrivedRelMs.values.maxOrNull() ?: 999f) < com.example.albumassistant.ui.components.RENDER_TEMPORAL_HYSTERESIS_MS.toFloat()

                    // Stage 0 实心护底（仅在全黑/暗色画布下低对比不透明打底，阻断浅底透白凹陷）
                    drawRect(
                        color = pageBackdropColor,
                        topLeft = androidx.compose.ui.geometry.Offset(fullRect.leftPx, fullRect.topPx),
                        size = androidx.compose.ui.geometry.Size(fullRect.widthPx, fullRect.heightPx)
                    )

                    // 屏幕物理 dp 恒定粒度 + 全局中心径向有机水波前 + C² 五次缓动溶入：
                    // 彻底消除大图分块变大、JPG 条带横切与生硬矩形跳出！
                    for (chunk in decodedBaseTiles) {
                        if (chunk.bitmap.isRecycled) continue
                        val cr = com.example.albumassistant.ui.components.JxlTileRoiViewportCalculator.computeStaticBaseRect(
                            crop = chunk.crop,
                            srcW = baseInfo.width,
                            srcH = baseInfo.height,
                            boxW = w,
                            boxH = h
                        )
                        val chunkRel = chunkArrivedRelMs[chunk.orderIndex] ?: 0f
                        val worstStartMs = maxOf(chunkRel, firstRel + waveSpanMs)
                        if (fastCutInstant || nowElapsed >= worstStartMs + waveFadeMs) {
                            bitmapPaint.alpha = 255
                            drawRectF.set(
                                cr.leftPx,
                                cr.topPx,
                                cr.leftPx + cr.widthPx + 0.8f,
                                cr.topPx + cr.heightPx + 0.8f
                            )
                            native.drawBitmap(chunk.bitmap, null, drawRectF, bitmapPaint)
                        } else {
                            val bw = chunk.bitmap.width
                            val bh = chunk.bitmap.height
                            val (subCols, subRows) = com.example.albumassistant.data.service.MediaRegionDecoder.computeConstantDpTileSubdivision(
                                tileWidthPx = cr.widthPx,
                                tileHeightPx = cr.heightPx,
                                densityPx = screenDensityPx,
                                density = resolvedDensity
                            )
                            for (sr in 0 until subRows) {
                                val sy0 = (bh * sr) / subRows
                                val sy1 = (bh * (sr + 1)) / subRows
                                val dy0 = cr.topPx + cr.heightPx * (sr.toFloat() / subRows)
                                val dy1 = cr.topPx + cr.heightPx * ((sr + 1).toFloat() / subRows)
                                val cellCy = (dy0 + dy1) * 0.5f
                                val dy = cellCy - imgCenterY
                                for (sc in 0 until subCols) {
                                    val sx0 = (bw * sc) / subCols
                                    val sx1 = (bw * (sc + 1)) / subCols
                                    val dx0 = cr.leftPx + cr.widthPx * (sc.toFloat() / subCols)
                                    val dx1 = cr.leftPx + cr.widthPx * ((sc + 1).toFloat() / subCols)
                                    val cellCx = (dx0 + dx1) * 0.5f
                                    val dx = cellCx - imgCenterX
                                    val rNorm = (kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat() / imgMaxRadius).coerceIn(0f, 1f)
                                    val angle = kotlin.math.atan2(dy.toDouble(), dx.toDouble()).toFloat()
                                    val perturb = 0.032f * kotlin.math.sin(angle * 5f + rNorm * 7.5f) +
                                        0.018f * kotlin.math.cos(angle * 3f - rNorm * 5f)
                                    val effR = (rNorm + perturb).coerceIn(0f, 1f)
                                    val cellStartMs = maxOf(chunkRel, firstRel + effR * waveSpanMs)
                                    val u = ((nowElapsed - cellStartMs) / waveFadeMs).coerceIn(0f, 1f)
                                    if (u <= 0.004f) continue
                                    val invU = 1f - u
                                    val smoothAlpha = 1f - invU * invU * invU
                                    bitmapPaint.alpha = (smoothAlpha * 255f).toInt().coerceIn(8, 255)
                                    srcSubRect.set(sx0, sy0, sx1.coerceAtLeast(sx0 + 1), sy1.coerceAtLeast(sy0 + 1))
                                    dstSubRectF.set(dx0, dy0, dx1 + 1.0f, dy1 + 1.0f)
                                    native.drawBitmap(chunk.bitmap, srcSubRect, dstSubRectF, bitmapPaint)
                                }
                            }
                        }
                    }
                    bitmapPaint.alpha = 255
                }
            } else {
                var fullRevealSettled by remember(path) { mutableStateOf(false) }
                val hasVisibleThumbBackdrop = hasDistinctThumb && retainedThumbPainter != null
                if (hasDistinctThumb && !fullLoaded && retainedFullPainter == null) {
                    val displayThumb = retainedThumbPainter ?: thumbPainter
                    Image(
                        painter = displayThumb,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(10.dp),
                        contentScale = ContentScale.Fit
                    )
                    if (displayThumb !== thumbPainter) {
                        Image(
                            painter = thumbPainter,
                            contentDescription = null,
                            modifier = Modifier.size(1.dp),
                            alpha = 0f
                        )
                    }
                }

                val displayFull = if (fullLoaded) fullPainter else (retainedFullPainter ?: fullPainter)
                Image(
                    painter = displayFull,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .liquidRippleReveal(
                            isLoaded = fullLoaded || retainedFullPainter != null,
                            loadKey = path,
                            density = resolvedDensity,
                            backdropColor = pageBackdropColor,
                            hasBackdropImage = hasVisibleThumbBackdrop,
                            onRevealFinished = { fullRevealSettled = true }
                        ),
                    contentScale = ContentScale.Fit
                )
                if (displayFull !== fullPainter) {
                    Image(
                        painter = fullPainter,
                        contentDescription = null,
                        modifier = Modifier.size(1.dp),
                        alpha = 0f
                    )
                }
            }

            // 1:1 放大视口双缓冲中心优先子块叠加层（零分块分割线：精确浮点坐标 + 按缩放比自适配子像素内缝融合 + 绝不逐块填黑底）
            val tileInfo = mediaResInfo
            if ((activeRoiSubTiles.isNotEmpty() || previousRoiSubTiles.isNotEmpty()) && tileInfo != null && (rotation % 360f) == 0f) {
                val isTransparentFormat = tileInfo.format.equals("png", ignoreCase = true) ||
                    tileInfo.format.equals("webp", ignoreCase = true) ||
                    tileInfo.format.equals("avif", ignoreCase = true)
                val roiBackdropPaint = remember(pageBackdropColor) {
                    android.graphics.Paint().apply {
                        color = android.graphics.Color.argb(
                            (pageBackdropColor.alpha * 255f + 0.5f).toInt().coerceIn(0, 255),
                            (pageBackdropColor.red * 255f + 0.5f).toInt().coerceIn(0, 255),
                            (pageBackdropColor.green * 255f + 0.5f).toInt().coerceIn(0, 255),
                            (pageBackdropColor.blue * 255f + 0.5f).toInt().coerceIn(0, 255)
                        )
                        style = android.graphics.Paint.Style.FILL
                        isAntiAlias = false
                    }
                }
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    if (w <= 1f || h <= 1f) return@Canvas
                    val native = drawContext.canvas.nativeCanvas
                    val currentZoom = scaleAnim.value.coerceAtLeast(1f)
                    val fullImgBounds = com.example.albumassistant.ui.components.JxlTileRoiViewportCalculator.computeStaticBaseRect(
                        crop = com.example.albumassistant.ui.components.JxlTileCropRegion(0, 0, tileInfo.width, tileInfo.height),
                        srcW = tileInfo.width,
                        srcH = tileInfo.height,
                        boxW = w,
                        boxH = h
                    )
                    val imgMaxRight = fullImgBounds.leftPx + fullImgBounds.widthPx
                    val imgMaxBottom = fullImgBounds.topPx + fullImgBounds.heightPx
                    bitmapPaint.alpha = 255

                    // 透明格式仅在整张合并完成后的 ROI 总外框垫底一次，绝不在逐子块循环中画黑底导致子块间出现黑线！
                    if (isTransparentFormat && activeRoiSubTiles.size == 1 && previousRoiSubTiles.isEmpty()) {
                        val single = activeRoiSubTiles[0]
                        if (!single.bitmap.isRecycled && single.bitmap.hasAlpha()) {
                            val sr = com.example.albumassistant.ui.components.JxlTileRoiViewportCalculator.computeStaticBaseRect(
                                crop = single.crop,
                                srcW = tileInfo.width,
                                srcH = tileInfo.height,
                                boxW = w,
                                boxH = h
                            )
                            drawRectF.set(sr.leftPx, sr.topPx, sr.leftPx + sr.widthPx, sr.topPx + sr.heightPx)
                            native.drawRect(drawRectF, roiBackdropPaint)
                        }
                    }

                    for (prev in previousRoiSubTiles) {
                        if (prev.bitmap.isRecycled) continue
                        val pr = com.example.albumassistant.ui.components.JxlTileRoiViewportCalculator.computeStaticBaseRect(
                            crop = prev.crop,
                            srcW = tileInfo.width,
                            srcH = tileInfo.height,
                            boxW = w,
                            boxH = h
                        )
                        val seamless = computeSeamlessTileDrawRect(
                            leftPx = pr.leftPx,
                            topPx = pr.topPx,
                            widthPx = pr.widthPx,
                            heightPx = pr.heightPx,
                            zoomScale = currentZoom,
                            maxRightPx = imgMaxRight,
                            maxBottomPx = imgMaxBottom
                        )
                        drawRectF.set(seamless[0], seamless[1], seamless[2], seamless[3])
                        native.drawBitmap(prev.bitmap, null, drawRectF, bitmapPaint)
                    }
                    for (cur in activeRoiSubTiles) {
                        if (cur.bitmap.isRecycled) continue
                        val cr = com.example.albumassistant.ui.components.JxlTileRoiViewportCalculator.computeStaticBaseRect(
                            crop = cur.crop,
                            srcW = tileInfo.width,
                            srcH = tileInfo.height,
                            boxW = w,
                            boxH = h
                        )
                        val seamless = computeSeamlessTileDrawRect(
                            leftPx = cr.leftPx,
                            topPx = cr.topPx,
                            widthPx = cr.widthPx,
                            heightPx = cr.heightPx,
                            zoomScale = currentZoom,
                            maxRightPx = imgMaxRight,
                            maxBottomPx = imgMaxBottom
                        )
                        drawRectF.set(seamless[0], seamless[1], seamless[2], seamless[3])
                        native.drawBitmap(cur.bitmap, null, drawRectF, bitmapPaint)
                    }
                }
            }
        }

        // 仅在非真分块路径冷加载期间显示柔和同心液态微光波纹（彻底取代老版 4×4 灰色方格）
        val isStageLoading = realBaseTilingEnabled == false && !fullLoaded && retainedFullPainter == null && retainedThumbPainter == null &&
            (fullState is AsyncImagePainter.State.Loading || fullRequest == null)
        if (isStageLoading) {
            com.example.albumassistant.ui.components.LiquidWaveLoadingBackdrop(
                modifier = Modifier.fillMaxSize()
            )
        }
        }
    }
}

internal fun computeSeamlessTileDrawRect(
    leftPx: Float,
    topPx: Float,
    widthPx: Float,
    heightPx: Float,
    zoomScale: Float,
    maxRightPx: Float,
    maxBottomPx: Float
): FloatArray {
    // 按当前放大倍率反比计算 0.65 物理屏幕像素的内缝覆盖量，杜绝 8x~16x 放大后整像素取整误差被放大成黑/白缝
    val bleed = 0.65f / zoomScale.coerceAtLeast(1f)
    val right = (leftPx + widthPx + bleed).coerceAtMost(maxRightPx).coerceAtLeast(leftPx + 0.5f)
    val bottom = (topPx + heightPx + bleed).coerceAtMost(maxBottomPx).coerceAtLeast(topPx + 0.5f)
    return floatArrayOf(leftPx, topPx, right, bottom)
}

internal fun snapRoiTileBounds(
    leftPx: Float,
    topPx: Float,
    widthPx: Float,
    heightPx: Float
): FloatArray {
    val left = Math.round(leftPx).toFloat()
    val top = Math.round(topPx).toFloat()
    val right = maxOf(left + 1f, Math.round(leftPx + widthPx).toFloat())
    val bottom = maxOf(top + 1f, Math.round(topPx + heightPx).toFloat())
    return floatArrayOf(left, top, right, bottom)
}

private data class ViewerZoomTarget(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float
)

private data class ViewerTileStatus(
    val isDecoding: Boolean,
    val engineTag: String,
    val engineTagEn: String,
    val decodeMs: Long
)

private data class ViewerTiledRoiOverlay(
    val crop: com.example.albumassistant.ui.components.JxlTileCropRegion,
    val bitmap: android.graphics.Bitmap,
    val decodeMs: Long
)

/**
 * 元数据卡片
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataCard(
    label: ImageLabel,
    nsfwThreshold: Float,
    viewerBackground: String,
    onPhantomBackgroundChange: ((String) -> Unit)? = null,
    onNavigateToSearch: ((String) -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            val phantomMode = label.safeTags.firstOrNull { it.startsWith("PT模式:") }?.substringAfter(':')
            val phantomBlackTagsText = label.safeTags.firstOrNull { it.startsWith("PT黑底标签:") }?.substringAfter(':')
            val phantomWhiteTagsText = label.safeTags.firstOrNull { it.startsWith("PT白底标签:") }?.substringAfter(':')
            val phantomBlackDesc = label.safeTags.firstOrNull { it.startsWith("PT黑底描述:") }?.substringAfter(':')
            val phantomWhiteDesc = label.safeTags.firstOrNull { it.startsWith("PT白底描述:") }?.substringAfter(':')
            val phantomBlackCategory = label.safeTags.firstOrNull { it.startsWith("PT黑底分类:") }?.substringAfter(':')
            val phantomWhiteCategory = label.safeTags.firstOrNull { it.startsWith("PT白底分类:") }?.substringAfter(':')
            val phantomBlackSubcategory = label.safeTags.firstOrNull { it.startsWith("PT黑底子分类:") }?.substringAfter(':')
            val phantomWhiteSubcategory = label.safeTags.firstOrNull { it.startsWith("PT白底子分类:") }?.substringAfter(':')

            val phantomBlackNsfw = label.safeTags.firstOrNull { it.startsWith("PT黑底NSFW:") }
                ?.substringAfter(':')?.trim()?.toFloatOrNull()
            val phantomWhiteNsfw = label.safeTags.firstOrNull { it.startsWith("PT白底NSFW:") }
                ?.substringAfter(':')?.trim()?.toFloatOrNull()

            var phantomTab by remember(label.safeTags, viewerBackground) {
                mutableStateOf(
                    if (viewerBackground == "white") "white"
                    else if (!phantomBlackDesc.isNullOrBlank()) "black"
                    else "white"
                )
            }

            androidx.compose.runtime.LaunchedEffect(viewerBackground, label.safeTags) {
                phantomTab = if (viewerBackground == "white") "white"
                else if (!phantomBlackDesc.isNullOrBlank()) "black"
                else "white"
            }

            // 分类（双底模式下跟随当前 tab 展示对应分类）
            Text(
                text = "分类",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))

            val hasPhantomCategoryDual =
                !phantomBlackCategory.isNullOrBlank() || !phantomWhiteCategory.isNullOrBlank() ||
                    !phantomBlackSubcategory.isNullOrBlank() || !phantomWhiteSubcategory.isNullOrBlank()

            val displayCategory = if (hasPhantomCategoryDual) {
                if (phantomTab == "black") {
                    phantomBlackCategory?.takeIf { it.isNotBlank() } ?: label.safeCategory
                } else {
                    phantomWhiteCategory?.takeIf { it.isNotBlank() } ?: label.safeCategory
                }
            } else {
                label.safeCategory
            }
            val displaySubcategory = if (hasPhantomCategoryDual) {
                if (phantomTab == "black") {
                    phantomBlackSubcategory?.takeIf { it.isNotBlank() } ?: label.subcategory
                } else {
                    phantomWhiteSubcategory?.takeIf { it.isNotBlank() } ?: label.subcategory
                }
            } else {
                label.subcategory
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = displayCategory,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                displaySubcategory?.let { sub ->
                    Text(
                        text = " / $sub",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val isEnCard = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
            // NSFW 分数
            Column {
                Text(
                    text = if (isEnCard) "NSFW Score" else "NSFW 分数",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                val nsfwValue = if (hasPhantomCategoryDual) {
                    if (phantomTab == "black") (phantomBlackNsfw ?: label.nsfw)
                    else (phantomWhiteNsfw ?: label.nsfw)
                } else {
                    label.nsfw
                }
                val percentage = ((nsfwValue ?: 0f) * 100).toInt()
                val nsfwColor = when {
                    percentage >= 70 -> MaterialTheme.colorScheme.error
                    percentage >= 30 -> androidx.compose.ui.graphics.Color(0xFFFF9800)
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Text(
                    text = if (nsfwValue == null) (if (isEnCard) "Not scored" else "未评分") else "$percentage%",
                    style = MaterialTheme.typography.titleMedium,
                    color = nsfwColor
                )
            }
            
            // 标签
            val normalTags = label.safeTags.filterNot {
                it == "幻影坦克" ||
                    it.startsWith("PT模式:") ||
                    it.startsWith("PT置信度:") ||
                    it.startsWith("PT采样帧:") ||
                    it.startsWith("PT黑底分类:") ||
                    it.startsWith("PT白底分类:") ||
                    it.startsWith("PT黑底子分类:") ||
                    it.startsWith("PT白底子分类:") ||
                    it.startsWith("PT黑底标签:") ||
                    it.startsWith("PT白底标签:") ||
                    it.startsWith("PT黑底描述:") ||
                    it.startsWith("PT白底描述:") ||
                    it.startsWith("PT黑底NSFW:") ||
                    it.startsWith("PT白底NSFW:")
            }

            val hasPhantomDual =
                !phantomBlackDesc.isNullOrBlank() ||
                !phantomWhiteDesc.isNullOrBlank() ||
                !phantomBlackTagsText.isNullOrBlank() ||
                !phantomWhiteTagsText.isNullOrBlank()

            if (!hasPhantomDual && normalTags.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = if (isEnCard) "Tags" else "标签",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    normalTags.forEach { tag ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.clickable { onNavigateToSearch?.invoke("tag:$tag") }
                        ) {
                            Text(
                                text = tag,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            if (hasPhantomDual) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = if (phantomMode == "GIF") "幻影坦克（GIF 双底）" else "幻影坦克（双底）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val whiteSelected = phantomTab == "white"
                    val blackSelected = phantomTab == "black"

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (whiteSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable {
                            phantomTab = "white"
                            onPhantomBackgroundChange?.invoke("white")
                        }
                    ) {
                        Text(
                            text = "白底",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (whiteSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (blackSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable {
                            phantomTab = "black"
                            onPhantomBackgroundChange?.invoke("black")
                        }
                    ) {
                        Text(
                            text = "黑底",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (blackSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                val activeTagsText = if (phantomTab == "black") phantomBlackTagsText else phantomWhiteTagsText
                val activeDescText = if (phantomTab == "black") phantomBlackDesc else phantomWhiteDesc
                val activeTags = buildList {
                    addAll(
                        activeTagsText
                            ?.split('、', ',', '，')
                            ?.map { it.trim() }
                            ?.filter { it.isNotEmpty() }
                            .orEmpty()
                    )
                    if (!contains("幻影坦克")) add("幻影坦克")
                }

                if (activeTags.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (phantomTab == "black") "黑底标签" else "白底标签",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        activeTags.forEach { tag ->
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.clickable { onNavigateToSearch?.invoke("tag:$tag") }
                            ) {
                                Text(
                                    text = tag,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }

                if (!activeDescText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (phantomTab == "black") "黑底描述" else "白底描述",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Text(
                            text = activeDescText,
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            // 普通描述（幻影坦克双底模式下隐藏，同时过滤旧版 ONNX/SigLIP 2 自动拼接的冗余前缀描述）
            if (!hasPhantomDual) {
                label.description?.trim()?.takeIf { desc ->
                    desc.isNotEmpty() &&
                        !desc.startsWith("SigLIP 2 零样本识别：") &&
                        !desc.startsWith("本地 ONNX 识别：")
                }?.let { desc ->
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = if (isEnCard) "Description" else "描述",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

/**
 * 文件信息卡片
 */
@Composable
private fun FileInfoCard(
    image: ImageAsset,
    resolutionInfo: com.example.albumassistant.data.service.MediaResolutionInfo? = null,
    alistUrl: String = "",
    onNavigateToPath: ((String) -> Unit)? = null,
    onNavigateToSearch: ((String) -> Unit)? = null,
    onRequestOpenRemote: (() -> Unit)? = null,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit
) {
    val context = LocalContext.current
    val safeTags = image.label?.safeTags.orEmpty()
    val description = image.label?.description?.trim().orEmpty()
    val ptMetaKeys = listOf(
        "PT模式:", "PT置信度:", "PT采样帧:",
        "PT黑底分类:", "PT白底分类:", "PT黑底子分类:", "PT白底子分类:",
        "PT黑底标签:", "PT白底标签:", "PT黑底描述:", "PT白底描述:"
    )
    val ptMeta = safeTags.filter { tag -> ptMetaKeys.any { key -> tag.startsWith(key) } }
    val aiTags = safeTags.filterNot { tag -> ptMetaKeys.any { key -> tag.startsWith(key) } }
    val hasExtraInfo = aiTags.isNotEmpty() || description.isNotEmpty() || ptMeta.isNotEmpty()
    var showInfoDialog by remember(image.path, safeTags, description) { mutableStateOf(false) }

    val copyText = buildString {
        appendLine("路径：${image.path}")
        appendLine("格式：${image.format}")
        resolutionInfo?.let { appendLine("分辨率：${it.detailedLabel()}") }
        appendLine("大小：${formatFileSize(image.size)}")
        if (image.modified.isNotEmpty()) appendLine("修改时间：${image.modified}")
        if (aiTags.isNotEmpty()) appendLine("标签：${aiTags.joinToString("、")}")
        if (description.isNotEmpty()) appendLine("描述：$description")
        if (!image.md5.isNullOrBlank()) appendLine("MD5：${image.md5}")
        if (ptMeta.isNotEmpty()) {
            appendLine("PT信息：")
            ptMeta.forEach { appendLine(it) }
        }
    }.trim()

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isEnFile = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
                Text(
                    text = if (isEnFile) "File Information" else "文件信息",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (hasExtraInfo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = if (hasExtraInfo) Modifier.clickable { showInfoDialog = true } else Modifier
                )
                // 收藏指示器
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .size(32.dp)
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = if (isEnFile) "Favorite" else "收藏",
                        modifier = Modifier.size(20.dp),
                        tint = if (isFavorite) androidx.compose.ui.graphics.Color(0xFFFFB300) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val isEnMeta = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (onNavigateToPath != null)
                            Modifier.clickable { onNavigateToPath(image.path) }
                        else Modifier
                    )
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEnMeta) "Path" else "路径",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false).padding(start = 16.dp)
                ) {
                    Text(
                        text = image.path,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (onNavigateToPath != null) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (onNavigateToPath != null) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = if (isEnMeta) "Open in Gallery" else "在相册中打开",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(start = 4.dp)
                                .size(16.dp)
                        )
                    }
                }
            }
            InfoRow(label = if (isEnMeta) "Format" else "格式", value = image.format)
            resolutionInfo?.let { res ->
                InfoRow(
                    label = if (isEnMeta) "Resolution" else "分辨率",
                    value = res.detailedLabel()
                )
                res.tilingLabel(isEnMeta)?.let { tileMode ->
                    InfoRow(
                        label = if (isEnMeta) "Tiling" else "分块架构",
                        value = tileMode
                    )
                }
            }
            InfoRow(label = if (isEnMeta) "Size" else "大小", value = formatFileSize(image.size))
            if (image.modified.isNotEmpty()) {
                InfoRow(label = if (isEnMeta) "Modified" else "修改时间", value = formatModifiedTime(image.modified))
            }
            image.md5?.takeIf { it.isNotBlank() }?.let { md5 ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateToSearch?.invoke("md5:$md5") }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "MD5",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = md5,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp)
                    )
                }
            }
        }
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = {
                Text(
                    text = "标签与描述",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (aiTags.isNotEmpty()) {
                        Text(
                            text = "标签：${aiTags.joinToString("、")}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (description.isNotEmpty()) {
                        Text(
                            text = "描述：$description",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (ptMeta.isNotEmpty()) {
                        Text(
                            text = "PT信息",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        ptMeta.forEach { item ->
                            val parts = item.split(':', limit = 2)
                            val label = parts.firstOrNull().orEmpty()
                            val value = parts.getOrNull(1)?.trim().orEmpty()
                            Text(
                                text = if (value.isNotEmpty()) "$label：$value" else item,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        if (image.path.startsWith("alist://") && onRequestOpenRemote != null) {
                            showInfoDialog = false
                            onRequestOpenRemote()
                        } else {
                            openImageExternally(context, image, alistUrl)
                        }
                    }) {
                        Text("外部打开")
                    }

                    TextButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("image_info", copyText))
                        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("复制")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).padding(start = 16.dp)
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    return com.example.albumassistant.data.service.ImageTransformService.formatBytesShort(bytes)
}

private fun formatModifiedTime(raw: String): String {
    val trimmed = raw.trim()
    val epoch = trimmed.toLongOrNull() ?: return trimmed
    val millis = if (epoch in 1_000_000_000L..9_999_999_999L) epoch * 1000L else epoch
    return runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(millis))
    }.getOrDefault(trimmed)
}

private fun buildExternalUri(context: android.content.Context, image: ImageAsset, alistUrl: String): android.net.Uri? {
    val lowerPath = image.path.lowercase()
    return when {
        lowerPath.startsWith("http://") || lowerPath.startsWith("https://") || lowerPath.startsWith("content://") ->
            android.net.Uri.parse(image.path)
        lowerPath.startsWith("alist://") -> {
            val raw = image.rawUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            if (raw != null) {
                android.net.Uri.parse(raw)
            } else if (alistUrl.isBlank()) {
                null
            } else {
                android.net.Uri.parse(
                    com.example.albumassistant.data.service.AlistService.buildDownloadUrl(
                        alistUrl,
                        image.path,
                        image.alistSign
                    )
                )
            }
        }
        else -> {
            val file = java.io.File(image.path)
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
        }
    }
}

private fun openImageExternally(context: android.content.Context, image: ImageAsset, alistUrl: String) {
    try {
        val uri = buildExternalUri(context, image, alistUrl)
        if (uri == null) {
            Toast.makeText(context, "请先在设置中配置 AList 地址", Toast.LENGTH_SHORT).show()
            return
        }
        val isRemoteLink = image.path.startsWith("alist://") || image.path.startsWith("http")
        if (isRemoteLink) {
            val baseIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val handlers = context.packageManager.queryIntentActivities(baseIntent, 0)
                .filter { it.activityInfo?.packageName != context.packageName }
            if (handlers.size > 1) {
                val explicitIntents = handlers.map { info ->
                    android.content.Intent(baseIntent).apply {
                        setClassName(info.activityInfo.packageName, info.activityInfo.name)
                    }
                }
                val chooser = android.content.Intent.createChooser(
                    explicitIntents.first(),
                    "选择浏览器或应用打开"
                ).apply {
                    putExtra(
                        android.content.Intent.EXTRA_INITIAL_INTENTS,
                        explicitIntents.drop(1).toTypedArray()
                    )
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            } else {
                context.startActivity(android.content.Intent.createChooser(baseIntent, "选择应用打开"))
            }
        } else {
            val mime = com.example.albumassistant.data.service.SupportedImageFormats.mimeTypeForExtension(image.format)
            android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.also { intent ->
                context.startActivity(android.content.Intent.createChooser(intent, "使用其他应用打开"))
            }
        }
    } catch (_: Exception) {
        Toast.makeText(context, "无法使用外部应用打开", Toast.LENGTH_SHORT).show()
    }
}

private fun openLocalFileWithChooser(context: android.content.Context, file: java.io.File, formatHint: String) {
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val ext = file.extension.ifBlank { formatHint }.lowercase()
        val mime = com.example.albumassistant.data.service.SupportedImageFormats.mimeTypeForExtension(ext)
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(android.content.Intent.createChooser(intent, "选择图片应用打开"))
    } catch (_: Exception) {
        Toast.makeText(context, "无法调用外部图片应用", Toast.LENGTH_SHORT).show()
    }
}

private fun shareLocalFile(context: android.content.Context, file: java.io.File, formatHint: String) {
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val ext = file.extension.ifBlank { formatHint }.lowercase()
        val mime = com.example.albumassistant.data.service.SupportedImageFormats.mimeTypeForExtension(ext)
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = mime
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(android.content.Intent.createChooser(intent, "分享图片"))
    } catch (_: Exception) {
        Toast.makeText(context, "分享失败", Toast.LENGTH_SHORT).show()
    }
}

/**
 * 底部轻量信息摘要条：展示主分类/子分类、NSFW、前 3 个标签，点击即弹出详情容器（免除手机端繁琐上下滚动）
 */
@Composable
private fun ViewerQuickSummaryBar(
    image: ImageAsset,
    viewerBackground: String,
    onOpenDetails: (Int) -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val label = image.label
    val visibleTags = remember(label?.safeTags) {
        com.example.albumassistant.domain.model.userVisibleTags(label?.safeTags.orEmpty())
    }
    val effectiveNsfw = remember(label, viewerBackground) {
        com.example.albumassistant.domain.model.effectiveNsfwScore(
            label?.safeTags.orEmpty(),
            label?.nsfw,
            viewerBackground
        )
    }
    val categoryPath = remember(label) {
        if (label == null) null
        else listOfNotNull(
            label.safeCategory.takeIf { it.isNotBlank() },
            label.subcategory?.takeIf { it.isNotBlank() }
        ).joinToString(" / ")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenDetails(if (label != null) 0 else 1) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        modifier = Modifier.weight(1f, fill = false),
                        shape = CircleShape,
                        color = if (categoryPath != null) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = categoryPath ?: if (isEn) "Uncategorized" else "未分类",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (categoryPath != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                    effectiveNsfw?.let { score ->
                        val nsfwColor = when {
                            score >= 0.7f -> MaterialTheme.colorScheme.error
                            score >= 0.3f -> Color(0xFFF59E0B)
                            else -> Color(0xFF10B981)
                        }
                        Surface(
                            shape = CircleShape,
                            color = nsfwColor.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "NSFW ${(score * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = nsfwColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                val subtitleText = when {
                    visibleTags.isNotEmpty() -> {
                        val preview = visibleTags.take(4).joinToString(" · ")
                        if (visibleTags.size > 4) "$preview +${visibleTags.size - 4}" else preview
                    }
                    !label?.description.isNullOrBlank() -> label?.description.orEmpty()
                    else -> "${image.format.uppercase()} · ${formatFileSize(image.size)} · ${if (isEn) "Tap for details" else "点击查看详情"}"
                }
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isEn) "Details" else "详情",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
    }
}

/**
 * 底部弹出图片详情容器（分类 / 标签 / 描述 / 幻影坦克双底 & 文件信息），风格与搜索页标签抽屉一致
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ImageDetailsBottomSheet(
    image: ImageAsset,
    resolutionInfo: com.example.albumassistant.data.service.MediaResolutionInfo? = null,
    initialTab: Int,
    nsfwThreshold: Float,
    viewerBackground: String,
    alistUrl: String,
    isFavorite: Boolean,
    isReclassifying: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onReclassify: () -> Unit,
    onPhantomBackgroundChange: (String) -> Unit,
    onNavigateToSearch: (String) -> Unit,
    onNavigateToPath: (String) -> Unit,
    onRequestOpenRemote: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val isEnSheet = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = initialTab.coerceIn(0, 1),
        pageCount = { 2 }
    )
    val sheetScope = androidx.compose.runtime.rememberCoroutineScope()
    val tabs = if (isEnSheet) listOf("AI Analysis", "File Info") else listOf("AI 分析", "文件信息")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            // 顶栏：文件名 + 快捷编辑/重识
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = image.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sheetMetaText = buildList {
                        add(image.format.uppercase())
                        add(formatFileSize(image.size))
                        resolutionInfo?.let { add(it.shortLabel) }
                    }.joinToString(" · ")
                    Text(
                        text = sheetMetaText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val hasExistingLabel = image.label != null && (
                    !image.label.category.isNullOrBlank() ||
                        image.label.safeTags.isNotEmpty()
                    )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = onReclassify,
                        enabled = !isReclassifying
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            when {
                                isReclassifying -> if (isEnSheet) "Tagging" else "识别中"
                                hasExistingLabel -> if (isEnSheet) "Re-tag" else "重识"
                                else -> if (isEnSheet) "AI Tag" else "识图"
                            }
                        )
                    }
                    TextButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isEnSheet) "Edit" else "编辑")
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 物理跟手分段胶囊切换栏（指示器与文字高亮 1:1 实时绑定 pagerState 连续偏移，零 200ms 延迟错乱）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp)
                ) {
                    val tabWidth = maxWidth / 2f
                    val pageProgress = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val tabWidthPx = with(density) { tabWidth.toPx() }
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

                    // 唯一跟手滑动白底胶囊
                    Surface(
                        modifier = Modifier
                            .width(tabWidth)
                            .height(36.dp)
                            .graphicsLayer {
                                translationX = pageProgress * tabWidthPx
                            },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ) {}

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabs.forEachIndexed { idx, title ->
                            val focus = (1f - kotlin.math.abs(pageProgress - idx.toFloat())).coerceIn(0f, 1f)
                            val labelColor = androidx.compose.ui.graphics.lerp(mutedColor, primaryColor, focus)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .clickable {
                                        sheetScope.launch {
                                            pagerState.animateScrollToPage(
                                                page = idx,
                                                animationSpec = tween(
                                                    durationMillis = 175,
                                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                                )
                                            )
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = title,
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (focus > 0.5f) FontWeight.SemiBold else FontWeight.Medium,
                                    color = labelColor,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // 固定等高滑动容器：两页内容预先就绪（beyondBoundsPageCount=1），点击/滑动零闪烁零重排
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                beyondBoundsPageCount = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp),
                verticalAlignment = Alignment.Top
            ) { page ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 12.dp, bottom = 24.dp)
                ) {
                    if (page == 0) {
                        image.label?.let { label ->
                            MetadataCard(
                                label = label,
                                nsfwThreshold = nsfwThreshold,
                                viewerBackground = viewerBackground,
                                onPhantomBackgroundChange = onPhantomBackgroundChange,
                                onNavigateToSearch = onNavigateToSearch
                            )
                        } ?: run {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = if (isEnSheet) "Not AI-tagged yet" else "该图片尚未完成 AI 分类",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = if (isEnSheet) "Tap \"AI Tag\" or \"Edit\" above to generate or edit metadata" else "点击右上角「识图」或「编辑」即可补齐分类与标签",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        FileInfoCard(
                            image = image,
                            resolutionInfo = resolutionInfo,
                            alistUrl = alistUrl,
                            onNavigateToPath = onNavigateToPath,
                            onNavigateToSearch = onNavigateToSearch,
                            onRequestOpenRemote = onRequestOpenRemote,
                            isFavorite = isFavorite,
                            onToggleFavorite = onToggleFavorite
                        )
                    }
                }
            }
        }
    }
}

private fun shareImageAsset(context: android.content.Context, image: ImageAsset, alistUrl: String) {
    try {
        val uri = buildExternalUri(context, image, alistUrl)
        if (uri == null) {
            Toast.makeText(context, "无法生成分享链接", Toast.LENGTH_SHORT).show()
            return
        }
        val isRemoteLink = image.path.startsWith("alist://") || image.path.startsWith("http")
        val intent = if (isRemoteLink) {
            android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT, uri.toString())
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            val mime = com.example.albumassistant.data.service.SupportedImageFormats.mimeTypeForExtension(image.format)
            android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = mime
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(android.content.Intent.createChooser(intent, "分享图片"))
    } catch (_: Exception) {
        Toast.makeText(context, "分享失败", Toast.LENGTH_SHORT).show()
    }
}
