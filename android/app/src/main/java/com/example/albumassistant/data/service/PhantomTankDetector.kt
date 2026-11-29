package com.example.albumassistant.data.service

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Movie
import kotlin.math.abs

/**
 * 幻影坦克（透明图黑白底差异）检测结果
 */
data class PhantomTankDetectionResult(
    val isPhantomTank: Boolean,
    val confidence: Float,
    val sampledFrames: Int,
    val details: String,
    val mode: String,
    val blackTag: String,
    val whiteTag: String,
    val blackDescription: String,
    val whiteDescription: String
)

/**
 * 非 AI 的幻影坦克检测器
 * - 静态图：检测 1 帧
 * - GIF：按 fps 抽帧检测（默认 2fps，最多 12 帧）
 */
object PhantomTankDetector {

    private const val DEFAULT_GIF_SAMPLE_FPS = 2f
    private const val MAX_GIF_SAMPLE_FRAMES = 12
    private const val SCORE_MAX_SIDE = 1024
    private const val SCORE_TARGET_PIXELS = 160_000

    fun detect(
        imageBytes: ByteArray,
        isGif: Boolean,
        gifSampleFps: Float = DEFAULT_GIF_SAMPLE_FPS
    ): PhantomTankDetectionResult {
        return if (isGif) {
            detectGif(imageBytes, gifSampleFps.coerceAtLeast(0.5f))
        } else {
            detectStatic(imageBytes)
        }
    }

    private fun detectStatic(bytes: ByteArray): PhantomTankDetectionResult {
        val bitmap = ImageDecodeCompat.decodeBitmap(bytes)
            ?: return PhantomTankDetectionResult(
                isPhantomTank = false,
                confidence = 0f,
                sampledFrames = 0,
                details = "解码失败",
                mode = "静态",
                blackTag = "普通图",
                whiteTag = "普通图",
                blackDescription = "白底/黑底差异较低，黑底下未观察到显著隐藏层。",
                whiteDescription = "白底/黑底差异较低，白底下未观察到显著隐藏层。"
            )

        return bitmap.useBitmap {
            val score = computeFrameDifferenceScore(it)
            val isTank = score >= 0.03f
            PhantomTankDetectionResult(
                isPhantomTank = isTank,
                confidence = score.coerceIn(0f, 1f),
                sampledFrames = 1,
                details = "静态图差异分=${"%.3f".format(score)}",
                mode = "静态",
                blackTag = if (isTank) "黑底显影" else "普通黑底",
                whiteTag = if (isTank) "白底显影" else "普通白底",
                blackDescription = if (isTank) {
                    "检测到黑底下存在显著可见层，建议在查看器切到黑底观察主体。"
                } else {
                    "黑底下未检测到明显额外显影层。"
                },
                whiteDescription = if (isTank) {
                    "检测到白底下存在差异层，建议切换白底对比查看。"
                } else {
                    "白底下未检测到明显额外显影层。"
                }
            )
        }
    }

    private fun detectGif(bytes: ByteArray, fps: Float): PhantomTankDetectionResult {
        val sampled = sampleGifFrames(bytes, fps, MAX_GIF_SAMPLE_FRAMES)
            ?: return PhantomTankDetectionResult(
                isPhantomTank = false,
                confidence = 0f,
                sampledFrames = 0,
                details = "GIF解码失败",
                mode = "GIF",
                blackTag = "普通GIF",
                whiteTag = "普通GIF",
                blackDescription = "GIF 解码失败，无法完成黑底差异检测。",
                whiteDescription = "GIF 解码失败，无法完成白底差异检测。"
            )

        val scores = sampled.frames.map { computeFrameDifferenceScore(it) }

        val avg = if (scores.isNotEmpty()) scores.average().toFloat() else 0f
        val peak = scores.maxOrNull() ?: 0f
        val combined = (avg * 0.7f + peak * 0.3f).coerceIn(0f, 1f)
        val isTank = combined >= 0.03f

        return PhantomTankDetectionResult(
            isPhantomTank = isTank,
            confidence = combined,
            sampledFrames = sampled.frames.size,
            details = "GIF抽帧=${sampled.frames.size}, fps=$fps, 时长=${sampled.durationMs}ms, 平均差异=${"%.3f".format(avg)}, 峰值差异=${"%.3f".format(peak)}",
            mode = "GIF",
            blackTag = if (isTank) "GIF黑底显影" else "普通GIF黑底",
            whiteTag = if (isTank) "GIF白底显影" else "普通GIF白底",
            blackDescription = if (isTank) {
                "GIF 多帧检测显示黑底存在显影层（已抽帧 ${sampled.frames.size} 帧），建议黑底逐帧查看。"
            } else {
                "GIF 多帧检测下黑底未见显著额外显影层。"
            },
            whiteDescription = if (isTank) {
                "GIF 多帧检测显示白底也存在差异层（已抽帧 ${sampled.frames.size} 帧），建议白底逐帧查看。"
            } else {
                "GIF 多帧检测下白底未见显著额外显影层。"
            }
        )
    }

    /**
     * 为 GIF 构建 AI 输入图（抽帧拼图），避免 AI 只看首帧。
     * @param background 可选背景色（null=保持原像素；非null=先合成到该底色）
     */
    fun buildGifStoryboardForAi(
        bytes: ByteArray,
        fps: Float = DEFAULT_GIF_SAMPLE_FPS,
        background: Int? = null,
        maxSide: Int? = null,
        maxFrames: Int = 12
    ): ByteArray? {
        val sampled = sampleGifFrames(bytes, fps, maxFrames.coerceAtLeast(3)) ?: return null
        if (sampled.frames.isEmpty()) return null

        val first = sampled.frames.first()
        val (frameW, frameH) = fitSize(first.width.coerceAtLeast(1), first.height.coerceAtLeast(1), maxSide)
        val count = sampled.frames.size
        val cols = kotlin.math.ceil(kotlin.math.sqrt(count.toDouble())).toInt().coerceAtLeast(1)
        val rows = kotlin.math.ceil(count.toDouble() / cols).toInt().coerceAtLeast(1)

        val canvasBitmap = Bitmap.createBitmap(frameW * cols, frameH * rows, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBitmap)
        canvas.drawColor(background ?: android.graphics.Color.BLACK)

        sampled.frames.forEachIndexed { index, frame ->
            val base = if (background != null) composeBitmapOnBackground(frame, background) else frame
            val src = if (base.width != frameW || base.height != frameH) {
                Bitmap.createScaledBitmap(base, frameW, frameH, true)
            } else {
                base
            }
            val x = (index % cols) * frameW
            val y = (index / cols) * frameH
            canvas.drawBitmap(src, x.toFloat(), y.toFloat(), null)
            if (src !== base && !src.isRecycled) src.recycle()
            if (base !== frame && !base.isRecycled) base.recycle()
        }

        val out = java.io.ByteArrayOutputStream()
        canvasBitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
        canvasBitmap.recycle()
        sampled.frames.forEach { if (!it.isRecycled) it.recycle() }
        return out.toByteArray()
    }

    /**
     * GIF 按帧导出为多张 AI 输入图（非拼图）。
     */
    fun buildGifFramesForAi(
        bytes: ByteArray,
        fps: Float = DEFAULT_GIF_SAMPLE_FPS,
        background: Int? = null,
        maxSide: Int? = null,
        maxFrames: Int = 12
    ): List<ByteArray> {
        val sampled = sampleGifFrames(bytes, fps, maxFrames.coerceAtLeast(3)) ?: return emptyList()
        if (sampled.frames.isEmpty()) return emptyList()

        val result = mutableListOf<ByteArray>()
        sampled.frames.forEach { frame ->
            val base = if (background != null) composeBitmapOnBackground(frame, background) else frame
            val (targetW, targetH) = fitSize(base.width, base.height, maxSide)
            val outBitmap = if (targetW != base.width || targetH != base.height) {
                Bitmap.createScaledBitmap(base, targetW, targetH, true)
            } else {
                base
            }
            try {
                val out = java.io.ByteArrayOutputStream()
                outBitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                result.add(out.toByteArray())
            } finally {
                if (outBitmap !== base && !outBitmap.isRecycled) outBitmap.recycle()
                if (base !== frame && !base.isRecycled) base.recycle()
            }
        }

        sampled.frames.forEach { if (!it.isRecycled) it.recycle() }
        return result
    }

    /**
     * 将静态图合成到指定背景，供“黑底版/白底版”分别送 AI。
     */
    fun composeStaticOnBackground(bytes: ByteArray, background: Int, maxSide: Int? = null): ByteArray? {
        val bitmap = ImageDecodeCompat.decodeBitmap(bytes, maxSide = maxSide ?: 0) ?: return null
        return bitmap.useBitmap {
            val composed = composeBitmapOnBackground(it, background)
            try {
                val (targetW, targetH) = fitSize(composed.width, composed.height, maxSide)
                val outBitmap = if (targetW != composed.width || targetH != composed.height) {
                    Bitmap.createScaledBitmap(composed, targetW, targetH, true)
                } else {
                    composed
                }
                try {
                    val out = java.io.ByteArrayOutputStream()
                    outBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    out.toByteArray()
                } finally {
                    if (outBitmap !== composed && !outBitmap.isRecycled) outBitmap.recycle()
                }
            } finally {
                if (!composed.isRecycled) composed.recycle()
            }
        }
    }

    private fun composeBitmapOnBackground(bitmap: Bitmap, background: Int): Bitmap {
        val out = Bitmap.createBitmap(bitmap.width.coerceAtLeast(1), bitmap.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(background)
        c.drawBitmap(bitmap, 0f, 0f, null)
        return out
    }

    fun isPotentialPhantomCarrier(imageBytes: ByteArray?, fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext == "png" || ext == "webp" || ext == "apng") return true
        val bytes = imageBytes ?: return false

        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            val mime = options.outMimeType?.lowercase().orEmpty()
            if (mime.contains("png") || mime.contains("webp")) return true

            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
            bitmap.useBitmap { it.hasAlpha() }
        } catch (_: Throwable) {
            false
        }
    }

    private fun fitSize(width: Int, height: Int, maxSide: Int?): Pair<Int, Int> {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val max = maxSide?.coerceAtLeast(1) ?: return w to h
        val side = maxOf(w, h)
        if (side <= max) return w to h
        val scale = max.toFloat() / side.toFloat()
        return (w * scale).toInt().coerceAtLeast(1) to (h * scale).toInt().coerceAtLeast(1)
    }

    private data class GifSampledFrames(
        val durationMs: Int,
        val frames: List<Bitmap>
    )

    private fun sampleGifFrames(bytes: ByteArray, fps: Float, maxFrames: Int): GifSampledFrames? {
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val durationMs = movie.duration().takeIf { it > 0 } ?: 1000
        val targetByFps = ((durationMs / 1000f) * fps).toInt().coerceAtLeast(1)
        val targetFrames = targetByFps.coerceIn(3, maxFrames)
        val frameTimes = (0 until targetFrames)
            .map { idx -> ((idx.toFloat() / targetFrames) * durationMs).toInt().coerceIn(0, durationMs - 1) }
            .distinct()
            .ifEmpty { listOf(0) }

        val width = movie.width().coerceAtLeast(1)
        val height = movie.height().coerceAtLeast(1)
        val frames = mutableListOf<Bitmap>()

        for (time in frameTimes) {
            val frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val c = Canvas(frame)
            movie.setTime(time)
            movie.draw(c, 0f, 0f)
            frames.add(frame)
        }
        return GifSampledFrames(durationMs = durationMs, frames = frames)
    }

    /**
     * 核心：同一帧在黑底/白底下的平均亮度差异
     */
    private fun computeFrameDifferenceScore(bitmap: Bitmap): Float {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return 0f

        val (targetW, targetH) = fitSize(w, h, SCORE_MAX_SIDE)
        val scoreBitmap = if (targetW != w || targetH != h) {
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else {
            bitmap
        }

        return try {
            val total = (scoreBitmap.width * scoreBitmap.height).coerceAtLeast(1)
            val stride = kotlin.math.sqrt(total.toDouble() / SCORE_TARGET_PIXELS.toDouble())
                .toInt()
                .coerceAtLeast(1)

            var weightedDiffSum = 0.0
            var weightSum = 0.0
            var peakDiff = 0.0

            var y = 0
            while (y < scoreBitmap.height) {
                var x = 0
                while (x < scoreBitmap.width) {
                    val p = scoreBitmap.getPixel(x, y)
                    val a = ((p ushr 24) and 0xFF) / 255.0
                    val r = (p ushr 16) and 0xFF
                    val g = (p ushr 8) and 0xFF
                    val b = p and 0xFF

                    val wr = r * a + 255.0 * (1 - a)
                    val wg = g * a + 255.0 * (1 - a)
                    val wb = b * a + 255.0 * (1 - a)

                    val br = r * a
                    val bg = g * a
                    val bb = b * a

                    val lumW = 0.299 * wr + 0.587 * wg + 0.114 * wb
                    val lumB = 0.299 * br + 0.587 * bg + 0.114 * bb
                    val diff = abs(lumW - lumB) / 255.0

                    // 只在透明/半透明像素上显著放大权重，避免被大面积实心背景稀释
                    val alphaWeight = (1.0 - a).coerceIn(0.0, 1.0)
                    val weight = 0.2 + alphaWeight * 2.8

                    weightedDiffSum += diff * weight
                    weightSum += weight
                    if (diff > peakDiff) peakDiff = diff

                    x += stride
                }
                y += stride
            }

            if (weightSum <= 0.0) return 0f
            val weightedAvg = (weightedDiffSum / weightSum).coerceIn(0.0, 1.0)
            // 峰值补偿：提升“局部隐藏层很明显，但面积小”的命中率
            (weightedAvg * 0.75 + peakDiff * 0.25).toFloat().coerceIn(0f, 1f)
        } finally {
            if (scoreBitmap !== bitmap && !scoreBitmap.isRecycled) scoreBitmap.recycle()
        }
    }

    private inline fun <T> Bitmap.useBitmap(block: (Bitmap) -> T): T {
        return try {
            block(this)
        } finally {
            if (!isRecycled) recycle()
        }
    }
}
