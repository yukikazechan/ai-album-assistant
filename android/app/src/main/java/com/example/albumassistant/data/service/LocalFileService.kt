package com.example.albumassistant.data.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import coil.imageLoader

/**
 * 文件信息
 */
data class FileInfo(
    val path: String,
    val name: String,
    val size: Long,
    val modified: Long,
    val isDirectory: Boolean,
    val md5: String? = null
)

data class FlatMediaEntry(
    val path: String,
    val name: String,
    val size: Long,
    val modifiedMs: Long,
    val width: Int,
    val height: Int,
    val isVideo: Boolean
)

/**
 * 本地文件服务 - 处理 Android 本地存储访问
 */
@Singleton
class LocalFileService @Inject constructor(
    @ApplicationContext private val context: Context
) {
    
    companion object {
        private const val TAG = "LocalFileService"
        
        private val IMAGE_EXTENSIONS = SupportedImageFormats.MEDIA_EXTENSIONS
        
        private val EXCLUDED_DIRS = setOf(
            "\$RECYCLE.BIN", "System Volume Information", 
            "node_modules", ".git", "__pycache__",
            ".thumbnails", "@eaDir", "#recycle"
        )
        
        // 这些目录只有 Root 权限才能访问（Android 11+ 系统限制）
        private val ROOT_ONLY_DIRS = setOf(
            "Android"
        )
    }
    
    /**
     * 获取外部存储根目录列表
     */
    fun getStorageRoots(): List<String> {
        val roots = mutableListOf<String>()
        
        // 主外部存储
        val primaryStorage = Environment.getExternalStorageDirectory()
        if (primaryStorage.exists()) {
            roots.add(primaryStorage.absolutePath)
        }
        
        // 其他存储（SD卡等）
        context.getExternalFilesDirs(null).forEach { file ->
            file?.let {
                // 获取存储根目录
                val path = it.absolutePath
                val storageRoot = path.substringBefore("/Android")
                if (storageRoot.isNotEmpty() && !roots.contains(storageRoot)) {
                    roots.add(storageRoot)
                }
            }
        }
        
        return roots
    }

    /**
     * 扁平化拉取全机（或指定目录子树下）所有本地图片与视频，供时间轴与瀑布流沉浸浏览使用（无文件夹层级）：
     * - 优先直接查询 Android MediaStore SQLite（数千张图 < 30ms），同步读取原生宽高与旋转方向预热瀑布流纵横比；
     * - 补充扫描常见相册目录中的 .jxl / .avif 等系统 MediaStore 可能遗漏的新格式，按修改/拍摄时间倒序返回。
     */
    suspend fun queryAllMediaFlattened(
        scopePrefix: String = "",
        maxItems: Int = 20_000,
        excludedPaths: Set<String> = emptySet(),
        extraScanDirs: Set<String> = emptySet()
    ): List<FlatMediaEntry> = withContext(Dispatchers.IO) {
        val normPrefix = scopePrefix.trim().trimEnd('/')
        val results = LinkedHashMap<String, FlatMediaEntry>(1024)

        fun isExcludedPath(path: String): Boolean {
            val lower = path.lowercase()
            if (excludedPaths.isNotEmpty() && lower in excludedPaths) return true
            return lower.contains("/android/data/") ||
                lower.contains("/android/obb/") ||
                lower.contains("/.thumbnails/") ||
                lower.contains("/.cache/") ||
                lower.contains("/.")
        }

        fun matchesScope(path: String): Boolean {
            if (normPrefix.isEmpty()) return true
            return path.startsWith("$normPrefix/", ignoreCase = true) ||
                path.equals(normPrefix, ignoreCase = true)
        }

        fun queryMediaUri(uri: Uri, isVideo: Boolean) {
            val projection = buildList {
                add(MediaStore.MediaColumns.DATA)
                add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.SIZE)
                add(MediaStore.MediaColumns.DATE_MODIFIED)
                add(MediaStore.MediaColumns.DATE_TAKEN)
                add(MediaStore.MediaColumns.WIDTH)
                add(MediaStore.MediaColumns.HEIGHT)
                if (!isVideo) add(MediaStore.Images.Media.ORIENTATION)
            }.toTypedArray()

            val selParts = mutableListOf<String>()
            val selArgs = mutableListOf<String>()
            if (normPrefix.isNotEmpty()) {
                selParts.add("${MediaStore.MediaColumns.DATA} LIKE ?")
                selArgs.add("$normPrefix/%")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                selParts.add("${MediaStore.MediaColumns.IS_PENDING} = 0")
            }
            val selection = selParts.takeIf { it.isNotEmpty() }?.joinToString(" AND ")
            val selectionArgs = selArgs.takeIf { it.isNotEmpty() }?.toTypedArray()
            runCatching {
                context.contentResolver.query(
                    uri,
                    projection,
                    selection,
                    selectionArgs,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val modCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val takenCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                    val wCol = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
                    val hCol = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
                    val oriCol = if (!isVideo) cursor.getColumnIndex(MediaStore.Images.Media.ORIENTATION) else -1

                    while (cursor.moveToNext() && results.size < maxItems) {
                        val path = if (dataCol >= 0) cursor.getString(dataCol) else null
                        if (path.isNullOrBlank() || isExcludedPath(path) || !matchesScope(path)) continue
                        if (!SupportedImageFormats.isSupportedMediaName(path)) continue
                        val file = File(path)
                        if (!file.isFile) continue

                        val name = (if (nameCol >= 0) cursor.getString(nameCol) else null)
                            ?.takeIf { it.isNotBlank() } ?: file.name
                        val size = (if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L).takeIf { it > 0L } ?: file.length()
                        val dateTaken = if (takenCol >= 0) cursor.getLong(takenCol) else 0L
                        val dateModSec = if (modCol >= 0) cursor.getLong(modCol) else 0L
                        val modifiedMs = when {
                            dateTaken > 1_000_000_000_000L -> dateTaken
                            dateModSec > 1_000_000_000_000L -> dateModSec
                            dateModSec > 0L -> dateModSec * 1000L
                            else -> file.lastModified()
                        }
                        var w = if (wCol >= 0) cursor.getInt(wCol) else 0
                        var h = if (hCol >= 0) cursor.getInt(hCol) else 0
                        val ori = if (oriCol >= 0) cursor.getInt(oriCol) else 0
                        if (ori == 90 || ori == 270) {
                            val tmp = w; w = h; h = tmp
                        }
                        if (w > 0 && h > 0) {
                            MediaDimensionProber.seedAspectRatio(path, w, h)
                        }
                        results[path] = FlatMediaEntry(
                            path = path,
                            name = name,
                            size = size,
                            modifiedMs = modifiedMs,
                            width = w,
                            height = h,
                            isVideo = isVideo || SupportedImageFormats.isVideoName(name)
                        )
                    }
                }
            }
        }

        queryMediaUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, isVideo = false)
        queryMediaUri(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, isVideo = true)

        // 补充扫描 MediaStore 未收录的 JXL/AVIF 或非四大默认目录（含 albumsRoot / 还原目录 / Room 已知目录）
        val scanDirs: List<File> = if (normPrefix.isNotEmpty()) {
            listOf(File(normPrefix))
        } else {
            val primary = Environment.getExternalStorageDirectory()
            val merged = LinkedHashMap<String, File>()
            listOf("DCIM", "Pictures", "Download", "Movies")
                .map { File(primary, it) }
                .filter { it.isDirectory }
                .forEach { merged[it.absolutePath.lowercase()] = it }
            extraScanDirs
                .map { File(it.trim()) }
                .filter { it.isDirectory }
                .forEach { merged[it.absolutePath.lowercase()] = it }
            merged.values.toList()
        }
        val extraDirSetLower = extraScanDirs.map { it.trim().trimEnd('/').lowercase() }.toSet()
        val extraOnly = normPrefix.isEmpty() && results.isNotEmpty()
        for (dir in scanDirs) {
            if (!dir.isDirectory || results.size >= maxItems) continue
            val isExplicitRestoredDir = dir.absolutePath.trimEnd('/').lowercase() in extraDirSetLower
            runCatching {
                dir.walkTopDown()
                    .maxDepth(if (normPrefix.isNotEmpty()) 6 else if (isExplicitRestoredDir) 3 else 4)
                    .onEnter { sub ->
                        val n = sub.name
                        !n.startsWith(".") && n !in EXCLUDED_DIRS && n !in ROOT_ONLY_DIRS
                    }
                    .forEach { f ->
                        if (results.size >= maxItems || !f.isFile) return@forEach
                        val p = f.absolutePath
                        if (results.containsKey(p) || isExcludedPath(p)) return@forEach
                        val ext = f.extension.lowercase()
                        val accept = if (extraOnly && !isExplicitRestoredDir) {
                            ext == "jxl" || ext == "avif" || ext == "heic" || ext == "heif"
                        } else {
                            SupportedImageFormats.isSupportedMediaName(f.name)
                        }
                        if (accept) {
                            results[p] = FlatMediaEntry(
                                path = p,
                                name = f.name,
                                size = f.length(),
                                modifiedMs = f.lastModified(),
                                width = 0,
                                height = 0,
                                isVideo = SupportedImageFormats.isVideoName(f.name)
                            )
                        }
                    }
            }
        }

        results.values.sortedByDescending { it.modifiedMs }
    }
    
    /**
     * 列出目录内容
     */
    suspend fun listDirectory(path: String): List<FileInfo> = withContext(Dispatchers.IO) {
        val directory = File(path)
        val hasRoot = com.example.albumassistant.data.utils.RootUtils.hasRootPermission()
        // 标准 API 检查 + Root 检查
        val dirAccessible = (directory.exists() && directory.isDirectory) || 
            (hasRoot && com.example.albumassistant.data.utils.RootUtils.isDirectory(path))
        if (!dirAccessible) {
            return@withContext emptyList()
        }
        
        try {
            var files = directory.listFiles()?.toList()
            
            // 如果常规读取为空，或者返回null（权限不足），尝试Root读取
            if (files == null || files.isEmpty()) {
                if (com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
                    Log.i(TAG, "Standard listFiles failed or empty for $path, trying Root...")
                    val rootFiles = com.example.albumassistant.data.utils.RootUtils.listFiles(path)
                    return@withContext rootFiles.map { name ->
                         val fullPath = File(path, name).absolutePath
                         val isDir = com.example.albumassistant.data.utils.RootUtils.isDirectory(fullPath)
                         FileInfo(
                             path = fullPath,
                             name = name,
                             size = 0, // Root ls -1 不容易获取大小，暂置0
                             modified = 0,
                             isDirectory = isDir
                         )
                    }
                }
            }

            // hasRoot 已在上方计算
            files?.mapNotNull { file ->
                when {
                    EXCLUDED_DIRS.contains(file.name) -> null
                    ROOT_ONLY_DIRS.contains(file.name) && !hasRoot -> null
                    else -> FileInfo(
                        path = file.absolutePath,
                        name = file.name,
                        size = if (file.isFile) file.length() else 0,
                        modified = file.lastModified(),
                        isDirectory = file.isDirectory
                    )
                }
            }?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                ?: emptyList()
        } catch (e: SecurityException) {
            Log.e(TAG, "权限不足: $path", e)
            emptyList()
        }
    }
    
    /**
     * 递归扫描目录中的图片
     */
    suspend fun scanImagesRecursive(
        path: String,
        maxDepth: Int = 10,
        onProgress: ((Int) -> Unit)? = null
    ): List<FileInfo> = withContext(Dispatchers.IO) {
        val results = mutableListOf<FileInfo>()
        var count = 0
        
        fun scanDir(dir: File, depth: Int) {
            if (depth < 0) return
            if (EXCLUDED_DIRS.contains(dir.name)) return
            // Root-only 目录：无 Root 权限时跳过
            if (ROOT_ONLY_DIRS.contains(dir.name) && !com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) return
            
            try {
            var listFiles = dir.listFiles()?.toList()
            
            // Root Fallback
            if ((listFiles == null || listFiles.isEmpty()) && com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
                val rootFiles = com.example.albumassistant.data.utils.RootUtils.listFiles(dir.absolutePath)
                if (rootFiles.isNotEmpty()) {
                    listFiles = rootFiles.map { name -> File(dir, name) }
                }
            }

            listFiles?.forEach { file ->
                // Check if it's a directory using standard API or Root if needed
                val isDirectory = if (file.exists()) file.isDirectory else com.example.albumassistant.data.utils.RootUtils.isDirectory(file.absolutePath)
                
                if (isDirectory) {
                    scanDir(file, depth - 1)
                } else {
                    val ext = file.extension.lowercase()
                    if (ext in IMAGE_EXTENSIONS) {
                        results.add(FileInfo(
                            path = file.absolutePath,
                            name = file.name,
                            size = if (file.exists()) file.length() else 0,
                            modified = if (file.exists()) file.lastModified() else 0,
                            isDirectory = false
                        ))
                        count++
                        if (count % 100 == 0) {
                            onProgress?.invoke(count)
                        }
                    }
                }
            }
            } catch (e: SecurityException) {
                Log.w(TAG, "扫描跳过 (无权限): ${dir.absolutePath}")
            }
        }
        
        val rootPath = File(path)
        val pathExists = rootPath.exists() || 
            (com.example.albumassistant.data.utils.RootUtils.hasRootPermission() && 
             com.example.albumassistant.data.utils.RootUtils.fileExists(path))
        if (pathExists) {
            val isFile = if (rootPath.exists()) rootPath.isFile 
                else !com.example.albumassistant.data.utils.RootUtils.isDirectory(path)
            if (isFile) {
                val ext = NativeImageDecodeGuard.effectiveMediaExtension(path)
                val isSupportedVault = path.endsWith(".vault", ignoreCase = true) &&
                    (ext in IMAGE_EXTENSIONS || ext in SupportedImageFormats.VIDEO_EXTENSIONS)
                if (ext in IMAGE_EXTENSIONS || isSupportedVault) {
                    val displayName = if (rootPath.name.endsWith(".vault", ignoreCase = true)) {
                        rootPath.name.removeSuffix(".vault")
                    } else {
                        rootPath.name
                    }
                    results.add(FileInfo(
                        path = rootPath.absolutePath,
                        name = displayName,
                        size = if (rootPath.exists()) rootPath.length()
                            else com.example.albumassistant.data.utils.RootUtils.getFileSize(path),
                        modified = if (rootPath.exists()) rootPath.lastModified()
                            else com.example.albumassistant.data.utils.RootUtils.getFileModified(path),
                        isDirectory = false
                    ))
                }
            } else {
                // 目录扫描
                scanDir(rootPath, maxDepth)
            }
        }
        
        Log.d(TAG, "扫描完成: ${results.size} 张图片")
        results
    }
    
    /**
     * 读取文件字节
     */
    suspend fun readFileBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (file.exists() && file.canRead()) {
                file.readBytes()
            } else {
                // 标准 API 无法读取（如 Android/data），尝试 Root
                Log.i(TAG, "标准 API 无法读取，尝试 Root: $path")
                com.example.albumassistant.data.utils.RootUtils.readFileBytes(path)
            }
        } catch (e: Exception) {
            Log.e(TAG, "读取文件失败: $path, 尝试 Root fallback", e)
            com.example.albumassistant.data.utils.RootUtils.readFileBytes(path)
        }
    }
    
    /**
     * 计算文件 MD5
     */
    suspend fun calculateMd5(path: String): String? = withContext(Dispatchers.IO) {
        try {
            val digest = MessageDigest.getInstance("MD5")
            val file = File(path)
            if (file.exists() && file.canRead()) {
                FileInputStream(path).use { fis ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    while (fis.read(buffer).also { bytesRead = it } != -1) {
                        digest.update(buffer, 0, bytesRead)
                    }
                }
            } else {
                // Root fallback: 读取字节后计算
                val bytes = com.example.albumassistant.data.utils.RootUtils.readFileBytes(path)
                    ?: return@withContext null
                digest.update(bytes)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            Log.e(TAG, "计算 MD5 失败: $path", e)
            null
        }
    }
    
    /**
     * 生成缩略图
     */
    suspend fun generateThumbnail(
        path: String, 
        maxSize: Int = 768
    ): ByteArray? = withContext(Dispatchers.IO) {
        try {
            // 尝试解码 — 先用标准 API，失败则用 Root 读取字节
            var bitmap: Bitmap? = null
            
            val file = File(path)
            if (file.exists() && file.canRead()) {
                // 优先走统一跨格式解码（含 AVIF/HEIC 内置 libavif 支持）
                bitmap = ImageDecodeCompat.decodeBitmapFromFile(file, maxSide = maxSize)
                
                // MediaMetadataRetriever 回退 (某些设备对 HEIF/AVIF 的支持主要在 Media 库)
                if (bitmap == null) {
                    try {
                         val retriever = android.media.MediaMetadataRetriever()
                         retriever.setDataSource(path)
                         // 获取第一帧 (对静态图片也有效)
                         val frame = retriever.getFrameAtTime(0)
                         retriever.release()
                         if (frame != null) {
                             bitmap = frame
                             Log.i(TAG, "MediaMetadataRetriever 成功解码: $path")
                         }
                    } catch (e: Exception) {
                        Log.w(TAG, "MediaMetadataRetriever 也无法解码: $path: ${e.message}")
                    }
                }
                
                // Coil Fallback (Uses bundled AVIF decoder if available)
                if (bitmap == null) {
                    try {
                        val request = coil.request.ImageRequest.Builder(context)
                            .data(file)
                            .size(maxSize, maxSize) // Request specific size to avoid loading full image
                            .allowHardware(false) // Software bitmap for processing
                            .build()
                        val result = context.imageLoader.execute(request)
                        if (result is coil.request.SuccessResult) {
                             val drawable = result.drawable
                             if (drawable is android.graphics.drawable.BitmapDrawable) {
                                  bitmap = drawable.bitmap
                             } else {
                                  // Convert other drawables (e.g. HeifDrawable?) to Bitmap
                                  val b = Bitmap.createBitmap(
                                      drawable.intrinsicWidth, 
                                      drawable.intrinsicHeight, 
                                      Bitmap.Config.ARGB_8888
                                  )
                                  val canvas = android.graphics.Canvas(b)
                                  drawable.setBounds(0, 0, canvas.width, canvas.height)
                                  drawable.draw(canvas)
                                  bitmap = b
                             }
                             Log.i(TAG, "Coil 成功解码: $path")
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Coil 也无法解码: $path: ${e.message}")
                    }
                }
            }
            
            // Root fallback：通过 Root 读取字节后解码
            if (bitmap == null) {
                Log.i(TAG, "标准解码失败，尝试 Root 读取: $path")
                val bytes = com.example.albumassistant.data.utils.RootUtils.readFileBytes(path)
                if (bytes != null && bytes.isNotEmpty()) {
                    bitmap = ImageDecodeCompat.decodeBitmap(bytes, maxSide = maxSize, cacheDir = context.cacheDir)
                }
            }
            
            if (bitmap == null) {
                Log.e(TAG, "无法解码图片: $path")
                return@withContext null
            }
            
            // 缩放到目标大小
            val currentMax = maxOf(bitmap.width, bitmap.height)
            if (currentMax > maxSize) {
                val ratio = maxSize.toFloat() / currentMax
                var newWidth = (bitmap.width * ratio).toInt().coerceAtLeast(1)
                var newHeight = (bitmap.height * ratio).toInt().coerceAtLeast(1)
                
                // 确保短边不小于 28px（VL 模型最低要求）
                val minDim = 28
                val currentMin = minOf(newWidth, newHeight)
                if (currentMin < minDim) {
                    val upscaleRatio = minDim.toFloat() / currentMin
                    newWidth = (newWidth * upscaleRatio).toInt()
                    newHeight = (newHeight * upscaleRatio).toInt()
                    Log.i(TAG, "长图缩略图短边过小，放大至 ${newWidth}x${newHeight}: $path")
                }
                
                val scaled = Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
                if (scaled != bitmap) {
                    bitmap.recycle()
                    bitmap = scaled
                }
            }
            
            // 压缩为 WebP
            val outputStream = ByteArrayOutputStream()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, outputStream)
            } else {
                @Suppress("DEPRECATION")
                bitmap.compress(Bitmap.CompressFormat.WEBP, 80, outputStream)
            }
            bitmap.recycle()
            
            outputStream.toByteArray()
        } catch (e: Exception) {
            Log.e(TAG, "生成缩略图失败: $path", e)
            null
        }
    }
    
    /**
     * 检查文件是否存在
     */
    fun fileExists(path: String): Boolean {
        val file = File(path)
        if (file.exists()) return true
        // Root fallback
        if (com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
            return com.example.albumassistant.data.utils.RootUtils.fileExists(path)
        }
        return false
    }
    
    /**
     * 获取文件大小
     */
    fun getFileSize(path: String): Long {
        val file = File(path)
        if (file.exists()) return file.length()
        if (com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
            return com.example.albumassistant.data.utils.RootUtils.getFileSize(path)
        }
        return 0L
    }
    
    /**
     * 复制文件或文件夹（递归）
     */
    suspend fun copyFile(sourcePath: String, destPath: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val sourceFile = File(sourcePath)
            val destFile = File(destPath)
            
            if (sourceFile.exists() && sourceFile.canRead()) {
                if (sourceFile.isDirectory) {
                    sourceFile.copyRecursively(destFile, overwrite = true)
                } else {
                    destFile.parentFile?.mkdirs()
                    sourceFile.copyTo(destFile, overwrite = true)
                }
                true
            } else if (com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
                // Root fallback
                Log.i(TAG, "标准复制失败，使用 Root: $sourcePath -> $destPath")
                destFile.parentFile?.absolutePath?.let { 
                    com.example.albumassistant.data.utils.RootUtils.mkdirs(it) 
                }
                com.example.albumassistant.data.utils.RootUtils.copyFile(sourcePath, destPath)
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "复制失败: $sourcePath -> $destPath, 尝试 Root", e)
            if (com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
                com.example.albumassistant.data.utils.RootUtils.copyFile(sourcePath, destPath)
            } else false
        }
    }
    
    /**
     * 移动文件或文件夹（递归）
     */
    suspend fun moveFile(sourcePath: String, destPath: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val sourceFile = File(sourcePath)
            val destFile = File(destPath)
            
            // 创建目标父目录
            destFile.parentFile?.mkdirs()
            
            // 1. 尝试重命名（同分区会很快）
            if (sourceFile.exists() && sourceFile.renameTo(destFile)) {
                return@withContext true
            }
            
            // 2. 优先尝试 Root mv（直接移动，比 copy+delete 更安全）
            if (com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
                Log.i(TAG, "renameTo 失败，尝试 Root mv: $sourcePath -> $destPath")
                destFile.parentFile?.absolutePath?.let {
                    com.example.albumassistant.data.utils.RootUtils.mkdirs(it)
                }
                if (com.example.albumassistant.data.utils.RootUtils.moveFile(sourcePath, destPath)) {
                    return@withContext true
                }
            }
            
            // 3. 最后才用标准 API 复制后删除
            if (sourceFile.exists() && sourceFile.canRead()) {
                if (sourceFile.isDirectory) {
                    if (sourceFile.copyRecursively(destFile, overwrite = true)) {
                        if (!deleteFile(sourcePath)) {
                            Log.w(TAG, "移动: 复制成功但删除源文件失败: $sourcePath")
                        }
                        return@withContext true
                    }
                } else {
                    if (copyFile(sourcePath, destPath)) {
                        if (!deleteFile(sourcePath)) {
                            Log.w(TAG, "移动: 复制成功但删除源文件失败: $sourcePath")
                            // 如果删除失败，视为移动失败 (防止变成复制)
                            // 尝试清理已复制的文件?
                            // deleteFile(destPath) // Optional: clean up copy
                            return@withContext false
                        }
                        return@withContext true
                    }
                }
            }
            
            false
        } catch (e: Exception) {
            Log.e(TAG, "移动失败: $sourcePath -> $destPath", e)
            if (com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
                com.example.albumassistant.data.utils.RootUtils.moveFile(sourcePath, destPath)
            } else false
        }
    }
    
    /**
     * 删除文件或文件夹（递归）
     */
    suspend fun deleteFile(path: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (file.exists()) {
                val deleted = if (file.isDirectory) {
                    file.deleteRecursively()
                } else {
                    file.delete()
                }
                
                if (deleted) return@withContext true
                
                // If standard delete failed, try Root
                Log.w(TAG, "Standard delete failed for $path, trying Root...")
            }
            
            if (com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
                com.example.albumassistant.data.utils.RootUtils.deleteFile(path)
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "删除失败: $path, 尝试 Root", e)
            if (com.example.albumassistant.data.utils.RootUtils.hasRootPermission()) {
                com.example.albumassistant.data.utils.RootUtils.deleteFile(path)
            } else false
        }
    }
    /**
     * 扫描文件 (通知系统媒体库更新)
     */
    fun scanFile(path: String) {
        try {
            val file = File(path)
            if (file.exists()) {
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(path),
                    null
                ) { _, uri ->
                    Log.d(TAG, "Scanned $path: -> $uri")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to scan file: $path", e)
        }
    }
}
