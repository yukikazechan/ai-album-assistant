package com.example.albumassistant.data.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.PorterDuff
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import com.awxkee.jxlcoder.JxlAnimatedEncoder
import com.awxkee.jxlcoder.JxlAnimatedImage
import com.awxkee.jxlcoder.JxlChannelsConfiguration
import com.awxkee.jxlcoder.JxlCoder
import com.awxkee.jxlcoder.JxlCompressionOption
import com.awxkee.jxlcoder.JxlDecodingSpeed
import com.awxkee.jxlcoder.JxlEffort
import com.awxkee.jxlcoder.JxlEncodingDataPixelFormat
import com.awxkee.jxlcoder.PreferredColorConfig
import com.radzivon.bartoshyk.avif.coder.AvifSpeed
import com.radzivon.bartoshyk.avif.coder.HeifCoder
import com.radzivon.bartoshyk.avif.coder.PreciseMode
import com.radzivon.bartoshyk.avif.coder.PreferredColorConfig as HeifColorConfig
import com.radzivon.bartoshyk.avif.coder.ScaleMode as HeifScaleMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 零外部依赖的原生动图检测、解帧、视频抽帧转动图与多格式编码互转引擎：
 * - 支持识别并解帧：动态 GIF / 动态 JXL / 动态 WebP / 动态 AVIF (`avis`) / APNG / 本地视频（MP4/MKV/MOV/WebM 等）
 * - 支持编码输出真实多帧动图：
 *   1. 动态 JXL（直调 libjxl `JxlCoder.Convenience.gif2JXL` / `apng2JXL` 与 `JxlAnimatedEncoder`）
 *   2. 动态 WebP（标准 RIFF `VP8X + ANIM + ANMF` 封装原生每帧 WebP 码流）
 *   3. 动态 AVIF（标准 ISOBMFF `avis` + `moov/pict` 序列 + `meta` 首帧封面，全版本可解可播）
 *   4. 动态 GIF（标准 GIF89a + NETSCAPE2.0 无限循环 + 256色 LZW 压缩）
 */
object AnimatedImageTranscoder {

    private const val TAG = "AnimatedImageTranscoder"
    private const val MAX_ANIMATED_FRAMES = 120
    const val MAX_VIDEO_FRAMES_FAST = 80
    const val MAX_VIDEO_FRAMES_AVIF = 54
    const val MIN_VIDEO_FPS = 1
    const val MAX_VIDEO_FPS = 60

    data class AnimatedFrame(
        val bitmap: Bitmap,
        val durationMs: Int
    )

    /**
     * 视频转动态图自由参数：
     * - `fps`: `0` = 自动跟随源视频真实帧率，或自由设定 `1..60 fps`；
     * - `maxDurationSec`: `0` = 完整视频不限时长，或自由设定任意秒数；
     * - `maxSide`: `0` = 保持视频原始分辨率，或自定义最大长边像素；
     * - `enableDedither`: 对 GIF 源启用 Rust 边缘保持双边去抖动滤镜；
     * - `enableAdaptiveVfr`: 启用 Luma-SAD 感知自适应 VFR 抽帧（静态段合并降频，高速段平滑限帧）；
     * - `autoRouteFormat`: 按画面内容特征自动路由至动态 AVIF（实拍连续色调）或动态 JXL（录屏/UI/像素/透明）。
     */
    data class VideoToAnimatedOptions(
        val fps: Int = 24,
        val maxDurationSec: Int = 0,
        val maxSide: Int = 720,
        val enableDedither: Boolean = true,
        val enableAdaptiveVfr: Boolean = true,
        val autoRouteFormat: Boolean = false
    )

    data class ContentRoutingSuggestion(
        val recommendedFormat: TargetImageFormat,
        val staticBgRatio: Float,
        val motionDispersion: Float,
        val uiSharpnessRatio: Float,
        val hasMeaningfulAlpha: Boolean,
        val reasonZh: String,
        val reasonEn: String
    )

    /**
     * 纯 Kotlin 动图内容路由决策（与 Rust DSP 同口径，便于 JVM 单测验证）：
     * - 含真实透明通道、UI 锐边占比高、或大面积纯色静态背景（录屏/贴纸/像素画/二次元线条）→ 动态 JXL；
     * - 实拍视频、手持镜头晃动、全局连续色调与自然运动场 → 帧间预测动态 AVIF。
     */
    fun routeDynamicFormatPure(
        staticBgRatio: Float,
        motionDispersion: Float,
        uiSharpnessRatio: Float,
        hasMeaningfulAlpha: Boolean
    ): TargetImageFormat {
        return if (hasMeaningfulAlpha || uiSharpnessRatio >= 0.22f || (staticBgRatio >= 0.62f && motionDispersion < 0.25f)) {
            TargetImageFormat.JXL
        } else {
            TargetImageFormat.AVIF
        }
    }

    /**
     * 动态 AVIF 质量收敛映射：
     * - 将常规档位收敛到感知甜蜜区 `52..65`（约等价 CRF 28..35），根治高码率体积倒挂；
     * - 用户显式拉到 `90..100` 时仍保留高画质空间（最高映射到 78）。
     */
    fun resolveAnimatedAvifQuality(userQuality: Int): Int {
        val q = userQuality.coerceIn(40, 100)
        return when {
            q <= 50 -> 52
            q <= 85 -> (52f + ((q - 50f) / 35f) * 13f).roundToInt().coerceIn(52, 65)
            else -> (65f + ((q - 85f) / 15f) * 13f).roundToInt().coerceIn(65, 78)
        }
    }

    /**
     * 动态 JXL 感知质量收敛映射（适配动态帧时域掩蔽特性）：
     * - 静图默认质量 85 对应 distance=1.45，直接套用于逐帧动图会导致体积膨胀 3~4 倍；
     * - 常规档位收敛到 `38..58`（distance ≈ 3.88..5.68），配合脏区裁剪与 effort 5..6 + SLOWEST 解码档，
     *   在保证动态画面清晰顺滑的同时大幅压缩体积；高档 `90..100` 仍保留高画质空间（最高 82）。
     */
    fun resolveAnimatedJxlQuality(userQuality: Int): Int {
        val q = userQuality.coerceIn(40, 100)
        return when {
            q <= 50 -> 38
            q <= 85 -> (38f + ((q - 50f) / 35f) * 20f).roundToInt().coerceIn(38, 58)
            else -> (58f + ((q - 85f) / 15f) * 24f).roundToInt().coerceIn(58, 82)
        }
    }

    /**
     * 动态 JXL 压缩档位：摒弃 `effort=2`（丢失 ANS/CfL/EPF 压缩率），按帧数与分辨率平衡选用 `effort 4..6`。
     */
    fun resolveAnimatedJxlEffort(frameCount: Int, pixelCount: Long): Int {
        return when {
            frameCount > 120 || pixelCount >= 1_200_000L -> 4
            frameCount > 45 || pixelCount >= 650_000L -> 5
            else -> 6
        }
    }

    /**
     * 纯 Kotlin 感知自适应 VFR 抽帧决策（作为 Rust SIMD `computeVfrDecimation` 的降级与 JVM 单测口径）：
     * - `lumaThumbnails`: 每帧等尺寸灰度微缩图（0..255），`durationsMs`: 每帧原始时长。
     * - 返回保留的 `(源帧下标, 合并后展示时长 ms)` 列表，严格守恒总播放时长。
     */
    fun computeVfrDecimationPure(
        lumaThumbnails: List<ByteArray>,
        durationsMs: IntArray,
        staticSadThreshold: Float = 2.0f,
        minFrameMs: Int = 33
    ): List<Pair<Int, Int>> {
        val n = min(lumaThumbnails.size, durationsMs.size)
        if (n <= 0) return emptyList()
        if (n == 1) return listOf(0 to durationsMs[0].coerceIn(16, 5000))

        val kept = ArrayList<Pair<Int, Int>>(n)
        var anchorIdx = 0
        var anchorLuma = lumaThumbnails[0]
        var accumMs = durationsMs[0].coerceIn(16, 5000)

        for (i in 1 until n) {
            val dur = durationsMs[i].coerceIn(16, 5000)
            val curLuma = lumaThumbnails[i]
            val sad = computeByteArraySad(anchorLuma, curLuma)
            val shouldDropStatic = sad < staticSadThreshold && accumMs + dur <= 1200
            val shouldThrottleFast = accumMs < minFrameMs && sad < 14f
            if (shouldDropStatic || shouldThrottleFast) {
                accumMs += dur
            } else {
                kept.add(anchorIdx to accumMs.coerceIn(16, 5000))
                anchorIdx = i
                anchorLuma = curLuma
                accumMs = dur
            }
        }
        kept.add(anchorIdx to accumMs.coerceIn(16, 5000))
        return kept
    }

    private fun computeByteArraySad(a: ByteArray, b: ByteArray): Float {
        val len = min(a.size, b.size)
        if (len <= 0) return 255f
        var sum = 0L
        for (i in 0 until len) {
            val d = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
            sum += if (d < 0) -d else d
        }
        return sum.toFloat() / len.toFloat()
    }

    private fun extractTinyLuma(bitmap: Bitmap, gridSize: Int = 48): ByteArray {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val gw = min(gridSize, w)
        val gh = min(gridSize, h)
        val scaled = if (w != gw || h != gh) {
            Bitmap.createScaledBitmap(bitmap, gw, gh, false)
        } else bitmap
        val pixels = IntArray(gw * gh)
        scaled.getPixels(pixels, 0, gw, 0, 0, gw, gh)
        if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        val luma = ByteArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = (((r * 77) + (g * 150) + (b * 29)) ushr 8).toByte()
        }
        return luma
    }

    private fun hasMeaningfulAlphaFast(bitmap: Bitmap): Boolean {
        if (!bitmap.hasAlpha()) return false
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return false
        val stepX = (w / 16).coerceAtLeast(1)
        val stepY = (h / 16).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val a = (bitmap.getPixel(x, y) ushr 24) and 0xFF
                if (a < 250) return true
                x += stepX
            }
            y += stepY
        }
        return false
    }

    /**
     * 快速探测本地视频 5 帧低分采样，结合 Rust SIMD 特征分析给出「动态 AVIF vs 动态 JXL」智能推荐。
     */
    fun analyzeVideoContentRouting(videoFile: File): ContentRoutingSuggestion? {
        if (!videoFile.isFile) return null
        val retriever = MediaMetadataRetriever()
        val sampleBitmaps = ArrayList<Bitmap>(5)
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val sampleCount = 5
            val stepUs = if (durationMs > 200L) (durationMs * 1000L) / sampleCount else 200_000L
            for (i in 0 until sampleCount) {
                val tUs = (i * stepUs).coerceAtLeast(0L)
                val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    runCatching {
                        retriever.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160)
                    }.getOrNull()
                } else {
                    runCatching {
                        retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { full ->
                            val s = Bitmap.createScaledBitmap(full, 160, 160, false)
                            if (s !== full && !full.isRecycled) full.recycle()
                            s
                        }
                    }.getOrNull()
                } ?: continue
                val argb = if (bmp.config != Bitmap.Config.ARGB_8888) {
                    val c = bmp.copy(Bitmap.Config.ARGB_8888, false)
                    if (!bmp.isRecycled) bmp.recycle()
                    c ?: continue
                } else bmp
                sampleBitmaps.add(argb)
            }
            if (sampleBitmaps.size < 2) return null
            return analyzeSampledBitmapsRouting(sampleBitmaps)
        } catch (_: Throwable) {
            return null
        } finally {
            sampleBitmaps.forEach { if (!it.isRecycled) it.recycle() }
            runCatching { retriever.release() }
        }
    }

    fun analyzeAnimatedFramesRouting(frames: List<AnimatedFrame>): ContentRoutingSuggestion? {
        if (frames.size < 2) return null
        val picks = ArrayList<Bitmap>(5)
        try {
            val count = min(5, frames.size)
            for (i in 0 until count) {
                val idx = if (count == 1) 0 else ((i * (frames.size - 1)) / (count - 1))
                val src = frames[idx].bitmap
                val maxS = maxOf(src.width, src.height).coerceAtLeast(1)
                val bmp = if (maxS > 160) {
                    val scale = 160f / maxS.toFloat()
                    Bitmap.createScaledBitmap(
                        src,
                        (src.width * scale).roundToInt().coerceAtLeast(16),
                        (src.height * scale).roundToInt().coerceAtLeast(16),
                        false
                    )
                } else src.copy(Bitmap.Config.ARGB_8888, false)
                picks.add(bmp)
            }
            return analyzeSampledBitmapsRouting(picks)
        } finally {
            picks.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun analyzeSampledBitmapsRouting(bitmaps: List<Bitmap>): ContentRoutingSuggestion? {
        if (bitmaps.size < 2) return null
        val w = bitmaps.first().width
        val h = bitmaps.first().height
        val normalized = bitmaps.map {
            if (it.width == w && it.height == h) it else Bitmap.createScaledBitmap(it, w, h, false)
        }
        try {
            val frameByteSize = w * h * 4
            val packedRgba = ByteArray(normalized.size * frameByteSize)
            val tmpBuf = ByteBuffer.allocate(frameByteSize)
            normalized.forEachIndexed { idx, bmp ->
                val argb = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
                tmpBuf.clear()
                argb.copyPixelsToBuffer(tmpBuf)
                System.arraycopy(tmpBuf.array(), 0, packedRgba, idx * frameByteSize, frameByteSize)
                if (argb !== bmp && !argb.isRecycled) argb.recycle()
            }
            val rustRes = RustAlbumCore.analyzeAnimationContent(
                framesRgba = packedRgba,
                frameCount = normalized.size,
                width = w,
                height = h
            )
            if (rustRes != null) {
                val fmt = if (rustRes.recommendedFormat.equals("jxl", ignoreCase = true)) {
                    TargetImageFormat.JXL
                } else {
                    TargetImageFormat.AVIF
                }
                val (zh, en) = if (fmt == TargetImageFormat.JXL) {
                    val tag = when {
                        rustRes.hasMeaningfulAlpha -> "含透明通道"
                        rustRes.uiSharpnessRatio >= 0.22f -> "录屏/文字画面"
                        else -> "纯色静止背景较多"
                    }
                    "$tag，线条更清晰" to "Sharp edges or alpha, crisper output"
                } else {
                    "实拍动态画面，帧间压缩更省空间" to "Natural video, smaller inter-frame size"
                }
                return ContentRoutingSuggestion(
                    recommendedFormat = fmt,
                    staticBgRatio = rustRes.staticBgRatio,
                    motionDispersion = rustRes.motionDispersion,
                    uiSharpnessRatio = rustRes.uiSharpnessRatio,
                    hasMeaningfulAlpha = rustRes.hasMeaningfulAlpha,
                    reasonZh = zh,
                    reasonEn = en
                )
            }
            val hasAlpha = normalized.any { hasMeaningfulAlphaFast(it) }
            val fmt = if (hasAlpha) TargetImageFormat.JXL else TargetImageFormat.AVIF
            return ContentRoutingSuggestion(
                recommendedFormat = fmt,
                staticBgRatio = 0.25f,
                motionDispersion = 0.5f,
                uiSharpnessRatio = 0.1f,
                hasMeaningfulAlpha = hasAlpha,
                reasonZh = if (fmt == TargetImageFormat.JXL) "检测到透明通道 · 推荐动态 JXL" else "实拍动态画面 · 推荐帧间动态 AVIF",
                reasonEn = if (fmt == TargetImageFormat.JXL) "Alpha channel detected · Recommend Anim JXL" else "Natural video · Recommend Inter-Frame Anim AVIF"
            )
        } finally {
            normalized.forEachIndexed { idx, b ->
                if (b !== bitmaps[idx] && !b.isRecycled) b.recycle()
            }
        }
    }

    /**
     * 动图编码前处理：GIF 边缘保持去抖动 + 感知自适应 VFR 抽帧（静态段合并、总时长守恒）。
     */
    fun preprocessFramesForEncoding(
        frames: List<AnimatedFrame>,
        isGifSource: Boolean,
        enableDedither: Boolean,
        enableAdaptiveVfr: Boolean,
        onStageProgress: ((String) -> Unit)? = null
    ): List<AnimatedFrame> {
        if (frames.size <= 1) return frames

        var working = frames
        // 1. GIF 源：先运行 Rust SIMD 边缘保持双边去抖动，擦除 256 色颗粒噪点，大幅降低后续 AVIF/JXL 码率
        if (isGifSource && enableDedither && RustAlbumCore.isAvailable()) {
            onStageProgress?.invoke("GIF 智能去抖动降噪 (${working.size} 帧)...")
            val cleaned = ArrayList<AnimatedFrame>(working.size)
            for (f in working) {
                val dedithered = RustAlbumCore.deditherBitmap(f.bitmap, strength = 0.72f)
                if (dedithered != null && dedithered !== f.bitmap) {
                    if (!f.bitmap.isRecycled) f.bitmap.recycle()
                    cleaned.add(AnimatedFrame(dedithered, f.durationMs))
                } else {
                    cleaned.add(f)
                }
            }
            working = cleaned
        }

        // 2. 感知自适应 VFR 抽帧：静态连帧合并延长时长，避免无意义的编码冗余
        if (enableAdaptiveVfr && working.size >= 3) {
            onStageProgress?.invoke("自适应 VFR 智能抽帧 (${working.size} 帧)...")
            val durations = IntArray(working.size) { working[it].durationMs }
            val thumbSize = 48
            val thumbs = working.map { extractTinyLuma(it.bitmap, thumbSize) }
            val rustPlan = if (RustAlbumCore.isAvailable() && thumbs.all { it.size == thumbSize * thumbSize }) {
                val packedLuma = ByteArray(thumbs.size * thumbSize * thumbSize)
                thumbs.forEachIndexed { idx, arr ->
                    System.arraycopy(arr, 0, packedLuma, idx * thumbSize * thumbSize, thumbSize * thumbSize)
                }
                RustAlbumCore.computeVfrDecimation(
                    lumaFrames = packedLuma,
                    durationsMs = durations,
                    frameCount = working.size,
                    thumbW = thumbSize,
                    thumbH = thumbSize
                )
            } else null

            val keptPairs: List<Pair<Int, Int>> = if (rustPlan != null && rustPlan.keptIndices.size >= 2) {
                rustPlan.keptIndices.indices.map { k ->
                    rustPlan.keptIndices[k] to rustPlan.durationsMs[k]
                }
            } else {
                computeVfrDecimationPure(thumbs, durations)
            }

            if (keptPairs.size in 2 until working.size) {
                val keptSet = keptPairs.map { it.first }.toHashSet()
                val decimated = ArrayList<AnimatedFrame>(keptPairs.size)
                for ((idx, mergedDur) in keptPairs) {
                    decimated.add(AnimatedFrame(working[idx].bitmap, mergedDur.coerceIn(16, 5000)))
                }
                for (i in working.indices) {
                    if (i !in keptSet && !working[i].bitmap.isRecycled) {
                        working[i].bitmap.recycle()
                    }
                }
                Log.i(TAG, "Adaptive VFR decimated ${working.size} -> ${decimated.size} frames")
                working = decimated
            }
        }
        return working
    }

    data class VideoProbeMetadata(
        val width: Int,
        val height: Int,
        val durationMs: Long,
        val sourceFps: Int
    ) {
        val durationSecCeil: Int get() = kotlin.math.ceil(durationMs / 1000.0).toInt().coerceAtLeast(1)
    }

    data class VideoFrameSamplingPlan(
        val effectiveFps: Int,
        val effectiveClipMs: Long,
        val frameCount: Int,
        val stepMs: Int
    )

    /**
     * 纯 Kotlin 视频抽帧计划计算（无人工 15fps / 时长 / 54帧硬上限；仅受 1..60fps 与完整视频实际长度约束）。
     */
    fun computeVideoFramePlan(
        videoDurationMs: Long,
        sourceFps: Int,
        options: VideoToAnimatedOptions,
        targetFormat: TargetImageFormat? = null,
        lossless: Boolean = false
    ): VideoFrameSamplingPlan {
        val resolvedFps = if (options.fps <= 0) {
            if (targetFormat == TargetImageFormat.JXL && !lossless) {
                // 动态 JXL 无帧间运动补偿，自动帧率档收口至 <=18fps 兼顾流畅与体积；用户显式指定 fps 时仍 100% 遵循
                sourceFps.coerceIn(MIN_VIDEO_FPS, 18)
            } else {
                sourceFps.coerceIn(MIN_VIDEO_FPS, MAX_VIDEO_FPS)
            }
        } else {
            options.fps.coerceIn(MIN_VIDEO_FPS, MAX_VIDEO_FPS)
        }
        val clipMs = when {
            options.maxDurationSec <= 0 && videoDurationMs > 0L -> videoDurationMs
            options.maxDurationSec <= 0 -> 10_000L
            videoDurationMs > 0L -> min(videoDurationMs, options.maxDurationSec.toLong() * 1000L)
            else -> options.maxDurationSec.toLong() * 1000L
        }.coerceAtLeast(250L)
        val stepMs = (1000.0 / resolvedFps.toDouble()).roundToInt().coerceIn(16, 2000)
        val count = kotlin.math.ceil(clipMs.toDouble() / stepMs.toDouble()).toInt().coerceAtLeast(2)
        return VideoFrameSamplingPlan(
            effectiveFps = resolvedFps,
            effectiveClipMs = clipMs,
            frameCount = count,
            stepMs = stepMs
        )
    }

    /**
     * 快速探测本地视频时长、方向校正后分辨率与真实帧率（< 15ms，供 UI 预设与原帧率模式使用）。
     */
    fun probeVideoMetadata(videoFile: File): VideoProbeMetadata? {
        if (!videoFile.isFile) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val w = if (rot == 90 || rot == 270) rawH else rawW
            val h = if (rot == 90 || rot == 270) rawW else rawH
            val capFps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?.toFloatOrNull()?.roundToInt()
            val frameCountFps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && durationMs > 200L) {
                val totalFrames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()
                if (totalFrames != null && totalFrames > 1L) {
                    ((totalFrames * 1000.0) / durationMs.toDouble()).roundToInt()
                } else null
            } else null
            val extractorFps = if (capFps == null && frameCountFps == null) {
                runCatching {
                    val ex = android.media.MediaExtractor()
                    try {
                        ex.setDataSource(videoFile.absolutePath)
                        var found: Int? = null
                        for (i in 0 until ex.trackCount) {
                            val fmt = ex.getTrackFormat(i)
                            val mime = fmt.getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                            if (mime.startsWith("video/") && fmt.containsKey(android.media.MediaFormat.KEY_FRAME_RATE)) {
                                found = fmt.getInteger(android.media.MediaFormat.KEY_FRAME_RATE)
                                break
                            }
                        }
                        found
                    } finally {
                        ex.release()
                    }
                }.getOrNull()
            } else null
            val detectedFps = (frameCountFps ?: capFps ?: extractorFps ?: 30).coerceIn(MIN_VIDEO_FPS, MAX_VIDEO_FPS)
            if (w > 0 && h > 0) VideoProbeMetadata(w, h, durationMs, detectedFps) else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun isAnimatedBytes(bytes: ByteArray, extHint: String): Boolean {
        if (bytes.size < 12) return false
        val ext = extHint.lowercase().trimStart('.')
        return when {
            ext == "gif" || isGifHeader(bytes) -> countGifFrames(bytes) > 1
            ext == "webp" || isWebpHeader(bytes) -> isAnimatedWebp(bytes)
            ext == "avif" || AnimatedAvifIsobmff.hasAnimatedBrandInFtyp(bytes) -> AnimatedAvifIsobmff.isAnimatedAvif(bytes)
            ext == "jxl" || ImageDecodeCompat.isJxl(bytes) -> isAnimatedJxl(bytes)
            ext == "png" || ext == "apng" -> isApng(bytes)
            else -> false
        }
    }

    fun isGifHeader(bytes: ByteArray): Boolean =
        bytes.size >= 6 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte()

    fun isWebpHeader(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()

    fun isAnimatedWebp(bytes: ByteArray): Boolean {
        if (!isWebpHeader(bytes) || bytes.size < 30) return false
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val tag = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = readLeInt32(bytes, pos + 4)
            if (chunkSize < 0) break
            if (tag == "VP8X" && pos + 9 < bytes.size) {
                val flags = bytes[pos + 8].toInt() and 0xFF
                if ((flags and 0x02) != 0) return true
            }
            if (tag == "ANIM" || tag == "ANMF") return true
            pos += 8 + chunkSize + (chunkSize and 1)
        }
        return false
    }

    fun isApng(bytes: ByteArray): Boolean {
        if (bytes.size < 32 || bytes[0] != 0x89.toByte() || bytes[1] != 'P'.code.toByte()) return false
        var pos = 8
        while (pos + 12 <= bytes.size) {
            val len = ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.BIG_ENDIAN).int
            if (len < 0) break
            val tag = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            if (tag == "acTL") return true
            if (tag == "IDAT") return false
            pos += 12 + len
        }
        return false
    }

    /**
     * 纯 Kotlin 零解码 ISO/IEC 18181-1 JXL 码流头 `have_animation` 位解析（< 0.02ms，仅需前 256 字节）：
     * - 支持裸码流（FF 0A）与 ISOBMFF JXL 容器（`jxlc` / `jxlp` box）；
     * - 无需加载 80MB 整文件或初始化 libjxl，专供列表/搜索动图徽章与解码器秒判使用。
     */
    fun isAnimatedJxlHeader(headBytes: ByteArray): Boolean? {
        if (headBytes.size < 4) return null
        val codestreamOffset = locateJxlCodestreamOffset(headBytes) ?: return null
        if (codestreamOffset + 4 > headBytes.size) return null
        if (headBytes[codestreamOffset] != 0xFF.toByte() || headBytes[codestreamOffset + 1] != 0x0A.toByte()) {
            return null
        }
        val br = JxlLsbBitReader(headBytes, codestreamOffset + 2)
        if (!skipJxlSizeHeader(br)) return null
        val allDefault = br.readBits(1) ?: return null
        if (allDefault == 1) return false
        val extraFields = br.readBits(1) ?: return null
        if (extraFields == 0) return false
        br.readBits(3) ?: return null // orientation_minus_1
        val haveIntrinsicSize = br.readBits(1) ?: return null
        if (haveIntrinsicSize == 1 && !skipJxlSizeHeader(br)) return null
        val havePreview = br.readBits(1) ?: return null
        if (havePreview == 1 && !skipJxlPreviewHeader(br)) return null
        val haveAnimation = br.readBits(1) ?: return null
        return haveAnimation == 1
    }

    private fun locateJxlCodestreamOffset(bytes: ByteArray): Int? {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0x0A.toByte()) {
            return 0
        }
        // ISOBMFF JXL container: 00 00 00 0C 'J' 'X' 'L' ' ' 0D 0A 87 0A
        if (bytes.size >= 12 &&
            bytes[4] == 'J'.code.toByte() && bytes[5] == 'X'.code.toByte() &&
            bytes[6] == 'L'.code.toByte() && bytes[7] == ' '.code.toByte()
        ) {
            var pos = 0
            while (pos + 8 <= bytes.size) {
                val sz = ((bytes[pos].toLong() and 0xFFL) shl 24) or
                    ((bytes[pos + 1].toLong() and 0xFFL) shl 16) or
                    ((bytes[pos + 2].toLong() and 0xFFL) shl 8) or
                    (bytes[pos + 3].toLong() and 0xFFL)
                val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
                val hdrLen = if (sz == 1L) 16 else 8
                val boxSize = when {
                    sz == 0L -> (bytes.size - pos).toLong()
                    sz == 1L && pos + 16 <= bytes.size ->
                        ((bytes[pos + 8].toLong() and 0xFFL) shl 56) or
                            ((bytes[pos + 9].toLong() and 0xFFL) shl 48) or
                            ((bytes[pos + 10].toLong() and 0xFFL) shl 40) or
                            ((bytes[pos + 11].toLong() and 0xFFL) shl 32) or
                            ((bytes[pos + 12].toLong() and 0xFFL) shl 24) or
                            ((bytes[pos + 13].toLong() and 0xFFL) shl 16) or
                            ((bytes[pos + 14].toLong() and 0xFFL) shl 8) or
                            (bytes[pos + 15].toLong() and 0xFFL)
                    else -> sz
                }
                if (type == "jxlc") return pos + hdrLen
                if (type == "jxlp") return pos + hdrLen + 4 // skip 4-byte part index
                if (boxSize < 8L || pos + boxSize > Int.MAX_VALUE) break
                pos += boxSize.toInt()
            }
        }
        return null
    }

    private class JxlLsbBitReader(private val data: ByteArray, startByte: Int) {
        private var bitPos: Int = startByte * 8
        private val bitLimit: Int = data.size * 8

        fun readBits(count: Int): Int? {
            if (count == 0) return 0
            if (count < 0 || bitPos + count > bitLimit) return null
            var result = 0
            for (i in 0 until count) {
                val byteIdx = bitPos ushr 3
                val bitIdx = bitPos and 7
                val bit = (data[byteIdx].toInt() ushr bitIdx) and 1
                result = result or (bit shl i)
                bitPos++
            }
            return result
        }

        fun skipBits(count: Int): Boolean {
            if (count < 0 || bitPos + count > bitLimit) return false
            bitPos += count
            return true
        }
    }

    private fun skipJxlSizeHeader(br: JxlLsbBitReader): Boolean {
        val small = br.readBits(1) ?: return false
        if (small == 1) {
            if (!br.skipBits(5)) return false
            val ratio = br.readBits(3) ?: return false
            if (ratio == 0 && !br.skipBits(5)) return false
            return true
        }
        if (!skipJxlU32(br, 9, 13, 18, 30)) return false
        val ratio = br.readBits(3) ?: return false
        if (ratio == 0 && !skipJxlU32(br, 9, 13, 18, 30)) return false
        return true
    }

    private fun skipJxlPreviewHeader(br: JxlLsbBitReader): Boolean {
        val div8 = br.readBits(1) ?: return false
        if (div8 == 1) {
            if (!skipJxlU32(br, 0, 0, 5, 9)) return false
            val ratio = br.readBits(3) ?: return false
            if (ratio == 0 && !skipJxlU32(br, 0, 0, 5, 9)) return false
            return true
        }
        if (!skipJxlU32(br, 6, 8, 10, 12)) return false
        val ratio = br.readBits(3) ?: return false
        if (ratio == 0 && !skipJxlU32(br, 6, 8, 10, 12)) return false
        return true
    }

    private fun skipJxlU32(br: JxlLsbBitReader, b0: Int, b1: Int, b2: Int, b3: Int): Boolean {
        val sel = br.readBits(2) ?: return false
        val bits = when (sel) {
            0 -> b0
            1 -> b1
            2 -> b2
            else -> b3
        }
        return br.skipBits(bits)
    }

    fun isAnimatedJxl(bytes: ByteArray): Boolean {
        isAnimatedJxlHeader(bytes)?.let { return it }
        return runCatching {
            JxlAnimatedImage(bytes, PreferredColorConfig.RGBA_8888).use { img ->
                img.numberOfFrames > 1
            }
        }.getOrDefault(false)
    }

    /**
     * 快速统计 GIF 帧数（纯二进制扫描，无需完整解码）
     */
    fun countGifFrames(bytes: ByteArray): Int {
        if (!isGifHeader(bytes) || bytes.size < 14) return 0
        var pos = 13
        val packed = bytes[10].toInt() and 0xFF
        if ((packed and 0x80) != 0) {
            val gctSize = 3 * (1 shl ((packed and 0x07) + 1))
            pos += gctSize
        }
        var frames = 0
        while (pos < bytes.size) {
            when (bytes[pos].toInt() and 0xFF) {
                0x2C -> { // Image Descriptor
                    frames++
                    if (frames >= 2) return frames
                    if (pos + 10 >= bytes.size) break
                    val imgPacked = bytes[pos + 9].toInt() and 0xFF
                    pos += 10
                    if ((imgPacked and 0x80) != 0) {
                        pos += 3 * (1 shl ((imgPacked and 0x07) + 1))
                    }
                    pos += 1 // LZW min code size
                    pos = skipGifSubBlocks(bytes, pos)
                }
                0x21 -> { // Extension
                    if (pos + 2 >= bytes.size) break
                    pos += 2
                    pos = skipGifSubBlocks(bytes, pos)
                }
                0x3B -> break // Trailer
                else -> pos++
            }
        }
        return frames
    }

    /**
     * 尝试以动图模式执行格式转换：
     * - 返回 null 表示源文件不是动图（调用方走常规静图链路）
     * - 支持 GIF ⇄ 动态 JXL ⇄ 动态 WebP ⇄ 动态 AVIF (`avis`) 双向完整多帧互转
     * - 仅 HEIC 当前仅支持静图单帧时抛出清晰提示
     */
    fun transcodeAnimatedIfApplicable(
        srcBytes: ByteArray,
        srcExt: String,
        targetFormat: TargetImageFormat,
        quality: Int,
        lossless: Boolean,
        edit: ImageEditSpec,
        context: Context? = null,
        enableDedither: Boolean = true,
        enableAdaptiveVfr: Boolean = true,
        onStageProgress: ((String) -> Unit)? = null,
        transformBitmap: (Bitmap) -> Bitmap
    ): Pair<ByteArray, Pair<Int, Int>>? {
        if (!isAnimatedBytes(srcBytes, srcExt)) return null

        if (targetFormat == TargetImageFormat.HEIC) {
            throw IllegalStateException("当前内置 ${targetFormat.shortLabel} 编码器仅支持静态单帧；保留动态效果请改选动态 JXL、动态 WebP、动态 AVIF 或 GIF")
        }
        if (targetFormat == TargetImageFormat.JPEG || targetFormat == TargetImageFormat.PNG) {
            // 用户主动转静态 JPG/PNG 时走常规单帧静图流程
            return null
        }

        val isGifSource = isGifHeader(srcBytes) || srcExt.equals("gif", ignoreCase = true)

        // 极速无损直通：仅用户显式勾选无损且无视觉编辑时直调原生 C++ gif2JXL / apng2JXL；
        // 有损转换统一走去抖动 + VFR + 脏区裁剪动态 JXL 管线，显著压低体积
        if (targetFormat == TargetImageFormat.JXL && !edit.hasVisualEdit && lossless) {
            if (isGifSource) {
                val out = runCatching {
                    JxlCoder.Convenience.gif2JXL(
                        srcBytes,
                        100,
                        JxlEffort.SQUIRREL,
                        JxlDecodingSpeed.SLOWEST
                    )
                }.getOrNull()
                if (out != null && out.size > 16) {
                    val sz = runCatching { JxlCoder.getSize(out) }.getOrNull()
                    return out to ((sz?.width ?: 0) to (sz?.height ?: 0))
                }
            } else if (isApng(srcBytes)) {
                val out = runCatching {
                    JxlCoder.Convenience.apng2JXL(
                        srcBytes,
                        100,
                        JxlEffort.SQUIRREL,
                        JxlDecodingSpeed.SLOWEST
                    )
                }.getOrNull()
                if (out != null && out.size > 16) {
                    val sz = runCatching { JxlCoder.getSize(out) }.getOrNull()
                    return out to ((sz?.width ?: 0) to (sz?.height ?: 0))
                }
            }
        }

        // 通用多帧提取 + 逐帧编辑 + GIF 去抖动/VFR 预处理 + 编码为目标动图格式
        val maxExtractFrames = if (targetFormat == TargetImageFormat.AVIF && !InterFrameAv1Encoder.isAv1EncoderAvailable()) {
            MAX_VIDEO_FRAMES_AVIF
        } else {
            MAX_ANIMATED_FRAMES
        }
        val rawFrames = extractFrames(srcBytes, srcExt, maxFrames = maxExtractFrames)
        if (rawFrames.size <= 1) {
            rawFrames.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
            return null
        }

        var processedFrames: List<AnimatedFrame> = emptyList()
        val editedFrames = ArrayList<AnimatedFrame>(rawFrames.size)
        try {
            var targetW = 0
            var targetH = 0
            for (frame in rawFrames) {
                val edited = transformBitmap(frame.bitmap)
                if (edited !== frame.bitmap && !frame.bitmap.isRecycled) {
                    frame.bitmap.recycle()
                }
                val normalized = if (targetW == 0) {
                    targetW = ((edited.width.coerceAtLeast(2) + 1) / 2) * 2
                    targetH = ((edited.height.coerceAtLeast(2) + 1) / 2) * 2
                    if (edited.width != targetW || edited.height != targetH) {
                        val resized = Bitmap.createScaledBitmap(edited, targetW, targetH, true)
                        if (!edited.isRecycled) edited.recycle()
                        resized
                    } else edited
                } else if (edited.width != targetW || edited.height != targetH) {
                    val resized = Bitmap.createScaledBitmap(edited, targetW, targetH, true)
                    if (!edited.isRecycled) edited.recycle()
                    resized
                } else {
                    edited
                }
                editedFrames.add(AnimatedFrame(normalized, frame.durationMs.coerceIn(20, 5000)))
            }

            processedFrames = preprocessFramesForEncoding(
                frames = editedFrames,
                isGifSource = isGifSource,
                enableDedither = enableDedither && !lossless,
                enableAdaptiveVfr = enableAdaptiveVfr && !lossless,
                onStageProgress = onStageProgress
            )

            val encodedBytes = encodeFramesToFormat(
                frames = processedFrames,
                targetFormat = targetFormat,
                quality = quality,
                lossless = lossless,
                context = context,
                onStageProgress = onStageProgress
            )
            return encodedBytes to (targetW to targetH)
        } finally {
            processedFrames.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
            editedFrames.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
        }
    }

    /**
     * 将已准备好的帧序列统一编码为目标动图格式（动态 JXL / 动态 WebP / 动态 AVIF / GIF）。
     */
    fun encodeFramesToFormat(
        frames: List<AnimatedFrame>,
        targetFormat: TargetImageFormat,
        quality: Int,
        lossless: Boolean,
        context: Context? = null,
        onStageProgress: ((String) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null
    ): ByteArray {
        return when (targetFormat) {
            TargetImageFormat.JXL -> {
                onStageProgress?.invoke("编码动态 JXL (${frames.size} 帧)")
                encodeAnimatedJxl(frames, quality, lossless)
            }
            TargetImageFormat.WEBP -> {
                onStageProgress?.invoke("编码动态 WebP (${frames.size} 帧)")
                encodeAnimatedWebp(frames, quality, lossless)
            }
            TargetImageFormat.AVIF -> encodeAnimatedAvif(frames, quality, lossless, context, onStageProgress, isCancelled)
            TargetImageFormat.GIF -> {
                onStageProgress?.invoke("编码 GIF (${frames.size} 帧)")
                encodeAnimatedGif(frames)
            }
            else -> error("不支持的动图输出格式: ${targetFormat.shortLabel}")
        }
    }

    /**
     * 解帧支持：动态 JXL / 动态 AVIF (`avis`) / 动态 GIF / 动态 WebP
     */
    fun extractFrames(
        bytes: ByteArray,
        extHint: String,
        maxFrames: Int = MAX_ANIMATED_FRAMES,
        maxSide: Int = 0
    ): List<AnimatedFrame> {
        val ext = extHint.lowercase().trimStart('.')
        return when {
            ext == "jxl" || ImageDecodeCompat.isJxl(bytes) -> extractJxlFrames(bytes, maxFrames, maxSide)
            ext == "avif" || AnimatedAvifIsobmff.isAnimatedAvif(bytes) -> extractAvifFrames(bytes, maxFrames, maxSide)
            ext == "webp" || isWebpHeader(bytes) -> extractWebpFrames(bytes, maxFrames)
            ext == "gif" || isGifHeader(bytes) -> extractGifFrames(bytes, maxFrames)
            else -> emptyList()
        }
    }

    private fun extractJxlFrames(bytes: ByteArray, maxFrames: Int, maxSide: Int = 0): List<AnimatedFrame> {
        val frames = mutableListOf<AnimatedFrame>()
        val probedSize = runCatching { JxlCoder.getSize(bytes) }.getOrNull()
        val srcW = (probedSize?.width ?: 0).coerceAtLeast(1)
        val srcH = (probedSize?.height ?: 0).coerceAtLeast(1)
        val (reqW, reqH) = if (probedSize != null && maxSide > 0 && maxOf(srcW, srcH) > maxSide) {
            val scale = maxSide.toFloat() / maxOf(srcW, srcH).toFloat()
            ((srcW * scale).roundToInt().coerceAtLeast(1)) to ((srcH * scale).roundToInt().coerceAtLeast(1))
        } else {
            0 to 0
        }
        JxlAnimatedImage(bytes, PreferredColorConfig.RGBA_8888).use { anim ->
            val total = anim.numberOfFrames
            val count = min(total, maxFrames)
            for (i in 0 until count) {
                val bmp = anim.getFrame(i, reqW, reqH)
                val dur = anim.getFrameDuration(i).coerceIn(20, 5000)
                frames.add(AnimatedFrame(bmp, dur))
            }
        }
        return frames
    }

    /**
     * 解帧动态 AVIF (`avis` ISOBMFF)：拆出每帧 AV1 OBU 并重封装单帧 AVIF 交由 HeifCoder 解码，兼容 Android 8~16 全版本。
     */
    fun extractAvifFrames(bytes: ByteArray, maxFrames: Int = MAX_ANIMATED_FRAMES, maxSide: Int = 0): List<AnimatedFrame> {
        val demuxed = AnimatedAvifIsobmff.demuxAnimatedAvif(bytes, maxFrames) ?: return emptyList()
        if (demuxed.samples.isEmpty()) return emptyList()

        val coder = HeifCoder()
        val (reqW, reqH) = if (maxSide > 0 && maxOf(demuxed.width, demuxed.height) > maxSide) {
            val scale = maxSide.toFloat() / maxOf(demuxed.width, demuxed.height).toFloat()
            ((demuxed.width * scale).roundToInt().coerceAtLeast(1)) to ((demuxed.height * scale).roundToInt().coerceAtLeast(1))
        } else {
            0 to 0
        }

        val frames = ArrayList<AnimatedFrame>(demuxed.samples.size)
        for (sample in demuxed.samples) {
            if (!demuxed.allIntra && !sample.isSync) continue
            val singleAvif = AnimatedAvifIsobmff.wrapSingleFrameAvif(
                width = demuxed.width,
                height = demuxed.height,
                av1C = demuxed.av1C,
                obuBytes = sample.obuBytes,
                colr = demuxed.colr
            )
            val bmp = runCatching {
                if (reqW > 0 && reqH > 0) {
                    coder.decodeSampled(singleAvif, reqW, reqH, HeifColorConfig.RGBA_8888, HeifScaleMode.FIT)
                } else {
                    coder.decode(singleAvif, HeifColorConfig.RGBA_8888)
                }
            }.getOrNull()
            if (bmp != null) {
                frames.add(AnimatedFrame(bmp, sample.durationMs.coerceIn(20, 5000)))
            }
        }
        return frames
    }

    /**
     * 本地视频安全抽帧为动图帧序列（支持 MP4 / MKV / MOV / WebM 等）：
     * - 自动读取视频总时长与宽高旋转方向，API 27+ 直调硬件 `getScaledFrameAtTime` 防 4K 爆内存；
     * - 若时长 × 帧率超出目标格式安全帧数上限，自动均匀拉宽采样步长以完整覆盖用户所选截取时长；
     * - 支持同步应用裁剪/旋转/滤镜等 `ImageEditSpec`。
     */
    fun extractVideoFrames(
        videoFile: File,
        options: VideoToAnimatedOptions,
        maxFrames: Int = MAX_VIDEO_FRAMES_FAST,
        edit: ImageEditSpec = ImageEditSpec(),
        onStageProgress: ((String) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null,
        transformBitmap: (Bitmap) -> Bitmap = { it }
    ): List<AnimatedFrame> {
        require(videoFile.exists() && videoFile.isFile) { "视频文件不存在：${videoFile.absolutePath}" }
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<AnimatedFrame>()
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val srcW = if (rot == 90 || rot == 270) rawH else rawW
            val srcH = if (rot == 90 || rot == 270) rawW else rawH
            require(srcW > 0 && srcH > 0) { "无法读取视频分辨率：${videoFile.name}" }

            val plan = computeVideoFramePlan(
                videoDurationMs = durationMs,
                sourceFps = probeVideoMetadata(videoFile)?.sourceFps ?: 30,
                options = options
            )
            val frameCount = if (maxFrames > 0) plan.frameCount.coerceAtMost(maxFrames) else plan.frameCount
            val actualStepMs = (plan.effectiveClipMs.toDouble() / frameCount.toDouble()).roundToInt().coerceIn(16, 2000)

            val requestedMaxSide = if (edit.maxSide > 0) edit.maxSide else options.maxSide
            val longest = maxOf(srcW, srcH)
            val scale = if (requestedMaxSide > 0 && longest > requestedMaxSide) {
                requestedMaxSide.toFloat() / longest.toFloat()
            } else 1f
            // 保证偶数宽高，提升 AV1 / WebP / JXL 4:2:0 色度子采样兼容性
            val targetW = ((srcW * scale).roundToInt().coerceAtLeast(2) / 2) * 2
            val targetH = ((srcH * scale).roundToInt().coerceAtLeast(2) / 2) * 2

            var outW = 0
            var outH = 0
            for (i in 0 until frameCount) {
                if (isCancelled?.invoke() == true) {
                    throw java.util.concurrent.CancellationException("任务已停止")
                }
                if (i == 0 || (i + 1) % 4 == 0 || i + 1 == frameCount) {
                    onStageProgress?.invoke("抽帧 ${i + 1}/$frameCount")
                }
                val timeUs = (i.toLong() * actualStepMs.toLong() * 1000L).coerceAtMost((durationMs.coerceAtLeast(1L) - 1L).coerceAtLeast(0L) * 1000L)
                val rawBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    runCatching {
                        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetW, targetH)
                    }.getOrNull() ?: runCatching {
                        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH)
                    }.getOrNull()
                } else {
                    val full = runCatching {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    }.getOrNull() ?: runCatching {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull()
                    if (full != null && (full.width > targetW || full.height > targetH)) {
                        val s = Bitmap.createScaledBitmap(full, targetW, targetH, true)
                        if (s !== full && !full.isRecycled) full.recycle()
                        s
                    } else full
                } ?: continue

                val argb = if (rawBmp.config != Bitmap.Config.ARGB_8888) {
                    val copy = rawBmp.copy(Bitmap.Config.ARGB_8888, false)
                    if (!rawBmp.isRecycled) rawBmp.recycle()
                    copy ?: continue
                } else rawBmp

                val edited = if (edit.hasVisualEdit) {
                    val e = transformBitmap(argb)
                    if (e !== argb && !argb.isRecycled) argb.recycle()
                    e
                } else argb

                val normalized = if (outW == 0) {
                    outW = ((edited.width.coerceAtLeast(2) + 1) / 2) * 2
                    outH = ((edited.height.coerceAtLeast(2) + 1) / 2) * 2
                    if (edited.width != outW || edited.height != outH) {
                        val r = Bitmap.createScaledBitmap(edited, outW, outH, true)
                        if (!edited.isRecycled) edited.recycle()
                        r
                    } else edited
                } else if (edited.width != outW || edited.height != outH) {
                    val r = Bitmap.createScaledBitmap(edited, outW, outH, true)
                    if (!edited.isRecycled) edited.recycle()
                    r
                } else edited

                frames.add(AnimatedFrame(normalized, actualStepMs.coerceIn(16, 2000)))
            }
            return frames
        } catch (t: Throwable) {
            frames.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
            throw t
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * 零 OOM 逐帧流式视频转动态图管线（支持最高 60fps 与完整视频不限时长）：
     * - 每次仅在内存中保留 1 帧 Bitmap（~2–4 MB），抽帧 -> 修图 -> 立即送入对应动图编码器 -> 立刻 recycle；
     * - 支持全部 4 种动态格式（动态 JXL / 动态 AVIF / 动态 WebP / GIF），彻底解除 15fps 与时长硬限制；
     * - 每帧实时向「任务」页回报 `格式 i/N 帧 (pct%)`，并支持随时取消停止。
     */
    fun transcodeVideoToAnimatedStreaming(
        videoFile: File,
        targetFormat: TargetImageFormat,
        options: VideoToAnimatedOptions,
        quality: Int,
        lossless: Boolean,
        edit: ImageEditSpec = ImageEditSpec(),
        context: Context? = null,
        onStageProgress: ((String) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null,
        transformBitmap: (Bitmap) -> Bitmap = { it }
    ): Pair<ByteArray, Pair<Int, Int>> {
        require(videoFile.exists() && videoFile.isFile) { "视频文件不存在：${videoFile.absolutePath}" }
        require(targetFormat.supportsAnimation) { "视频转动态图仅支持导出为动态 JXL、动态 WebP、动态 AVIF 或 GIF" }

        val meta = probeVideoMetadata(videoFile)
            ?: throw IllegalStateException("无法读取视频分辨率与时长：${videoFile.name}")
        val plan = computeVideoFramePlan(meta.durationMs, meta.sourceFps, options, targetFormat, lossless)
        val requestedMaxSide = if (edit.maxSide > 0) edit.maxSide else options.maxSide
        val longest = maxOf(meta.width, meta.height)
        val scale = if (requestedMaxSide > 0 && longest > requestedMaxSide) {
            requestedMaxSide.toFloat() / longest.toFloat()
        } else 1f
        val targetW = ((meta.width * scale).roundToInt().coerceAtLeast(2) / 2) * 2
        val targetH = ((meta.height * scale).roundToInt().coerceAtLeast(2) / 2) * 2
        val effectiveQuality = quality.coerceIn(40, 100)
        val avifEffectiveQuality = resolveAnimatedAvifQuality(effectiveQuality)
        val jxlEffectiveQuality = if (lossless) 100 else resolveAnimatedJxlQuality(effectiveQuality)
        val jxlEffectiveEffort = resolveAnimatedJxlEffort(plan.frameCount, targetW.toLong() * targetH.toLong())

        // 优先走真帧间预测动态 AVIF (`video/av01` MediaCodec GOP=120~240 + 强制 YUV 4:2:0 + 剥离 Alpha 轨道)
        // 相比全关键帧 All-Intra 体积可再降 55%~75%，且全程流式 1 帧内存零 OOM
        if (targetFormat == TargetImageFormat.AVIF && !lossless && InterFrameAv1Encoder.isAv1EncoderAvailable()) {
            val interFrameResult = transcodeVideoToInterFrameAvif(
                videoFile = videoFile,
                meta = meta,
                plan = plan,
                targetW = targetW,
                targetH = targetH,
                avifQuality = avifEffectiveQuality,
                enableAdaptiveVfr = options.enableAdaptiveVfr,
                edit = edit,
                onStageProgress = onStageProgress,
                isCancelled = isCancelled,
                transformBitmap = transformBitmap
            )
            if (interFrameResult != null) {
                return interFrameResult
            }
            Log.w(TAG, "Inter-frame AV1 codec fallback to intra HeifCoder for ${videoFile.name}")
        }

        val retriever = MediaMetadataRetriever()
        var rustJxlSession: RustAlbumCore.JxlAnimSession? = null
        var rustJxlTried = false
        var jxlEncoder: JxlAnimatedEncoder? = null
        val avifCoder = if (targetFormat == TargetImageFormat.AVIF) {
            if (context != null) HeifCoder(context) else HeifCoder()
        } else null
        val avifSamples = if (targetFormat == TargetImageFormat.AVIF) {
            ArrayList<AnimatedAvifIsobmff.AvifTrackSample>(plan.frameCount)
        } else null
        var sharedAv1C: ByteArray? = null
        var sharedPixi: ByteArray? = null
        var sharedColr: ByteArray? = null

        val webpBody = if (targetFormat == TargetImageFormat.WEBP) ByteArrayOutputStream() else null
        val webpCompressFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (lossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

        val gifOut = if (targetFormat == TargetImageFormat.GIF) ByteArrayOutputStream() else null
        var gifPixels: IntArray? = null
        var gifIndexed: ByteArray? = null

        var outW = 0
        var outH = 0
        var encodedFrames = 0
        var lastLuma: ByteArray? = null
        var pendingFrame: Bitmap? = null
        var pendingDurationMs = 0
        val fmtTag = if (targetFormat == TargetImageFormat.GIF) "GIF" else "动态 ${targetFormat.shortLabel}"

        fun emitSingleFrame(frameBmp: Bitmap, durationMs: Int) {
            val clampedDur = durationMs.coerceIn(16, 5000)
            when (targetFormat) {
                TargetImageFormat.JXL -> {
                    if (!rustJxlTried) {
                        rustJxlTried = true
                        rustJxlSession = RustAlbumCore.createJxlAnimSession(
                            width = outW,
                            height = outH,
                            hasAlpha = false,
                            quality = jxlEffectiveQuality,
                            effort = jxlEffectiveEffort,
                            lossless = lossless
                        )
                    }
                    val nativeSess = rustJxlSession
                    if (nativeSess != null) {
                        val added = nativeSess.addFrame(frameBmp, clampedDur)
                        if (!added) {
                            // 若首帧脏区原生编码异常，安全销毁并无缝回退至标准 JxlAnimatedEncoder
                            nativeSess.close()
                            rustJxlSession = null
                            if (encodedFrames == 0) {
                                val compression = if (lossless) JxlCompressionOption.LOSSLESS else JxlCompressionOption.LOSSY
                                val enc = JxlAnimatedEncoder(
                                    outW, outH, 0,
                                    JxlChannelsConfiguration.RGB,
                                    compression, jxlEffectiveEffort, jxlEffectiveQuality,
                                    JxlDecodingSpeed.SLOWEST, JxlEncodingDataPixelFormat.UNSIGNED_8
                                ).also { jxlEncoder = it }
                                enc.addFrame(frameBmp, clampedDur)
                            } else {
                                error("动态 JXL 第 ${encodedFrames + 1} 帧编码失败")
                            }
                        }
                    } else {
                        val enc = jxlEncoder ?: run {
                            val compression = if (lossless) JxlCompressionOption.LOSSLESS else JxlCompressionOption.LOSSY
                            // 视频帧不含透明通道，直接用 RGB 剥离 Alpha 轨道，配合 SLOWEST 完整压缩工具链与动态质量收敛
                            JxlAnimatedEncoder(
                                outW, outH, 0,
                                JxlChannelsConfiguration.RGB,
                                compression, jxlEffectiveEffort, jxlEffectiveQuality,
                                JxlDecodingSpeed.SLOWEST, JxlEncodingDataPixelFormat.UNSIGNED_8
                            ).also { jxlEncoder = it }
                        }
                        enc.addFrame(frameBmp, clampedDur)
                    }
                }

                TargetImageFormat.AVIF -> {
                    val opaque = if (frameBmp.hasAlpha()) {
                        val flat = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        val c = Canvas(flat)
                        c.drawColor(Color.BLACK)
                        c.drawBitmap(frameBmp, 0f, 0f, null)
                        flat.setHasAlpha(false)
                        flat
                    } else frameBmp
                    val singleAvif = try {
                        avifCoder!!.encodeAvif(
                            bitmap = opaque,
                            quality = if (lossless) effectiveQuality else avifEffectiveQuality,
                            preciseMode = if (lossless) PreciseMode.LOSSLESS else PreciseMode.LOSSY,
                            speed = AvifSpeed.NINE
                        )
                    } finally {
                        if (opaque !== frameBmp && !opaque.isRecycled) opaque.recycle()
                    }
                    val extracted = AnimatedAvifIsobmff.extractPrimaryAv1Frame(singleAvif)
                        ?: error("动态 AVIF 第 ${encodedFrames + 1} 帧 OBU 码流提取失败")
                    if (sharedAv1C == null) {
                        sharedAv1C = extracted.av1C
                        sharedPixi = extracted.pixi
                        sharedColr = extracted.colr
                    }
                    avifSamples!!.add(
                        AnimatedAvifIsobmff.AvifTrackSample(
                            obuBytes = extracted.obuPayload,
                            durationMs = clampedDur,
                            isSync = true
                        )
                    )
                }

                TargetImageFormat.WEBP -> {
                    val body = webpBody!!
                    if (encodedFrames == 0) {
                        body.write("VP8X".toByteArray(Charsets.US_ASCII))
                        writeLeInt32(body, 10)
                        body.write(0x12)
                        body.write(0); body.write(0); body.write(0)
                        writeLeUInt24(body, outW - 1)
                        writeLeUInt24(body, outH - 1)
                        body.write("ANIM".toByteArray(Charsets.US_ASCII))
                        writeLeInt32(body, 6)
                        body.write(byteArrayOf(0, 0, 0, 0, 0, 0))
                    }
                    val frameOut = ByteArrayOutputStream()
                    check(frameBmp.compress(webpCompressFmt, effectiveQuality, frameOut)) { "单帧 WebP 编码失败" }
                    val frameChunks = extractWebpFrameChunks(frameOut.toByteArray())
                    val anmfSize = 16 + frameChunks.size
                    body.write("ANMF".toByteArray(Charsets.US_ASCII))
                    writeLeInt32(body, anmfSize)
                    writeLeUInt24(body, 0)
                    writeLeUInt24(body, 0)
                    writeLeUInt24(body, outW - 1)
                    writeLeUInt24(body, outH - 1)
                    writeLeUInt24(body, clampedDur)
                    body.write(0x03)
                    body.write(frameChunks)
                    if ((anmfSize and 1) == 1) body.write(0)
                }

                TargetImageFormat.GIF -> {
                    val out = gifOut!!
                    if (encodedFrames == 0) {
                        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
                        writeLeInt16(out, outW)
                        writeLeInt16(out, outH)
                        out.write(0xF7)
                        out.write(255)
                        out.write(0)
                        for (r in 0 until 6) {
                            for (g in 0 until 7) {
                                for (b in 0 until 6) {
                                    out.write(r * 51)
                                    out.write((g * 255) / 6)
                                    out.write(b * 51)
                                }
                            }
                        }
                        repeat(4) { out.write(0); out.write(0); out.write(0) }
                        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
                        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
                        out.write(byteArrayOf(0x03, 0x01, 0x00, 0x00, 0x00))
                        gifPixels = IntArray(outW * outH)
                        gifIndexed = ByteArray(outW * outH)
                    }
                    val pixels = gifPixels!!
                    val indexed = gifIndexed!!
                    frameBmp.getPixels(pixels, 0, outW, 0, 0, outW, outH)
                    for (p in pixels.indices) {
                        val c = pixels[p]
                        val a = (c ushr 24) and 0xFF
                        if (a < 128) {
                            indexed[p] = 255.toByte()
                        } else {
                            val r = (((c ushr 16) and 0xFF) * 5 + 127) / 255
                            val g = (((c ushr 8) and 0xFF) * 6 + 127) / 255
                            val b = ((c and 0xFF) * 5 + 127) / 255
                            indexed[p] = (r * 42 + g * 6 + b).toByte()
                        }
                    }
                    val delayCs = (clampedDur / 10).coerceIn(2, 65535)
                    out.write(byteArrayOf(0x21, 0xF9.toByte(), 0x04, 0x09))
                    writeLeInt16(out, delayCs)
                    out.write(255)
                    out.write(0)
                    out.write(0x2C)
                    writeLeInt16(out, 0)
                    writeLeInt16(out, 0)
                    writeLeInt16(out, outW)
                    writeLeInt16(out, outH)
                    out.write(0)
                    writeGifLzwData(out, indexed, 8)
                }

                else -> error("不支持的视频转动图格式: ${targetFormat.shortLabel}")
            }
            encodedFrames++
        }

        try {
            retriever.setDataSource(videoFile.absolutePath)
            val maxTimeUs = (meta.durationMs.coerceAtLeast(1L) - 1L).coerceAtLeast(0L) * 1000L

            for (i in 0 until plan.frameCount) {
                if (isCancelled?.invoke() == true) {
                    throw java.util.concurrent.CancellationException("任务已停止")
                }
                if (i == 0 || (i + 1) % 3 == 0 || i + 1 == plan.frameCount) {
                    val pct = (((i + 1) * 100) / plan.frameCount).coerceIn(0, 99)
                    onStageProgress?.invoke("$fmtTag ${i + 1}/${plan.frameCount} 帧 ($pct%)")
                }

                val timeUs = (i.toLong() * plan.stepMs.toLong() * 1000L).coerceAtMost(maxTimeUs)
                val rawBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    runCatching {
                        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetW, targetH)
                    }.getOrNull() ?: runCatching {
                        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH)
                    }.getOrNull()
                } else {
                    val full = runCatching {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    }.getOrNull() ?: runCatching {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull()
                    if (full != null && (full.width > targetW || full.height > targetH)) {
                        val s = Bitmap.createScaledBitmap(full, targetW, targetH, true)
                        if (s !== full && !full.isRecycled) full.recycle()
                        s
                    } else full
                } ?: continue

                val argb = if (rawBmp.config != Bitmap.Config.ARGB_8888) {
                    val copy = rawBmp.copy(Bitmap.Config.ARGB_8888, false)
                    if (!rawBmp.isRecycled) rawBmp.recycle()
                    copy ?: continue
                } else rawBmp

                val edited = if (edit.hasVisualEdit) {
                    val e = transformBitmap(argb)
                    if (e !== argb && !argb.isRecycled) argb.recycle()
                    e
                } else argb

                val frameBmp = if (outW == 0) {
                    outW = ((edited.width.coerceAtLeast(2) + 1) / 2) * 2
                    outH = ((edited.height.coerceAtLeast(2) + 1) / 2) * 2
                    if (edited.width != outW || edited.height != outH) {
                        val r = Bitmap.createScaledBitmap(edited, outW, outH, true)
                        if (!edited.isRecycled) edited.recycle()
                        r
                    } else edited
                } else if (edited.width != outW || edited.height != outH) {
                    val r = Bitmap.createScaledBitmap(edited, outW, outH, true)
                    if (!edited.isRecycled) edited.recycle()
                    r
                } else edited

                // 流式自适应 VFR 静态帧合并（仅多留 1 帧 pending，合并连续相似帧延长时长并立刻回收冗余帧）
                if (options.enableAdaptiveVfr && !lossless) {
                    val curLuma = extractTinyLuma(frameBmp, 48)
                    val prev = pendingFrame
                    val prevLuma = lastLuma
                    if (prev != null && prevLuma != null) {
                        val sad = computeByteArraySad(prevLuma, curLuma)
                        val staticSadLimit = if (targetFormat == TargetImageFormat.JXL) 2.8f else 1.85f
                        val fastMinMs = if (targetFormat == TargetImageFormat.JXL && options.fps <= 0) 50 else 33
                        val isStaticDuplicate = sad < staticSadLimit && pendingDurationMs + plan.stepMs <= 1200
                        val isSurplusFast = pendingDurationMs < fastMinMs && sad < 13f
                        if (isStaticDuplicate || isSurplusFast) {
                            pendingDurationMs += plan.stepMs
                            if (!frameBmp.isRecycled) frameBmp.recycle()
                            continue
                        } else {
                            try {
                                emitSingleFrame(prev, pendingDurationMs)
                            } finally {
                                if (!prev.isRecycled) prev.recycle()
                            }
                            pendingFrame = frameBmp
                            lastLuma = curLuma
                            pendingDurationMs = plan.stepMs
                        }
                    } else {
                        pendingFrame = frameBmp
                        lastLuma = curLuma
                        pendingDurationMs = plan.stepMs
                    }
                } else {
                    try {
                        emitSingleFrame(frameBmp, plan.stepMs)
                    } finally {
                        if (!frameBmp.isRecycled) frameBmp.recycle()
                    }
                }
            }

            // 冲刷最后一帧 pending（若全视频高度静止仅剩 1 帧，拆为 2 帧保动图容器合法）
            pendingFrame?.let { lastBmp ->
                try {
                    if (encodedFrames == 0 && pendingDurationMs >= 40) {
                        val half = (pendingDurationMs / 2).coerceAtLeast(20)
                        emitSingleFrame(lastBmp, half)
                        emitSingleFrame(lastBmp, (pendingDurationMs - half).coerceAtLeast(20))
                    } else {
                        emitSingleFrame(lastBmp, pendingDurationMs.coerceAtLeast(20))
                    }
                } finally {
                    if (!lastBmp.isRecycled) lastBmp.recycle()
                    pendingFrame = null
                }
            }

            require(encodedFrames >= 2) { "无法从视频中提取足够帧数，请检查视频文件是否完整" }
            onStageProgress?.invoke("封装 $fmtTag ($encodedFrames 帧)...")

            val finalBytes = when (targetFormat) {
                TargetImageFormat.JXL -> {
                    rustJxlSession?.let { sess ->
                        rustJxlSession = null
                        sess.finish() ?: error("动态 JXL 编码输出为空")
                    } ?: jxlEncoder!!.encode()
                }
                TargetImageFormat.AVIF -> AnimatedAvifIsobmff.muxAnimatedAvif(
                    width = outW,
                    height = outH,
                    av1C = sharedAv1C ?: error("动态 AVIF 缺少 av1C 配置"),
                    frames = avifSamples!!,
                    pixi = sharedPixi,
                    colr = sharedColr
                )
                TargetImageFormat.WEBP -> {
                    val payload = webpBody!!.toByteArray()
                    ByteArrayOutputStream(12 + payload.size).apply {
                        write("RIFF".toByteArray(Charsets.US_ASCII))
                        writeLeInt32(this, 4 + payload.size)
                        write("WEBP".toByteArray(Charsets.US_ASCII))
                        write(payload)
                    }.toByteArray()
                }
                TargetImageFormat.GIF -> {
                    gifOut!!.write(0x3B)
                    gifOut.toByteArray()
                }
                else -> error("不支持的格式")
            }
            return finalBytes to (outW to outH)
        } finally {
            pendingFrame?.let { if (!it.isRecycled) it.recycle() }
            runCatching { rustJxlSession?.close() }
            runCatching { jxlEncoder?.close() }
            runCatching { retriever.release() }
        }
    }

    /**
     * 流式真帧间预测动态 AVIF 编码通道（GOP=120~240，单帧流式 0 OOM + 内联自适应 VFR 静态帧合并）。
     */
    private fun transcodeVideoToInterFrameAvif(
        videoFile: File,
        meta: VideoProbeMetadata,
        plan: VideoFrameSamplingPlan,
        targetW: Int,
        targetH: Int,
        avifQuality: Int,
        enableAdaptiveVfr: Boolean,
        edit: ImageEditSpec,
        onStageProgress: ((String) -> Unit)?,
        isCancelled: (() -> Boolean)?,
        transformBitmap: (Bitmap) -> Bitmap
    ): Pair<ByteArray, Pair<Int, Int>>? {
        val retriever = MediaMetadataRetriever()
        var pendingBmp: Bitmap? = null
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val maxTimeUs = (meta.durationMs.coerceAtLeast(1L) - 1L).coerceAtLeast(0L) * 1000L

            fun decodeNormalizedFrame(index: Int, forcedOutW: Int, forcedOutH: Int): Bitmap? {
                val timeUs = (index.toLong() * plan.stepMs.toLong() * 1000L).coerceAtMost(maxTimeUs)
                val rawBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    runCatching {
                        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetW, targetH)
                    }.getOrNull() ?: runCatching {
                        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH)
                    }.getOrNull()
                } else {
                    val full = runCatching {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    }.getOrNull() ?: runCatching {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull()
                    if (full != null && (full.width > targetW || full.height > targetH)) {
                        val s = Bitmap.createScaledBitmap(full, targetW, targetH, true)
                        if (s !== full && !full.isRecycled) full.recycle()
                        s
                    } else full
                } ?: return null

                val argb = if (rawBmp.config != Bitmap.Config.ARGB_8888) {
                    val copy = rawBmp.copy(Bitmap.Config.ARGB_8888, false)
                    if (!rawBmp.isRecycled) rawBmp.recycle()
                    copy ?: return null
                } else rawBmp

                val edited = if (edit.hasVisualEdit) {
                    val e = transformBitmap(argb)
                    if (e !== argb && !argb.isRecycled) argb.recycle()
                    e
                } else argb

                val wantW = if (forcedOutW > 0) forcedOutW else ((edited.width.coerceAtLeast(2) + 1) / 2) * 2
                val wantH = if (forcedOutH > 0) forcedOutH else ((edited.height.coerceAtLeast(2) + 1) / 2) * 2
                return if (edited.width != wantW || edited.height != wantH) {
                    val r = Bitmap.createScaledBitmap(edited, wantW, wantH, true)
                    if (!edited.isRecycled) edited.recycle()
                    r
                } else edited
            }

            // 探测首帧获取最终旋转/裁剪后的真实偶数尺寸
            val firstFrame = decodeNormalizedFrame(0, 0, 0) ?: return null
            val outW = firstFrame.width
            val outH = firstFrame.height
            pendingBmp = firstFrame
            var pendingLuma: ByteArray? = if (enableAdaptiveVfr) extractTinyLuma(firstFrame, 48) else null
            var pendingDurMs = plan.stepMs
            var nextReadIdx = 1
            var emittedCount = 0

            val encoded = InterFrameAv1Encoder.encodeStreaming(
                width = outW,
                height = outH,
                frameCount = plan.frameCount,
                nominalFps = plan.effectiveFps,
                quality = avifQuality,
                nextFrame = {
                    if (isCancelled?.invoke() == true) {
                        throw java.util.concurrent.CancellationException("任务已停止")
                    }
                    if (!enableAdaptiveVfr) {
                        val bmp = if (emittedCount == 0 && pendingBmp != null) {
                            val b = pendingBmp!!
                            pendingBmp = null
                            b
                        } else if (nextReadIdx < plan.frameCount) {
                            decodeNormalizedFrame(nextReadIdx++, outW, outH)
                        } else null
                        if (bmp != null) {
                            emittedCount++
                            bmp to plan.stepMs.coerceIn(16, 5000)
                        } else null
                    } else {
                        // 流式 VFR 聚合：向前探测后续帧，合并静态重复帧时长，只吐出真正发生变化的帧
                        var readyBmp: Bitmap? = null
                        var readyDur = 0
                        while (readyBmp == null) {
                            val curPending = pendingBmp ?: break
                            if (nextReadIdx >= plan.frameCount) {
                                readyBmp = curPending
                                readyDur = pendingDurMs
                                pendingBmp = null
                                break
                            }
                            val candidate = decodeNormalizedFrame(nextReadIdx++, outW, outH) ?: continue
                            val candLuma = extractTinyLuma(candidate, 48)
                            val prevLuma = pendingLuma
                            val sad = if (prevLuma != null) computeByteArraySad(prevLuma, candLuma) else 255f
                            val isStaticDup = sad < 1.85f && pendingDurMs + plan.stepMs <= 1200
                            val isSurplusFast = pendingDurMs < 33 && sad < 12f
                            if (isStaticDup || isSurplusFast) {
                                pendingDurMs += plan.stepMs
                                if (!candidate.isRecycled) candidate.recycle()
                            } else {
                                readyBmp = curPending
                                readyDur = pendingDurMs
                                pendingBmp = candidate
                                pendingLuma = candLuma
                                pendingDurMs = plan.stepMs
                            }
                        }
                        if (readyBmp != null) {
                            emittedCount++
                            readyBmp to readyDur.coerceIn(16, 5000)
                        } else null
                    }
                },
                onProgress = { done, total ->
                    val pct = ((done * 100) / total.coerceAtLeast(1)).coerceIn(0, 99)
                    onStageProgress?.invoke("帧间动态 AVIF $done/$total 帧 ($pct%)")
                },
                isCancelled = isCancelled
            ) ?: return null

            if (encoded.samples.size < 2) return null
            onStageProgress?.invoke("封装帧间动态 AVIF (${encoded.samples.size} 帧)...")
            val bytes = AnimatedAvifIsobmff.muxAnimatedAvif(
                width = encoded.width,
                height = encoded.height,
                av1C = encoded.av1C,
                frames = encoded.samples,
                pixi = null,
                colr = null
            )
            return bytes to (encoded.width to encoded.height)
        } finally {
            pendingBmp?.let { if (!it.isRecycled) it.recycle() }
            runCatching { retriever.release() }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractGifFrames(bytes: ByteArray, maxFrames: Int): List<AnimatedFrame> {
        val delays = parseGifFrameDelaysMs(bytes)
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return emptyList()
        val w = movie.width()
        val h = movie.height()
        if (w <= 0 || h <= 0) return emptyList()

        val totalDur = movie.duration().coerceAtLeast(delays.sum().coerceAtLeast(100))
        val frameDelays = if (delays.size >= 2) {
            delays.take(maxFrames)
        } else {
            val step = (totalDur / 24).coerceIn(40, 120)
            val n = (totalDur / step).coerceIn(2, min(maxFrames, 48))
            List(n) { step }
        }

        val frames = ArrayList<AnimatedFrame>(frameDelays.size)
        var t = 0
        for (d in frameDelays) {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            movie.setTime(t.coerceIn(0, (totalDur - 1).coerceAtLeast(0)))
            movie.draw(canvas, 0f, 0f)
            frames.add(AnimatedFrame(bmp, d.coerceIn(20, 5000)))
            t += d
        }
        return frames
    }

    internal fun parseGifFrameDelaysMs(bytes: ByteArray): List<Int> {
        val out = mutableListOf<Int>()
        if (!isGifHeader(bytes) || bytes.size < 14) return out
        var pos = 13
        val packed = bytes[10].toInt() and 0xFF
        if ((packed and 0x80) != 0) {
            pos += 3 * (1 shl ((packed and 0x07) + 1))
        }
        var pendingDelayMs = 100
        while (pos < bytes.size) {
            when (bytes[pos].toInt() and 0xFF) {
                0x21 -> { // Extension
                    if (pos + 2 >= bytes.size) break
                    val label = bytes[pos + 1].toInt() and 0xFF
                    if (label == 0xF9 && pos + 6 < bytes.size) {
                        val lo = bytes[pos + 4].toInt() and 0xFF
                        val hi = bytes[pos + 5].toInt() and 0xFF
                        val cs = lo or (hi shl 8)
                        pendingDelayMs = (cs * 10).takeIf { it >= 20 } ?: 100
                    }
                    pos += 2
                    pos = skipGifSubBlocks(bytes, pos)
                }
                0x2C -> { // Image Descriptor
                    out.add(pendingDelayMs)
                    pendingDelayMs = 100
                    if (pos + 10 >= bytes.size) break
                    val imgPacked = bytes[pos + 9].toInt() and 0xFF
                    pos += 10
                    if ((imgPacked and 0x80) != 0) {
                        pos += 3 * (1 shl ((imgPacked and 0x07) + 1))
                    }
                    pos += 1
                    pos = skipGifSubBlocks(bytes, pos)
                }
                0x3B -> break
                else -> pos++
            }
        }
        return out
    }

    private fun skipGifSubBlocks(bytes: ByteArray, start: Int): Int {
        var pos = start
        while (pos < bytes.size) {
            val blockSize = bytes[pos].toInt() and 0xFF
            pos++
            if (blockSize == 0) break
            pos += blockSize
        }
        return pos
    }

    /**
     * 解析标准 RIFF 动态 WebP（VP8X + ANIM + ANMF）并按画布合成每一帧
     */
    private fun extractWebpFrames(bytes: ByteArray, maxFrames: Int): List<AnimatedFrame> {
        if (!isWebpHeader(bytes)) return emptyList()
        var canvasW = 0
        var canvasH = 0
        var bgColor = Color.TRANSPARENT
        var pos = 12

        val anmfChunks = mutableListOf<Pair<Int, Int>>()
        while (pos + 8 <= bytes.size) {
            val tag = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = readLeInt32(bytes, pos + 4)
            if (size < 0 || pos + 8 + size > bytes.size) break
            when (tag) {
                "VP8X" -> if (size >= 10) {
                    canvasW = readLeUInt24(bytes, pos + 12) + 1
                    canvasH = readLeUInt24(bytes, pos + 15) + 1
                }
                "ANIM" -> if (size >= 6) {
                    val b = bytes[pos + 8].toInt() and 0xFF
                    val g = bytes[pos + 9].toInt() and 0xFF
                    val r = bytes[pos + 10].toInt() and 0xFF
                    val a = bytes[pos + 11].toInt() and 0xFF
                    bgColor = Color.argb(a, r, g, b)
                }
                "ANMF" -> if (size > 16 && anmfChunks.size < maxFrames) {
                    anmfChunks.add((pos + 8) to size)
                }
            }
            pos += 8 + size + (size and 1)
        }
        if (canvasW <= 0 || canvasH <= 0 || anmfChunks.isEmpty()) return emptyList()

        val frames = ArrayList<AnimatedFrame>(anmfChunks.size)
        val runningCanvasBmp = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
        val runningCanvas = Canvas(runningCanvasBmp)
        runningCanvas.drawColor(bgColor, PorterDuff.Mode.SRC)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val replacePaint = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.SRC) }

        try {
            for ((chunkStart, chunkSize) in anmfChunks) {
                val frameX = readLeUInt24(bytes, chunkStart) * 2
                val frameY = readLeUInt24(bytes, chunkStart + 3) * 2
                val frameW = readLeUInt24(bytes, chunkStart + 6) + 1
                val frameH = readLeUInt24(bytes, chunkStart + 9) + 1
                val duration = readLeUInt24(bytes, chunkStart + 12).coerceIn(20, 5000)
                val flags = bytes[chunkStart + 15].toInt() and 0xFF
                val disposeToBg = (flags and 0x01) != 0
                val doNotBlend = (flags and 0x02) != 0

                val subPayloadLen = chunkSize - 16
                val singleWebp = ByteArray(12 + subPayloadLen)
                System.arraycopy("RIFF".toByteArray(), 0, singleWebp, 0, 4)
                writeLeInt32(singleWebp, 4, 4 + subPayloadLen)
                System.arraycopy("WEBP".toByteArray(), 0, singleWebp, 8, 4)
                System.arraycopy(bytes, chunkStart + 16, singleWebp, 12, subPayloadLen)

                val frameBmp = BitmapFactory.decodeByteArray(singleWebp, 0, singleWebp.size)
                if (frameBmp != null) {
                    runningCanvas.drawBitmap(
                        frameBmp,
                        frameX.toFloat(),
                        frameY.toFloat(),
                        if (doNotBlend) replacePaint else paint
                    )
                    frameBmp.recycle()
                }
                frames.add(AnimatedFrame(runningCanvasBmp.copy(Bitmap.Config.ARGB_8888, false), duration))
                if (disposeToBg) {
                    val clearPaint = Paint().apply {
                        color = bgColor
                        xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.SRC)
                    }
                    runningCanvas.drawRect(
                        frameX.toFloat(),
                        frameY.toFloat(),
                        (frameX + frameW).toFloat(),
                        (frameY + frameH).toFloat(),
                        clearPaint
                    )
                }
            }
        } finally {
            if (!runningCanvasBmp.isRecycled) runningCanvasBmp.recycle()
        }
        return frames
    }

    /**
     * 编码真实动态 JXL：
     * - 优先走 Rust 直连 `libjxl.so` 脏区裁剪流式通道（`have_crop=1` + `save_as_reference=1` + 感知噪点稳定 + `effort 4..6` + `SLOWEST` 完整压缩工具）；
     * - 若设备环境不支持则自动无缝回退到 `JxlAnimatedEncoder`（同样启用动态质量收敛 + `effort 4..6` + `SLOWEST` + RGB 剥离无效 Alpha）。
     */
    fun encodeAnimatedJxl(
        frames: List<AnimatedFrame>,
        quality: Int,
        lossless: Boolean
    ): ByteArray {
        require(frames.isNotEmpty()) { "动图帧列表为空" }
        val w = frames.first().bitmap.width
        val h = frames.first().bitmap.height
        val jxlQuality = if (lossless) 100 else resolveAnimatedJxlQuality(quality)
        val effort = resolveAnimatedJxlEffort(frames.size, w.toLong() * h.toLong())
        val hasAlpha = frames.take(5).any { hasMeaningfulAlphaFast(it.bitmap) }

        // 优先走 Rust 脏区裁剪动态 JXL 编码器，大幅削减静态背景/UI/GIF 体积
        val nativeSession = RustAlbumCore.createJxlAnimSession(
            width = w,
            height = h,
            hasAlpha = hasAlpha,
            quality = jxlQuality,
            effort = effort,
            lossless = lossless
        )
        if (nativeSession != null) {
            try {
                var allOk = true
                for (frame in frames) {
                    if (!nativeSession.addFrame(frame.bitmap, frame.durationMs.coerceIn(20, 5000))) {
                        allOk = false
                        break
                    }
                }
                if (allOk) {
                    val out = nativeSession.finish()
                    if (out != null && out.size > 16) {
                        return out
                    }
                }
            } finally {
                nativeSession.close()
            }
        }

        val compression = if (lossless) JxlCompressionOption.LOSSLESS else JxlCompressionOption.LOSSY
        val channels = if (hasAlpha) JxlChannelsConfiguration.RGBA else JxlChannelsConfiguration.RGB
        return JxlAnimatedEncoder(
            w,
            h,
            0, // 0 = 无限循环
            channels,
            compression,
            effort,
            jxlQuality,
            JxlDecodingSpeed.SLOWEST,
            JxlEncodingDataPixelFormat.UNSIGNED_8
        ).use { encoder ->
            for (frame in frames) {
                encoder.addFrame(frame.bitmap, frame.durationMs.coerceIn(20, 5000))
            }
            encoder.encode()
        }
    }

    /**
     * 编码真实动态 AVIF (`avis` ISOBMFF 序列)：
     * - 有损模式优先调用 `InterFrameAv1Encoder` (`video/av01` MediaCodec，GOP=120~240 帧间预测 + 强制 YUV 4:2:0 + 剥离 Alpha 轨)；
     * - 无损模式或旧设备无 `video/av01` 编码器时自动平滑回退到 `HeifCoder.encodeAvif(..., AvifSpeed.NINE)` 强制不透明 YUV 4:2:0 编码；
     * - 封装为标准 `ftyp(avis/avif/msf1/mif1) + meta + moov(pict/av01/stts/stss) + mdat`，全端可播。
     */
    fun encodeAnimatedAvif(
        frames: List<AnimatedFrame>,
        quality: Int,
        lossless: Boolean,
        context: Context? = null,
        onStageProgress: ((String) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null
    ): ByteArray {
        require(frames.isNotEmpty()) { "动图帧列表为空" }
        val effectiveQuality = quality.coerceIn(40, 100)
        val avifQuality = if (lossless) effectiveQuality else resolveAnimatedAvifQuality(effectiveQuality)

        // 优先走帧间预测 AV1 编码，拒绝 All-Intra 体积膨胀
        if (!lossless && frames.size >= 2 && InterFrameAv1Encoder.isAv1EncoderAvailable()) {
            val firstW = ((frames.first().bitmap.width.coerceAtLeast(2) + 1) / 2) * 2
            val firstH = ((frames.first().bitmap.height.coerceAtLeast(2) + 1) / 2) * 2
            val totalMs = frames.sumOf { it.durationMs.coerceIn(16, 5000) }.coerceAtLeast(100)
            val avgFps = ((frames.size * 1000.0) / totalMs.toDouble()).roundToInt().coerceIn(6, 60)
            val interEncoded = InterFrameAv1Encoder.encodeStreaming(
                width = firstW,
                height = firstH,
                frameCount = frames.size,
                nominalFps = avgFps,
                quality = avifQuality,
                nextFrame = { idx ->
                    if (idx < frames.size) {
                        val f = frames[idx]
                        // 传入副本以便 encodeStreaming 内部安全 recycle，不影响调用方持有列表
                        val copy = if (f.bitmap.width != firstW || f.bitmap.height != firstH) {
                            Bitmap.createScaledBitmap(f.bitmap, firstW, firstH, true)
                        } else {
                            f.bitmap.copy(Bitmap.Config.ARGB_8888, false)
                        }
                        copy to f.durationMs.coerceIn(16, 5000)
                    } else null
                },
                onProgress = { done, total ->
                    onStageProgress?.invoke("帧间动态 AVIF $done/$total")
                },
                isCancelled = isCancelled
            )
            if (interEncoded != null && interEncoded.samples.size >= 2) {
                return AnimatedAvifIsobmff.muxAnimatedAvif(
                    width = interEncoded.width,
                    height = interEncoded.height,
                    av1C = interEncoded.av1C,
                    frames = interEncoded.samples,
                    pixi = null,
                    colr = null
                )
            }
        }

        val coder = if (context != null) HeifCoder(context) else HeifCoder()
        val mode = if (lossless) PreciseMode.LOSSLESS else PreciseMode.LOSSY

        var width = 0
        var height = 0
        var sharedAv1C: ByteArray? = null
        var sharedPixi: ByteArray? = null
        var sharedColr: ByteArray? = null
        val samples = ArrayList<AnimatedAvifIsobmff.AvifTrackSample>(frames.size)

        for ((idx, frame) in frames.withIndex()) {
            if (isCancelled?.invoke() == true) {
                throw java.util.concurrent.CancellationException("任务已停止")
            }
            if (idx == 0 || (idx + 1) % 3 == 0 || idx + 1 == frames.size) {
                onStageProgress?.invoke("编码动态 AVIF ${idx + 1}/${frames.size}")
            }
            // 统一为不透明 ARGB_8888 避免额外 alpha 辅助轨道，大幅提速并提升各端 avis 播放兼容性
            val srcBmp = frame.bitmap
            val opaqueBmp = if (srcBmp.hasAlpha()) {
                val flat = Bitmap.createBitmap(srcBmp.width, srcBmp.height, Bitmap.Config.ARGB_8888)
                val c = Canvas(flat)
                c.drawColor(Color.BLACK)
                c.drawBitmap(srcBmp, 0f, 0f, null)
                flat.setHasAlpha(false)
                flat
            } else {
                srcBmp
            }
            val singleAvif = try {
                coder.encodeAvif(
                    bitmap = opaqueBmp,
                    quality = avifQuality,
                    preciseMode = mode,
                    speed = AvifSpeed.NINE
                )
            } finally {
                if (opaqueBmp !== srcBmp && !opaqueBmp.isRecycled) opaqueBmp.recycle()
            }

            val extracted = AnimatedAvifIsobmff.extractPrimaryAv1Frame(singleAvif)
                ?: error("动态 AVIF 第 ${samples.size + 1} 帧 OBU 码流提取失败")
            if (width == 0) {
                width = extracted.width
                height = extracted.height
                sharedAv1C = extracted.av1C
                sharedPixi = extracted.pixi
                sharedColr = extracted.colr
            }
            samples.add(
                AnimatedAvifIsobmff.AvifTrackSample(
                    obuBytes = extracted.obuPayload,
                    durationMs = frame.durationMs.coerceIn(20, 5000),
                    isSync = true
                )
            )
        }

        val av1C = sharedAv1C ?: error("动态 AVIF 缺少 av1C 编码配置")
        return AnimatedAvifIsobmff.muxAnimatedAvif(
            width = width,
            height = height,
            av1C = av1C,
            frames = samples,
            pixi = sharedPixi,
            colr = sharedColr
        )
    }

    /**
     * 编码标准 RIFF 动态 WebP（VP8X + ANIM + ANMF，复用了 Android 原生每帧 WebP 硬件/库编码器）
     */
    fun encodeAnimatedWebp(
        frames: List<AnimatedFrame>,
        quality: Int,
        lossless: Boolean
    ): ByteArray {
        require(frames.isNotEmpty()) { "动图帧列表为空" }
        val canvasW = frames.first().bitmap.width
        val canvasH = frames.first().bitmap.height
        val compressFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (lossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

        val body = ByteArrayOutputStream()
        // 1. VP8X chunk (10 bytes payload: flags=0x12 [ALPHA + ANIM], 3 reserved, canvasW-1 [24b], canvasH-1 [24b])
        body.write("VP8X".toByteArray(Charsets.US_ASCII))
        writeLeInt32(body, 10)
        body.write(0x12) // Animation (0x02) + Alpha (0x10)
        body.write(0); body.write(0); body.write(0)
        writeLeUInt24(body, canvasW - 1)
        writeLeUInt24(body, canvasH - 1)

        // 2. ANIM chunk (6 bytes payload: bg BGRA=0, loopCount=0 infinite)
        body.write("ANIM".toByteArray(Charsets.US_ASCII))
        writeLeInt32(body, 6)
        body.write(byteArrayOf(0, 0, 0, 0, 0, 0))

        // 3. ANMF chunks
        for (frame in frames) {
            val frameOut = ByteArrayOutputStream()
            check(frame.bitmap.compress(compressFmt, quality.coerceIn(40, 100), frameOut)) {
                "单帧 WebP 编码失败"
            }
            val singleWebp = frameOut.toByteArray()
            val frameChunks = extractWebpFrameChunks(singleWebp)
            val anmfSize = 16 + frameChunks.size
            body.write("ANMF".toByteArray(Charsets.US_ASCII))
            writeLeInt32(body, anmfSize)
            writeLeUInt24(body, 0) // frameX / 2
            writeLeUInt24(body, 0) // frameY / 2
            writeLeUInt24(body, frame.bitmap.width - 1)
            writeLeUInt24(body, frame.bitmap.height - 1)
            writeLeUInt24(body, frame.durationMs.coerceIn(20, 5000))
            body.write(0x03) // do-not-blend (0x02) + dispose-to-bg (0x01) for clean full-canvas frames
            body.write(frameChunks)
            if ((anmfSize and 1) == 1) body.write(0)
        }

        val payload = body.toByteArray()
        val full = ByteArrayOutputStream(12 + payload.size)
        full.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeLeInt32(full, 4 + payload.size)
        full.write("WEBP".toByteArray(Charsets.US_ASCII))
        full.write(payload)
        return full.toByteArray()
    }

    private fun extractWebpFrameChunks(singleWebp: ByteArray): ByteArray {
        if (!isWebpHeader(singleWebp)) return ByteArray(0)
        val out = ByteArrayOutputStream()
        var pos = 12
        while (pos + 8 <= singleWebp.size) {
            val tag = String(singleWebp, pos, 4, Charsets.US_ASCII)
            val size = readLeInt32(singleWebp, pos + 4)
            if (size < 0 || pos + 8 + size > singleWebp.size) break
            val padded = size + (size and 1)
            if (tag == "ALPH" || tag == "VP8 " || tag == "VP8L") {
                out.write(singleWebp, pos, 8 + padded)
            }
            pos += 8 + padded
        }
        return out.toByteArray()
    }

    /**
     * 编码标准动态 GIF89a（纯 Kotlin 6-7-6 均匀色板 + 透明索引 255 + 标准 LZW 压缩，零原生依赖）
     */
    fun encodeAnimatedGif(frames: List<AnimatedFrame>): ByteArray {
        require(frames.isNotEmpty()) { "动图帧列表为空" }
        val w = frames.first().bitmap.width
        val h = frames.first().bitmap.height
        val out = ByteArrayOutputStream()

        // Header + Logical Screen Descriptor
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeLeInt16(out, w)
        writeLeInt16(out, h)
        out.write(0xF7) // Global Color Table flag=1, color res=7, sort=0, size=7 (256 colors)
        out.write(255) // Background color index
        out.write(0) // Pixel aspect ratio

        // 256-entry Global Color Table: 6x7x6 RGB cube (252 entries) + 3 grays + index 255 transparent
        for (r in 0 until 6) {
            for (g in 0 until 7) {
                for (b in 0 until 6) {
                    out.write(r * 51)
                    out.write((g * 255) / 6)
                    out.write(b * 51)
                }
            }
        }
        repeat(4) { out.write(0); out.write(0); out.write(0) }

        // NETSCAPE2.0 infinite loop application extension
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0x03, 0x01, 0x00, 0x00, 0x00))

        val pixels = IntArray(w * h)
        val indexed = ByteArray(w * h)
        for (frame in frames) {
            frame.bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            for (i in pixels.indices) {
                val c = pixels[i]
                val a = (c ushr 24) and 0xFF
                if (a < 128) {
                    indexed[i] = 255.toByte()
                } else {
                    val r = (((c ushr 16) and 0xFF) * 5 + 127) / 255
                    val g = (((c ushr 8) and 0xFF) * 6 + 127) / 255
                    val b = ((c and 0xFF) * 5 + 127) / 255
                    indexed[i] = (r * 42 + g * 6 + b).toByte()
                }
            }

            // Graphic Control Extension (dispose=2 restore bg, transparent=1, delay in 1/100s)
            val delayCs = (frame.durationMs / 10).coerceIn(2, 65535)
            out.write(byteArrayOf(0x21, 0xF9.toByte(), 0x04, 0x09))
            writeLeInt16(out, delayCs)
            out.write(255) // transparent index
            out.write(0)

            // Image Descriptor
            out.write(0x2C)
            writeLeInt16(out, 0)
            writeLeInt16(out, 0)
            writeLeInt16(out, w)
            writeLeInt16(out, h)
            out.write(0) // no local color table

            // LZW compressed image data (minCodeSize = 8)
            writeGifLzwData(out, indexed, 8)
        }
        out.write(0x3B) // GIF Trailer
        return out.toByteArray()
    }

    private fun writeGifLzwData(out: ByteArrayOutputStream, pixels: ByteArray, minCodeSize: Int) {
        out.write(minCodeSize)
        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        var nextCode = eoiCode + 1
        var codeSize = minCodeSize + 1
        val maxTable = 4096

        val table = HashMap<Int, Int>(4096)
        val block = ByteArray(255)
        var blockLen = 0
        var bitBuf = 0
        var bitCount = 0

        fun flushBlock() {
            if (blockLen > 0) {
                out.write(blockLen)
                out.write(block, 0, blockLen)
                blockLen = 0
            }
        }

        fun emitCode(code: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                block[blockLen++] = (bitBuf and 0xFF).toByte()
                if (blockLen == 255) flushBlock()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        emitCode(clearCode)
        if (pixels.isNotEmpty()) {
            var prefix = pixels[0].toInt() and 0xFF
            for (i in 1 until pixels.size) {
                val k = pixels[i].toInt() and 0xFF
                val key = (prefix shl 8) or k
                val found = table[key]
                if (found != null) {
                    prefix = found
                } else {
                    emitCode(prefix)
                    if (nextCode < maxTable) {
                        table[key] = nextCode++
                        if (nextCode > (1 shl codeSize) && codeSize < 12) {
                            codeSize++
                        }
                    } else {
                        emitCode(clearCode)
                        table.clear()
                        nextCode = eoiCode + 1
                        codeSize = minCodeSize + 1
                    }
                    prefix = k
                }
            }
            emitCode(prefix)
        }
        emitCode(eoiCode)
        if (bitCount > 0) {
            block[blockLen++] = (bitBuf and 0xFF).toByte()
        }
        flushBlock()
        out.write(0) // Block terminator
    }

    private fun readLeInt32(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)

    private fun readLeUInt24(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16)

    private fun writeLeInt16(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeLeInt32(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    private fun writeLeInt32(arr: ByteArray, offset: Int, v: Int) {
        arr[offset] = (v and 0xFF).toByte()
        arr[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        arr[offset + 2] = ((v ushr 16) and 0xFF).toByte()
        arr[offset + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun writeLeUInt24(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
    }
}
