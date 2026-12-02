package com.example.albumassistant.data.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.util.Log
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 零额外体积开销的原生视频支持工具（复用 Android MediaMetadataRetriever）：
 * 1. 相册缩略图抽帧（供 Coil VideoFrameThumbnailFetcher 直接解码本地视频封面）
 * 2. AI 分类多关键帧抽帧拼图（自动均匀抽取 4 帧 2×2 故事板 JPEG，解决整段视频难以直接分类的问题）
 */
object VideoMediaHelper {

    private const val TAG = "VideoMediaHelper"

    const val STRATEGY_UNIFORM = "uniform"
    const val STRATEGY_HEAD_MID_TAIL = "head_mid_tail"
    const val STRATEGY_DENSE_CENTER = "dense_center"
    const val DEFAULT_FRAME_COUNT = 4

    data class VideoStoryboardResult(
        val jpegBytes: ByteArray,
        val durationMs: Long,
        val sampledTimestampsMs: List<Long>,
        val requestedFrameCount: Int,
        val strategy: String
    )

    fun normalizeStrategy(raw: String?): String = when (raw?.trim()?.lowercase()) {
        STRATEGY_HEAD_MID_TAIL -> STRATEGY_HEAD_MID_TAIL
        STRATEGY_DENSE_CENTER -> STRATEGY_DENSE_CENTER
        else -> STRATEGY_UNIFORM
    }

    fun normalizeFrameCount(count: Int): Int = when {
        count <= 1 -> 1
        count == 2 -> 2
        count == 3 -> 3
        count <= 4 -> 4
        else -> 6
    }

    fun computeKeyframeFractions(
        frameCount: Int = DEFAULT_FRAME_COUNT,
        strategy: String = STRATEGY_UNIFORM
    ): List<Double> {
        val count = normalizeFrameCount(frameCount)
        val norm = normalizeStrategy(strategy)
        if (count == 1) {
            return when (norm) {
                STRATEGY_HEAD_MID_TAIL -> listOf(0.10)
                STRATEGY_DENSE_CENTER -> listOf(0.50)
                else -> listOf(0.20)
            }
        }
        return when (norm) {
            STRATEGY_HEAD_MID_TAIL -> when (count) {
                2 -> listOf(0.06, 0.90)
                3 -> listOf(0.05, 0.50, 0.92)
                4 -> listOf(0.05, 0.35, 0.65, 0.92)
                else -> listOf(0.04, 0.22, 0.42, 0.62, 0.78, 0.94)
            }
            STRATEGY_DENSE_CENTER -> when (count) {
                2 -> listOf(0.35, 0.65)
                3 -> listOf(0.25, 0.50, 0.75)
                4 -> listOf(0.20, 0.40, 0.60, 0.80)
                else -> listOf(0.18, 0.31, 0.44, 0.56, 0.69, 0.82)
            }
            else -> when (count) {
                2 -> listOf(0.25, 0.75)
                3 -> listOf(0.20, 0.50, 0.80)
                4 -> listOf(0.15, 0.40, 0.65, 0.85)
                else -> listOf(0.10, 0.26, 0.42, 0.58, 0.74, 0.90)
            }
        }
    }

    fun computeKeyframeTimestampsUs(
        durationMs: Long,
        frameCount: Int = DEFAULT_FRAME_COUNT,
        strategy: String = STRATEGY_UNIFORM
    ): List<Long> {
        if (durationMs <= 0L) return listOf(0L)
        val count = normalizeFrameCount(frameCount)
        if (durationMs < 1_200L || count == 1) {
            val frac = computeKeyframeFractions(1, strategy).first()
            return listOf((durationMs * frac * 1000.0).toLong().coerceAtLeast(0L))
        }
        val fractions = computeKeyframeFractions(count, strategy)
        return fractions.map { frac ->
            (durationMs * frac * 1000.0).toLong().coerceIn(0L, (durationMs - 100L).coerceAtLeast(0L) * 1000L)
        }.distinct()
    }

    fun formatTimestampShort(ms: Long): String {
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

    fun strategyDisplayName(strategy: String, isEnglish: Boolean = false): String = when (normalizeStrategy(strategy)) {
        STRATEGY_HEAD_MID_TAIL -> if (isEnglish) "Start/Mid/End" else "首中尾"
        STRATEGY_DENSE_CENTER -> if (isEnglish) "Core Middle" else "避片头尾"
        else -> if (isEnglish) "Uniform" else "均匀全片"
    }

    fun describeSamplingRule(
        frameCount: Int = DEFAULT_FRAME_COUNT,
        strategy: String = STRATEGY_UNIFORM,
        isEnglish: Boolean = false
    ): String {
        val count = normalizeFrameCount(frameCount)
        val pctList = computeKeyframeFractions(count, strategy).joinToString(" · ") { "${(it * 100).roundToInt()}%" }
        val grid = when (count) {
            1 -> if (isEnglish) "single frame" else "单帧直出"
            2 -> if (isEnglish) "1×2 contact sheet" else "1×2 拼图"
            3 -> if (isEnglish) "2×2 storyboard (3f)" else "2×2 故事板(3帧)"
            4 -> if (isEnglish) "2×2 storyboard" else "2×2 故事板"
            else -> if (isEnglish) "2×3 storyboard" else "2×3 故事板"
        }
        return if (isEnglish) {
            "${strategyDisplayName(strategy, true)} · $count frame(s) at $pctList → $grid (no full video read into RAM)."
        } else {
            "${strategyDisplayName(strategy, false)} · 抽取 $count 帧（位置 $pctList）拼为$grid 送入 AI 识别，无需读入整段原视频。"
        }
    }

    fun formatSamplingTraceNote(result: VideoStoryboardResult): String {
        val times = result.sampledTimestampsMs.joinToString(" / ") { formatTimestampShort(it) }
        val stratZh = strategyDisplayName(result.strategy, false)
        val dur = if (result.durationMs > 0L) "，片长 ${formatTimestampShort(result.durationMs)}" else ""
        return "[视频抽帧: $stratZh ${result.sampledTimestampsMs.size}帧 · $times$dur]"
    }

    fun extractThumbnailBitmap(videoPath: String, maxSide: Int = 512): Bitmap? {
        val file = File(videoPath)
        if (!file.exists() || !file.isFile) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val candidatesUs = if (durationMs > 0L) {
                listOf(
                    min(1_500_000L, durationMs * 250L),
                    durationMs * 500L,
                    0L
                ).distinct()
            } else {
                listOf(0L)
            }
            var bestFrame: Bitmap? = null
            for (tsUs in candidatesUs) {
                val frame = retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                if (bestFrame == null) {
                    bestFrame = frame
                }
                if (!isMostlySolidFrame(frame)) {
                    if (bestFrame !== frame && !bestFrame.isRecycled) {
                        bestFrame.recycle()
                    }
                    bestFrame = frame
                    break
                } else if (bestFrame !== frame && !frame.isRecycled) {
                    frame.recycle()
                }
            }
            val raw = bestFrame
                ?: retriever.frameAtTime
                ?: return null
            scaleDownIfNeeded(raw, maxSide.coerceIn(128, 1024))
        } catch (e: Exception) {
            Log.w(TAG, "视频封面抽帧失败: $videoPath (${e.message})")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun buildVideoStoryboardForAi(
        videoPath: String,
        maxSide: Int = 1024,
        frameCount: Int = DEFAULT_FRAME_COUNT,
        strategy: String = STRATEGY_UNIFORM
    ): ByteArray? = buildVideoStoryboardWithInfo(videoPath, maxSide, frameCount, strategy)?.jpegBytes

    fun buildVideoStoryboardWithInfo(
        videoPath: String,
        maxSide: Int = 1024,
        frameCount: Int = DEFAULT_FRAME_COUNT,
        strategy: String = STRATEGY_UNIFORM
    ): VideoStoryboardResult? {
        val file = File(videoPath)
        if (!file.exists() || !file.isFile) return null
        val normCount = normalizeFrameCount(frameCount)
        val normStrategy = normalizeStrategy(strategy)
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        val sampledMs = mutableListOf<Long>()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val timestampsUs = computeKeyframeTimestampsUs(durationMs, normCount, normStrategy)
            val cellMax = (maxSide.coerceIn(512, 1440) / 2).coerceIn(256, 720)

            for (tsUs in timestampsUs) {
                val frame = retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val scaled = scaleDownIfNeeded(frame, cellMax)
                if (scaled !== frame) frame.recycle()
                frames.add(scaled)
                sampledMs.add((tsUs / 1000L).coerceAtLeast(0L))
            }
            if (frames.isEmpty()) {
                val fallback = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
                    ?: return null
                val scaled = scaleDownIfNeeded(fallback, maxSide.coerceIn(512, 1280))
                if (scaled !== fallback) fallback.recycle()
                frames.add(scaled)
                sampledMs.add(0L)
            }

            val outputBitmap: Bitmap = if (frames.size == 1) {
                frames[0]
            } else {
                val cols = 2
                val rows = (frames.size + 1) / 2
                val cellW = frames.maxOf { it.width }.coerceIn(160, cellMax)
                val cellH = frames.maxOf { it.height }.coerceIn(160, cellMax)
                val gap = 4
                val board = Bitmap.createBitmap(
                    cellW * cols + gap * (cols - 1),
                    cellH * rows + gap * (rows - 1),
                    Bitmap.Config.ARGB_8888
                )
                val canvas = Canvas(board)
                canvas.drawColor(Color.BLACK)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                frames.forEachIndexed { idx, bmp ->
                    val r = idx / cols
                    val c = idx % cols
                    val left = c * (cellW + gap)
                    val top = r * (cellH + gap)
                    val scale = min(cellW.toFloat() / bmp.width, cellH.toFloat() / bmp.height)
                    val drawW = (bmp.width * scale).roundToInt().coerceAtLeast(1)
                    val drawH = (bmp.height * scale).roundToInt().coerceAtLeast(1)
                    val dx = left + (cellW - drawW) / 2
                    val dy = top + (cellH - drawH) / 2
                    canvas.drawBitmap(bmp, null, Rect(dx, dy, dx + drawW, dy + drawH), paint)
                }
                board
            }

            val bytes = try {
                val baos = ByteArrayOutputStream()
                outputBitmap.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                baos.toByteArray().takeIf { it.isNotEmpty() }
            } finally {
                if (frames.size > 1 && !outputBitmap.isRecycled) {
                    outputBitmap.recycle()
                }
            } ?: return null

            VideoStoryboardResult(
                jpegBytes = bytes,
                durationMs = durationMs,
                sampledTimestampsMs = sampledMs.toList(),
                requestedFrameCount = normCount,
                strategy = normStrategy
            )
        } catch (e: Exception) {
            Log.w(TAG, "视频抽帧拼图失败: $videoPath (${e.message})")
            null
        } finally {
            frames.forEach { if (!it.isRecycled) it.recycle() }
            runCatching { retriever.release() }
        }
    }

    private fun isMostlySolidFrame(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        if (w <= 4 || h <= 4) return true
        val samples = 16
        var minL = 255
        var maxL = 0
        for (i in 0 until samples) {
            val sx = ((i % 4) + 1) * w / 5
            val sy = ((i / 4) + 1) * h / 5
            val c = bmp.getPixel(sx.coerceIn(0, w - 1), sy.coerceIn(0, h - 1))
            val l = (((c ushr 16) and 0xFF) * 3 + ((c ushr 8) and 0xFF) * 6 + (c and 0xFF)) / 10
            if (l < minL) minL = l
            if (l > maxL) maxL = l
        }
        return (maxL - minL) < 12
    }

    private fun scaleDownIfNeeded(src: Bitmap, maxSide: Int): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= maxSide || longest <= 0) return src
        val ratio = maxSide.toFloat() / longest.toFloat()
        val dstW = (src.width * ratio).roundToInt().coerceAtLeast(1)
        val dstH = (src.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, dstW, dstH, true)
    }
}

class VideoFrameThumbnailFetcher(
    private val context: Context,
    private val filePath: String
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val bitmap = VideoMediaHelper.extractThumbnailBitmap(filePath, maxSide = 512)
            ?: throw IllegalStateException("无法解析视频帧: $filePath")
        DrawableResult(
            drawable = BitmapDrawable(context.resources, bitmap),
            isSampled = true,
            dataSource = DataSource.DISK
        )
    }

    class Factory(private val context: Context) : Fetcher.Factory<Any> {
        override fun create(data: Any, options: Options, imageLoader: ImageLoader): Fetcher? {
            val path = when (data) {
                is File -> data.absolutePath
                is String -> data.removePrefix("file://").takeIf {
                    !it.startsWith("http://", ignoreCase = true) &&
                        !it.startsWith("https://", ignoreCase = true) &&
                        !it.startsWith("alist://", ignoreCase = true) &&
                        !it.startsWith("content://", ignoreCase = true)
                }
                else -> null
            } ?: return null
            if (!SupportedImageFormats.isVideoName(path)) return null
            return VideoFrameThumbnailFetcher(context.applicationContext, path)
        }
    }
}
