package com.example.albumassistant.data.service

import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileInputStream
import java.util.Collections
import kotlin.math.min

/**
 * 媒体动态/视频类型标识（用于图库网格/列表、搜索网格/画报及大图查看器统一展示额外徽章）。
 */
enum class MediaKindBadge {
    STATIC,
    VIDEO,
    ANIMATED_GIF,
    ANIMATED_JXL,
    ANIMATED_WEBP,
    ANIMATED_AVIF,
    ANIMATED_APNG;

    val isVideo: Boolean get() = this == VIDEO
    val isAnimated: Boolean
        get() = this == ANIMATED_GIF ||
            this == ANIMATED_JXL ||
            this == ANIMATED_WEBP ||
            this == ANIMATED_AVIF ||
            this == ANIMATED_APNG

    fun badgeLabel(isEnglish: Boolean): String = when (this) {
        STATIC -> ""
        VIDEO -> if (isEnglish) "Video" else "视频"
        ANIMATED_GIF -> "GIF"
        ANIMATED_JXL -> if (isEnglish) "Anim JXL" else "动图·JXL"
        ANIMATED_WEBP -> if (isEnglish) "Anim WebP" else "动图·WebP"
        ANIMATED_AVIF -> if (isEnglish) "Anim AVIF" else "动图·AVIF"
        ANIMATED_APNG -> if (isEnglish) "Anim PNG" else "动图·PNG"
    }

    fun compactListTag(isEnglish: Boolean): String = when (this) {
        STATIC -> ""
        VIDEO -> if (isEnglish) "Video" else "视频"
        ANIMATED_GIF -> "GIF"
        ANIMATED_JXL -> if (isEnglish) "Anim" else "动图"
        ANIMATED_WEBP -> if (isEnglish) "Anim" else "动图"
        ANIMATED_AVIF -> if (isEnglish) "Anim" else "动图"
        ANIMATED_APNG -> if (isEnglish) "Anim" else "动图"
    }
}

/**
 * 全应用统一的图片/视频格式白名单、MIME 映射与极速动图/视频类型探测器：
 * - 零解码读头（< 0.05ms）+ 2048 条内存 LRU 缓存，覆盖 GIF / 动态 JXL / 动态 WebP / 动态 AVIF / APNG 与视频。
 */
object SupportedImageFormats {

    val EXTENSIONS: Set<String> = setOf(
        "jpg", "jpeg", "png", "webp", "bmp", "gif",
        "avif", "heic", "heif", "jxl", "tiff", "tif"
    )

    val VIDEO_EXTENSIONS: Set<String> = setOf(
        "mp4", "mkv", "mov", "webm", "m4v", "avi", "3gp", "ts"
    )

    val MEDIA_EXTENSIONS: Set<String> = EXTENSIONS + VIDEO_EXTENSIONS

    private val MAYBE_ANIMATED_EXTS = setOf("gif", "webp", "jxl", "avif", "png", "apng")

    private const val MAX_KIND_CACHE_ENTRIES = 2048
    private val mediaKindCache: MutableMap<String, MediaKindBadge> = Collections.synchronizedMap(
        object : LinkedHashMap<String, MediaKindBadge>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaKindBadge>?): Boolean {
                return size > MAX_KIND_CACHE_ENTRIES
            }
        }
    )

    fun extensionOf(fileNameOrPath: String): String {
        val clean = fileNameOrPath.substringBefore('?').substringBefore('#')
        val name = clean.substringAfterLast('/')
        return name.substringAfterLast('.', "").lowercase()
    }

    fun isSupportedImageName(fileNameOrPath: String): Boolean {
        val ext = extensionOf(fileNameOrPath)
        return ext.isNotEmpty() && ext in EXTENSIONS
    }

    fun isVideoName(fileNameOrPath: String): Boolean {
        val clean = if (fileNameOrPath.endsWith(".vault", ignoreCase = true)) {
            fileNameOrPath.dropLast(6)
        } else fileNameOrPath
        val ext = extensionOf(clean)
        return ext.isNotEmpty() && ext in VIDEO_EXTENSIONS
    }

    fun isSupportedMediaName(fileNameOrPath: String): Boolean {
        val ext = extensionOf(fileNameOrPath)
        return ext.isNotEmpty() && ext in MEDIA_EXTENSIONS
    }

    /**
     * 无 I/O 即时同步预判（供 Compose 首帧 0ms 使用，避免已命中缓存或视频/GIF 出现徽章闪烁）。
     */
    fun peekMediaKindSync(
        path: String,
        name: String = path,
        isVideoHint: Boolean = false,
        sizeHint: Long = 0L,
        modifiedHint: String = ""
    ): MediaKindBadge? {
        if (isVideoHint || isVideoName(name) || isVideoName(path)) return MediaKindBadge.VIDEO
        val ext = extensionOf(name).ifBlank { extensionOf(path) }
        if (ext == "gif") return MediaKindBadge.ANIMATED_GIF
        if (ext !in MAYBE_ANIMATED_EXTS) return MediaKindBadge.STATIC
        if (path.startsWith("alist://") || path.startsWith("http")) return MediaKindBadge.STATIC
        val cacheKey = buildKindCacheKey(path, sizeHint, modifiedHint)
        return mediaKindCache.get(cacheKey)
    }

    /**
     * 极速文件头探测（< 0.05ms，仅读前 64~512 字节或跳扫 ISOBMFF Box 头，绝不解码像素）。
     */
    fun detectMediaKindFast(
        path: String,
        name: String = path,
        isVideoHint: Boolean = false,
        sizeHint: Long = 0L,
        modifiedHint: String = ""
    ): MediaKindBadge {
        peekMediaKindSync(path, name, isVideoHint, sizeHint, modifiedHint)?.let { return it }

        val ext = extensionOf(name).ifBlank { extensionOf(path) }
        val file = File(path)
        if (!file.isFile || !file.canRead()) return MediaKindBadge.STATIC
        val effectiveSize = if (sizeHint > 0L) sizeHint else file.length()
        val effectiveMod = modifiedHint.ifBlank { file.lastModified().toString() }
        val cacheKey = buildKindCacheKey(path, effectiveSize, effectiveMod)
        mediaKindCache.get(cacheKey)?.let { return it }

        val detected = when (ext) {
            "gif" -> MediaKindBadge.ANIMATED_GIF
            "webp" -> {
                val head = readHeadBytes(file, 96)
                if (AnimatedImageTranscoder.isAnimatedWebp(head)) MediaKindBadge.ANIMATED_WEBP else MediaKindBadge.STATIC
            }
            "avif" -> {
                if (AnimatedAvifIsobmff.isAnimatedAvifFile(file)) MediaKindBadge.ANIMATED_AVIF else MediaKindBadge.STATIC
            }
            "jxl" -> {
                val head = readHeadBytes(file, 512)
                if (AnimatedImageTranscoder.isAnimatedJxlHeader(head) == true) MediaKindBadge.ANIMATED_JXL else MediaKindBadge.STATIC
            }
            "png", "apng" -> {
                val head = readHeadBytes(file, 256)
                if (AnimatedImageTranscoder.isApng(head)) MediaKindBadge.ANIMATED_APNG else MediaKindBadge.STATIC
            }
            else -> MediaKindBadge.STATIC
        }
        mediaKindCache.put(cacheKey, detected)
        if (sizeHint > 0L || modifiedHint.isNotBlank()) {
            mediaKindCache.put(buildKindCacheKey(path, sizeHint, modifiedHint), detected)
        }
        return detected
    }

    private fun buildKindCacheKey(path: String, size: Long, modified: String): String =
        "$path|$size|$modified"

    private fun readHeadBytes(file: File, maxBytes: Int): ByteArray {
        return runCatching {
            val len = min(file.length(), maxBytes.toLong()).toInt()
            if (len <= 0) return@runCatching ByteArray(0)
            val buf = ByteArray(len)
            FileInputStream(file).use { fis ->
                var off = 0
                while (off < len) {
                    val r = fis.read(buf, off, len - off)
                    if (r <= 0) break
                    off += r
                }
                if (off == len) buf else buf.copyOf(off)
            }
        }.getOrElse { ByteArray(0) }
    }

    fun mimeTypeForExtension(ext: String): String {
        val normalized = ext.trim().trimStart('.').lowercase()
        return when (normalized) {
            "jxl" -> "image/jxl"
            "avif" -> "image/avif"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "webp" -> "image/webp"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "tif", "tiff" -> "image/tiff"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "3gp" -> "video/3gpp"
            "ts" -> "video/mp2t"
            else -> runCatching {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(normalized)
            }.getOrNull() ?: if (normalized in VIDEO_EXTENSIONS) "video/*" else "image/*"
        }
    }

    fun mimeTypeForPath(fileNameOrPath: String): String {
        return mimeTypeForExtension(extensionOf(fileNameOrPath))
    }
}
