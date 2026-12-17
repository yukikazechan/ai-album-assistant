package com.example.albumassistant.data.service

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.Log
import com.awxkee.jxlcoder.JxlCoder
import com.awxkee.jxlcoder.PreferredColorConfig as JxlColorConfig
import com.awxkee.jxlcoder.ScaleMode as JxlScaleMode
import com.radzivon.bartoshyk.avif.coder.HeifCoder
import com.radzivon.bartoshyk.avif.coder.PreferredColorConfig
import com.radzivon.bartoshyk.avif.coder.ScaleMode
import java.io.File
import java.nio.ByteBuffer

/**
 * 统一跨版本图片解码与格式探测工具：
 * - 优先识别并拦截网盘/网关返回的 HTML/JSON/纯文本错误体（避免百度等 AList 缩略图接口返回假成功体污染 AI 请求）
 * - 对 JPEG XL (.jxl) 使用内置原生 libjxl（JxlCoder）安全降采样解码，全链路打通看图与云端/本地 AI 识图
 * - 对 AVIF / HEIC / HEIF 使用内置 libavif/libheif（HeifCoder）解码，彻底解决部分设备/系统及百度等 AList AVIF
 *   在决策模型与大模型前报 "Image decode failed (unsupported format?)" 的问题
 * - 兜底串联 JxlCoder / HeifCoder / BitmapFactory / ImageDecoder，并始终返回软件 ARGB_8888 Bitmap 便于安全 Canvas 合成
 */
object ImageDecodeCompat {

    private const val TAG = "ImageDecodeCompat"

    private val AVIF_HEIF_BRANDS = setOf(
        "avif", "avis", "heic", "heix", "hevc", "hevx", "mif1", "msf1", "miaf"
    )

    /**
     * 快速字节头嗅探：判断字节流是否为常见图片格式，排除 HTML/JSON/XML 错误响应。
     */
    fun isLikelyValidImageBytes(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size < 12) return false
        if (looksLikeTextErrorPayload(bytes)) return false

        // JPEG: FF D8 FF
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) return true
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()) return true
        // GIF: GIF87a / GIF89a
        if (bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte()) return true
        // WEBP: RIFF....WEBP
        if (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) return true
        // BMP: BM
        if (bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) return true
        // TIFF: II*\0 or MM\0*
        if ((bytes[0] == 'I'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 42.toByte() && bytes[3] == 0.toByte()) ||
            (bytes[0] == 'M'.code.toByte() && bytes[1] == 'M'.code.toByte() && bytes[2] == 0.toByte() && bytes[3] == 42.toByte())
        ) return true
        // AVIF / HEIC / HEIF (ISO BMFF ftyp box)
        if (isAvifOrHeif(bytes)) return true
        // JPEG XL codestream or container
        if (isJxl(bytes)) return true

        return false
    }

    /**
     * 判断字节头是否为 JPEG XL (.jxl) 裸码流（FF 0A）或 ISOBMFF 容器（00 00 00 0C 4A 58 4C 20）。
     */
    fun isJxl(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size < 2) return false
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0x0A.toByte()) return true
        if (bytes.size >= 12 &&
            bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
            bytes[2] == 0x00.toByte() && bytes[3] == 0x0C.toByte() &&
            bytes[4] == 'J'.code.toByte() && bytes[5] == 'X'.code.toByte() &&
            bytes[6] == 'L'.code.toByte() && bytes[7] == ' '.code.toByte() &&
            bytes[8] == 0x0D.toByte() && bytes[9] == 0x0A.toByte() &&
            bytes[10] == 0x87.toByte() && bytes[11] == 0x0A.toByte()
        ) {
            return true
        }
        return false
    }

    /**
     * 判断字节头是否为 AVIF / HEIC / HEIF 容器（检查 ftyp box 的 major/compatible brands）。
     */
    fun isAvifOrHeif(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size < 12) return false
        if (bytes[4] != 'f'.code.toByte() || bytes[5] != 't'.code.toByte() ||
            bytes[6] != 'y'.code.toByte() || bytes[7] != 'p'.code.toByte()
        ) {
            return false
        }
        val boxEnd = minOf(bytes.size, 64)
        val majorBrand = String(bytes, 8, 4, Charsets.US_ASCII).lowercase()
        if (majorBrand in AVIF_HEIF_BRANDS) return true
        var offset = 16
        while (offset + 4 <= boxEnd) {
            val compat = String(bytes, offset, 4, Charsets.US_ASCII).lowercase()
            if (compat in AVIF_HEIF_BRANDS) return true
            offset += 4
        }
        return false
    }

    /**
     * 排除 JSON / HTML / XML / 错误文本响应（如网盘返回 200 OK 但正文为 JSON 错误码）。
     */
    fun looksLikeTextErrorPayload(bytes: ByteArray): Boolean {
        var i = 0
        while (i < bytes.size && i < 32 && (bytes[i] == ' '.code.toByte() || bytes[i] == '\n'.code.toByte() ||
                bytes[i] == '\r'.code.toByte() || bytes[i] == '\t'.code.toByte())
        ) {
            i++
        }
        if (i >= bytes.size) return true
        val head = String(bytes, i, minOf(bytes.size - i, 32), Charsets.US_ASCII).lowercase()
        return head.startsWith("{") ||
            head.startsWith("[") ||
            head.startsWith("<!doctype") ||
            head.startsWith("<html") ||
            head.startsWith("<?xml") ||
            head.startsWith("<error") ||
            head.startsWith("error:")
    }

    /**
     * 判断字节数组是否能被当前设备/内置解码器实际解码为有效图片。
     */
    fun canDecodeImage(bytes: ByteArray?): Boolean {
        if (!isLikelyValidImageBytes(bytes) || bytes == null) return false
        if (isJxl(bytes)) {
            val jxlSize = runCatching { JxlCoder.getSize(bytes) }.getOrNull()
            if (jxlSize != null && jxlSize.width > 0 && jxlSize.height > 0) return true
        }
        if (isAvifOrHeif(bytes)) {
            val heifSize = runCatching { HeifCoder().getSize(bytes) }.getOrNull()
            if (heifSize != null && heifSize.width > 0 && heifSize.height > 0) return true
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
        if (bounds.outWidth > 0 && bounds.outHeight > 0) return true

        val probed = decodeBitmap(bytes, maxSide = 64)
        return if (probed != null) {
            if (!probed.isRecycled) probed.recycle()
            true
        } else {
            false
        }
    }

    /**
     * 通用字节数组解码：
     * - JPEG XL (.jxl) 优先使用内置 libjxl（JxlCoder）降采样解码
     * - AVIF/HEIF 优先使用内置 libavif/libheif（HeifCoder），彻底规避系统解码器缺失或 10-bit/YUV444 失败
     * - 常规格式优先使用 BitmapFactory（支持采样缩放省内存），失败后依次回退 JxlCoder / HeifCoder 与 ImageDecoder
     */
    fun decodeBitmap(
        bytes: ByteArray,
        maxSide: Int = 0,
        cacheDir: File? = null
    ): Bitmap? {
        if (bytes.size < 12 || looksLikeTextErrorPayload(bytes)) return null

        val isJxlImage = isJxl(bytes)
        if (isJxlImage) {
            decodeWithJxlCoder(bytes, maxSide)?.let { return ensureSoftwareArgb8888(it) }
        }

        val isAvifHeif = isAvifOrHeif(bytes)
        if (isAvifHeif) {
            decodeWithHeifCoder(bytes, maxSide)?.let { return ensureSoftwareArgb8888(it) }
        }

        decodeWithBitmapFactory(bytes, maxSide)?.let { return ensureSoftwareArgb8888(it) }

        if (!isJxlImage) {
            decodeWithJxlCoder(bytes, maxSide)?.let { return ensureSoftwareArgb8888(it) }
        }

        if (!isAvifHeif) {
            decodeWithHeifCoder(bytes, maxSide)?.let { return ensureSoftwareArgb8888(it) }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            decodeWithImageDecoder(bytes, maxSide, isAvifHeif, cacheDir)?.let {
                return ensureSoftwareArgb8888(it)
            }
        }

        return null
    }

    fun decodeBitmapFromFile(file: File, maxSide: Int = 0): Bitmap? {
        if (!file.exists() || !file.canRead()) return null
        val ext = file.extension.lowercase()
        val preferNativeCoder = ext in setOf("avif", "heic", "heif", "jxl")
        if (!preferNativeCoder) {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                var sample = 1
                if (maxSide > 0) {
                    val maxDim = maxOf(opts.outWidth, opts.outHeight)
                    while (maxDim / (sample * 2) >= maxSide) {
                        sample *= 2
                    }
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(file.absolutePath, decodeOpts)?.let {
                    return ensureSoftwareArgb8888(it)
                }
            }
        } else if (file.length() > 0L) {
            // 零堆拷贝 FileChannel.map 直解原生 JXL / AVIF / HEIC（即使原尺寸也不必额外分配数十 MB ByteArray）
            val mapped = runCatching {
                val targetW: Int
                val targetH: Int
                if (maxSide > 0) {
                    targetW = maxSide
                    targetH = maxSide
                } else {
                    val probed = MediaDimensionProber.probe(file.absolutePath, isVideo = false)
                    if (probed == null || probed.width <= 0 || probed.height <= 0) return@runCatching null
                    targetW = probed.width
                    targetH = probed.height
                }
                NativeImageDecodeGuard.withBlockingNativePermit {
                    java.io.RandomAccessFile(file, "r").use { raf ->
                        raf.channel.use { ch ->
                            val buf = ch.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0L, ch.size())
                            if (ext == "jxl") {
                                JxlCoder.decodeSampled(buf, targetW, targetH, JxlColorConfig.RGBA_8888, JxlScaleMode.FIT)
                            } else {
                                HeifCoder().decodeSampled(buf, targetW, targetH, PreferredColorConfig.RGBA_8888, ScaleMode.FIT)
                            }
                        }
                    }
                }
            }.getOrNull()
            if (mapped != null) return ensureSoftwareArgb8888(mapped)
        }
        return runCatching { file.readBytes() }.getOrNull()?.let { bytes ->
            decodeBitmap(bytes, maxSide = maxSide, cacheDir = file.parentFile)
        }
    }

    private fun decodeWithBitmapFactory(bytes: ByteArray, maxSide: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sampleSize = 1
            if (maxSide > 0) {
                val maxDim = maxOf(opts.outWidth, opts.outHeight)
                while (maxDim / (sampleSize * 2) >= maxSide) {
                    sampleSize *= 2
                }
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        } catch (e: Exception) {
            Log.w(TAG, "BitmapFactory decode failed: ${e.message}")
            null
        }
    }

    private fun decodeWithJxlCoder(bytes: ByteArray, maxSide: Int): Bitmap? {
        return try {
            if (!isJxl(bytes) && runCatching { !JxlCoder.isJXL(bytes) }.getOrDefault(true)) {
                return null
            }
            // 仅在显式指定降采样尺寸（maxSide > 0）时使用 Rust 缩略图通道；maxSide == 0 严格保留 100% 原始分辨率！
            if (maxSide > 0 && RustAlbumCore.isAvailable()) {
                RustAlbumCore.decodeThumbnailBytesSync(bytes, maxSide, maxSide)?.bitmap?.let { bmp ->
                    Log.d(TAG, "RustAlbumCore JXL decode succeeded (${bmp.width}x${bmp.height})")
                    return bmp
                }
            }
            NativeImageDecodeGuard.withBlockingNativePermit {
                if (maxSide > 0) {
                    val origSize = runCatching { JxlCoder.getSize(bytes) }.getOrNull()
                    if (origSize != null && origSize.width > 0 && origSize.height > 0) {
                        val totalPixels = origSize.width.toLong() * origSize.height.toLong()
                        // 无 Rust 流式降采样核心时，超过 64MP 的超高像素 JXL 走 JxlCoder 会分配数百 MB 原生帧引发 LMK，安全中止降采样兜底
                        if (totalPixels > 64_000_000L) {
                            Log.w(TAG, "JxlCoder skipped ultra-high-MP JXL (${origSize.width}x${origSize.height}) to prevent LMK OOM")
                            return@withBlockingNativePermit null
                        }
                        val maxDim = maxOf(origSize.width, origSize.height)
                        if (maxDim > maxSide) {
                            val ratio = maxSide.toFloat() / maxDim.toFloat()
                            val targetW = (origSize.width * ratio).toInt().coerceAtLeast(1)
                            val targetH = (origSize.height * ratio).toInt().coerceAtLeast(1)
                            val sampled = runCatching {
                                JxlCoder.decodeSampled(
                                    byteArray = bytes,
                                    width = targetW,
                                    height = targetH,
                                    preferredColorConfig = JxlColorConfig.RGBA_8888,
                                    scaleMode = JxlScaleMode.FIT
                                )
                            }.getOrNull()
                            if (sampled != null) {
                                Log.d(TAG, "JxlCoder sampled decode succeeded (${sampled.width}x${sampled.height})")
                                return@withBlockingNativePermit sampled
                            }
                            if (totalPixels > 24_000_000L) {
                                return@withBlockingNativePermit null
                            }
                        }
                    }
                }
                JxlCoder.decode(
                    byteArray = bytes,
                    preferredColorConfig = JxlColorConfig.RGBA_8888
                ).also {
                    Log.d(TAG, "JxlCoder full decode succeeded (${it.width}x${it.height})")
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "JxlCoder decode failed: ${e.message}")
            null
        }
    }

    private fun decodeWithHeifCoder(bytes: ByteArray, maxSide: Int): Bitmap? {
        return try {
            NativeImageDecodeGuard.withBlockingNativePermit {
                val coder = HeifCoder()
                if (maxSide > 0) {
                    val origSize = runCatching { coder.getSize(bytes) }.getOrNull()
                    if (origSize != null && origSize.width > 0 && origSize.height > 0) {
                        val maxDim = maxOf(origSize.width, origSize.height)
                        if (maxDim > maxSide) {
                            val ratio = maxSide.toFloat() / maxDim.toFloat()
                            val targetW = (origSize.width * ratio).toInt().coerceAtLeast(1)
                            val targetH = (origSize.height * ratio).toInt().coerceAtLeast(1)
                            val sampled = runCatching {
                                coder.decodeSampled(
                                    bytes,
                                    targetW,
                                    targetH,
                                    PreferredColorConfig.RGBA_8888,
                                    ScaleMode.FIT
                                )
                            }.getOrNull()
                            if (sampled != null) {
                                Log.d(TAG, "HeifCoder sampled decode succeeded (${sampled.width}x${sampled.height})")
                                return@withBlockingNativePermit sampled
                            }
                        }
                    }
                }
                coder.decode(bytes, PreferredColorConfig.RGBA_8888).also {
                    Log.d(TAG, "HeifCoder full decode succeeded (${it.width}x${it.height})")
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "HeifCoder decode failed: ${e.message}")
            null
        }
    }

    private fun decodeWithImageDecoder(
        bytes: ByteArray,
        maxSide: Int,
        isAvifHeif: Boolean,
        cacheDir: File?
    ): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        // 1. 优先使用 ByteBuffer 内存源（免写临时文件，避免 .tmp 扩展名干扰系统嗅探）
        val direct = runCatching {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            decodeImageDecoderSource(source, maxSide)
        }.getOrNull()
        if (direct != null) return direct

        // 2. 回退到带正确后缀的临时文件
        val suffix = if (isAvifHeif) ".avif" else ".img"
        var tempFile: File? = null
        return try {
            tempFile = if (cacheDir != null && cacheDir.exists()) {
                File.createTempFile("decode_", suffix, cacheDir)
            } else {
                File.createTempFile("decode_", suffix)
            }
            tempFile.writeBytes(bytes)
            val source = ImageDecoder.createSource(tempFile)
            decodeImageDecoderSource(source, maxSide)
        } catch (e: Exception) {
            Log.w(TAG, "ImageDecoder fallback failed: ${e.message}")
            null
        } finally {
            runCatching { tempFile?.delete() }
        }
    }

    private fun decodeImageDecoderSource(source: ImageDecoder.Source, maxSide: Int): Bitmap {
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            if (maxSide > 0) {
                val w = info.size.width
                val h = info.size.height
                val maxDim = maxOf(w, h)
                if (maxDim > maxSide) {
                    val ratio = maxSide.toFloat() / maxDim.toFloat()
                    decoder.setTargetSize(
                        (w * ratio).toInt().coerceAtLeast(1),
                        (h * ratio).toInt().coerceAtLeast(1)
                    )
                }
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun ensureSoftwareArgb8888(bitmap: Bitmap): Bitmap {
        val isHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        if (!isHardware && bitmap.config == Bitmap.Config.ARGB_8888) {
            return bitmap
        }
        return try {
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            if (copy != null && copy !== bitmap) {
                bitmap.recycle()
                copy
            } else {
                bitmap
            }
        } catch (_: Exception) {
            bitmap
        }
    }
}
