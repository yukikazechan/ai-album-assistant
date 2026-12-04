package com.example.albumassistant.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.albumassistant.data.service.AnimatedImageTranscoder
import com.example.albumassistant.data.service.CropAspectPreset
import com.example.albumassistant.data.service.ImageDecodeCompat
import com.example.albumassistant.data.service.ImageEditSpec
import com.example.albumassistant.data.service.ImageFilterPreset
import com.example.albumassistant.data.service.ImageTransformService
import com.example.albumassistant.data.service.MediaDimensionProber
import com.example.albumassistant.data.service.SupportedImageFormats
import com.example.albumassistant.data.service.TargetImageFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 单图编辑 / 交互式框选裁剪 / 格式转换 / 视频转动图一体化面板
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageEditConvertSheet(
    sourcePath: String,
    sourceName: String,
    sourceSizeBytes: Long,
    isProcessing: Boolean,
    onDismiss: () -> Unit,
    onApply: (
        targetFormat: TargetImageFormat,
        quality: Int,
        lossless: Boolean,
        edit: ImageEditSpec,
        replaceOriginal: Boolean,
        videoAnimOptions: AnimatedImageTranscoder.VideoToAnimatedOptions
    ) -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableIntStateOf(0) } // 0=格式转换, 1=裁剪旋转, 2=滤镜调色

    val sourceExt = remember(sourceName) {
        sourceName.substringAfterLast('.', "").lowercase()
    }
    val isVideoSource = remember(sourceName, sourcePath) {
        SupportedImageFormats.isVideoName(sourceName) || SupportedImageFormats.isVideoName(sourcePath)
    }
    // 严格按真实文件头检测是否为多帧动图，绝不对静态 JXL/WebP/AVIF/PNG 或视频误显动图文案
    val actualMediaKind = rememberMediaKindBadge(
        path = sourcePath,
        name = sourceName,
        isVideo = isVideoSource,
        size = sourceSizeBytes
    )
    val isActualAnimatedImage = !isVideoSource && actualMediaKind.isAnimated

    // 零内存探测原图真实分辨率，用于实时显示精确裁剪与最大长边输出尺寸
    var sourceRes by remember(sourcePath) { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(sourcePath, isVideoSource) {
        sourceRes = withContext(Dispatchers.IO) {
            MediaDimensionProber.probe(sourcePath, isVideo = isVideoSource)?.let { it.width to it.height }
        }
    }

    val availableFormats = remember(isVideoSource) {
        if (isVideoSource) {
            listOf(TargetImageFormat.JXL, TargetImageFormat.WEBP, TargetImageFormat.AVIF, TargetImageFormat.GIF)
        } else {
            TargetImageFormat.entries.toList()
        }
    }
    var targetFormat by remember(sourcePath, isVideoSource) {
        mutableStateOf(if (isVideoSource) TargetImageFormat.JXL else TargetImageFormat.KEEP_ORIGINAL)
    }
    val resolvedFormat = remember(targetFormat, sourceExt, isVideoSource) {
        if (isVideoSource && targetFormat == TargetImageFormat.KEEP_ORIGINAL) TargetImageFormat.JXL
        else TargetImageFormat.resolveForSource(targetFormat, sourceExt)
    }
    var quality by remember(sourcePath, isVideoSource) { mutableFloatStateOf(resolvedFormat.defaultQuality.toFloat()) }
    var lossless by remember(sourcePath) { mutableStateOf(false) }
    var replaceOriginal by remember(sourcePath) { mutableStateOf(false) }

    // 视频转动图自由参数（fps: 0=原帧率 或 1~60；maxSec: 0=完整视频 或任意秒数；maxSide: 0=原尺寸 或自定义长边）
    var videoMeta by remember(sourcePath, isVideoSource) {
        mutableStateOf<AnimatedImageTranscoder.VideoProbeMetadata?>(null)
    }
    var routingSuggestion by remember(sourcePath, isVideoSource) {
        mutableStateOf<AnimatedImageTranscoder.ContentRoutingSuggestion?>(null)
    }
    var videoFps by remember(sourcePath) { mutableIntStateOf(0) } // 默认跟随源视频原帧率
    var videoMaxSec by remember(sourcePath) { mutableIntStateOf(0) } // 默认完整视频不截断
    var videoMaxSide by remember(sourcePath) { mutableIntStateOf(720) }
    var enableAdaptiveVfr by remember(sourcePath) { mutableStateOf(true) }
    var enableGifDedither by remember(sourcePath) { mutableStateOf(true) }
    var autoRouteFormat by remember(sourcePath) { mutableStateOf(false) }

    LaunchedEffect(sourcePath, isVideoSource) {
        if (isVideoSource) {
            val file = File(sourcePath)
            videoMeta = withContext(Dispatchers.IO) {
                AnimatedImageTranscoder.probeVideoMetadata(file)
            }
            val suggestion = withContext(Dispatchers.Default) {
                AnimatedImageTranscoder.analyzeVideoContentRouting(file)
            }
            routingSuggestion = suggestion
            // 按画面特征默认选中最优动图格式（实拍→帧间 AVIF，录屏/UI→动态 JXL）
            if (suggestion != null) {
                targetFormat = suggestion.recommendedFormat
                quality = suggestion.recommendedFormat.defaultQuality.toFloat()
            }
        } else {
            videoMeta = null
            routingSuggestion = null
        }
    }

    // 几何与真实交互裁剪状态
    var rotateDegrees by remember { mutableIntStateOf(0) }
    var flipH by remember { mutableStateOf(false) }
    var flipV by remember { mutableStateOf(false) }
    var cropAspect by remember { mutableStateOf(CropAspectPreset.ORIGINAL) }
    var cropLeft by remember { mutableFloatStateOf(0f) }
    var cropTop by remember { mutableFloatStateOf(0f) }
    var cropRight by remember { mutableFloatStateOf(1f) }
    var cropBottom by remember { mutableFloatStateOf(1f) }
    var maxSide by remember { mutableIntStateOf(0) }

    // 滤镜调色状态
    var filterPreset by remember { mutableStateOf(ImageFilterPreset.NONE) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }

    // 涂鸦 / 荧光笔 / 箭头 / 方框 / 文字 / 马赛克进阶标注状态
    var markups by remember { mutableStateOf<List<com.example.albumassistant.data.service.ImageMarkupOp>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<com.example.albumassistant.data.service.ImageMarkupOp>>(emptyList()) }
    var activeMarkupTool by remember { mutableStateOf(com.example.albumassistant.data.service.MarkupTool.PEN) }
    var activeMarkupColor by remember { mutableIntStateOf(MARKUP_COLOR_PALETTE.first()) }
    var activeStrokeFraction by remember { mutableFloatStateOf(0.012f) }
    var activeTextScale by remember { mutableFloatStateOf(1.0f) }
    var activeTextBg by remember { mutableStateOf(true) }
    var showFullscreenMarkup by remember { mutableStateOf(false) }

    val editSpec = remember(
        rotateDegrees, flipH, flipV, cropAspect,
        cropLeft, cropTop, cropRight, cropBottom,
        maxSide, brightness, contrast, saturation, filterPreset, markups
    ) {
        ImageEditSpec(
            rotateDegrees = rotateDegrees,
            flipHorizontal = flipH,
            flipVertical = flipV,
            cropAspect = cropAspect,
            cropLeft = cropLeft,
            cropTop = cropTop,
            cropRight = cropRight,
            cropBottom = cropBottom,
            maxSide = maxSide,
            brightness = brightness,
            contrast = contrast,
            saturation = saturation,
            filterPreset = filterPreset,
            markups = markups
        )
    }

    var basePreviewBitmap by remember(sourcePath) { mutableStateOf<Bitmap?>(null) }
    var uncroppedPreviewBitmap by remember(sourcePath) { mutableStateOf<Bitmap?>(null) }
    var renderedPreviewBitmap by remember(sourcePath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(sourcePath, isVideoSource) {
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(sourcePath)
                if (!f.exists()) null
                else if (isVideoSource) {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(f.absolutePath)
                        val frame = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                            retriever.getScaledFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720)
                        } else {
                            retriever.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        }
                        frame?.let {
                            if (it.config != Bitmap.Config.ARGB_8888) {
                                val c = it.copy(Bitmap.Config.ARGB_8888, false)
                                if (!it.isRecycled) it.recycle()
                                c
                            } else it
                        }
                    } finally {
                        runCatching { retriever.release() }
                    }
                } else {
                    ImageDecodeCompat.decodeBitmapFromFile(f, maxSide = 720)
                }
            }.getOrNull()
        }
        basePreviewBitmap?.let { if (!it.isRecycled) it.recycle() }
        basePreviewBitmap = decoded
    }

    // 1. 生成旋转/翻转/调色后的未裁剪预览底图（供「裁剪旋转」页交互式框选）
    val uncroppedSpec = remember(rotateDegrees, flipH, flipV, brightness, contrast, saturation, filterPreset) {
        ImageEditSpec(
            rotateDegrees = rotateDegrees,
            flipHorizontal = flipH,
            flipVertical = flipV,
            brightness = brightness,
            contrast = contrast,
            saturation = saturation,
            filterPreset = filterPreset
        )
    }
    LaunchedEffect(basePreviewBitmap, uncroppedSpec) {
        val base = basePreviewBitmap ?: return@LaunchedEffect
        val uncropped = withContext(Dispatchers.Default) {
            runCatching { ImageTransformService.applyEditsToBitmap(base, uncroppedSpec) }.getOrNull()
        }
        val old = uncroppedPreviewBitmap
        uncroppedPreviewBitmap = uncropped
        if (old != null && old !== base && old !== uncropped && old !== renderedPreviewBitmap && !old.isRecycled) {
            old.recycle()
        }
    }

    // 2. 生成含实时裁剪结果的完整预览图（供「格式转换」「滤镜调色」页所见即所得预览）
    LaunchedEffect(basePreviewBitmap, editSpec) {
        val base = basePreviewBitmap ?: return@LaunchedEffect
        val previewEdit = editSpec.copy(maxSide = 0)
        val rendered = withContext(Dispatchers.Default) {
            runCatching { ImageTransformService.applyEditsToBitmap(base, previewEdit) }.getOrNull()
        }
        val old = renderedPreviewBitmap
        renderedPreviewBitmap = rendered
        if (old != null && old !== base && old !== rendered && old !== uncroppedPreviewBitmap && !old.isRecycled) {
            old.recycle()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val base = basePreviewBitmap
            val unc = uncroppedPreviewBitmap
            val ren = renderedPreviewBitmap
            if (ren != null && ren !== base && ren !== unc && !ren.isRecycled) ren.recycle()
            if (unc != null && unc !== base && !unc.isRecycled) unc.recycle()
            if (base != null && !base.isRecycled) base.recycle()
        }
    }

    // 计算当前旋转 + 裁剪后的实时有效宽高与最终输出分辨率
    val rotatedSrcDims = remember(sourceRes, basePreviewBitmap, rotateDegrees) {
        val rawW = sourceRes?.first ?: basePreviewBitmap?.width ?: 0
        val rawH = sourceRes?.second ?: basePreviewBitmap?.height ?: 0
        val swap = ((rotateDegrees % 180) + 180) % 180 == 90
        if (swap) rawH to rawW else rawW to rawH
    }
    val croppedOutputDims = remember(rotatedSrcDims, cropLeft, cropTop, cropRight, cropBottom) {
        val (rw, rh) = rotatedSrcDims
        if (rw <= 0 || rh <= 0) 0 to 0
        else {
            val cw = (rw * (cropRight - cropLeft).coerceIn(0.05f, 1f)).roundToInt().coerceAtLeast(2)
            val ch = (rh * (cropBottom - cropTop).coerceIn(0.05f, 1f)).roundToInt().coerceAtLeast(2)
            cw to ch
        }
    }
    val effectiveLongEdgeSetting = if (isVideoSource) videoMaxSide else maxSide
    val finalOutputDims = remember(croppedOutputDims, effectiveLongEdgeSetting) {
        val (cw, ch) = croppedOutputDims
        if (cw <= 0 || ch <= 0) 0 to 0
        else if (effectiveLongEdgeSetting > 0 && maxOf(cw, ch) > effectiveLongEdgeSetting) {
            val scale = effectiveLongEdgeSetting.toFloat() / maxOf(cw, ch).toFloat()
            (cw * scale).roundToInt().coerceAtLeast(2) to (ch * scale).roundToInt().coerceAtLeast(2)
        } else cw to ch
    }

    // 将比例预设应用到交互式裁剪框
    fun applyAspectPresetToCropBox(preset: CropAspectPreset) {
        cropAspect = preset
        val targetRatio = preset.ratio
        if (targetRatio == null) {
            cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
            return
        }
        val imgW = (uncroppedPreviewBitmap?.width ?: rotatedSrcDims.first).coerceAtLeast(1).toFloat()
        val imgH = (uncroppedPreviewBitmap?.height ?: rotatedSrcDims.second).coerceAtLeast(1).toFloat()
        val imgRatio = imgW / imgH
        if (imgRatio > targetRatio) {
            val normW = (targetRatio / imgRatio).coerceIn(0.1f, 1f)
            val pad = (1f - normW) * 0.5f
            cropLeft = pad; cropRight = 1f - pad; cropTop = 0f; cropBottom = 1f
        } else {
            val normH = (imgRatio / targetRatio).coerceIn(0.1f, 1f)
            val pad = (1f - normH) * 0.5f
            cropLeft = 0f; cropRight = 1f; cropTop = pad; cropBottom = 1f - pad
        }
    }

    val stageHeight by animateDpAsState(
        targetValue = when (activeTab) {
            1 -> 244.dp
            3 -> 276.dp
            else -> 196.dp
        },
        animationSpec = tween(180),
        label = "previewStageHeight"
    )

    // 转换前实时预计输出体积：先即时计算启发式预估，再对静态图异步执行轻量实样编码校准
    val context = LocalContext.current
    val heuristicSizeEstimate = remember(
        sourceSizeBytes, sourceExt, targetFormat, quality, lossless,
        rotatedSrcDims, finalOutputDims, isVideoSource, isActualAnimatedImage, videoMeta, videoFps, videoMaxSide,
        videoMaxSec, enableAdaptiveVfr
    ) {
        ImageTransformService.estimateConvertedSize(
            beforeBytes = sourceSizeBytes,
            sourceExt = sourceExt,
            targetFormat = targetFormat,
            quality = quality.roundToInt(),
            lossless = lossless,
            sourceWidth = rotatedSrcDims.first,
            sourceHeight = rotatedSrcDims.second,
            outputWidth = finalOutputDims.first,
            outputHeight = finalOutputDims.second,
            isVideoSource = isVideoSource,
            videoDurationMs = videoMeta?.durationMs ?: 0L,
            videoFps = if (videoFps > 0) videoFps else (videoMeta?.sourceFps ?: 15),
            videoMaxSide = videoMaxSide,
            videoMaxSec = videoMaxSec,
            enableAdaptiveVfr = enableAdaptiveVfr,
            isAnimatedImage = isActualAnimatedImage
        )
    }
    var probedSizeEstimate by remember(sourcePath) {
        mutableStateOf<com.example.albumassistant.data.service.ConversionSizeEstimate?>(null)
    }
    var isProbingSize by remember(sourcePath) { mutableStateOf(false) }

    LaunchedEffect(
        sourcePath, targetFormat, quality, lossless, editSpec,
        rotatedSrcDims, finalOutputDims, isVideoSource, isActualAnimatedImage, renderedPreviewBitmap
    ) {
        if (isVideoSource || isActualAnimatedImage) {
            probedSizeEstimate = null
            isProbingSize = false
            return@LaunchedEffect
        }
        probedSizeEstimate = null
        kotlinx.coroutines.delay(200L)
        isProbingSize = true
        try {
            val probed = ImageTransformService.probeStaticConversionEstimate(
                context = context,
                sourcePath = sourcePath,
                beforeBytes = sourceSizeBytes,
                targetFormat = targetFormat,
                quality = quality.roundToInt(),
                lossless = lossless,
                edit = editSpec,
                sourceWidth = rotatedSrcDims.first,
                sourceHeight = rotatedSrcDims.second,
                outputWidth = finalOutputDims.first,
                outputHeight = finalOutputDims.second,
                previewBitmap = renderedPreviewBitmap
            )
            probedSizeEstimate = probed
        } finally {
            isProbingSize = false
        }
    }
    val liveSizeEstimate = probedSizeEstimate ?: heuristicSizeEstimate
    val estimateStatusHint = when {
        isVideoSource -> null
        isActualAnimatedImage -> {
            val keepsAnim = resolvedFormat == TargetImageFormat.AVIF ||
                resolvedFormat == TargetImageFormat.JXL ||
                resolvedFormat == TargetImageFormat.WEBP ||
                resolvedFormat == TargetImageFormat.GIF
            if (keepsAnim) (if (isEn) "Multi-frame est." else "多帧动图预估")
            else (if (isEn) "1st frame static" else "仅导出首帧静图")
        }
        isProbingSize -> if (isEn) "Sampling..." else "实样测算中..."
        probedSizeEstimate != null -> if (isEn) "Sampled" else "实样测算"
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 固定高度稳态顶栏：重置按钮始终占位但按需显隐，彻底消除容器宽度与高度跳动
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (isVideoSource) {
                            if (isEn) "Video to Animated" else "视频转动态图"
                        } else {
                            if (isEn) "Edit & Convert" else "编辑与转换"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$sourceName · ${ImageTransformService.formatBytesShort(sourceSizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val canReset = editSpec.hasVisualEdit
                Surface(
                    onClick = {
                        if (canReset) {
                            rotateDegrees = 0
                            flipH = false
                            flipV = false
                            cropAspect = CropAspectPreset.ORIGINAL
                            cropLeft = 0f
                            cropTop = 0f
                            cropRight = 1f
                            cropBottom = 1f
                            maxSide = 0
                            filterPreset = ImageFilterPreset.NONE
                            brightness = 0f
                            contrast = 1f
                            saturation = 1f
                            markups = emptyList()
                            redoStack = emptyList()
                        }
                    },
                    enabled = canReset,
                    modifier = Modifier
                        .width(74.dp)
                        .height(34.dp)
                        .alpha(if (canReset) 1f else 0f),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = if (isEn) "Reset" else "重置",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // 预览舞台：裁剪页直接启用真实交互式拖拽裁剪框，其余页展示最终裁剪效果
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(stageHeight)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center
            ) {
                val displayBmp = if (activeTab == 1) {
                    uncroppedPreviewBitmap ?: basePreviewBitmap
                } else {
                    renderedPreviewBitmap ?: basePreviewBitmap
                }
                if (displayBmp != null && !displayBmp.isRecycled) {
                    if (activeTab == 1) {
                        InteractiveCropPreviewStage(
                            bitmap = displayBmp,
                            cropLeft = cropLeft,
                            cropTop = cropTop,
                            cropRight = cropRight,
                            cropBottom = cropBottom,
                            aspectRatioLock = cropAspect.ratio,
                            onCropChange = { l, t, r, b ->
                                cropLeft = l
                                cropTop = t
                                cropRight = r
                                cropBottom = b
                            }
                        )
                    } else if (activeTab == 3 && !isVideoSource) {
                        InteractiveMarkupPreviewStage(
                            bitmap = displayBmp,
                            activeTool = activeMarkupTool,
                            activeColorArgb = activeMarkupColor,
                            strokeFraction = activeStrokeFraction,
                            textScale = activeTextScale,
                            textHasBackground = activeTextBg,
                            isEn = isEn,
                            onCommitMarkup = { op ->
                                markups = markups + op
                                redoStack = emptyList()
                            },
                            modifier = Modifier.padding(4.dp)
                        )
                    } else {
                        Image(
                            bitmap = displayBmp.asImageBitmap(),
                            contentDescription = sourceName,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Fit
                        )
                    }
                } else {
                    TileGridLoadingBackdrop(
                        isJxl = true,
                        gridCount = 3,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // 右上角紧凑状态胶囊
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                ) {
                    val formatBadge = when {
                        activeTab == 1 && croppedOutputDims.first > 0 -> {
                            "${croppedOutputDims.first}×${croppedOutputDims.second}"
                        }
                        isVideoSource -> {
                            val prefix = if (isEn) "Anim ${resolvedFormat.shortLabel}" else "动态 ${resolvedFormat.shortLabel}"
                            val effFps = if (videoFps <= 0) (videoMeta?.sourceFps ?: 30) else videoFps
                            val durLbl = if (videoMaxSec <= 0) {
                                val srcSec = videoMeta?.let { String.format(java.util.Locale.US, "%.1fs", it.durationMs / 1000.0) }
                                if (srcSec != null) (if (isEn) "Full $srcSec" else "完整 $srcSec") else (if (isEn) "Full" else "完整")
                            } else "${videoMaxSec}s"
                            "$prefix · ${effFps}fps · $durLbl"
                        }
                        targetFormat == TargetImageFormat.KEEP_ORIGINAL -> {
                            val orig = if (isEn) "Keep ${resolvedFormat.shortLabel}" else "保持 ${resolvedFormat.shortLabel}"
                            if (lossless && resolvedFormat.supportsLossless) "$orig · ${if (isEn) "Lossless" else "无损"}"
                            else if (resolvedFormat == TargetImageFormat.PNG || resolvedFormat == TargetImageFormat.GIF) orig
                            else "$orig · Q${quality.roundToInt()}"
                        }
                        lossless && resolvedFormat.supportsLossless -> "${resolvedFormat.shortLabel} · ${if (isEn) "Lossless" else "无损"}"
                        resolvedFormat == TargetImageFormat.PNG || resolvedFormat == TargetImageFormat.GIF -> resolvedFormat.shortLabel
                        else -> "${resolvedFormat.shortLabel} · Q${quality.roundToInt()}"
                    }
                    Text(
                        text = formatBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // 4 项分段切换：格式 / 裁剪 / 滤镜 / 涂鸦标注（视频源隐藏涂鸦标注）
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabs = buildList {
                        add(Triple(0, Icons.Default.Transform, if (isEn) "Format" else "格式"))
                        add(Triple(1, Icons.Default.Crop, if (isEn) "Crop" else "裁剪"))
                        add(Triple(2, Icons.Default.Tune, if (isEn) "Filter" else "滤镜"))
                        if (!isVideoSource) {
                            add(Triple(3, Icons.Default.Brush, if (isEn) "Markup" else "标注"))
                        }
                    }
                    tabs.forEach { (idx, icon, title) ->
                        val selected = activeTab == idx
                        Surface(
                            onClick = { activeTab = idx },
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = activeTab,
                transitionSpec = { fadeIn(tween(130)) togetherWith fadeOut(tween(90)) },
                label = "editor_tab_content"
            ) { tab ->
                when (tab) {
                    0 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (isVideoSource) {
                                if (isEn) "Animated format" else "动图格式"
                            } else {
                                if (isEn) "Output format" else "目标格式"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            availableFormats.forEach { fmt ->
                                val selected = targetFormat == fmt
                                val chipLabel = when {
                                    isVideoSource -> if (fmt == TargetImageFormat.GIF) "GIF" else (if (isEn) "Anim ${fmt.shortLabel}" else "动态 ${fmt.shortLabel}")
                                    fmt == TargetImageFormat.KEEP_ORIGINAL -> if (isEn) "Keep (${resolvedFormat.shortLabel})" else "原格式(${sourceExt.uppercase().ifBlank { "原" }})"
                                    else -> fmt.shortLabel
                                }
                                Surface(
                                    onClick = {
                                        targetFormat = fmt
                                        val effective = TargetImageFormat.resolveForSource(fmt, sourceExt)
                                        quality = effective.defaultQuality.toFloat()
                                        if (!effective.supportsLossless) lossless = false
                                    },
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                ) {
                                    Text(
                                        text = chipLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        if (isVideoSource) {
                            routingSuggestion?.let { suggestion ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f))
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = if (isEn) "Recommended: ${suggestion.recommendedFormat.shortLabel}" else "推荐格式：动态 ${suggestion.recommendedFormat.shortLabel}",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            Text(
                                                text = if (isEn) suggestion.reasonEn else suggestion.reasonZh,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                            )
                                        }
                                        if (targetFormat != suggestion.recommendedFormat) {
                                            Surface(
                                                onClick = {
                                                    targetFormat = suggestion.recommendedFormat
                                                    quality = suggestion.recommendedFormat.defaultQuality.toFloat()
                                                },
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.primary
                                            ) {
                                                Text(
                                                    text = if (isEn) "Apply" else "采纳",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            val detectedFps = videoMeta?.sourceFps ?: 30
                            val detectedDurSec = videoMeta?.durationSecCeil ?: 15
                            val videoPlan = remember(videoMeta, videoFps, videoMaxSec) {
                                AnimatedImageTranscoder.computeVideoFramePlan(
                                    videoDurationMs = videoMeta?.durationMs ?: 0L,
                                    sourceFps = detectedFps,
                                    options = AnimatedImageTranscoder.VideoToAnimatedOptions(
                                        fps = videoFps,
                                        maxDurationSec = videoMaxSec,
                                        maxSide = videoMaxSide,
                                        enableDedither = enableGifDedither,
                                        enableAdaptiveVfr = enableAdaptiveVfr,
                                        autoRouteFormat = autoRouteFormat
                                    )
                                )
                            }

                            PrecisionVideoParamEditor(
                                title = if (isEn) "Frame rate (1–60 fps)" else "帧率（最高 60 fps）",
                                trailingSummary = if (videoFps <= 0) {
                                    if (isEn) "Source ${detectedFps}fps" else "原帧率 ${detectedFps}fps"
                                } else {
                                    "${videoFps} fps"
                                },
                                currentValue = videoFps,
                                zeroLabel = if (isEn) "Auto" else "原帧率",
                                unitSuffix = "fps",
                                sliderMin = 1,
                                sliderMax = 60,
                                fallbackWhenZero = detectedFps,
                                stepDelta = 1,
                                maxInputValue = 60,
                                presets = listOf(
                                    0 to (if (isEn) "Source" else "原帧率"),
                                    15 to "15",
                                    24 to "24",
                                    30 to "30",
                                    60 to "60"
                                ),
                                onValueChange = { videoFps = it.coerceIn(0, 60) }
                            )

                            PrecisionVideoParamEditor(
                                title = if (isEn) "Duration" else "截取时长",
                                trailingSummary = buildString {
                                    if (videoMaxSec <= 0) {
                                        append(if (isEn) "Full video" else "完整视频")
                                    } else {
                                        append(if (isEn) "${videoMaxSec}s" else "${videoMaxSec} 秒")
                                    }
                                    append(" · ")
                                    append(if (isEn) "~${videoPlan.frameCount} frames" else "约 ${videoPlan.frameCount} 帧")
                                },
                                currentValue = videoMaxSec,
                                zeroLabel = if (isEn) "Full" else "完整",
                                unitSuffix = if (isEn) "s" else "秒",
                                sliderMin = 1,
                                sliderMax = maxOf(60, detectedDurSec).coerceAtMost(300),
                                fallbackWhenZero = detectedDurSec,
                                stepDelta = 1,
                                maxInputValue = 3600,
                                presets = listOf(
                                    0 to (if (isEn) "Full" else "完整视频"),
                                    5 to (if (isEn) "5s" else "5秒"),
                                    10 to (if (isEn) "10s" else "10秒"),
                                    30 to (if (isEn) "30s" else "30秒"),
                                    60 to (if (isEn) "60s" else "60秒")
                                ),
                                onValueChange = { videoMaxSec = it.coerceAtLeast(0) }
                            )

                            val vidSrcMax = maxOf(croppedOutputDims.first, croppedOutputDims.second).coerceAtLeast(1080)
                            PrecisionMaxSideEditor(
                                title = if (isEn) "Max long edge" else "最大长边",
                                currentPx = videoMaxSide,
                                allowOriginalZero = true,
                                sourceMaxSide = vidSrcMax,
                                sliderMinPx = 240,
                                sliderMaxPx = vidSrcMax.coerceAtMost(4096),
                                presets = listOf(
                                    0 to (if (isEn) "Original" else "原尺寸"),
                                    480 to "480",
                                    720 to "720",
                                    1080 to "1080",
                                    1440 to "1440"
                                ),
                                outputDims = finalOutputDims,
                                isEnglish = isEn,
                                onValueChange = { videoMaxSide = it.coerceAtLeast(0) }
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        if (isEn) "Adaptive Frame Rate" else "动态抽帧",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        if (isEn) "Merge static frames while preserving duration" else "合并静止重复帧，保持原时长并缩小体积",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(checked = enableAdaptiveVfr, onCheckedChange = { enableAdaptiveVfr = it })
                            }
                        } else if (isActualAnimatedImage) {
                            val animSupported = resolvedFormat.supportsAnimation
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (animSupported) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                            ) {
                                Text(
                                    text = if (animSupported) {
                                        if (isEn) "Multi-frame animation preserved (${actualMediaKind.badgeLabel(true)})"
                                        else "检测到${actualMediaKind.badgeLabel(false)}，导出将保留多帧动画"
                                    } else {
                                        if (isEn) "${resolvedFormat.shortLabel} outputs still frame only"
                                        else "${resolvedFormat.shortLabel} 仅支持静态单帧"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (animSupported) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            if (animSupported && !lossless) {
                                if (sourceExt == "gif") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                if (isEn) "GIF De-dither" else "GIF 去噪",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                if (isEn) "Reduce 256-color grain for smaller output" else "减少 256 色颗粒，显著缩小导出体积",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(checked = enableGifDedither, onCheckedChange = { enableGifDedither = it })
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            if (isEn) "Adaptive Frame Rate" else "动态抽帧",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            if (isEn) "Merge duplicate frames, keep duration" else "合并重复帧，保持原播放时长",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(checked = enableAdaptiveVfr, onCheckedChange = { enableAdaptiveVfr = it })
                                }
                            }
                        }

                        if (resolvedFormat.supportsLossless && resolvedFormat != TargetImageFormat.PNG && resolvedFormat != TargetImageFormat.GIF) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(if (isEn) "Lossless" else "无损编码", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    if (!isVideoSource && resolvedFormat == TargetImageFormat.JXL && (sourceExt == "jpg" || sourceExt == "jpeg")) {
                                        Text(
                                            if (isEn) "Bit-exact JPG fast transcode" else "JPG 原生无损直转",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(checked = lossless, onCheckedChange = { lossless = it })
                            }
                        }

                        if (!lossless && resolvedFormat != TargetImageFormat.PNG && resolvedFormat != TargetImageFormat.GIF) {
                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(if (isEn) "Quality" else "画质", style = MaterialTheme.typography.bodyMedium)
                                    Text("${quality.roundToInt()}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                }
                                Slider(
                                    value = quality,
                                    onValueChange = { quality = it },
                                    valueRange = 50f..100f
                                )
                            }
                        }

                        if (!isVideoSource) {
                            val srcMax = maxOf(croppedOutputDims.first, croppedOutputDims.second).coerceAtLeast(4096)
                            PrecisionMaxSideEditor(
                                title = if (isEn) "Max long edge" else "最大长边",
                                currentPx = maxSide,
                                allowOriginalZero = true,
                                sourceMaxSide = srcMax,
                                sliderMinPx = 320,
                                sliderMaxPx = srcMax.coerceAtMost(16384),
                                presets = listOf(
                                    0 to (if (isEn) "Original" else "原尺寸"),
                                    4096 to "4096",
                                    2560 to "2560",
                                    1920 to "1920",
                                    1280 to "1280"
                                ),
                                outputDims = finalOutputDims,
                                isEnglish = isEn,
                                onValueChange = { maxSide = it.coerceAtLeast(0) }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(if (isEn) "Replace original" else "替换原文件", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    if (isEn) "AI tags sync in both replace & copy modes" else "替换或另存均同步 AI 标签",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = replaceOriginal, onCheckedChange = { replaceOriginal = it })
                        }
                    }

                    1 -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (isEn) "Rotate & Flip" else "旋转与翻转", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EditorQuickActionTile(
                                icon = Icons.Default.RotateLeft,
                                label = if (isEn) "Left 90°" else "左转90°",
                                active = false,
                                modifier = Modifier.weight(1f),
                                onClick = { rotateDegrees = (rotateDegrees + 270) % 360 }
                            )
                            EditorQuickActionTile(
                                icon = Icons.Default.RotateRight,
                                label = if (isEn) "Right 90°" else "右转90°",
                                active = false,
                                modifier = Modifier.weight(1f),
                                onClick = { rotateDegrees = (rotateDegrees + 90) % 360 }
                            )
                            EditorQuickActionTile(
                                icon = Icons.Default.Flip,
                                label = if (isEn) "Flip H" else "水平翻转",
                                active = flipH,
                                modifier = Modifier.weight(1f),
                                onClick = { flipH = !flipH }
                            )
                            EditorQuickActionTile(
                                icon = Icons.Default.Flip,
                                label = if (isEn) "Flip V" else "垂直翻转",
                                active = flipV,
                                modifier = Modifier.weight(1f),
                                onClick = { flipV = !flipV }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isEn) "Drag frame to crop" else "拖动上方选框自由裁剪",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (editSpec.hasCustomCrop) {
                                Text(
                                    text = if (isEn) "Reset crop" else "恢复全图",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            cropAspect = CropAspectPreset.ORIGINAL
                                            cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
                                        }
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        // 等分紧凑比例胶囊行：6 项全部一眼可见，绝不截断首尾项
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CropAspectPreset.entries.forEach { preset ->
                                val selected = cropAspect == preset
                                val lbl = if (preset == CropAspectPreset.ORIGINAL) {
                                    if (isEn) "Free" else "自由"
                                } else preset.label
                                Surface(
                                    onClick = { applyAspectPresetToCropBox(preset) },
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = lbl,
                                        textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(vertical = 7.dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    2 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (isEn) "Filters" else "滤镜", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ImageFilterPreset.entries.forEach { preset ->
                                val selected = filterPreset == preset
                                Surface(
                                    onClick = { filterPreset = preset },
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        AdjustSliderRow(if (isEn) "Brightness" else "亮度", brightness, -0.35f..0.35f, "${(brightness * 100).roundToInt()}%") { brightness = it }
                        AdjustSliderRow(if (isEn) "Contrast" else "对比度", contrast, 0.6f..1.45f, "${(contrast * 100).roundToInt()}%") { contrast = it }
                        AdjustSliderRow(if (isEn) "Saturation" else "饱和度", saturation, 0f..1.8f, "${(saturation * 100).roundToInt()}%") { saturation = it }
                    }

                    else -> MarkupToolControlsPanel(
                        activeTool = activeMarkupTool,
                        onSelectTool = { activeMarkupTool = it },
                        activeColorArgb = activeMarkupColor,
                        onSelectColor = { activeMarkupColor = it },
                        strokeFraction = activeStrokeFraction,
                        onStrokeFractionChange = { activeStrokeFraction = it },
                        textScale = activeTextScale,
                        onTextScaleChange = { activeTextScale = it },
                        textHasBackground = activeTextBg,
                        onTextHasBackgroundChange = { activeTextBg = it },
                        canUndo = markups.isNotEmpty(),
                        canRedo = redoStack.isNotEmpty(),
                        hasAnyMarkup = markups.isNotEmpty(),
                        onUndo = {
                            if (markups.isNotEmpty()) {
                                redoStack = redoStack + markups.last()
                                markups = markups.dropLast(1)
                            }
                        },
                        onRedo = {
                            if (redoStack.isNotEmpty()) {
                                markups = markups + redoStack.last()
                                redoStack = redoStack.dropLast(1)
                            }
                        },
                        onClearAll = {
                            markups = emptyList()
                            redoStack = emptyList()
                        },
                        onOpenFullscreen = { showFullscreenMarkup = true },
                        isEn = isEn
                    )
                }
            }

            // 转换前预计输出体积卡片（实时随格式/画质/无损/裁剪/缩放更新，静态图自动实样测算校准）
            ConversionSizeEstimateCard(
                estimate = liveSizeEstimate,
                isEn = isEn,
                isBatch = false,
                statusHint = estimateStatusHint
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Button(
                onClick = {
                    onApply(
                        targetFormat,
                        quality.roundToInt(),
                        lossless,
                        editSpec,
                        replaceOriginal,
                        AnimatedImageTranscoder.VideoToAnimatedOptions(
                            fps = videoFps,
                            maxDurationSec = videoMaxSec,
                            maxSide = videoMaxSide,
                            enableDedither = enableGifDedither,
                            enableAdaptiveVfr = enableAdaptiveVfr,
                            autoRouteFormat = autoRouteFormat
                        )
                    )
                },
                enabled = !isProcessing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = CircleShape
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isEn) "Submitting..." else "正在提交任务...")
                } else {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    val actionLabel = when {
                        isVideoSource && replaceOriginal ->
                            if (isEn) "Convert & Replace (Anim ${resolvedFormat.shortLabel})" else "转为动态 ${resolvedFormat.shortLabel} 并替换"
                        isVideoSource ->
                            if (isEn) "Export Anim ${resolvedFormat.shortLabel}" else "导出动态 ${resolvedFormat.shortLabel}"
                        targetFormat == TargetImageFormat.KEEP_ORIGINAL && replaceOriginal ->
                            if (isEn) "Save & Replace (${resolvedFormat.shortLabel})" else "保存并替换"
                        targetFormat == TargetImageFormat.KEEP_ORIGINAL ->
                            if (isEn) "Save Copy (${resolvedFormat.shortLabel})" else "另存副本"
                        replaceOriginal ->
                            if (isEn) "Convert & Replace (${resolvedFormat.shortLabel})" else "转换并替换 (${resolvedFormat.shortLabel})"
                        else ->
                            if (isEn) "Save as ${resolvedFormat.shortLabel}" else "另存为 ${resolvedFormat.shortLabel}"
                    }
                    Text(actionLabel)
                }
            }
        }
    }

    // 全屏涂鸦 / 文字 / 马赛克大画布
    val fsBmp = renderedPreviewBitmap ?: basePreviewBitmap
    if (showFullscreenMarkup && fsBmp != null && !fsBmp.isRecycled && !isVideoSource) {
        FullscreenMarkupEditorDialog(
            bitmap = fsBmp,
            activeTool = activeMarkupTool,
            onSelectTool = { activeMarkupTool = it },
            activeColorArgb = activeMarkupColor,
            onSelectColor = { activeMarkupColor = it },
            strokeFraction = activeStrokeFraction,
            onStrokeFractionChange = { activeStrokeFraction = it },
            textScale = activeTextScale,
            onTextScaleChange = { activeTextScale = it },
            textHasBackground = activeTextBg,
            onTextHasBackgroundChange = { activeTextBg = it },
            canUndo = markups.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            hasAnyMarkup = markups.isNotEmpty(),
            onCommitMarkup = { op ->
                markups = markups + op
                redoStack = emptyList()
            },
            onUndo = {
                if (markups.isNotEmpty()) {
                    redoStack = redoStack + markups.last()
                    markups = markups.dropLast(1)
                }
            },
            onRedo = {
                if (redoStack.isNotEmpty()) {
                    markups = markups + redoStack.last()
                    redoStack = redoStack.dropLast(1)
                }
            },
            onClearAll = {
                markups = emptyList()
                redoStack = emptyList()
            },
            onDismiss = { showFullscreenMarkup = false },
            isEn = isEn
        )
    }
}

private enum class CropDragHandle { NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, LEFT, RIGHT, TOP, BOTTOM, MOVE }

/**
 * 真实可拖拽交互裁剪舞台：支持四角缩放、四边微调、框内平移与比例锁定，消费拖动手势防止与底部弹窗冲突。
 */
@Composable
private fun InteractiveCropPreviewStage(
    bitmap: Bitmap,
    cropLeft: Float,
    cropTop: Float,
    cropRight: Float,
    cropBottom: Float,
    aspectRatioLock: Float?,
    onCropChange: (Float, Float, Float, Float) -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val boxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val boxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val bmpW = bitmap.width.coerceAtLeast(1).toFloat()
        val bmpH = bitmap.height.coerceAtLeast(1).toFloat()
        val fitScale = min(boxW / bmpW, boxH / bmpH)
        val imgW = bmpW * fitScale
        val imgH = bmpH * fitScale
        val imgLeft = (boxW - imgW) * 0.5f
        val imgTop = (boxH - imgH) * 0.5f

        var curL by remember { mutableFloatStateOf(cropLeft) }
        var curT by remember { mutableFloatStateOf(cropTop) }
        var curR by remember { mutableFloatStateOf(cropRight) }
        var curB by remember { mutableFloatStateOf(cropBottom) }
        LaunchedEffect(cropLeft, cropTop, cropRight, cropBottom) {
            curL = cropLeft; curT = cropTop; curR = cropRight; curB = cropBottom
        }

        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )

        var activeHandle by remember { mutableStateOf(CropDragHandle.NONE) }
        val hitSlopPx = with(density) { 26.dp.toPx() }
        val minFrac = 0.10f

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(imgLeft, imgTop, imgW, imgH, aspectRatioLock) {
                    detectDragGestures(
                        onDragStart = { pos ->
                            val rL = imgLeft + curL * imgW
                            val rT = imgTop + curT * imgH
                            val rR = imgLeft + curR * imgW
                            val rB = imgTop + curB * imgH

                            fun near(px: Float, py: Float): Boolean =
                                abs(pos.x - px) <= hitSlopPx && abs(pos.y - py) <= hitSlopPx

                            activeHandle = when {
                                near(rL, rT) -> CropDragHandle.TOP_LEFT
                                near(rR, rT) -> CropDragHandle.TOP_RIGHT
                                near(rL, rB) -> CropDragHandle.BOTTOM_LEFT
                                near(rR, rB) -> CropDragHandle.BOTTOM_RIGHT
                                abs(pos.x - rL) <= hitSlopPx && pos.y in rT..rB -> CropDragHandle.LEFT
                                abs(pos.x - rR) <= hitSlopPx && pos.y in rT..rB -> CropDragHandle.RIGHT
                                abs(pos.y - rT) <= hitSlopPx && pos.x in rL..rR -> CropDragHandle.TOP
                                abs(pos.y - rB) <= hitSlopPx && pos.x in rL..rR -> CropDragHandle.BOTTOM
                                pos.x in rL..rR && pos.y in rT..rB -> CropDragHandle.MOVE
                                else -> CropDragHandle.NONE
                            }
                        },
                        onDragEnd = { activeHandle = CropDragHandle.NONE },
                        onDragCancel = { activeHandle = CropDragHandle.NONE },
                        onDrag = { change, dragAmount ->
                            if (activeHandle == CropDragHandle.NONE) return@detectDragGestures
                            change.consume()
                            val dx = dragAmount.x / imgW
                            val dy = dragAmount.y / imgH
                            var l = curL; var t = curT; var r = curR; var b = curB
                            val imgRatio = imgW / imgH

                            when (activeHandle) {
                                CropDragHandle.MOVE -> {
                                    val w = r - l; val h = b - t
                                    val nl = (l + dx).coerceIn(0f, 1f - w)
                                    val nt = (t + dy).coerceIn(0f, 1f - h)
                                    l = nl; r = nl + w; t = nt; b = nt + h
                                }
                                CropDragHandle.LEFT -> {
                                    l = (l + dx).coerceIn(0f, r - minFrac)
                                    if (aspectRatioLock != null) {
                                        val desiredH = ((r - l) * imgRatio) / aspectRatioLock
                                        val cy = (t + b) * 0.5f
                                        val halfH = (desiredH * 0.5f).coerceIn(minFrac * 0.5f, min(cy, 1f - cy))
                                        t = cy - halfH; b = cy + halfH
                                        val actualW = ((b - t) * aspectRatioLock) / imgRatio
                                        l = (r - actualW).coerceIn(0f, r - minFrac)
                                    }
                                }
                                CropDragHandle.RIGHT -> {
                                    r = (r + dx).coerceIn(l + minFrac, 1f)
                                    if (aspectRatioLock != null) {
                                        val desiredH = ((r - l) * imgRatio) / aspectRatioLock
                                        val cy = (t + b) * 0.5f
                                        val halfH = (desiredH * 0.5f).coerceIn(minFrac * 0.5f, min(cy, 1f - cy))
                                        t = cy - halfH; b = cy + halfH
                                        val actualW = ((b - t) * aspectRatioLock) / imgRatio
                                        r = (l + actualW).coerceIn(l + minFrac, 1f)
                                    }
                                }
                                CropDragHandle.TOP -> {
                                    t = (t + dy).coerceIn(0f, b - minFrac)
                                    if (aspectRatioLock != null) {
                                        val desiredW = ((b - t) * aspectRatioLock) / imgRatio
                                        val cx = (l + r) * 0.5f
                                        val halfW = (desiredW * 0.5f).coerceIn(minFrac * 0.5f, min(cx, 1f - cx))
                                        l = cx - halfW; r = cx + halfW
                                        val actualH = ((r - l) * imgRatio) / aspectRatioLock
                                        t = (b - actualH).coerceIn(0f, b - minFrac)
                                    }
                                }
                                CropDragHandle.BOTTOM -> {
                                    b = (b + dy).coerceIn(t + minFrac, 1f)
                                    if (aspectRatioLock != null) {
                                        val desiredW = ((b - t) * aspectRatioLock) / imgRatio
                                        val cx = (l + r) * 0.5f
                                        val halfW = (desiredW * 0.5f).coerceIn(minFrac * 0.5f, min(cx, 1f - cx))
                                        l = cx - halfW; r = cx + halfW
                                        val actualH = ((r - l) * imgRatio) / aspectRatioLock
                                        b = (t + actualH).coerceIn(t + minFrac, 1f)
                                    }
                                }
                                CropDragHandle.TOP_LEFT -> {
                                    l = (l + dx).coerceIn(0f, r - minFrac)
                                    t = (t + dy).coerceIn(0f, b - minFrac)
                                    if (aspectRatioLock != null) {
                                        val maxH = b
                                        val h = (((r - l) * imgRatio) / aspectRatioLock).coerceIn(minFrac, maxH)
                                        val w = ((h * aspectRatioLock) / imgRatio).coerceIn(minFrac, r)
                                        l = r - w; t = b - h
                                    }
                                }
                                CropDragHandle.TOP_RIGHT -> {
                                    r = (r + dx).coerceIn(l + minFrac, 1f)
                                    t = (t + dy).coerceIn(0f, b - minFrac)
                                    if (aspectRatioLock != null) {
                                        val h = (((r - l) * imgRatio) / aspectRatioLock).coerceIn(minFrac, b)
                                        val w = ((h * aspectRatioLock) / imgRatio).coerceIn(minFrac, 1f - l)
                                        r = l + w; t = b - h
                                    }
                                }
                                CropDragHandle.BOTTOM_LEFT -> {
                                    l = (l + dx).coerceIn(0f, r - minFrac)
                                    b = (b + dy).coerceIn(t + minFrac, 1f)
                                    if (aspectRatioLock != null) {
                                        val h = (((r - l) * imgRatio) / aspectRatioLock).coerceIn(minFrac, 1f - t)
                                        val w = ((h * aspectRatioLock) / imgRatio).coerceIn(minFrac, r)
                                        l = r - w; b = t + h
                                    }
                                }
                                CropDragHandle.BOTTOM_RIGHT -> {
                                    r = (r + dx).coerceIn(l + minFrac, 1f)
                                    b = (b + dy).coerceIn(t + minFrac, 1f)
                                    if (aspectRatioLock != null) {
                                        val h = (((r - l) * imgRatio) / aspectRatioLock).coerceIn(minFrac, 1f - t)
                                        val w = ((h * aspectRatioLock) / imgRatio).coerceIn(minFrac, 1f - l)
                                        r = l + w; b = t + h
                                    }
                                }
                                CropDragHandle.NONE -> Unit
                            }
                            curL = l; curT = t; curR = r; curB = b
                            onCropChange(l, t, r, b)
                        }
                    )
                }
        ) {
            val rL = imgLeft + curL * imgW
            val rT = imgTop + curT * imgH
            val rR = imgLeft + curR * imgW
            val rB = imgTop + curB * imgH
            val cW = (rR - rL).coerceAtLeast(1f)
            val cH = (rB - rT).coerceAtLeast(1f)
            val scrim = Color.Black.copy(alpha = 0.56f)

            // 裁剪区外四边暗幕遮罩
            drawRect(scrim, Offset(imgLeft, imgTop), Size(imgW, (rT - imgTop).coerceAtLeast(0f)))
            drawRect(scrim, Offset(imgLeft, rB), Size(imgW, (imgTop + imgH - rB).coerceAtLeast(0f)))
            drawRect(scrim, Offset(imgLeft, rT), Size((rL - imgLeft).coerceAtLeast(0f), cH))
            drawRect(scrim, Offset(rR, rT), Size((imgLeft + imgW - rR).coerceAtLeast(0f), cH))

            // 裁剪框主边框与三分线
            drawRect(
                color = Color.White.copy(alpha = 0.92f),
                topLeft = Offset(rL, rT),
                size = Size(cW, cH),
                style = Stroke(width = 1.4.dp.toPx())
            )
            val gridColor = Color.White.copy(alpha = 0.38f)
            val gridStroke = 0.6.dp.toPx()
            for (k in 1..2) {
                val gx = rL + cW * (k / 3f)
                val gy = rT + cH * (k / 3f)
                drawLine(gridColor, Offset(gx, rT), Offset(gx, rB), strokeWidth = gridStroke)
                drawLine(gridColor, Offset(rL, gy), Offset(rR, gy), strokeWidth = gridStroke)
            }

            // 四角 L 型加粗抓手
            val arm = 15.dp.toPx().coerceAtMost(min(cW, cH) * 0.35f)
            val handleStroke = 3.dp.toPx()
            val hc = Color.White
            // Top-Left
            drawLine(hc, Offset(rL, rT), Offset(rL + arm, rT), handleStroke, StrokeCap.Round)
            drawLine(hc, Offset(rL, rT), Offset(rL, rT + arm), handleStroke, StrokeCap.Round)
            // Top-Right
            drawLine(hc, Offset(rR - arm, rT), Offset(rR, rT), handleStroke, StrokeCap.Round)
            drawLine(hc, Offset(rR, rT), Offset(rR, rT + arm), handleStroke, StrokeCap.Round)
            // Bottom-Left
            drawLine(hc, Offset(rL, rB), Offset(rL + arm, rB), handleStroke, StrokeCap.Round)
            drawLine(hc, Offset(rL, rB - arm), Offset(rL, rB), handleStroke, StrokeCap.Round)
            // Bottom-Right
            drawLine(hc, Offset(rR - arm, rB), Offset(rR, rB), handleStroke, StrokeCap.Round)
            drawLine(hc, Offset(rR, rB - arm), Offset(rR, rB), handleStroke, StrokeCap.Round)
        }
    }
}

/**
 * 自由精细数值编辑器（供视频转动图帧率 1~60fps / 原帧率、截取时长 完整 / 任意秒数使用）。
 */
@Composable
private fun PrecisionVideoParamEditor(
    title: String,
    trailingSummary: String,
    currentValue: Int,
    zeroLabel: String,
    unitSuffix: String,
    sliderMin: Int,
    sliderMax: Int,
    fallbackWhenZero: Int,
    stepDelta: Int,
    maxInputValue: Int,
    presets: List<Pair<Int, String>>,
    onValueChange: (Int) -> Unit
) {
    var textValue by remember(currentValue) {
        mutableStateOf(if (currentValue > 0) currentValue.toString() else "")
    }
    val safeMax = sliderMax.coerceAtLeast(sliderMin + 1)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = trailingSummary,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { (presetVal, label) ->
                val selected = currentValue == presetVal
                Surface(
                    onClick = { onValueChange(presetVal) },
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val sliderVal = (if (currentValue <= 0) fallbackWhenZero else currentValue).coerceIn(sliderMin, safeMax).toFloat()
            Slider(
                value = sliderVal,
                onValueChange = { raw ->
                    onValueChange(raw.roundToInt().coerceIn(sliderMin, safeMax))
                },
                valueRange = sliderMin.toFloat()..safeMax.toFloat(),
                modifier = Modifier.weight(1f)
            )
            Surface(
                onClick = {
                    val base = if (currentValue <= 0) fallbackWhenZero else currentValue
                    onValueChange((base - stepDelta).coerceAtLeast(sliderMin))
                },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(28.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(14.dp))
                }
            }
            Box(
                modifier = Modifier
                    .width(74.dp)
                    .height(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                if (textValue.isEmpty()) {
                    Text(
                        text = zeroLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                androidx.compose.foundation.text.BasicTextField(
                    value = textValue,
                    onValueChange = { raw ->
                        val digits = raw.filter { ch -> ch.isDigit() }.take(4)
                        textValue = digits
                        if (digits.isEmpty()) {
                            onValueChange(0)
                        } else {
                            digits.toIntOrNull()?.let { v ->
                                onValueChange(v.coerceIn(sliderMin, maxInputValue))
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Surface(
                onClick = {
                    val base = if (currentValue <= 0) fallbackWhenZero else currentValue
                    onValueChange((base + stepDelta).coerceAtMost(maxInputValue))
                },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(28.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

/**
 * 精细化最大长边编辑器：常用快捷预设 + 自由像素滑块 + ±100 步进 + 键盘直输精确像素 + 实时输出分辨率预览。
 */
@Composable
private fun PrecisionMaxSideEditor(
    title: String,
    currentPx: Int,
    allowOriginalZero: Boolean,
    sourceMaxSide: Int,
    sliderMinPx: Int,
    sliderMaxPx: Int,
    presets: List<Pair<Int, String>>,
    outputDims: Pair<Int, Int>?,
    isEnglish: Boolean,
    onValueChange: (Int) -> Unit
) {
    var textValue by remember(currentPx) {
        mutableStateOf(if (currentPx > 0) currentPx.toString() else "")
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (outputDims != null && outputDims.first > 0 && outputDims.second > 0) {
                Text(
                    text = "${if (isEnglish) "Out" else "输出"} ${outputDims.first}×${outputDims.second}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        // 快捷预设
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { (px, lbl) ->
                val selected = currentPx == px
                Surface(
                    onClick = { onValueChange(px) },
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = lbl,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // 精确数值输入 + ±100 微调 + 自由像素滑块
        val effectiveSliderVal = if (currentPx <= 0) sliderMaxPx.toFloat() else currentPx.toFloat().coerceIn(sliderMinPx.toFloat(), sliderMaxPx.toFloat())
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Slider(
                value = effectiveSliderVal,
                onValueChange = { raw ->
                    val snapped = ((raw / 16f).roundToInt() * 16).coerceIn(sliderMinPx, sliderMaxPx)
                    if (allowOriginalZero && snapped >= sliderMaxPx - 16 && sliderMaxPx >= sourceMaxSide) {
                        onValueChange(0)
                    } else {
                        onValueChange(snapped)
                    }
                },
                valueRange = sliderMinPx.toFloat()..sliderMaxPx.toFloat().coerceAtLeast(sliderMinPx + 16f),
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    onClick = {
                        val base = if (currentPx <= 0) sourceMaxSide else currentPx
                        val next = (base - 100).coerceAtLeast(sliderMinPx)
                        onValueChange(next)
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                }
                Box(
                    modifier = Modifier
                        .width(74.dp)
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(
                            value = textValue,
                            onValueChange = { input ->
                                val digits = input.filter { it.isDigit() }.take(5)
                                textValue = digits
                                val parsed = digits.toIntOrNull()
                                if (digits.isEmpty() && allowOriginalZero) {
                                    onValueChange(0)
                                } else if (parsed != null && parsed >= 64) {
                                    onValueChange(parsed.coerceAtMost(32768))
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = TextStyle(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = MaterialTheme.typography.labelMedium.fontSize,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.End
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                if (textValue.isEmpty()) {
                                    Text(
                                        text = if (allowOriginalZero) (if (isEnglish) "Orig" else "原图") else "$currentPx",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.fillMaxWidth(),
                                        maxLines = 1
                                    )
                                }
                                inner()
                            }
                        )
                        if (textValue.isNotEmpty()) {
                            Text(
                                text = "px",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 2.dp)
                            )
                        }
                    }
                }
                Surface(
                    onClick = {
                        val base = if (currentPx <= 0) sliderMinPx else currentPx
                        val next = (base + 100).coerceAtMost(32768)
                        onValueChange(next)
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}

/**
 * 批量格式转换弹窗（支持当前文件夹批量转换 & 相册多选图片/视频直接转格式）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderBatchConvertSheet(
    folderPath: String,
    selectedPathsCount: Int? = null,
    isRunning: Boolean,
    progressText: String?,
    onDismiss: () -> Unit,
    onStartConvert: (
        targetFormat: TargetImageFormat,
        quality: Int,
        maxSide: Int,
        replaceOriginal: Boolean,
        recursive: Boolean,
        skipIfNotSmaller: Boolean
    ) -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var targetFormat by remember { mutableStateOf(TargetImageFormat.JXL) }
    var quality by remember { mutableFloatStateOf(TargetImageFormat.JXL.defaultQuality.toFloat()) }
    var maxSide by remember { mutableIntStateOf(0) }
    var replaceOriginal by remember { mutableStateOf(false) }
    var recursive by remember { mutableStateOf(true) }
    var skipIfNotSmaller by remember { mutableStateOf(true) }
    val isSelectedMode = (selectedPathsCount ?: 0) > 0

    // 扫描目标目录内待转换媒体体积、后缀与动图标记，用于批量转换前实时预估总输出体积
    var scannedBatchFiles by remember(folderPath, recursive, isSelectedMode) {
        mutableStateOf<List<Triple<String, Long, Boolean>>>(emptyList())
    }
    LaunchedEffect(folderPath, recursive, isSelectedMode) {
        if (isSelectedMode || folderPath.isBlank() || folderPath.startsWith("alist://")) {
            scannedBatchFiles = emptyList()
            return@LaunchedEffect
        }
        scannedBatchFiles = withContext(Dispatchers.IO) {
            runCatching {
                val root = File(folderPath)
                if (!root.exists() || !root.isDirectory) return@runCatching emptyList()
                val out = ArrayList<Triple<String, Long, Boolean>>()
                val seq = if (recursive) root.walkTopDown().maxDepth(8) else (root.listFiles()?.asSequence() ?: emptySequence())
                for (f in seq) {
                    if (f.isFile && SupportedImageFormats.isSupportedMediaName(f.name) && f.length() > 0L) {
                        val ext = f.extension.lowercase()
                        val isAnim = if (ext in SupportedImageFormats.VIDEO_EXTENSIONS) {
                            false
                        } else {
                            SupportedImageFormats.detectMediaKindFast(
                                path = f.absolutePath,
                                name = f.name,
                                sizeHint = f.length(),
                                modifiedHint = f.lastModified().toString()
                            ).isAnimated
                        }
                        out.add(Triple(ext, f.length(), isAnim))
                    }
                }
                out
            }.getOrDefault(emptyList())
        }
    }
    val batchSizeEstimate = remember(scannedBatchFiles, targetFormat, quality, maxSide, skipIfNotSmaller) {
        if (scannedBatchFiles.isEmpty()) null
        else {
            var totalBefore = 0L
            var totalEst = 0L
            val sideDownscale = if (maxSide in 480..2560) (maxSide.toFloat() / 3200f).coerceIn(0.28f, 0.95f) else 1f
            for ((ext, bytes, isAnim) in scannedBatchFiles) {
                totalBefore += bytes
                val isVid = ext in SupportedImageFormats.VIDEO_EXTENSIONS
                val single = ImageTransformService.estimateConvertedSize(
                    beforeBytes = bytes,
                    sourceExt = ext,
                    targetFormat = targetFormat,
                    quality = quality.roundToInt(),
                    lossless = false,
                    sourceWidth = 3200,
                    sourceHeight = 2400,
                    outputWidth = (3200 * sideDownscale).roundToInt(),
                    outputHeight = (2400 * sideDownscale).roundToInt(),
                    isVideoSource = isVid,
                    isAnimatedImage = isAnim
                )
                totalEst += if (skipIfNotSmaller) minOf(bytes, single.estimatedBytes) else single.estimatedBytes
            }
            val saved = totalBefore - totalEst
            val pct = if (totalBefore > 0L) (saved.toFloat() / totalBefore.toFloat()) * 100f else 0f
            com.example.albumassistant.data.service.ConversionSizeEstimate(
                beforeBytes = totalBefore,
                estimatedBytes = totalEst,
                savedBytes = saved,
                savedPercent = pct,
                itemCount = scannedBatchFiles.size
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isRunning) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isSelectedMode) {
                    if (isEn) "Batch Convert ($selectedPathsCount)" else "批量转格式（已选 $selectedPathsCount 项）"
                } else {
                    if (isEn) "Batch Convert Folder" else "文件夹批量转格式"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (isSelectedMode) {
                    if (isEn) "JXL / AVIF / WebP / GIF support animations & video clips"
                    else "JXL / AVIF / WebP / GIF 支持动图互转与视频转动图"
                } else {
                    folderPath
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    TargetImageFormat.JXL,
                    TargetImageFormat.AVIF,
                    TargetImageFormat.WEBP,
                    TargetImageFormat.JPEG,
                    TargetImageFormat.HEIC,
                    TargetImageFormat.GIF
                ).forEach { fmt ->
                    val selected = targetFormat == fmt
                    Surface(
                        onClick = {
                            targetFormat = fmt
                            quality = fmt.defaultQuality.toFloat()
                        },
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = fmt.shortLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            if (targetFormat != TargetImageFormat.GIF) {
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (isEn) "Quality" else "画质", style = MaterialTheme.typography.bodyMedium)
                        Text("${quality.roundToInt()}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(value = quality, onValueChange = { quality = it }, valueRange = 55f..95f)
                }
            }

            PrecisionMaxSideEditor(
                title = if (isEn) "Max long edge" else "最大长边",
                currentPx = maxSide,
                allowOriginalZero = true,
                sourceMaxSide = 8192,
                sliderMinPx = 480,
                sliderMaxPx = 8192,
                presets = listOf(
                    0 to (if (isEn) "Original" else "原尺寸"),
                    4096 to "4096",
                    2560 to "2560",
                    1920 to "1920",
                    1280 to "1280"
                ),
                outputDims = null,
                isEnglish = isEn,
                onValueChange = { maxSide = it.coerceAtLeast(0) }
            )

            if (!isSelectedMode) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Include subfolders" else "包含子目录", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = recursive, onCheckedChange = { recursive = it }, enabled = !isRunning)
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Skip if not smaller" else "仅在变小时保存", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Switch(checked = skipIfNotSmaller, onCheckedChange = { skipIfNotSmaller = it }, enabled = !isRunning)
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(if (isEn) "Replace originals" else "替换原文件", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        if (isEn) "AI tags sync in both modes" else "替换或另存均同步 AI 标签",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = replaceOriginal, onCheckedChange = { replaceOriginal = it }, enabled = !isRunning)
            }

            batchSizeEstimate?.let { est ->
                ConversionSizeEstimateCard(
                    estimate = est,
                    isEn = isEn,
                    isBatch = true
                )
            }

            if (!progressText.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                ) {
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = { onStartConvert(targetFormat, quality.roundToInt(), maxSide, replaceOriginal, recursive, skipIfNotSmaller) },
                enabled = !isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = CircleShape
            ) {
                if (isRunning) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isEn) "Converting to ${targetFormat.shortLabel}..." else "正在批量转换为 ${targetFormat.shortLabel}...")
                } else {
                    Text(
                        if (isEn) "Start Batch Convert to ${targetFormat.shortLabel}"
                        else "开始批量转换为 ${targetFormat.shortLabel}"
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorQuickActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(20.dp),
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun AdjustSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
