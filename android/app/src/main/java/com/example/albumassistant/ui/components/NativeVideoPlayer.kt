package com.example.albumassistant.ui.components

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.albumassistant.ui.i18n.LocalAppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 纯 Kotlin 等比视频渲染盒尺寸计算（等价于 ContentScale.Fit）：
 * - 无论横屏、竖屏还是超长录屏视频，严格在可用容器内等比缩放，彻底杜绝撑满变形或高度裁切拉伸。
 */
internal fun computeFitVideoBox(
    containerWidth: Float,
    containerHeight: Float,
    videoAspect: Float
): Pair<Float, Float> {
    if (containerWidth <= 0f || containerHeight <= 0f) return 0f to 0f
    val safeAspect = videoAspect.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.2f, 5.0f) ?: (16f / 9f)
    val containerAspect = containerWidth / containerHeight
    return if (safeAspect > containerAspect) {
        containerWidth to (containerWidth / safeAspect)
    } else {
        (containerHeight * safeAspect) to containerHeight
    }
}

/**
 * 现代 Material 3 原生视频播放器（TextureView + MediaPlayer）：
 * - 零额外 APK 依赖，硬件加速解码，彻底解决旧版 VideoView/SurfaceView 在 HorizontalPager 中黑屏穿帮与丑陋系统浮条问题
 * - 支持现代手势点按显隐、可拖动进度条、时长显示、静音切换、倍速播放（0.5x/1x/1.5x/2x）、沉浸全屏切换与外部播放器回退
 */
@Composable
fun NativeVideoPlayer(
    videoPath: String,
    isCurrentPage: Boolean,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onOpenExternal: () -> Unit,
    modifier: Modifier = Modifier,
    streamCandidates: List<String> = emptyList(),
    rawHeaders: Map<String, String> = emptyMap(),
    posterUrl: String? = null,
    alistUrl: String = "",
    alistToken: String = "",
    onRequestRefreshAlist: (() -> Unit)? = null
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val isRemoteAlist = videoPath.startsWith("alist://") || videoPath.startsWith("http://") || videoPath.startsWith("https://")
    val effectiveSources = remember(videoPath, streamCandidates, isRemoteAlist) {
        if (isRemoteAlist) {
            streamCandidates.filter { it.startsWith("http://") || it.startsWith("https://") }.distinct()
        } else {
            listOf(videoPath)
        }
    }

    var candidateIndex by remember(videoPath, effectiveSources) { mutableIntStateOf(0) }
    var didRefreshAlist by remember(videoPath) { mutableStateOf(false) }
    var retryNonce by remember(videoPath) { mutableIntStateOf(0) }
    val activeSourceUrl = effectiveSources.getOrNull(candidateIndex)

    var isPlaying by remember(videoPath) { mutableStateOf(false) }
    var isPrepared by remember(videoPath) { mutableStateOf(false) }
    var isBuffering by remember(videoPath) { mutableStateOf(false) }
    var hasStartedOnce by remember(videoPath) { mutableStateOf(false) }
    var isError by remember(videoPath) { mutableStateOf(false) }
    var isMuted by remember(videoPath) { mutableStateOf(false) }
    var playbackSpeed by remember(videoPath) { mutableFloatStateOf(1f) }
    var durationMs by remember(videoPath) { mutableLongStateOf(0L) }
    var positionMs by remember(videoPath) { mutableLongStateOf(0L) }
    var isScrubbing by remember(videoPath) { mutableStateOf(false) }
    var scrubFraction by remember(videoPath) { mutableFloatStateOf(0f) }
    var videoAspect by remember(videoPath) { mutableFloatStateOf(16f / 9f) }
    var probedRawDims by remember(videoPath) { mutableStateOf<Triple<Int, Int, Int>?>(null) } // (rawW, rawH, rotation)
    var showControls by remember(videoPath) { mutableStateOf(true) }
    var controlTick by remember(videoPath) { mutableIntStateOf(0) }

    // 预探测本地视频真实显示宽高比（含 90°/270° 旋转元数据），避免起播首帧拉伸变形
    LaunchedEffect(videoPath, isRemoteAlist) {
        if (!isRemoteAlist && videoPath.isNotBlank()) {
            val probed = withContext(Dispatchers.IO) {
                runCatching {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(videoPath)
                        val w = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        val h = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        val rot = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        if (w > 0 && h > 0) Triple(w, h, rot) else null
                    } finally {
                        runCatching { retriever.release() }
                    }
                }.getOrNull()
            }
            if (probed != null) {
                probedRawDims = probed
                val (rw, rh, rot) = probed
                val rotated = (rot % 180) != 0
                val dispW = if (rotated) rh else rw
                val dispH = if (rotated) rw else rh
                if (dispW > 0 && dispH > 0) {
                    videoAspect = dispW.toFloat() / dispH.toFloat()
                }
            }
        }
    }

    fun resolveDisplayAspect(mpWidth: Int, mpHeight: Int): Float {
        if (mpWidth <= 0 || mpHeight <= 0) return videoAspect
        val probed = probedRawDims
        if (probed != null) {
            val (rw, rh, rot) = probed
            if ((rot % 180) != 0 && mpWidth == rw && mpHeight == rh) {
                // 部分 ROM 的 MediaPlayer 返回未旋转编码宽高，按旋转元数据修正为显示比例
                return rh.toFloat() / rw.toFloat()
            }
        }
        return mpWidth.toFloat() / mpHeight.toFloat()
    }

    // 远程 AList 视频若刷新后拿到了新候选链，自动清除错误并恢复起播
    LaunchedEffect(effectiveSources) {
        if (isError && effectiveSources.isNotEmpty() && didRefreshAlist) {
            candidateIndex = 0
            isError = false
            isPrepared = false
            retryNonce++
        }
    }

    val playerHolder = remember(videoPath) { arrayOfNulls<MediaPlayer>(1) }
    val fallbackHolder = remember(videoPath) { arrayOfNulls<CodecFallbackVideoPlayer>(1) }
    val triedCodecFallback = remember(videoPath) { booleanArrayOf(false) }
    val surfaceHolder = remember(videoPath) { arrayOfNulls<Surface>(1) }
    val preparedKeyHolder = remember(videoPath) { arrayOf("") }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    fun safeRelease() {
        runCatching {
            playerHolder[0]?.apply {
                if (isPlaying) stop()
                release()
            }
        }
        playerHolder[0] = null
        runCatching { fallbackHolder[0]?.release() }
        fallbackHolder[0] = null
        preparedKeyHolder[0] = ""
        runCatching { surfaceHolder[0]?.release() }
        surfaceHolder[0] = null
    }

    fun applySpeedAndMute(mp: MediaPlayer) {
        val vol = if (isMuted) 0f else 1f
        runCatching { mp.setVolume(vol, vol) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val params = mp.playbackParams
                params.speed = playbackSpeed
                mp.playbackParams = params
            }
        }
    }

    fun buildHeadersForUrl(targetUrl: String): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers.putAll(rawHeaders)
        if (alistToken.isNotBlank() &&
            com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, targetUrl)
        ) {
            headers["Authorization"] = alistToken
        }
        if (com.example.albumassistant.data.service.AlistService.isBaiduHost(targetUrl)) {
            headers["User-Agent"] = "pan.baidu.com"
        } else if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            // 避免部分网盘 CDN 拦截 Android 默认 stagefright UA 返回 403
            headers["User-Agent"] = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
        }
        return headers
    }

    fun startCodecFallback(surface: Surface, sourceUrl: String): Boolean {
        val f = java.io.File(sourceUrl)
        if (isRemoteAlist || !f.isFile || !f.canRead() || !surface.isValid) return false
        triedCodecFallback[0] = true
        runCatching {
            playerHolder[0]?.apply {
                if (isPlaying) stop()
                release()
            }
        }
        playerHolder[0] = null
        runCatching { fallbackHolder[0]?.release() }
        fallbackHolder[0] = null
        val fb = CodecFallbackVideoPlayer(
            filePath = sourceUrl,
            surface = surface,
            onPrepared = { durMs, vw, vh ->
                mainHandler.post {
                    durationMs = durMs
                    if (vw > 0 && vh > 0) {
                        videoAspect = resolveDisplayAspect(vw, vh)
                    }
                    isPrepared = true
                    isBuffering = false
                    isError = false
                    isPlaying = isCurrentPage
                }
            },
            onFirstFrameRendered = {
                mainHandler.post { isBuffering = false }
            },
            onError = {
                mainHandler.post {
                    isError = true
                    isBuffering = false
                    isPlaying = false
                }
            }
        )
        fallbackHolder[0] = fb
        fb.startAsync(
            autoPlay = isCurrentPage,
            initialPosMs = positionMs,
            initialMuted = isMuted,
            initialSpeed = playbackSpeed
        )
        return true
    }

    fun advanceSourceOrFail() {
        val currentUrl = activeSourceUrl
        val surf = surfaceHolder[0]
        if (!isRemoteAlist && !triedCodecFallback[0] && currentUrl != null && surf != null &&
            startCodecFallback(surf, currentUrl)
        ) {
            return
        }
        if (isRemoteAlist && candidateIndex + 1 < effectiveSources.size) {
            candidateIndex += 1
            isPrepared = false
            isBuffering = true
            isPlaying = false
            retryNonce++
        } else if (isRemoteAlist && !didRefreshAlist && onRequestRefreshAlist != null) {
            didRefreshAlist = true
            isPrepared = false
            isBuffering = true
            isPlaying = false
            onRequestRefreshAlist.invoke()
        } else {
            isError = true
            isBuffering = false
            isPlaying = false
        }
    }

    fun prepareMediaPlayer(surface: Surface, sourceUrl: String) {
        val targetKey = "$sourceUrl#$retryNonce"
        if (preparedKeyHolder[0] == targetKey && (playerHolder[0] != null || fallbackHolder[0] != null)) return
        runCatching {
            playerHolder[0]?.apply {
                if (isPlaying) stop()
                release()
            }
        }
        playerHolder[0] = null
        runCatching { fallbackHolder[0]?.release() }
        fallbackHolder[0] = null
        preparedKeyHolder[0] = targetKey
        isPrepared = false
        isBuffering = isRemoteAlist
        val mp = MediaPlayer()
        playerHolder[0] = mp
        runCatching {
            mp.setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            if (sourceUrl.startsWith("http://") || sourceUrl.startsWith("https://")) {
                mp.setDataSource(context, android.net.Uri.parse(sourceUrl), buildHeadersForUrl(sourceUrl))
            } else {
                val localFile = java.io.File(sourceUrl)
                if (localFile.isFile && localFile.canRead()) {
                    java.io.FileInputStream(localFile).use { fis ->
                        mp.setDataSource(fis.fd)
                    }
                } else {
                    mp.setDataSource(sourceUrl)
                }
            }
            mp.setSurface(surface)
            mp.isLooping = true
            mp.setOnVideoSizeChangedListener { _, vw, vh ->
                if (vw > 0 && vh > 0) {
                    videoAspect = resolveDisplayAspect(vw, vh)
                }
            }
            mp.setOnInfoListener { _, what, _ ->
                when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> isBuffering = true
                    MediaPlayer.MEDIA_INFO_BUFFERING_END,
                    MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> isBuffering = false
                }
                false
            }
            mp.setOnPreparedListener { readyMp ->
                durationMs = readyMp.duration.toLong().coerceAtLeast(0L)
                if (readyMp.videoWidth > 0 && readyMp.videoHeight > 0) {
                    videoAspect = resolveDisplayAspect(readyMp.videoWidth, readyMp.videoHeight)
                }
                isPrepared = true
                isBuffering = false
                isError = false
                if (positionMs > 0L && durationMs > 0L) {
                    runCatching { readyMp.seekTo(positionMs.toInt()) }
                }
                applySpeedAndMute(readyMp)
                if (isCurrentPage) {
                    readyMp.start()
                    isPlaying = true
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                android.util.Log.w("NativeVideoPlayer", "MediaPlayer error what=$what extra=$extra url=$sourceUrl")
                advanceSourceOrFail()
                true
            }
            mp.prepareAsync()
        }.onFailure { err ->
            android.util.Log.w("NativeVideoPlayer", "setDataSource failed for $sourceUrl: ${err.message}")
            advanceSourceOrFail()
        }
    }

    fun togglePlayPause() {
        controlTick++
        val mp = playerHolder[0]
        val fb = fallbackHolder[0]
        if (fb != null && isPrepared) {
            val next = !fb.isPlaying()
            fb.setPlaying(next)
            isPlaying = next
            if (!next) showControls = true else hasStartedOnce = true
        } else if (mp != null && isPrepared) {
            if (mp.isPlaying) {
                runCatching { mp.pause() }
                isPlaying = false
                showControls = true
            } else {
                applySpeedAndMute(mp)
                runCatching { mp.start() }
                isPlaying = true
                hasStartedOnce = true
            }
        } else if (!hasStartedOnce) {
            hasStartedOnce = true
        }
    }

    // 切离当前页时自动暂停
    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage) {
            runCatching {
                playerHolder[0]?.let { mp ->
                    if (mp.isPlaying) mp.pause()
                }
            }
            fallbackHolder[0]?.setPlaying(false)
            isPlaying = false
            showControls = true
        }
    }

    // 播放中定时更新进度条（250ms 刷新一次，极低开销）
    LaunchedEffect(isPlaying, isPrepared, isScrubbing) {
        while (isPlaying && isPrepared) {
            if (!isScrubbing) {
                val fb = fallbackHolder[0]
                val mp = playerHolder[0]
                if (fb != null) {
                    positionMs = fb.currentPositionMs().coerceIn(0L, durationMs.coerceAtLeast(1L))
                } else if (mp != null) {
                    val cur = runCatching { mp.currentPosition.toLong() }.getOrDefault(positionMs)
                    positionMs = cur.coerceIn(0L, durationMs.coerceAtLeast(1L))
                }
            }
            delay(250L)
        }
    }

    // 播放中 3 秒无交互自动隐藏底部控制栏
    LaunchedEffect(isPlaying, showControls, controlTick, isScrubbing) {
        if (isPlaying && showControls && !isScrubbing) {
            delay(3000L)
            showControls = false
        }
    }

    DisposableEffect(videoPath) {
        onDispose {
            safeRelease()
        }
    }

    val tapInteraction = remember { MutableInteractionSource() }

    // 候选流地址切换或重试时在既有 Surface 上无缝重连播放
    LaunchedEffect(hasStartedOnce, activeSourceUrl, retryNonce, isError) {
        if (hasStartedOnce && !isError && !activeSourceUrl.isNullOrBlank()) {
            val surf = surfaceHolder[0]
            if (surf != null && surf.isValid) {
                prepareMediaPlayer(surf, activeSourceUrl)
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = tapInteraction,
                indication = null
            ) {
                if (!hasStartedOnce && !isError) {
                    hasStartedOnce = true
                    showControls = true
                    controlTick++
                } else {
                    showControls = !showControls
                    if (showControls) controlTick++
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (hasStartedOnce && !isError) {
            val (fitW, fitH) = computeFitVideoBox(
                containerWidth = maxWidth.value,
                containerHeight = maxHeight.value,
                videoAspect = videoAspect
            )
            AndroidView(
                modifier = Modifier.size(width = fitW.dp, height = fitH.dp),
                factory = { ctx ->
                    TextureView(ctx).apply {
                        isOpaque = false
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                safeRelease()
                                val surface = Surface(st)
                                surfaceHolder[0] = surface
                                val url = activeSourceUrl
                                if (!url.isNullOrBlank()) {
                                    prepareMediaPlayer(surface, url)
                                } else if (isRemoteAlist) {
                                    isBuffering = true
                                    onRequestRefreshAlist?.invoke()
                                }
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                safeRelease()
                                isPrepared = false
                                isPlaying = false
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                    }
                }
            )
        }

        // 未起播或远程流首帧缓冲前展示清晰封面帧（不加模糊遮罩）
        if (!hasStartedOnce || (!isPrepared && !isError)) {
            val coverData = remember(isRemoteAlist, posterUrl, videoPath) {
                if (isRemoteAlist) posterUrl?.takeIf { it.isNotBlank() } else videoPath
            }
            if (!coverData.isNullOrBlank()) {
                AsyncImage(
                    model = remember(coverData, alistUrl, alistToken, isRemoteAlist) {
                        coil.request.ImageRequest.Builder(context)
                            .data(coverData)
                            .size(1280)
                            .apply {
                                if (isRemoteAlist && alistToken.isNotBlank() &&
                                    com.example.albumassistant.data.service.AlistService.isSameHost(alistUrl, coverData)
                                ) {
                                    addHeader("Authorization", alistToken)
                                }
                                if (com.example.albumassistant.data.service.AlistService.isBaiduHost(coverData)) {
                                    addHeader("User-Agent", "pan.baidu.com")
                                }
                            }
                            .crossfade(true)
                            .build()
                    },
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        }

        // 全屏模式顶部极简视频栏（仅返回退出全屏 + 视频标题，绝不出现图片 1:1 / 放大 / 旋转按钮）
        if (isFullscreen) {
            AnimatedVisibility(
                visible = (showControls || !isPlaying || isError),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = {
                            controlTick++
                            onToggleFullscreen()
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (strings.isEnglish) "Exit fullscreen" else "退出全屏",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = videoPath.substringAfterLast('/'),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 加载/网络缓冲指示器
        if (hasStartedOnce && (!isPrepared || isBuffering) && !isError) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(36.dp)
            )
        }

        // 中心大播放/暂停按钮（未起播、暂停或显控时显示，起播缓冲中不遮挡转圈）
        AnimatedVisibility(
            visible = (!hasStartedOnce || !isPlaying || showControls || isError) && !(hasStartedOnce && !isPrepared && !isError),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = {
                        if (isError) {
                            candidateIndex = 0
                            didRefreshAlist = false
                            triedCodecFallback[0] = false
                            isError = false
                            isPrepared = false
                            hasStartedOnce = true
                            onRequestRefreshAlist?.invoke()
                            retryNonce++
                        } else togglePlayPause()
                    },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    border = BorderStroke(1.4.dp, Color.White.copy(alpha = 0.78f))
                ) {
                    Box(
                        modifier = Modifier.size(62.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
                if (isError) {
                    Surface(
                        onClick = onOpenExternal,
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.72f)
                    ) {
                        Text(
                            text = if (strings.isEnglish) {
                                "Stream failed · Tap play to retry or open externally"
                            } else {
                                "直连播放失败 · 点播重试或点此外部播放器打开"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // 底部现代渐变控制条（进度条 + 时间 + 静音 + 倍速 + 全屏切换）
        AnimatedVisibility(
            visible = (showControls || !isPlaying) && !isError,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                        )
                    )
                    .then(if (isFullscreen) Modifier.navigationBarsPadding() else Modifier)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (durationMs > 0L) {
                    val fraction = if (isScrubbing) {
                        scrubFraction
                    } else {
                        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    }
                    Slider(
                        value = fraction,
                        onValueChange = { v ->
                            isScrubbing = true
                            scrubFraction = v
                            controlTick++
                        },
                        onValueChangeFinished = {
                            val targetMs = (scrubFraction * durationMs).toLong().coerceIn(0L, durationMs)
                            positionMs = targetMs
                            fallbackHolder[0]?.seekTo(targetMs)
                            runCatching { playerHolder[0]?.seekTo(targetMs.toInt()) }
                            isScrubbing = false
                            controlTick++
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = { togglePlayPause() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        val shownPos = if (isScrubbing) (scrubFraction * durationMs).toLong() else positionMs
                        Text(
                            text = if (durationMs > 0L) {
                                "${formatVideoTime(shownPos)} / ${formatVideoTime(durationMs)}"
                            } else {
                                if (strings.isEnglish) "Tap to play" else "点按播放"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // 倍速切换
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && isPrepared) {
                            Surface(
                                onClick = {
                                    controlTick++
                                    playbackSpeed = when {
                                        playbackSpeed < 0.9f -> 1f
                                        playbackSpeed < 1.3f -> 1.5f
                                        playbackSpeed < 1.8f -> 2f
                                        else -> 0.5f
                                    }
                                    fallbackHolder[0]?.setSpeed(playbackSpeed)
                                    playerHolder[0]?.let { applySpeedAndMute(it) }
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = if (playbackSpeed == 1f) "1.0x" else "${playbackSpeed}x",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }

                        // 静音切换
                        IconButton(
                            onClick = {
                                controlTick++
                                isMuted = !isMuted
                                fallbackHolder[0]?.setMuted(isMuted)
                                playerHolder[0]?.let { applySpeedAndMute(it) }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        // 外部播放器打开
                        IconButton(
                            onClick = onOpenExternal,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // 沉浸全屏切换
                        IconButton(
                            onClick = {
                                controlTick++
                                onToggleFullscreen()
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatVideoTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}
