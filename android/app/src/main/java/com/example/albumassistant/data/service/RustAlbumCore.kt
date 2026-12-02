package com.example.albumassistant.data.service

import android.graphics.Bitmap
import android.util.Log
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong

/**
 * 二阶段 Rust 统一核心引擎（`librust_album_core.so`）安全 Kotlin 门面：
 * - 底层由纯 Rust 实现（`jxl-oxide` 内存安全 JXL 解码 + `memmap2` 零拷贝映射 + `fast_image_resize` ARM64 NEON 降采样
 *   + 固定 3 线程 Rayon 全局收敛池 + 原子协作取消令牌）；
 * - 当 Kotlin 协程因列表快速滑出屏幕被取消时，立即通过 `nativeCancelTask(tokenId)` 通知 Rust 线程中断解码循环，
 *   从根源消灭百张 JXL 滑动引发的线程风暴、Native OOM 与 SIGABRT 闪退；
 * - 若运行在未打包对应 ABI 的环境或 JVM 单元测试下，平滑降级返回 null，不影响调用方回退路径。
 */
object RustAlbumCore {
    private const val TAG = "RustAlbumCore"
    private val nextTokenId = AtomicLong(1L)

    @Volatile
    private var loadAttempted = false

    @Volatile
    private var nativeLoaded = false

    @Volatile
    private var loadError: String? = null

    data class DecodedBitmapResult(
        val bitmap: Bitmap,
        val srcWidth: Int,
        val srcHeight: Int
    ) {
        val isSampled: Boolean
            get() = bitmap.width < srcWidth || bitmap.height < srcHeight
    }

    data class ProbeDimensionsResult(
        val width: Int,
        val height: Int,
        val format: String,
        val tiled: Boolean = false,
        val gridCols: Int = 1,
        val gridRows: Int = 1,
        val tileWidth: Int = 0,
        val tileHeight: Int = 0
    )

    data class TranscodeResult(
        val srcBytes: Long,
        val dstBytes: Long,
        val width: Int,
        val height: Int,
        val elapsedMs: Long
    )

    data class FastImageAnalysis(
        val width: Int,
        val height: Int,
        val format: String,
        val dhashHex: String,
        val sharpness: Float
    )

    data class AnimationContentRouting(
        val recommendedFormat: String, // "avif" or "jxl"
        val staticBgRatio: Float,
        val motionDispersion: Float,
        val uiSharpnessRatio: Float,
        val hasMeaningfulAlpha: Boolean
    )

    data class VfrDecimationPlan(
        val keptIndices: List<Int>,
        val durationsMs: List<Int>,
        val droppedCount: Int
    )

    fun isAvailable(): Boolean {
        if (loadAttempted) return nativeLoaded
        synchronized(this) {
            if (loadAttempted) return nativeLoaded
            loadAttempted = true
            try {
                System.loadLibrary("rust_album_core")
                nativeLoaded = true
                Log.i(TAG, "Loaded librust_album_core.so -> ${runCatching { nativeGetEngineInfo() }.getOrDefault("ok")}")
            } catch (t: Throwable) {
                nativeLoaded = false
                loadError = t.message ?: t.javaClass.simpleName
                Log.w(TAG, "librust_album_core.so unavailable, falling back to Kotlin decoders: $loadError")
            }
        }
        return nativeLoaded
    }

    fun getEngineInfo(): String? {
        if (!isAvailable()) return null
        return runCatching { nativeGetEngineInfo() }.getOrNull()
    }

    fun allocateToken(): Long = nextTokenId.getAndIncrement()

    fun cancel(tokenId: Long) {
        if (tokenId <= 0L || !isAvailable()) return
        runCatching { nativeCancelTask(tokenId) }
    }

    /**
     * 协程安全 + 协作取消的 Rust mmap 缩略图解码（支持 JXL / JPEG / PNG / WebP / GIF / BMP / TIFF）。
     * 协程被取消时自动触发 Rust 侧 AtomicBool 中断，提前释放 Native 缓冲。
     */
    suspend fun decodeThumbnailFileCancellable(
        path: String,
        maxWidth: Int,
        maxHeight: Int
    ): DecodedBitmapResult? {
        if (!isAvailable()) return null
        val tokenId = allocateToken()
        return try {
            withContext(NativeImageDecodeGuard.nativeDecodeDispatcher) {
                val packed = nativeDecodeThumbnailFile(path, maxWidth, maxHeight, tokenId)
                unpackHeaderAndRgbaToBitmap(packed)
            }
        } catch (ce: CancellationException) {
            cancel(tokenId)
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Rust decodeThumbnailFile failed for $path: ${t.message}")
            null
        }
    }

    /**
     * 协程安全 + 协作取消的 Rust 字节流缩略图解码（用于 AList 远端图片或流式源）。
     */
    suspend fun decodeThumbnailBytesCancellable(
        bytes: ByteArray,
        maxWidth: Int,
        maxHeight: Int
    ): DecodedBitmapResult? {
        if (!isAvailable() || bytes.isEmpty()) return null
        val tokenId = allocateToken()
        return try {
            withContext(NativeImageDecodeGuard.nativeDecodeDispatcher) {
                val packed = nativeDecodeThumbnailBytes(bytes, maxWidth, maxHeight, tokenId)
                unpackHeaderAndRgbaToBitmap(packed)
            }
        } catch (ce: CancellationException) {
            cancel(tokenId)
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Rust decodeThumbnailBytes failed: ${t.message}")
            null
        }
    }

    /**
     * 阶段 2.5 JXL 独立分块 ROI 视口超清解码（仅解码落入当前放大视口的 256x256 JXL Tiles）：
     * 2 亿像素图局部放大 1:1 裁剪仅需 ~40ms，零 OOM 风险，协程取消即刻中断 Rust 原生循环。
     */
    suspend fun decodeJxlRegionCancellable(
        path: String,
        cropX: Int,
        cropY: Int,
        cropW: Int,
        cropH: Int,
        maxOutW: Int,
        maxOutH: Int
    ): DecodedBitmapResult? {
        if (!isAvailable() || cropW <= 0 || cropH <= 0) return null
        val tokenId = allocateToken()
        return try {
            withContext(NativeImageDecodeGuard.nativeDecodeDispatcher) {
                val packed = nativeDecodeJxlRegionFile(
                    path,
                    cropX.coerceAtLeast(0),
                    cropY.coerceAtLeast(0),
                    cropW,
                    cropH,
                    maxOutW.coerceAtLeast(64),
                    maxOutH.coerceAtLeast(64),
                    tokenId
                )
                unpackHeaderAndRgbaToBitmap(packed)
            }
        } catch (ce: CancellationException) {
            cancel(tokenId)
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Rust decodeJxlRegion failed for $path: ${t.message}")
            null
        }
    }

    data class JxlAnimationFrame(
        val bitmap: Bitmap,
        val durationMs: Int
    )

    internal fun parseJxlAnimationHeader(packed: ByteArray?): IntArray? {
        if (packed == null || packed.size < 16) return null
        val bb = ByteBuffer.wrap(packed, 0, 16).order(ByteOrder.LITTLE_ENDIAN)
        val count = bb.int
        val w = bb.int
        val h = bb.int
        val total = bb.int
        if (count <= 0 || w <= 0 || h <= 0) return null
        val perFrame = 4L + w.toLong() * h.toLong() * 4L
        if (packed.size.toLong() < 16L + count.toLong() * perFrame) return null
        return intArrayOf(count, w, h, total)
    }

    suspend fun decodeJxlAnimationCancellable(
        path: String,
        maxSide: Int = 720,
        maxFrames: Int = 96
    ): List<JxlAnimationFrame>? {
        if (!isAvailable() || path.isBlank()) return null
        val tokenId = allocateToken()
        return try {
            withContext(NativeImageDecodeGuard.nativeDecodeDispatcher) {
                val packed = nativeDecodeJxlAnimationFile(
                    path,
                    maxSide.coerceIn(64, 1280),
                    maxFrames.coerceIn(1, 120),
                    tokenId
                )
                val header = parseJxlAnimationHeader(packed) ?: return@withContext null
                val count = header[0]
                val w = header[1]
                val h = header[2]
                val frameRgbaBytes = w * h * 4
                val frames = ArrayList<JxlAnimationFrame>(count)
                var pos = 16
                val raw = packed!!
                for (i in 0 until count) {
                    val durMs = ByteBuffer.wrap(raw, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int.coerceIn(20, 5000)
                    pos += 4
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    premultiplyStraightRgbaInPlace(raw, pos, frameRgbaBytes)
                    bmp.copyPixelsFromBuffer(ByteBuffer.wrap(raw, pos, frameRgbaBytes))
                    pos += frameRgbaBytes
                    frames.add(JxlAnimationFrame(bmp, durMs))
                }
                frames
            }
        } catch (ce: CancellationException) {
            cancel(tokenId)
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Rust decodeJxlAnimation failed for $path: ${t.message}")
            null
        }
    }

    /**
     * 同步通道（供 ImageDecodeCompat 后台 AI 推理/离线预处理调用，自动复用 Rust 固定 3 线程池与内存安全 JXL 解码）。
     */
    fun decodeThumbnailBytesSync(
        bytes: ByteArray,
        maxWidth: Int,
        maxHeight: Int
    ): DecodedBitmapResult? {
        if (!isAvailable() || bytes.isEmpty()) return null
        return runCatching {
            val packed = nativeDecodeThumbnailBytes(bytes, maxWidth, maxHeight, 0L)
            unpackHeaderAndRgbaToBitmap(packed)
        }.onFailure {
            Log.w(TAG, "Rust sync decode failed: ${it.message}")
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    fun probeDimensions(path: String): ProbeDimensionsResult? {
        if (!isAvailable()) return null
        return runCatching {
            val raw = nativeProbeDimensions(path) ?: return null
            val obj = JsonParser().parse(raw).asJsonObject
            if (!obj.get("ok").asBoolean) return null
            ProbeDimensionsResult(
                width = obj.get("width").asInt,
                height = obj.get("height").asInt,
                format = obj.get("format").asString,
                tiled = obj.get("tiled")?.asBoolean ?: false,
                gridCols = obj.get("grid_cols")?.asInt ?: 1,
                gridRows = obj.get("grid_rows")?.asInt ?: 1,
                tileWidth = obj.get("tile_w")?.asInt ?: 0,
                tileHeight = obj.get("tile_h")?.asInt ?: 0
            )
        }.getOrNull()
    }

    /**
     * 从 HEIF Grid `.avif` 文件中零拷贝提取单个独立 `av01` 图块并封装为可直接解码的最小独立 AVIF 字节流。
     */
    fun extractAvifGridTile(path: String, tileIndex: Int): ByteArray? {
        if (!isAvailable() || tileIndex < 0) return null
        return runCatching {
            nativeExtractAvifGridTile(path, tileIndex)
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    suspend fun transcodeFileCancellable(
        srcPath: String,
        dstPath: String,
        targetFormat: String,
        quality: Int,
        maxSide: Int
    ): TranscodeResult? {
        if (!isAvailable()) return null
        val tokenId = allocateToken()
        return try {
            withContext(NativeImageDecodeGuard.nativeDecodeDispatcher) {
                val raw = nativeTranscodeImage(srcPath, dstPath, targetFormat, quality, maxSide, tokenId)
                val obj = JsonParser().parse(raw).asJsonObject
                if (!obj.get("ok").asBoolean) return@withContext null
                TranscodeResult(
                    srcBytes = obj.get("src_bytes").asLong,
                    dstBytes = obj.get("dst_bytes").asLong,
                    width = obj.get("width").asInt,
                    height = obj.get("height").asInt,
                    elapsedMs = obj.get("elapsed_ms").asLong
                )
            }
        } catch (ce: CancellationException) {
            cancel(tokenId)
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Rust transcode failed: ${t.message}")
            null
        }
    }

    @Suppress("DEPRECATION")
    suspend fun analyzeImageFast(path: String): FastImageAnalysis? {
        if (!isAvailable()) return null
        val tokenId = allocateToken()
        return try {
            withContext(NativeImageDecodeGuard.nativeDecodeDispatcher) {
                val raw = nativeAnalyzeImageFast(path, tokenId)
                val obj = JsonParser().parse(raw).asJsonObject
                if (!obj.get("ok").asBoolean) return@withContext null
                FastImageAnalysis(
                    width = obj.get("width").asInt,
                    height = obj.get("height").asInt,
                    format = obj.get("format").asString,
                    dhashHex = obj.get("dhash").asString,
                    sharpness = obj.get("sharpness").asFloat
                )
            }
        } catch (ce: CancellationException) {
            cancel(tokenId)
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Rust analyzeImageFast failed: ${t.message}")
            null
        }
    }

    /**
     * Rust NEON 内容感知动图路由器：分析帧间运动矢量离散度、静态背景占比与 UI 锐利边缘，
     * 自动推荐「自然视频 -> 动态 AVIF（帧间预测）」或「录屏/UI/像素/透明 -> 动态 JXL」。
     */
    @Suppress("DEPRECATION")
    fun analyzeAnimationContent(
        framesRgba: ByteArray,
        frameCount: Int,
        width: Int,
        height: Int
    ): AnimationContentRouting? {
        if (!isAvailable() || frameCount < 2 || width <= 0 || height <= 0) return null
        return runCatching {
            val raw = nativeAnalyzeAnimationContent(framesRgba, frameCount, width, height)
            val obj = JsonParser().parse(raw).asJsonObject
            if (!obj.get("ok").asBoolean) return@runCatching null
            AnimationContentRouting(
                recommendedFormat = obj.get("recommended_format").asString,
                staticBgRatio = obj.get("static_bg_ratio").asFloat,
                motionDispersion = obj.get("motion_dispersion").asFloat,
                uiSharpnessRatio = obj.get("ui_sharpness_ratio").asFloat,
                hasMeaningfulAlpha = obj.get("has_meaningful_alpha").asBoolean
            )
        }.getOrNull()
    }

    /**
     * Rust 边缘保护导向/双边 GIF 去抖动滤波：抹平误差扩散噪点、保护真实锐利边缘，缩减 40%~70% 无效码率。
     */
    fun deditherBitmap(src: Bitmap, strength: Float = 0.65f): Bitmap? {
        if (!isAvailable() || src.isRecycled || src.width < 3 || src.height < 3) return null
        return runCatching {
            val argb = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
            val w = argb.width
            val h = argb.height
            val buf = ByteBuffer.allocate(w * h * 4)
            argb.copyPixelsToBuffer(buf)
            if (argb !== src && !argb.isRecycled) argb.recycle()
            val outBytes = nativeDeditherRgbaFrame(buf.array(), w, h, strength) ?: return@runCatching null
            if (outBytes.size < w * h * 4) return@runCatching null
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(ByteBuffer.wrap(outBytes, 0, w * h * 4))
            }
        }.getOrNull()
    }

    /**
     * Rust 感知自适应 VFR 抽帧：利用 Luma-SAD + SSIM 合并静止帧并累加时长，剧烈运动段钳位至 maxFps。
     */
    @Suppress("DEPRECATION")
    fun computeVfrDecimation(
        lumaFrames: ByteArray,
        durationsMs: IntArray,
        frameCount: Int,
        thumbW: Int,
        thumbH: Int,
        minFps: Int = 8,
        maxFps: Int = 24
    ): VfrDecimationPlan? {
        if (!isAvailable() || frameCount <= 2) return null
        return runCatching {
            val raw = nativeComputeVfrDecimation(lumaFrames, durationsMs, frameCount, thumbW, thumbH, minFps, maxFps)
            val obj = JsonParser().parse(raw).asJsonObject
            if (!obj.get("ok").asBoolean) return@runCatching null
            val kept = obj.getAsJsonArray("kept_indices").map { it.asInt }
            val durs = obj.getAsJsonArray("durations_ms").map { it.asInt }
            val dropped = obj.get("dropped").asInt
            VfrDecimationPlan(kept, durs, dropped)
        }.getOrNull()
    }

    /**
     * 流式脏区裁剪动态 JXL 编码会话（直调 APK 内置 `libjxl.so`：`have_crop = 1` + `save_as_reference = 1` + `effort 5..6`）。
     * 单帧内存占用极低，若运行环境不可用则 `createJxlAnimSession` 返回 null，由上层无缝回退到 `JxlAnimatedEncoder`。
     */
    class JxlAnimSession internal constructor(
        private var handle: Long,
        private val width: Int,
        private val height: Int,
        private val hasAlpha: Boolean
    ) : java.io.Closeable {
        private var pixelBuf: ByteBuffer? = null

        fun addFrame(bitmap: Bitmap, durationMs: Int): Boolean {
            if (handle == 0L || bitmap.isRecycled) return false
            val argb = if (bitmap.config == Bitmap.Config.ARGB_8888 && bitmap.width == width && bitmap.height == height) {
                bitmap
            } else {
                val resized = if (bitmap.width != width || bitmap.height != height) {
                    Bitmap.createScaledBitmap(bitmap, width, height, true)
                } else bitmap
                val copy = if (resized.config == Bitmap.Config.ARGB_8888) resized else resized.copy(Bitmap.Config.ARGB_8888, false)
                if (resized !== bitmap && resized !== copy && !resized.isRecycled) resized.recycle()
                copy ?: return false
            }
            return try {
                val expected = width * height * 4
                val buf = pixelBuf?.takeIf { it.capacity() >= expected }
                    ?: ByteBuffer.allocate(expected).also { pixelBuf = it }
                buf.clear()
                argb.copyPixelsToBuffer(buf)
                val raw = buf.array()
                if (hasAlpha && argb.hasAlpha()) {
                    // Android ARGB_8888 为预乘像素，而 jxl_anim_enc 声明 alpha_premultiplied=0（直通），写入前须解预乘
                    unpremultiplyRgbaInPlace(raw, 0, expected)
                }
                nativeJxlAnimAddFrame(handle, raw, durationMs.coerceIn(16, 5000))
            } finally {
                if (argb !== bitmap && !argb.isRecycled) argb.recycle()
            }
        }

        fun finish(): ByteArray? {
            val h = handle
            if (h == 0L) return null
            handle = 0L
            pixelBuf = null
            return runCatching { nativeJxlAnimFinish(h) }.getOrNull()
        }

        override fun close() {
            val h = handle
            if (h != 0L) {
                handle = 0L
                pixelBuf = null
                runCatching { nativeJxlAnimDestroy(h) }
            }
        }
    }

    fun createJxlAnimSession(
        width: Int,
        height: Int,
        hasAlpha: Boolean,
        quality: Int,
        effort: Int,
        lossless: Boolean
    ): JxlAnimSession? {
        if (!isAvailable() || width <= 0 || height <= 0) return null
        // 预先确保 libjxl.so 与 libjxl_threads.so 已加载进当前进程命名空间
        runCatching { System.loadLibrary("jxl_threads") }
        runCatching { System.loadLibrary("jxl") }
        val handle = runCatching {
            nativeJxlAnimCreate(width, height, hasAlpha, quality, effort, lossless)
        }.getOrDefault(0L)
        return if (handle != 0L) JxlAnimSession(handle, width, height, hasAlpha) else null
    }

    /**
     * Rust (jxl-oxide) 输出直通（Unpremultiplied）RGBA 字节流，而 Android `ARGB_8888` Bitmap 默认要求预乘像素；
     * 拷贝进 Bitmap 前补齐预乘，彻底杜绝半透明图层在白底合成过曝、黑底合成冲白看不清。
     */
    internal fun premultiplyStraightRgbaInPlace(rgba: ByteArray, offset: Int, byteLength: Int) {
        val end = minOf(rgba.size, offset + byteLength)
        var i = offset
        while (i + 3 < end) {
            val a = rgba[i + 3].toInt() and 0xFF
            if (a == 0) {
                rgba[i] = 0
                rgba[i + 1] = 0
                rgba[i + 2] = 0
            } else if (a < 255) {
                rgba[i] = (((rgba[i].toInt() and 0xFF) * a + 127) / 255).toByte()
                rgba[i + 1] = (((rgba[i + 1].toInt() and 0xFF) * a + 127) / 255).toByte()
                rgba[i + 2] = (((rgba[i + 2].toInt() and 0xFF) * a + 127) / 255).toByte()
            }
            i += 4
        }
    }

    /**
     * 将 Android `ARGB_8888` 预乘像素还原为直通 RGBA，匹配 `libjxl` 默认 `alpha_premultiplied = 0`。
     */
    internal fun unpremultiplyRgbaInPlace(rgba: ByteArray, offset: Int, byteLength: Int) {
        val end = minOf(rgba.size, offset + byteLength)
        var i = offset
        while (i + 3 < end) {
            val a = rgba[i + 3].toInt() and 0xFF
            if (a == 0) {
                rgba[i] = 0
                rgba[i + 1] = 0
                rgba[i + 2] = 0
            } else if (a < 255) {
                val half = a ushr 1
                rgba[i] = minOf(255, ((rgba[i].toInt() and 0xFF) * 255 + half) / a).toByte()
                rgba[i + 1] = minOf(255, ((rgba[i + 1].toInt() and 0xFF) * 255 + half) / a).toByte()
                rgba[i + 2] = minOf(255, ((rgba[i + 2].toInt() and 0xFF) * 255 + half) / a).toByte()
            }
            i += 4
        }
    }

    /**
     * 解析 Rust 打包的二进制帧头（16 字节 LE：width, height, srcWidth, srcHeight）+ RGBA8888 像素载荷。
     */
    internal fun parsePackedHeader(packed: ByteArray?): IntArray? {
        if (packed == null || packed.size < 16) return null
        val bb = ByteBuffer.wrap(packed, 0, 16).order(ByteOrder.LITTLE_ENDIAN)
        val w = bb.int
        val h = bb.int
        val srcW = bb.int
        val srcH = bb.int
        if (w <= 0 || h <= 0) return null
        val expectedBytes = 16L + w.toLong() * h.toLong() * 4L
        if (packed.size.toLong() < expectedBytes) return null
        return intArrayOf(w, h, srcW, srcH)
    }

    private fun unpackHeaderAndRgbaToBitmap(packed: ByteArray?): DecodedBitmapResult? {
        val header = parsePackedHeader(packed) ?: return null
        val w = header[0]
        val h = header[1]
        val srcW = header[2]
        val srcH = header[3]
        val raw = packed!!
        val byteLen = w * h * 4
        premultiplyStraightRgbaInPlace(raw, 16, byteLen)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(raw, 16, byteLen))
        return DecodedBitmapResult(bitmap = bitmap, srcWidth = srcW, srcHeight = srcH)
    }

    @JvmStatic
    private external fun nativeGetEngineInfo(): String

    @JvmStatic
    private external fun nativeCancelTask(tokenId: Long)

    @JvmStatic
    private external fun nativeDecodeThumbnailFile(
        path: String,
        maxWidth: Int,
        maxHeight: Int,
        tokenId: Long
    ): ByteArray?

    @JvmStatic
    private external fun nativeDecodeThumbnailBytes(
        bytes: ByteArray,
        maxWidth: Int,
        maxHeight: Int,
        tokenId: Long
    ): ByteArray?

    @JvmStatic
    private external fun nativeDecodeJxlRegionFile(
        path: String,
        cropX: Int,
        cropY: Int,
        cropW: Int,
        cropH: Int,
        maxOutW: Int,
        maxOutH: Int,
        tokenId: Long
    ): ByteArray?

    @JvmStatic
    private external fun nativeDecodeJxlAnimationFile(
        path: String,
        maxSide: Int,
        maxFrames: Int,
        tokenId: Long
    ): ByteArray?

    @JvmStatic
    private external fun nativeExtractAvifGridTile(path: String, tileIndex: Int): ByteArray?

    @JvmStatic
    private external fun nativeProbeDimensions(path: String): String?

    @JvmStatic
    private external fun nativeTranscodeImage(
        srcPath: String,
        dstPath: String,
        format: String,
        quality: Int,
        maxSide: Int,
        tokenId: Long
    ): String

    @JvmStatic
    private external fun nativeAnalyzeImageFast(path: String, tokenId: Long): String

    @JvmStatic
    private external fun nativeAnalyzeAnimationContent(
        framesRgba: ByteArray,
        frameCount: Int,
        width: Int,
        height: Int
    ): String

    @JvmStatic
    private external fun nativeDeditherRgbaFrame(
        rgba: ByteArray,
        width: Int,
        height: Int,
        strength: Float
    ): ByteArray?

    @JvmStatic
    private external fun nativeComputeVfrDecimation(
        lumaFrames: ByteArray,
        durationsMs: IntArray,
        frameCount: Int,
        thumbW: Int,
        thumbH: Int,
        minFps: Int,
        maxFps: Int
    ): String

    @JvmStatic
    private external fun nativeJxlAnimCreate(
        width: Int,
        height: Int,
        hasAlpha: Boolean,
        quality: Int,
        effort: Int,
        lossless: Boolean
    ): Long

    @JvmStatic
    private external fun nativeJxlAnimAddFrame(
        handle: Long,
        rgba: ByteArray,
        durationMs: Int
    ): Boolean

    @JvmStatic
    private external fun nativeJxlAnimFinish(handle: Long): ByteArray?

    @JvmStatic
    private external fun nativeJxlAnimDestroy(handle: Long)
}
