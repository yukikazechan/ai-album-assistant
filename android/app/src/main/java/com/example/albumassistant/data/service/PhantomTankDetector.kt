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
    private const val SCORE_MAX_SIDE = 384

    data class PhantomTankMetrics(
        val isPhantomTank: Boolean,
        val confidence: Float,
        val carrierBlockRatio: Float,
        val stdWhite: Double,
        val stdBlack: Double,
        val gradWhite: Double,
        val gradBlack: Double,
        val lumCorr: Double,
        val gradCos: Double
    )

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
            val metrics = analyzeBitmap(it)
            val isTank = metrics.isPhantomTank
            PhantomTankDetectionResult(
                isPhantomTank = isTank,
                confidence = metrics.confidence.coerceIn(0f, 1f),
                sampledFrames = 1,
                details = "carrier=${"%.2f".format(metrics.carrierBlockRatio)}, std=${"%.1f".format(metrics.stdWhite)}/${"%.1f".format(metrics.stdBlack)}, grad=${"%.1f".format(metrics.gradWhite)}/${"%.1f".format(metrics.gradBlack)}, corr=${"%.2f".format(metrics.lumCorr)}, gradCos=${"%.2f".format(metrics.gradCos)}",
                mode = "静态",
                blackTag = if (isTank) "黑底显影" else "普通黑底",
                whiteTag = if (isTank) "白底显影" else "普通白底",
                blackDescription = if (isTank) {
                    "检测到黑底下存在显著独立显影层，建议在查看器切到黑底观察主体。"
                } else {
                    "黑底下未检测到明显独立显影层。"
                },
                whiteDescription = if (isTank) {
                    "检测到白底下存在独立显影层，建议切换白底对比查看。"
                } else {
                    "白底下未检测到明显独立显影层。"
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

        val metricsList = try {
            sampled.frames.map { analyzeBitmap(it) }
        } finally {
            sampled.frames.forEach { frame ->
                if (!frame.isRecycled) frame.recycle()
            }
        }

        val scores = metricsList.map { it.confidence }
        val avg = if (scores.isNotEmpty()) scores.average().toFloat() else 0f
        val peak = scores.maxOrNull() ?: 0f
        val isTank = metricsList.any { it.isPhantomTank }
        val combined = if (isTank) maxOf(avg, peak).coerceIn(0f, 1f) else minOf(avg, peak).coerceIn(0f, 0.25f)

        return PhantomTankDetectionResult(
            isPhantomTank = isTank,
            confidence = combined,
            sampledFrames = sampled.frames.size,
            details = "GIF抽帧=${sampled.frames.size}, fps=$fps, 时长=${sampled.durationMs}ms, 命中=${metricsList.count { it.isPhantomTank }}, 峰值分=${"%.3f".format(peak)}",
            mode = "GIF",
            blackTag = if (isTank) "GIF黑底显影" else "普通GIF黑底",
            whiteTag = if (isTank) "GIF白底显影" else "普通GIF白底",
            blackDescription = if (isTank) {
                "GIF 多帧检测显示黑底存在独立显影层（已抽帧 ${sampled.frames.size} 帧），建议黑底逐帧查看。"
            } else {
                "GIF 多帧检测下黑底未见显著独立显影层。"
            },
            whiteDescription = if (isTank) {
                "GIF 多帧检测显示白底也存在独立显影层（已抽帧 ${sampled.frames.size} 帧），建议白底逐帧查看。"
            } else {
                "GIF 多帧检测下白底未见显著独立显影层。"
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
        if (ext == "png" || ext == "webp" || ext == "apng" || ext == "avif" || ext == "jxl") return true
        val bytes = imageBytes ?: return false

        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            val mime = options.outMimeType?.lowercase().orEmpty()
            if (mime.contains("png") || mime.contains("webp") || mime.contains("avif") || mime.contains("jxl")) return true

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
     * 核心：双层结构独立性 + 半透明/棋盘格载体分析
     *
     * 用 2×2 块均值原生同时解调“连续透明混合型”和“棋盘格像素交替型”幻影坦克，
     * 并在白底显影层 lumW 与黑底显影层 lumB 之间严格要求：
     * 1. 半透明载体块数量与占比充足；
     * 2. 白底层与黑底层各自拥有真实纹理对比度与空间边缘梯度；
     * 3. 白底层与黑底层的梯度方向余弦 |gradCos| 与亮度相关 |lumCorr| 均低，排除普通透明贴纸、半透单图与纯色阴影/高光。
     */
    private fun analyzeBitmap(bitmap: Bitmap): PhantomTankMetrics {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) {
            return PhantomTankMetrics(false, 0f, 0f, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }

        val (targetW, targetH) = fitSize(w, h, SCORE_MAX_SIDE)
        val scoreBitmap = if (targetW != w || targetH != h) {
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else {
            bitmap
        }

        return try {
            val sw = scoreBitmap.width
            val sh = scoreBitmap.height
            val pixels = IntArray(sw * sh)
            scoreBitmap.getPixels(pixels, 0, sw, 0, 0, sw, sh)
            analyzePhantomTankPixels(pixels, sw, sh)
        } finally {
            if (scoreBitmap !== bitmap && !scoreBitmap.isRecycled) scoreBitmap.recycle()
        }
    }

    fun analyzePhantomTankPixels(pixels: IntArray, width: Int, height: Int): PhantomTankMetrics {
        if (width <= 0 || height <= 0 || pixels.size < width * height) {
            return PhantomTankMetrics(false, 0f, 0f, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }

        val step = if (width >= 4 && height >= 4) 2 else 1
        val bw = width / step
        val bh = height / step
        val totalBlocks = bw * bh
        if (totalBlocks <= 0) {
            return PhantomTankMetrics(false, 0f, 0f, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }

        val wPlane = DoubleArray(totalBlocks)
        val bPlane = DoubleArray(totalBlocks)
        val isCarrier = BooleanArray(totalBlocks)
        var nonEmptyBlocks = 0
        var carrierBlocks = 0

        val blockPixels = (step * step).toDouble()
        for (by in 0 until bh) {
            val baseY = by * step
            for (bx in 0 until bw) {
                val baseX = bx * step
                var sumW = 0.0
                var sumB = 0.0
                var sumA255 = 0.0
                for (dy in 0 until step) {
                    val rowOff = (baseY + dy) * width + baseX
                    for (dx in 0 until step) {
                        val p = pixels[rowOff + dx]
                        val a255 = (p ushr 24) and 0xFF
                        val a = a255 / 255.0
                        val r = (p ushr 16) and 0xFF
                        val g = (p ushr 8) and 0xFF
                        val b = p and 0xFF
                        val lumB = (0.299 * r + 0.587 * g + 0.114 * b) * a
                        val lumW = lumB + 255.0 * (1.0 - a)
                        sumW += lumW
                        sumB += lumB
                        sumA255 += a255
                    }
                }
                val idx = by * bw + bx
                val avgA = sumA255 / blockPixels
                wPlane[idx] = sumW / blockPixels
                bPlane[idx] = sumB / blockPixels
                if (avgA >= 4.0) nonEmptyBlocks++
                if (avgA in 12.0..243.0) {
                    isCarrier[idx] = true
                    carrierBlocks++
                }
            }
        }

        val carrierRatio = if (nonEmptyBlocks > 0) carrierBlocks.toFloat() / nonEmptyBlocks.toFloat() else 0f
        if (carrierBlocks < 64) {
            return PhantomTankMetrics(false, 0.02f, carrierRatio, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }

        var sumW = 0.0
        var sumB = 0.0
        for (i in 0 until totalBlocks) {
            if (!isCarrier[i]) continue
            sumW += wPlane[i]
            sumB += bPlane[i]
        }
        val meanW = sumW / carrierBlocks
        val meanB = sumB / carrierBlocks

        var varW = 0.0
        var varB = 0.0
        var covWB = 0.0
        for (i in 0 until totalBlocks) {
            if (!isCarrier[i]) continue
            val dw = wPlane[i] - meanW
            val db = bPlane[i] - meanB
            varW += dw * dw
            varB += db * db
            covWB += dw * db
        }
        val stdW = kotlin.math.sqrt(varW / carrierBlocks)
        val stdB = kotlin.math.sqrt(varB / carrierBlocks)
        val lumCorr = if (varW > 1e-6 && varB > 1e-6) {
            (covWB / kotlin.math.sqrt(varW * varB)).coerceIn(-1.0, 1.0)
        } else 1.0

        var gradWSum = 0.0
        var gradBSum = 0.0
        var gradWSq = 0.0
        var gradBSq = 0.0
        var gradDot = 0.0
        var gradEdges = 0

        for (by in 0 until bh - 1) {
            for (bx in 0 until bw - 1) {
                val idx = by * bw + bx
                if (!isCarrier[idx]) continue
                val right = idx + 1
                val down = idx + bw
                if (isCarrier[right] && isCarrier[down]) {
                    val gxW = wPlane[right] - wPlane[idx]
                    val gyW = wPlane[down] - wPlane[idx]
                    val gxB = bPlane[right] - bPlane[idx]
                    val gyB = bPlane[down] - bPlane[idx]
                    gradWSum += kotlin.math.sqrt(gxW * gxW + gyW * gyW)
                    gradBSum += kotlin.math.sqrt(gxB * gxB + gyB * gyB)
                    gradWSq += gxW * gxW + gyW * gyW
                    gradBSq += gxB * gxB + gyB * gyB
                    gradDot += gxW * gxB + gyW * gyB
                    gradEdges++
                }
            }
        }

        val gradW = if (gradEdges > 0) gradWSum / gradEdges else 0.0
        val gradB = if (gradEdges > 0) gradBSum / gradEdges else 0.0
        val gradCos = if (gradWSq > 1e-6 && gradBSq > 1e-6) {
            (gradDot / kotlin.math.sqrt(gradWSq * gradBSq)).coerceIn(-1.0, 1.0)
        } else 1.0

        val passesCarrier = carrierRatio >= 0.25f && gradEdges >= 32
        val passesContrast = stdW >= 10.0 && stdB >= 10.0 && gradW >= 2.2 && gradB >= 2.2
        val passesIndependence = abs(gradCos) <= 0.62 && abs(lumCorr) <= 0.72

        if (passesCarrier && passesContrast && passesIndependence) {
            val carrierScore = (carrierRatio / 0.85f).coerceIn(0f, 1f)
            val dualContrastScore = (minOf(stdW, stdB) / 36.0).toFloat().coerceIn(0f, 1f)
            val independenceScore = ((1.0 - abs(gradCos)) * 0.65 + (1.0 - abs(lumCorr)) * 0.35).toFloat().coerceIn(0f, 1f)
            val conf = (0.50f + 0.16f * carrierScore + 0.17f * dualContrastScore + 0.16f * independenceScore)
                .coerceIn(0.50f, 0.99f)
            return PhantomTankMetrics(
                isPhantomTank = true,
                confidence = conf,
                carrierBlockRatio = carrierRatio,
                stdWhite = stdW,
                stdBlack = stdB,
                gradWhite = gradW,
                gradBlack = gradB,
                lumCorr = lumCorr,
                gradCos = gradCos
            )
        }

        val rejectedScore = (0.04f + 0.07f * minOf(carrierRatio, 1f) * (1.0 - abs(gradCos)).toFloat().coerceIn(0f, 1f))
            .coerceIn(0f, 0.11f)
        return PhantomTankMetrics(
            isPhantomTank = false,
            confidence = rejectedScore,
            carrierBlockRatio = carrierRatio,
            stdWhite = stdW,
            stdBlack = stdB,
            gradWhite = gradW,
            gradBlack = gradB,
            lumCorr = lumCorr,
            gradCos = gradCos
        )
    }

    private inline fun <T> Bitmap.useBitmap(block: (Bitmap) -> T): T {
        return try {
            block(this)
        } finally {
            if (!isRecycled) recycle()
        }
    }
}
