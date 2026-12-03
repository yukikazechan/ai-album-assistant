package com.example.albumassistant.data.repository

import com.example.albumassistant.data.local.AppDatabase
import android.util.Log
import com.example.albumassistant.data.local.dao.CategoryCount
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.local.entity.TaskEntity
import com.example.albumassistant.data.local.entity.TaskStatus
import com.example.albumassistant.data.service.*
import com.example.albumassistant.domain.model.*
import com.example.albumassistant.ui.screens.settings.AppConfig
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 全局媒体变更事件：驱动相册列表、搜索结果与画报在删除/移动/重识/转码后 0 延迟自动刷新
 */
sealed class MediaMutationEvent {
    data class Deleted(val path: String) : MediaMutationEvent()
    data class Moved(val oldPath: String, val newPath: String) : MediaMutationEvent()
    data class Updated(val path: String) : MediaMutationEvent()
    data object BatchChanged : MediaMutationEvent()
}

/**
 * 文件浏览仓库 (本地实现)
 */
@Singleton
class FileRepository @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val localFileService: LocalFileService,
    private val alistService: AlistService,
    private val configRepository: ConfigRepository,
    private val database: AppDatabase,
    private val privacyVaultService: PrivacyVaultService
) {
    private val resultDao = database.imageResultDao()
    private val gson = Gson()
    private val repoScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private var mediaStoreDebounceJob: kotlinx.coroutines.Job? = null
    private var globalMediaObserver: android.database.ContentObserver? = null

    private val _mediaEvents = MutableSharedFlow<MediaMutationEvent>(extraBufferCapacity = 64)
    val mediaEvents: SharedFlow<MediaMutationEvent> = _mediaEvents.asSharedFlow()

    init {
        // 1. 监听隐私空间所有变动（入舱 / 移出 / 临时显示 / 手动或倒计时收回 / 切换隔离模式），立即清缓存并广播刷新
        repoScope.launch {
            privacyVaultService.mutatedPathsFlow.collect { paths ->
                evictImageCachesForPaths(paths)
                notifyBatchChanged()
            }
        }
        // 2. 注册全局防抖 MediaStore 监听器：相机拍照/截图/外部存图落盘后自动刷新相册，无需手动切换标签
        registerGlobalMediaStoreObserver()
    }

    private fun registerGlobalMediaStoreObserver() {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (globalMediaObserver != null) return@post
            val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
                    super.onChange(selfChange, uri)
                    mediaStoreDebounceJob?.cancel()
                    mediaStoreDebounceJob = repoScope.launch {
                        kotlinx.coroutines.delay(380L)
                        cachedFlatScope = null
                        cachedFlatEntries = emptyList()
                        _mediaEvents.tryEmit(MediaMutationEvent.BatchChanged)
                    }
                }
            }
            runCatching {
                context.contentResolver.registerContentObserver(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    true,
                    observer
                )
                context.contentResolver.registerContentObserver(
                    android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    true,
                    observer
                )
                globalMediaObserver = observer
            }
        }
    }

    private fun evictImageCachesForPaths(paths: Set<String>) {
        if (paths.isEmpty()) return
        runCatching {
            val memCache = coil.Coil.imageLoader(context).memoryCache ?: return@runCatching
            for (p in paths) {
                assetCache.remove(p)
                listOf(
                    "grid_thumb:$p",
                    "list_thumb:$p",
                    "poster_full:$p",
                    "poster_thumb:$p",
                    "search_thumb:$p",
                    "viewer_hd:$p",
                    "viewer_thumb:$p",
                    "tl_hero:$p",
                    "tl_tile:$p",
                    "tl_mini:$p",
                    "tl_360:$p",
                    "tl_440:$p",
                    "tl_560:$p",
                    "tl_720:$p",
                    "tl_960:$p"
                ).forEach { key ->
                    memCache.remove(coil.memory.MemoryCache.Key(key))
                }
            }
        }
    }

    fun notifyMediaUpdated(path: String) {
        assetCache.remove(path)
        cachedFlatScope = null
        cachedFlatEntries = emptyList()
        _mediaEvents.tryEmit(MediaMutationEvent.Updated(path))
    }

    fun notifyBatchChanged() {
        assetCache.clear()
        cachedFlatScope = null
        cachedFlatEntries = emptyList()
        _mediaEvents.tryEmit(MediaMutationEvent.BatchChanged)
    }
    
    // 内存缓存，用于在列表页加载后快速提供详情给查看器
    private val assetCache = java.util.concurrent.ConcurrentHashMap<String, ImageAsset>()

    fun getCachedAsset(path: String): ImageAsset? = assetCache[path]

    fun cacheAssets(assets: List<ImageAsset>) {
        assets.forEach { assetCache[it.path] = it }
    }

    data class AlistResolvedMedia(
        val rawUrl: String?,
        val signedDownloadUrl: String?,
        val thumbUrl: String?,
        val rawHeaders: Map<String, String> = emptyMap(),
        val fetchedAtMs: Long = System.currentTimeMillis()
    )

    // AList 原图直链与签名缓存（10 分钟有效期，避免翻页反复请求 /api/fs/get）
    private val alistMediaCache = java.util.concurrent.ConcurrentHashMap<String, AlistResolvedMedia>()

    suspend fun resolveAlistMedia(path: String, forceRefresh: Boolean = false): AlistResolvedMedia? {
        if (!path.startsWith("alist://")) return null
        val cached = alistMediaCache[path]
        val now = System.currentTimeMillis()
        if (!forceRefresh && cached != null && (now - cached.fetchedAtMs) < 10 * 60 * 1000L &&
            (!cached.rawUrl.isNullOrBlank() || !cached.signedDownloadUrl.isNullOrBlank())
        ) {
            return cached
        }
        val config = configRepository.loadConfig()
        if (config.alistUrl.isBlank()) return cached
        val cleanPath = "/" + path.removePrefix("alist://").trimStart('/')
        var res = alistService.getFileInfo(config.alistUrl, config.alistToken, cleanPath)
        if (res.isFailure && AlistService.isAuthError(res.exceptionOrNull()?.message)) {
            val refreshed = configRepository.refreshAlistTokenIfPossible(alistService)
            if (!refreshed.isNullOrBlank()) {
                res = alistService.getFileInfo(config.alistUrl, refreshed, cleanPath)
            }
        }
        val info = res.getOrNull() ?: return cached
        val signed = AlistService.buildDownloadUrl(config.alistUrl, path, info.sign)
        val resolved = AlistResolvedMedia(
            rawUrl = info.rawUrl?.takeIf { it.isNotBlank() },
            signedDownloadUrl = signed,
            thumbUrl = info.thumbUrl?.takeIf { it.isNotBlank() },
            rawHeaders = info.rawHeaders,
            fetchedAtMs = now
        )
        alistMediaCache[path] = resolved
        assetCache[path]?.let { existing ->
            assetCache[path] = existing.copy(
                rawUrl = resolved.rawUrl ?: existing.rawUrl,
                thumbUrl = resolved.thumbUrl ?: existing.thumbUrl,
                alistSign = info.sign ?: existing.alistSign
            )
        }
        return resolved
    }
    
    /**
     * 列出文件夹内容
     */
    suspend fun listFolder(path: String, page: Int = 1, pageSize: Int = 60, targetImageName: String? = null): FolderContents {
        val config = configRepository.loadConfig()
        
        // Root path: List local roots + AList virtual folder
        if (path.isEmpty()) {
            val localContents = listLocalFolder("", page, pageSize, targetImageName)
            
            // Inject AList virtual folder if configured
            val folders = if (config.alistUrl.isNotEmpty()) {
                val alistNode = FolderNode(
                    name = "AList",
                    path = "alist://", // Virtual Root
                    imageCount = null
                )
                listOf(alistNode) + localContents.folders
            } else {
                localContents.folders
            }
            
            return localContents.copy(folders = folders)
        }
        
        // Handle AList paths
        if (path.startsWith("alist://")) {
            val relativePath = path.removePrefix("alist://").takeIf { it.isNotEmpty() } ?: "/"
            return enrichWithLabels(listAlistFolder("/" + relativePath.trimStart('/'), config, page, pageSize, targetImageName), config)
        }
        
        // Handle Local paths
        val contents = listLocalFolder(path, page, pageSize, targetImageName)
        
        // 从数据库加载标签信息
        return enrichWithLabels(contents, config)
    }
    
    // 扁平时间轴/瀑布流轻量缓存，避免翻页重复查库
    private var cachedFlatScope: String? = null
    private var cachedFlatEntries: List<com.example.albumassistant.data.service.FlatMediaEntry> = emptyList()

    /**
     * 扁平化全库/子树媒体流（专供时间轴与瀑布流沉浸浏览，无文件夹层级，极速按页加载并批量附带已有 AI 标签）。
     */
    suspend fun listFlattenedMedia(
        scopePath: String,
        page: Int = 1,
        pageSize: Int = 240,
        forceRefresh: Boolean = false
    ): FolderContents = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val normScope = scopePath.trim().trimEnd('/')
        val lockedPaths = privacyVaultService.activeLockedPaths()
        val allEntries = if (!forceRefresh && page > 1 && cachedFlatScope == normScope && cachedFlatEntries.isNotEmpty()) {
            cachedFlatEntries
        } else {
            val extraDirs = LinkedHashSet<String>()
            runCatching {
                val cfgRoot = configRepository.loadConfig().albumsRoot.trim()
                if (cfgRoot.isNotEmpty() && !cfgRoot.startsWith("alist://")) extraDirs.add(cfgRoot)
            }
            extraDirs.addAll(privacyVaultService.restoredDirectories())
            runCatching {
                resultDao.getAllPaths().asSequence()
                    .filter { !it.startsWith("alist://") }
                    .map { it.substringBeforeLast('/', "") }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .take(64)
                    .forEach { extraDirs.add(it) }
            }
            localFileService.queryAllMediaFlattened(
                scopePrefix = normScope,
                excludedPaths = lockedPaths,
                extraScanDirs = extraDirs
            ).also {
                cachedFlatScope = normScope
                cachedFlatEntries = it
            }
        }

        val totalCount = allEntries.size
        val slice = if (pageSize <= 0) {
            allEntries
        } else {
            val from = ((page - 1).coerceAtLeast(0) * pageSize).coerceAtMost(totalCount)
            val to = (from + pageSize).coerceAtMost(totalCount)
            allEntries.subList(from, to)
        }

        // 单次批量查库回填标签（不做逐文件 MD5 计算，确保千图时间轴 < 60ms 秒开）
        val labelMap = HashMap<String, ImageResultEntity>(slice.size)
        slice.map { it.path }.chunked(400).forEach { batch ->
            resultDao.getByPaths(batch).forEach { entity ->
                labelMap[entity.imagePath] = entity
            }
        }

        val assets = slice.map { entry ->
            val entity = labelMap[entry.path]
            val label = entity?.toLabel()
            val asset = ImageAsset(
                id = entry.path,
                path = entry.path,
                name = entry.name,
                format = entry.name.substringAfterLast('.', "").uppercase(),
                size = entry.size,
                modified = entry.modifiedMs.toString(),
                status = if (label != null) ImageStatus.LABELED else ImageStatus.NEW,
                label = label,
                md5 = entity?.md5
            )
            assetCache[entry.path] = asset
            asset
        }

        FolderContents(
            folders = emptyList(),
            images = assets,
            totalCount = totalCount,
            page = page,
            pageSize = pageSize,
            timelineMonthIndex = if (page <= 1) buildTimelineMonthIndexFromEpochMs(allEntries.map { it.modifiedMs }) else emptyList()
        )
    }

    /**
     * 从数据库加载标签信息并附加到图片
     * 优先通过路径查找，如果找不到则尝试通过MD5查找（支持重复图片在不同位置显示标签）
     */
    private suspend fun enrichWithLabels(contents: FolderContents, config: AppConfig): FolderContents {
        if (contents.images.isEmpty()) return contents
        
        val paths = contents.images.map { it.path }
        val pathEntityMap = resultDao.getByPaths(paths).associateBy { it.imagePath }

        val md5EntityCache = mutableMapOf<String, ImageResultEntity?>()

        val enrichedImages = contents.images.map { image ->
            // 同 MD5 统一显示一套标签：优先使用 MD5 组内“最新记录”
            var label: ImageLabel? = null
            var canonicalEntity: ImageResultEntity? = null
            val pathEntity = pathEntityMap[image.path]
            var resolvedMd5: String? = pathEntity?.md5

            val canUseLocalMd5 = image.path.startsWith("/") || image.path.startsWith("content://")
            if (resolvedMd5.isNullOrBlank() && canUseLocalMd5) {
                resolvedMd5 = localFileService.calculateMd5(image.path)
            }

            if (!resolvedMd5.isNullOrBlank()) {
                canonicalEntity = md5EntityCache.getOrPut(resolvedMd5) {
                    // getResultsByMd5 已按 processedAt DESC，取 first 即“最后一条/最新一条”
                    resultDao.getResultsByMd5(resolvedMd5).firstOrNull()
                }
                label = canonicalEntity?.toLabel()
                if (label != null) {
                    Log.d("FileRepository", "Use unified MD5 label for ${image.path}")
                }
            }

            // 兜底：没有可用 MD5 标签时再回退到路径标签
            if (label == null) {
                label = pathEntity?.toLabel()
            }

            // 若该路径无记录但通过 MD5 复用了标签，则补一条路径记录
            // 这样在查看详情/点击 MD5 搜索时也能看到该路径。
            if (pathEntity == null && canonicalEntity != null && !resolvedMd5.isNullOrBlank()) {
                runCatching {
                    resultDao.insert(
                        canonicalEntity.copy(
                            id = java.util.UUID.randomUUID().toString(),
                            // 复制到新路径时不继承旧 taskId，避免外键不存在导致插入失败
                            taskId = null,
                            imagePath = image.path,
                            size = if (image.size > 0) image.size else localFileService.getFileSize(image.path),
                            md5 = resolvedMd5,
                            organized = false
                        )
                    )
                }
            }

            if (label != null) {
                val labeledAsset = image.copy(
                    label = label,
                    status = ImageStatus.LABELED,
                    md5 = resolvedMd5
                )
                assetCache[image.path] = labeledAsset
                labeledAsset
            } else {
                image.copy(md5 = resolvedMd5)
            }
        }
        
        return contents.copy(images = enrichedImages)
    }
    
    private fun ImageResultEntity.toLabel(): ImageLabel? {
        if (category == null) return null
        
        val tagsList: List<String> = if (tagsJson != null) {
            try {
                gson.fromJson(tagsJson, object : TypeToken<List<String>>() {}.type)
            } catch (e: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
        
        return ImageLabel(
            category = category,
            subcategory = subcategory,
            tags = tagsList,
            description = description,
            confidence = confidence,
            nsfw = nsfw
        )
    }
    
    private suspend fun listLocalFolder(path: String, page: Int, pageSize: Int, targetImageName: String? = null): FolderContents {
        val files = if (path.isEmpty()) {
            localFileService.getStorageRoots().map { rootPath ->
                val file = java.io.File(rootPath)
                com.example.albumassistant.data.service.FileInfo(
                    path = rootPath,
                    name = if (rootPath == android.os.Environment.getExternalStorageDirectory().absolutePath) "内部存储" else file.name,
                    size = file.totalSpace,
                    modified = file.lastModified(),
                    isDirectory = true
                )
            }
        } else {
            localFileService.listDirectory(path)
        }
        
        // 分离文件夹和图片（过滤空的内部恢复幽灵目录，但若用户确实存放有照片则绝不隐藏或删除）
        val folderList = files.filter { file ->
            if (!file.isDirectory) return@filter false
            if (PrivacyVaultService.isInternalRecoveryDirName(file.name)) {
                val hasVisibleMedia = java.io.File(file.path).listFiles()?.any { child ->
                    child.isFile && isImage(child.name)
                } == true
                return@filter hasVisibleMedia
            }
            true
        }.map { file ->
            FolderNode(
                name = file.name,
                path = file.path,
                imageCount = null
            )
        }
        
        val lockedPaths = privacyVaultService.activeLockedPaths()
        val allImages = files.filter { !it.isDirectory && isImage(it.name) && it.path.lowercase() !in lockedPaths }
        val totalImages = allImages.size
        
        // 如果指定了目标图片，计算它所在的页码，并加载之前的所有内容
        var targetPage = page
        if (targetImageName != null && pageSize > 0) {
            val index = allImages.indexOfFirst { it.name == targetImageName }
            if (index >= 0) {
                // 计算目标图片所在的页码
                val imgPage = (index / pageSize) + 1
                if (imgPage > page) {
                    targetPage = imgPage
                }
            }
        }
        
        // 分页切片 - 如果是为了跳转，加载直到 targetPage 的所有数据
        val pagedImages = if (pageSize > 0) {
            if (targetImageName != null) {
                // 跳转模式：加载前 n 页
                val count = targetPage * pageSize
                allImages.take(count)
            } else {
                // 普通模式：只加载当前页
                val fromIndex = (page - 1) * pageSize
                if (fromIndex >= totalImages) {
                    emptyList()
                } else {
                    allImages.drop(fromIndex).take(pageSize)
                }
            }
        } else {
            allImages
        }.map { file ->
            val asset = ImageAsset(
                id = file.path,
                path = file.path,
                name = file.name,
                size = file.size,
                format = file.name.substringAfterLast('.', "").uppercase(),
                modified = file.modified.toString(),
                thumbUrl = null, // 本地文件使用直接路径
                status = ImageStatus.NEW,
                label = null
            )
            assetCache[file.path] = asset
            asset
        }
        
        return FolderContents(
            folders = folderList,
            images = pagedImages,
            totalCount = totalImages,
            page = targetPage,
            pageSize = pageSize,
            timelineMonthIndex = if (targetPage <= 1) buildTimelineMonthIndexFromEpochMs(allImages.map { it.modified }) else emptyList()
        )

    }

    suspend fun listFavoriteImages(favoritePaths: Set<String>, page: Int, pageSize: Int): FolderContents {
        if (favoritePaths.isEmpty()) {
            return FolderContents(emptyList(), emptyList(), 0, 1, pageSize)
        }

        // 过滤掉已移动/已删除的失效本地路径，避免收藏夹残留打不开的幽灵图
        val validFavPaths = favoritePaths.filter { path ->
            path.startsWith("alist://") || java.io.File(path).exists()
        }
        if (validFavPaths.isEmpty()) {
            return FolderContents(emptyList(), emptyList(), 0, 1, pageSize)
        }
        
        // 从数据库获取结果
        val results = resultDao.getByPaths(validFavPaths)
        
        // 映射为 ImageAsset
        val images = results.map { it.toImageAsset() }
        
        // 补充缺失的路径 (Optional, maybe slow if many)
        val foundPaths = results.map { it.imagePath }.toSet()
        val missingPaths = validFavPaths.filterNot { it in foundPaths }
        val missingImages = missingPaths.mapNotNull { path ->
             getImageDetails(path)
        }
        
        val allImages = images + missingImages
        val totalImages = allImages.size
        
        // 分页
        val pagedImages = if (pageSize > 0) {
             val fromIndex = (page - 1) * pageSize
             if (fromIndex >= totalImages) emptyList()
             else allImages.drop(fromIndex).take(pageSize)
        } else {
             allImages
        }
        
        return FolderContents(
            folders = emptyList(),
            images = pagedImages,
            totalCount = totalImages,
            page = page,
            pageSize = pageSize,
            timelineMonthIndex = if (page <= 1) buildTimelineMonthIndex(allImages) else emptyList()
        )
    }
    
    private suspend fun listAlistFolder(path: String, config: AppConfig, page: Int, pageSize: Int, targetImageName: String? = null): FolderContents {
        var effectiveToken = config.alistToken
        var result = alistService.listDirectory(config.alistUrl, effectiveToken, path)
        if (result.isFailure && AlistService.isAuthError(result.exceptionOrNull()?.message)) {
            val refreshed = configRepository.refreshAlistTokenIfPossible(alistService)
            if (!refreshed.isNullOrBlank()) {
                effectiveToken = refreshed
                result = alistService.listDirectory(config.alistUrl, effectiveToken, path)
            }
        }
        
        if (result.isFailure) {
            throw result.exceptionOrNull() ?: Exception("Failed to list folder")
        }
        
        val files = result.getOrNull() ?: emptyList()
        
        val folderList = files.filter { it.isDirectory }.map { file ->
            FolderNode(
                name = file.name,
                path = file.path,
                imageCount = null
            )
        }
        
        val lockedPaths = privacyVaultService.activeLockedPaths()
        val allImages = files.filter { !it.isDirectory && isImage(it.name) && it.path.lowercase() !in lockedPaths }
        val totalImages = allImages.size
        
        // 如果指定了目标图片，计算它所在的页码
        var targetPage = page
        if (targetImageName != null && pageSize > 0) {
            val index = allImages.indexOfFirst { it.name == targetImageName }
            if (index >= 0) {
                val imgPage = (index / pageSize) + 1
                if (imgPage > page) {
                    targetPage = imgPage
                }
            }
        }
        
        val pagedImages = if (pageSize > 0) {
            if (targetImageName != null) {
                // 跳转模式：加载前 n 页
                val count = targetPage * pageSize
                allImages.take(count)
            } else {
                // 普通模式
                val fromIndex = (page - 1) * pageSize
                if (fromIndex >= totalImages) {
                    emptyList()
                } else {
                    allImages.drop(fromIndex).take(pageSize)
                }
            }
        } else {
            allImages
        }.map { file ->
            // Construct logical path with scheme
            val logicalPath = "alist://${file.path.trimStart('/')}"
            
            val asset = ImageAsset(
                id = logicalPath, // Use logical path as ID
                path = logicalPath,
                name = file.name,
                size = file.size,
                format = file.name.substringAfterLast('.', "").uppercase(),
                modified = file.modified,
                // Thumb URL: Use AList provided thumb, or construct one if possible.
                // AList often provides a 'thumb' field. If empty, we can try to construct a preview URL if we want to enforce it,
                // or rely on UI to fallback. 
                // However, user reports "preview became original". This suggests UI fallback uses original.
                // We should try to use the /d/ endpoint with some width param if AList supports it, or just relies on AList generating headers.
                // Actually, for AList, `file.thumbUrl` is usually the specific thumbnail link.
                // If it is null, we can't easily guess a *thumbnail* specific link without AList API features (e.g. /api/fs/other).
                // But we can ensure that we DON'T erroneously set it to original.
                // Let's blindly trust file.thumbUrl for now, but also check if we can improve it.
                // ISSUE: If `file.thumbUrl` is empty, UI uses `alistUrl + /d/ + path`. This IS the original file download link.
                // We want a thumbnail. AList doesn't always generate thumbs on the fly for all formats via simple link.
                // But for images it should. 
                // CRITICAL: We need to make sure we are not losing the `alist://` prefix in ID/Path so UI knows it's AList.
                
                // Let's try to populate thumbKey if we have it? No.
                // Update: Logic seems correct for `thumbUrl = file.thumbUrl`.
                // If file.thumbUrl is empty, it means AList didn't give one.
                // Maybe the "Basic" AList service implementation needs checking?
                // Let's verify AlistService.kt later. 
                // For now, I will ensure we pass the correct path.
                
                thumbUrl = file.thumbUrl.takeIf { !it.isNullOrEmpty() },
                rawUrl = file.rawUrl.takeIf { !it.isNullOrEmpty() },
                alistSign = file.sign.takeIf { !it.isNullOrEmpty() },
                status = ImageStatus.NEW,
                label = null
            )
            assetCache[logicalPath] = asset
            asset
        }
        
        // Fix folder paths too
        val fixedFolderList = folderList.map { 
            it.copy(path = "alist://${it.path.trimStart('/')}")
        }
        
        return FolderContents(
            folders = fixedFolderList,
            images = pagedImages,
            totalCount = totalImages,
            page = targetPage,
            pageSize = pageSize,
            timelineMonthIndex = if (targetPage <= 1) buildTimelineMonthIndexFromModified(allImages.map { it.modified }) else emptyList()
        )
    }
    
    /**
     * 获取存储根目录
     */
    fun getStorageRoots(): List<String> = localFileService.getStorageRoots()

    /**
     * 获取单个图片详情
     */
    suspend fun getImageDetails(path: String): ImageAsset? {
        val config = configRepository.loadConfig()
        return getImageDetails(path, config, bypassCache = false)
    }

    /**
     * 强制绕过内存缓存，从 Room 数据库读取最新标签与元数据（供画报/搜索在打标或编辑后实时热更新）
     */
    suspend fun getFreshImageDetails(path: String): ImageAsset? {
        assetCache.remove(path)
        val config = configRepository.loadConfig()
        return getImageDetails(path, config, bypassCache = true)
    }

    fun getImageDetailsFlow(path: String): Flow<ImageAsset?> {
        return resultDao.getResultByPathFlow(path).map { entity ->
            if (entity != null) {
                entity.toImageAsset()
            } else {
                // If not in DB, try to get basic file info
                getImageDetails(path)
            }
        }
    }

    private suspend fun getImageDetails(path: String, config: AppConfig, bypassCache: Boolean = false): ImageAsset? {
        Log.d("FileRepository", "getImageDetails check: path=$path bypass=$bypassCache")
        
        // 1. Unify path handling
        val isAlist = path.startsWith("alist://")
        
        // 2. Check memory cache first (unless caller requested fresh DB metadata)
        if (!bypassCache) {
            assetCache[path]?.let { return it }
        }
        
        // 3. For AList, overlay latest Room DB label onto AList metadata (never drop labels!)
        if (isAlist) {
            val dbEntity = resultDao.getResultByPath(path)
            val dbLabel = dbEntity?.toLabel()
            if (dbEntity != null && bypassCache) {
                val freshAsset = dbEntity.toImageAsset()
                assetCache[path] = freshAsset
                return freshAsset
            }
            val cleanPath = path.removePrefix("alist://") // Service expects path without scheme
            var result = alistService.getFileInfo(config.alistUrl, config.alistToken, cleanPath)
            if (result.isFailure && AlistService.isAuthError(result.exceptionOrNull()?.message)) {
                val refreshed = configRepository.refreshAlistTokenIfPossible(alistService)
                if (!refreshed.isNullOrBlank()) {
                    result = alistService.getFileInfo(config.alistUrl, refreshed, cleanPath)
                }
            }
            
            if (result.isSuccess) {
                val info = result.getOrNull()
                if (info != null) {
                    val asset = ImageAsset(
                        id = path,
                        path = path,
                        name = info.name,
                        size = info.size,
                        format = info.name.substringAfterLast('.', "").uppercase(),
                        modified = info.modified,
                        thumbUrl = info.thumbUrl ?: dbEntity?.thumbUrl,
                        rawUrl = info.rawUrl ?: dbEntity?.rawUrl,
                        alistSign = info.sign,
                        status = if (dbLabel != null) ImageStatus.LABELED else ImageStatus.NEW,
                        label = dbLabel,
                        md5 = dbEntity?.md5
                    )
                    assetCache[path] = asset
                    return asset
                }
            }
            if (dbEntity != null) {
                val freshAsset = dbEntity.toImageAsset()
                assetCache[path] = freshAsset
                return freshAsset
            }
            val name = path.substringAfterLast('/')
            val asset = ImageAsset(
                id = path,
                path = path,
                name = name,
                size = 0,
                format = name.substringAfterLast('.', "").uppercase(),
                modified = "",
                thumbUrl = null,
                status = ImageStatus.NEW,
                label = null
            )
            return asset
        }

        // 4. Local handling - Check database
        val entity = resultDao.getResultByPath(path)
        if (entity != null) {
            val asset = entity.toImageAsset()
            assetCache[path] = asset
            return asset
        }
        
        // 5. Fallback to file system
        val file = java.io.File(path)
        if (file.exists()) {
             val asset = ImageAsset(
                id = file.absolutePath,
                path = file.absolutePath,
                name = file.name,
                size = file.length(),
                format = file.extension.uppercase(),
                modified = file.lastModified().toString(),
                thumbUrl = null,
                status = ImageStatus.NEW,
                label = null
            )
            assetCache[path] = asset
            return asset
        }
        
        return null
    }
    
    private var viewerImageList: List<String> = emptyList()
    
    /**
     * 设置查看器图片列表上下文
     */
    fun setViewerImageList(list: List<String>) {
        viewerImageList = list
    }

    fun getViewerImageList(): List<String> {
        return viewerImageList
    }
    
    /**
     * 获取下一张图片路径
     */
    fun getNextImage(currentPath: String): String? {
        val index = viewerImageList.indexOf(currentPath)
        if (index != -1 && index < viewerImageList.size - 1) {
            return viewerImageList[index + 1]
        }
        return null
    }
    
    /**
     * 获取上一张图片路径
     */
    fun getPrevImage(currentPath: String): String? {
        val index = viewerImageList.indexOf(currentPath)
        if (index > 0) {
            return viewerImageList[index - 1]
        }
        return null
    }

    suspend fun deleteAllResults() {
        resultDao.deleteAllResults()
    }

    suspend fun deleteResultsByPathPrefix(pathPrefix: String) {
        resultDao.deleteByPathPrefix(pathPrefix)
    }

    suspend fun clearResultsByPathPrefix(pathPrefix: String) {
        val targets = resultDao.getByPathPrefix(pathPrefix).map { it.imagePath }
        clearResults(targets)
    }

    suspend fun deleteResults(ids: List<String>) {
        // App uses file path as ID in UI, so we delete by path
        resultDao.deleteByPaths(ids)
    }

    suspend fun clearResults(paths: List<String>) {
        if (paths.isEmpty()) return

        val existing = resultDao.getByPaths(paths)
        val md5Set = mutableSetOf<String>()

        existing.mapNotNullTo(md5Set) { it.md5 }

        // 对未落库但可计算 MD5 的路径，补算后一并清空整组
        val existingPaths = existing.map { it.imagePath }.toSet()
        val missing = paths.filterNot { it in existingPaths }
        missing.forEach { path ->
            val canCalcMd5 = path.startsWith("/") || path.startsWith("content://")
            if (canCalcMd5) {
                localFileService.calculateMd5(path)?.let { md5Set.add(it) }
            }
        }

        // 同 MD5 整组清空（符合“同图共享标签”语义）
        if (md5Set.isNotEmpty()) {
            resultDao.clearMetadataByMd5List(md5Set.toList())
        }

        // 对无 md5 的记录，按路径兜底清空
        val noMd5Paths = existing.filter { it.md5.isNullOrBlank() }.map { it.imagePath }
        if (noMd5Paths.isNotEmpty()) {
            resultDao.clearMetadataByPaths(noMd5Paths)
        }
    }
    
    private fun ImageResultEntity.toImageAsset(): ImageAsset {
        val tagsList: List<String> = parseTagsJsonFast(tagsJson)
        val localFile = if (!imagePath.startsWith("alist://")) java.io.File(imagePath) else null
        val realModified = resolveLocalFileModifiedString(imagePath, localFile)
        val realSize = if (size > 0L) size else (localFile?.takeIf { it.exists() }?.length() ?: 0L)

        return ImageAsset(
            // 统一使用图片路径作为稳定 ID，避免“收藏页选择后传入任务的是数据库主键”
            id = imagePath,
            // 保持逻辑路径（如 alist://...），避免被 rawUrl 覆盖导致鉴权/收藏/导航异常
            path = imagePath,
            name = imagePath.substringAfterLast('/'),
            size = realSize,
            format = imagePath.substringAfterLast('.', "").uppercase(),
            modified = realModified,
            // 缩略图仅在真实可用时提供，避免把原图 URL 伪装成缩略图
            thumbUrl = thumbUrl,
            rawUrl = rawUrl,
            status = if (category != null) ImageStatus.LABELED else ImageStatus.NEW,
            label = if (category != null) ImageLabel(
                category = category,
                subcategory = subcategory,
                tags = tagsList,
                description = description,
                confidence = confidence,
                nsfw = nsfw
            ) else null,
            md5 = md5
        )
    }
    
    private fun isImage(name: String): Boolean {
        return com.example.albumassistant.data.service.SupportedImageFormats.isSupportedMediaName(name)
    }

    private suspend fun <T> withAlistAuthRetry(
        config: com.example.albumassistant.ui.screens.settings.AppConfig,
        block: suspend (token: String?) -> T
    ): T {
        return try {
            block(config.alistToken)
        } catch (e: Exception) {
            if (AlistService.isAuthError(e.message)) {
                val refreshed = configRepository.refreshAlistTokenIfPossible(alistService)
                if (!refreshed.isNullOrBlank()) {
                    block(refreshed)
                } else {
                    throw e
                }
            } else {
                throw e
            }
        }
    }

    /**
     * 删除文件/文件夹（全面支持本地存储与 AList 网盘 /api/fs/remove，成功后清理缓存、Room 索引、收藏路径并广播 Deleted 事件）
     */
    suspend fun deleteFile(path: String): Boolean {
        val deleted = if (path.startsWith("alist://")) {
            val config = configRepository.loadConfig()
            require(config.alistUrl.isNotBlank()) { "未配置 AList 服务器地址" }
            val raw = "/" + path.removePrefix("alist://").trimStart('/').trimEnd('/')
            val name = raw.substringAfterLast('/')
            val dir = raw.substringBeforeLast('/', "").ifBlank { "/" }
            require(name.isNotBlank() && raw != "/") { "无法删除 AList 根目录" }
            withAlistAuthRetry(config) { token ->
                alistService.removeFiles(config.alistUrl, token, dir, listOf(name))
            }
        } else {
            localFileService.deleteFile(path)
        }
        if (deleted) {
            assetCache.remove(path)
            runCatching { resultDao.clearMetadataByPaths(listOf(path)) }
            runCatching {
                val cfg = configRepository.loadConfig()
                val nextFavImgs = cfg.favoriteImages.filterNot { it == path || it == "local://$path" }.toSet()
                val nextFavDirs = cfg.favoriteFolders.filterNot { it == path || it == "local://$path" }.toSet()
                if (nextFavImgs != cfg.favoriteImages || nextFavDirs != cfg.favoriteFolders) {
                    configRepository.saveConfig(cfg.copy(favoriteImages = nextFavImgs, favoriteFolders = nextFavDirs))
                }
            }
            _mediaEvents.tryEmit(MediaMutationEvent.Deleted(path))
        }
        return deleted
    }

    /**
     * 校验图片路径当前是否仍然有效（本地存在 / AList 暂按有效处理）
     */
    suspend fun isImagePathValid(path: String): Boolean {
        return if (path.startsWith("alist://")) true else localFileService.fileExists(path)
    }

    /**
     * 递归将本地文件或文件夹流式上传至 AList 指定目标路径（dst 形如 alist://盘/目录/文件名）。
     */
    private suspend fun uploadLocalEntryToAlist(
        config: com.example.albumassistant.ui.screens.settings.AppConfig,
        localEntry: java.io.File,
        dstAlistPath: String
    ): Boolean {
        require(config.alistUrl.isNotBlank()) { "请先在设置中配置 AList 服务器地址" }
        require(localEntry.exists()) { "本地源文件不存在：${localEntry.absolutePath}" }
        val dstRaw = "/" + dstAlistPath.removePrefix("alist://").trimStart('/').trimEnd('/')
        if (localEntry.isFile) {
            val remoteDir = dstRaw.substringBeforeLast('/', "").ifBlank { "/" }
            val remoteName = dstRaw.substringAfterLast('/').ifBlank { localEntry.name }
            return withAlistAuthRetry(config) { token ->
                alistService.uploadFile(config.alistUrl, token, remoteDir, localEntry, remoteName)
            }
        }
        if (localEntry.isDirectory) {
            withAlistAuthRetry(config) { token ->
                alistService.mkdir(config.alistUrl, token, dstRaw)
            }
            val children = localEntry.listFiles().orEmpty()
            for (child in children) {
                val childDst = "alist://${dstRaw.trimStart('/')}/${child.name}"
                val ok = uploadLocalEntryToAlist(config, child, childDst)
                if (!ok) return false
            }
            return true
        }
        return false
    }

    /**
     * 将 AList 远程文件下载到本地目标路径（原子写盘校验）。
     */
    private suspend fun downloadAlistFileToLocal(
        config: com.example.albumassistant.ui.screens.settings.AppConfig,
        srcAlistPath: String,
        dstLocalPath: String
    ): Boolean {
        require(config.alistUrl.isNotBlank()) { "请先在设置中配置 AList 服务器地址" }
        val relPath = "/" + srcAlistPath.removePrefix("alist://").trimStart('/')
        val res = withAlistAuthRetry(config) { token ->
            val dl = alistService.downloadFile(config.alistUrl, token, relPath)
            dl.getOrElse { throw it }
        }
        if (res.isEmpty()) return false
        val dstFile = java.io.File(dstLocalPath)
        dstFile.parentFile?.mkdirs()
        val tmp = java.io.File(dstFile.parentFile, ".tmp_dl_${dstFile.name}_${System.currentTimeMillis()}")
        return try {
            tmp.writeBytes(res)
            if (dstFile.exists()) dstFile.delete()
            if (!tmp.renameTo(dstFile)) {
                tmp.copyTo(dstFile, overwrite = true)
                tmp.delete()
            }
            dstFile.exists() && dstFile.length() > 0L
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw e
        }
    }

    /**
     * 移动文件/文件夹（全面支持 本地↔本地、AList↔AList、本地→AList 上传后删源、AList→本地 下载后删源；自动迁移收藏与 Room AI 标签）
     */
    suspend fun moveFile(src: String, dst: String): Boolean {
        val config = configRepository.loadConfig()
        val srcAlist = src.startsWith("alist://")
        val dstAlist = dst.startsWith("alist://")

        val moved = when {
            !srcAlist && !dstAlist -> localFileService.moveFile(src, dst)
            srcAlist && dstAlist -> {
                val srcRaw = "/" + src.removePrefix("alist://").trimStart('/')
                val dstRaw = "/" + dst.removePrefix("alist://").trimStart('/')
                val srcDir = srcRaw.substringBeforeLast('/', "").ifBlank { "/" }
                val dstDir = dstRaw.substringBeforeLast('/', "").ifBlank { "/" }
                val srcName = srcRaw.substringAfterLast('/')
                if (srcName.isBlank() || dstRaw.substringAfterLast('/') != srcName) {
                    false
                } else {
                    withAlistAuthRetry(config) { token ->
                        alistService.moveFile(
                            serverUrl = config.alistUrl,
                            token = token,
                            srcDir = srcDir,
                            dstDir = dstDir,
                            fileName = srcName
                        )
                    }
                }
            }
            // 本地 -> AList 移动：流式上传并经远程目录二次确认后再删除本地源文件
            !srcAlist && dstAlist -> {
                val localEntry = java.io.File(src)
                val uploaded = uploadLocalEntryToAlist(config, localEntry, dst)
                if (uploaded) {
                    val deletedLocal = localFileService.deleteFile(src)
                    if (!deletedLocal) {
                        throw java.io.IOException("已上传到 AList，但删除本地源文件失败，请手动检查本地文件权限")
                    }
                    true
                } else false
            }
            // AList -> 本地 移动：先下载落盘确认非空，再通过 /api/fs/remove 删除远程文件
            else -> {
                val downloaded = downloadAlistFileToLocal(config, src, dst)
                if (downloaded) {
                    val raw = "/" + src.removePrefix("alist://").trimStart('/').trimEnd('/')
                    val name = raw.substringAfterLast('/')
                    val dir = raw.substringBeforeLast('/', "").ifBlank { "/" }
                    withAlistAuthRetry(config) { token ->
                        alistService.removeFiles(config.alistUrl, token, dir, listOf(name))
                    }
                    true
                } else false
            }
        }

        if (moved) {
            migrateFavoritesAndMetadataOnMove(src, dst)
            _mediaEvents.tryEmit(MediaMutationEvent.Moved(src, dst))
        }
        return moved
    }

    private suspend fun copyMetadataOnCopy(src: String, dst: String) {
        assetCache.remove(dst)
        val normSrc = src.trimEnd('/')
        val normDst = dst.trimEnd('/')
        if (normSrc.equals(normDst, ignoreCase = true)) return
        runCatching {
            val exact = resultDao.getResultByPath(normSrc)
            if (exact != null) {
                val dstId = resultDao.getResultByPath(normDst)?.id ?: java.util.UUID.randomUUID().toString()
                resultDao.insert(exact.copy(id = dstId, imagePath = normDst))
            } else {
                val prefix = "$normSrc/"
                val all = resultDao.getAllImages()
                all.filter { it.imagePath.startsWith(prefix) }.forEach { entity ->
                    val copied = normDst + entity.imagePath.removePrefix(normSrc)
                    val dstId = resultDao.getResultByPath(copied)?.id ?: java.util.UUID.randomUUID().toString()
                    resultDao.insert(entity.copy(id = dstId, imagePath = copied))
                }
            }
        }
    }

    private suspend fun migrateFavoritesAndMetadataOnMove(src: String, dst: String) {
        assetCache.remove(src)
        assetCache.remove(dst)
        val normSrc = src.trimEnd('/')
        val normDst = dst.trimEnd('/')
        // 1. 迁移 Room 数据库中的路径（支持单图和整个文件夹前缀迁移，保留全部 AI 标签与分类）
        runCatching {
            val exact = resultDao.getResultByPath(normSrc)
            if (exact != null) {
                resultDao.insert(exact.copy(imagePath = normDst))
                if (normSrc != normDst) {
                    runCatching { resultDao.clearMetadataByPaths(listOf(normSrc)) }
                }
            } else {
                val prefix = "$normSrc/"
                val all = resultDao.getAllImages()
                val matched = all.filter { it.imagePath.startsWith(prefix) }
                matched.forEach { entity ->
                    val migrated = normDst + entity.imagePath.removePrefix(normSrc)
                    resultDao.insert(entity.copy(imagePath = migrated))
                }
                if (matched.isNotEmpty() && normSrc != normDst) {
                    runCatching { resultDao.clearMetadataByPaths(matched.map { it.imagePath }) }
                }
            }
        }
        // 2. 迁移收藏图片与收藏文件夹路径（同步适配原始路径及 local:// 前缀格式）
        runCatching {
            val cfg = configRepository.loadConfig()
            val migratePath: (String) -> String = { p ->
                val cleanP = p.removePrefix("local://")
                val hadLocalPrefix = p.startsWith("local://")
                val replaced = when {
                    cleanP == normSrc -> normDst
                    cleanP.startsWith("$normSrc/") -> normDst + cleanP.removePrefix(normSrc)
                    else -> cleanP
                }
                if (hadLocalPrefix && !replaced.startsWith("alist://")) "local://$replaced" else replaced
            }
            val nextFavImgs = cfg.favoriteImages.map(migratePath).toSet()
            val nextFavDirs = cfg.favoriteFolders.map(migratePath).toSet()
            if (nextFavImgs != cfg.favoriteImages || nextFavDirs != cfg.favoriteFolders) {
                configRepository.saveConfig(cfg.copy(favoriteImages = nextFavImgs, favoriteFolders = nextFavDirs))
            }
        }
    }

    /**
     * 复制文件/文件夹（全面支持 本地↔本地、AList↔AList、本地→AList 上传、AList→本地 下载，并自动同步复制 Room AI 标签）
     */
    suspend fun copyFile(src: String, dst: String): Boolean {
        val config = configRepository.loadConfig()
        val srcAlist = src.startsWith("alist://")
        val dstAlist = dst.startsWith("alist://")

        val copied = when {
            !srcAlist && !dstAlist -> localFileService.copyFile(src, dst)
            srcAlist && dstAlist -> {
                val srcRaw = "/" + src.removePrefix("alist://").trimStart('/')
                val dstRaw = "/" + dst.removePrefix("alist://").trimStart('/')
                val srcDir = srcRaw.substringBeforeLast('/', "").ifBlank { "/" }
                val dstDir = dstRaw.substringBeforeLast('/', "").ifBlank { "/" }
                val srcName = srcRaw.substringAfterLast('/')
                if (srcName.isBlank() || dstRaw.substringAfterLast('/') != srcName) {
                    false
                } else {
                    withAlistAuthRetry(config) { token ->
                        alistService.copyFile(
                            serverUrl = config.alistUrl,
                            token = token,
                            srcDir = srcDir,
                            dstDir = dstDir,
                            fileName = srcName
                        )
                    }
                }
            }
            !srcAlist && dstAlist -> uploadLocalEntryToAlist(config, java.io.File(src), dst)
            else -> downloadAlistFileToLocal(config, src, dst)
        }

        if (copied) {
            copyMetadataOnCopy(src, dst)
            _mediaEvents.tryEmit(MediaMutationEvent.Updated(dst))
        }
        return copied
    }

    /**
     * 清理无效的数据库记录 (文件不存在)
     * @return 被清理的记录数量
     */
    suspend fun cleanupInvalidRecords(): Int {
        val allResults = resultDao.getAllImages()
        var count = 0
        val pathsToDelete = mutableSetOf<String>()

        allResults.forEach { entity ->
            val path = entity.imagePath
            // AList 路径暂不做存在性探测（逐条探测成本高且依赖网络）；本地路径始终可清理
            if (!path.startsWith("alist://") && !localFileService.fileExists(path)) {
                pathsToDelete.add(path)
                count++
            }
        }

        if (pathsToDelete.isNotEmpty()) {
            resultDao.deleteByPaths(pathsToDelete.toList())
        }

        return count
    }
    suspend fun resetOrganizedStatus() {
        resultDao.resetOrganizedStatus()
    }

    /**
     * 为历史数据补齐“幻影坦克”主标签：
     * 当已存在 PT 元信息（黑/白底标签或描述）但缺少“幻影坦克”时自动补上。
     * @return 补齐条数
     */
    suspend fun backfillPhantomTankTagFromMetadata(): Int {
        val all = resultDao.getAllImages()
        var updated = 0
        all.forEach { entity ->
            val tags = runCatching {
                gson.fromJson(entity.tagsJson ?: "[]", Array<String>::class.java).toMutableList()
            }.getOrElse { mutableListOf() }

            val hasPtMeta = tags.any {
                it.startsWith("PT黑底标签:") ||
                    it.startsWith("PT白底标签:") ||
                    it.startsWith("PT黑底描述:") ||
                    it.startsWith("PT白底描述:")
            }
            val hasMainTag = tags.any { it == "幻影坦克" }
            if (hasPtMeta && !hasMainTag) {
                tags.add("幻影坦克")
                resultDao.update(entity.copy(tagsJson = gson.toJson(tags.distinct())))
                updated += 1
            }
        }
        return updated
    }
}

/**
 * 搜索仓库 (本地实现)
 */
@Singleton
class SearchRepository @Inject constructor(
    private val database: AppDatabase,
    private val privacyVaultService: PrivacyVaultService
) {
    private val resultDao = database.imageResultDao()
    private val gson = Gson()
    
    /**
     * 搜索图片
     */
    suspend fun search(
        query: String,
        tags: List<String> = emptyList(),
        page: Int = 1,
        pageSize: Int = 25,
        filterMode: SearchFilterMode = SearchFilterMode.ALL,
        nsfwThreshold: Float = 0.7f,
        viewerBackground: String = "white"
    ): SearchResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val lockedPaths = privacyVaultService.activeLockedPaths()
        fun parseRawTags(entity: ImageResultEntity): List<String> = parseTagsJsonFast(entity.tagsJson)
        fun passesQuickFilter(entity: ImageResultEntity, rawTags: List<String>): Boolean {
            if (entity.status == "cleared") return false
            if (entity.imagePath.lowercase() in lockedPaths) return false
            return matchesQuickFilter(
                mode = filterMode,
                path = entity.imagePath,
                tags = rawTags,
                nsfw = entity.nsfw,
                organized = entity.organized,
                nsfwThreshold = nsfwThreshold,
                background = viewerBackground
            )
        }

        // 构建基础搜索查询
        val searchQuery = when {
            query.isNotEmpty() -> query
            tags.isNotEmpty() -> tags.first() // 先用第一个标签搜索
            else -> ""
        }.trim()

        // 支持 md5:xxxx 直查同图
        if (searchQuery.startsWith("md5:", ignoreCase = true)) {
            val md5 = searchQuery.substringAfter(':').trim()
            if (md5.isEmpty()) {
                return@withContext SearchResult(items = emptyList(), total = 0, page = page, pageSize = pageSize)
            }
            val all = resultDao.getAllResultsByMd5(md5).filter { entity ->
                passesQuickFilter(entity, parseRawTags(entity))
            }
            val total = all.size
            val offset = (page - 1) * pageSize
            val paged = all.drop(offset).take(pageSize)
            return@withContext SearchResult(
                items = paged.map { it.toImageAsset() },
                total = total,
                page = page,
                pageSize = pageSize
            )
        }

        // 支持 tag:xxx 精确标签查询（仅匹配 tagsJson）
        if (searchQuery.startsWith("tag:", ignoreCase = true)) {
            val tag = searchQuery.substringAfter(':').trim()
            if (tag.isEmpty()) {
                return@withContext SearchResult(items = emptyList(), total = 0, page = page, pageSize = pageSize)
            }
            val initialResults = resultDao.search(tag, Int.MAX_VALUE, 0)
            val filtered = initialResults.filter { entity ->
                val rawTags = parseRawTags(entity)
                val visibleTags = userVisibleTags(rawTags)
                visibleTags.any { it.equals(tag, ignoreCase = true) } &&
                    (tags.isEmpty() || matchesSelectedTags(visibleTags, tags)) &&
                    passesQuickFilter(entity, rawTags)
            }
            val total = filtered.size
            val offset = (page - 1) * pageSize
            val paged = filtered.drop(offset).take(pageSize)
            return@withContext SearchResult(
                items = paged.map { it.toImageAsset() },
                total = total,
                page = page,
                pageSize = pageSize
            )
        }
        
        if (searchQuery.isEmpty() && tags.isEmpty()) {
            // 如果没有什么都没搜，则返回最近图片 (默认行为)
            val allRecents = resultDao.getAllImages().filter { entity ->
                entity.category != null && passesQuickFilter(entity, parseRawTags(entity))
            }
             val total = allRecents.size
            val offset = (page - 1) * pageSize
            val pagedResults = allRecents.drop(offset).take(pageSize)
            
            return@withContext SearchResult(
                items = pagedResults.map { it.toImageAsset() },
                total = total,
                page = page,
                pageSize = pageSize
            )
        }
        
        // 获取初步结果（较大范围，避免遗漏）
        val initialResults = resultDao.search(searchQuery, Int.MAX_VALUE, 0)
        
        // 如果有标签，进行 AND 过滤（严格按 tagsJson 精确匹配）
        val filteredResults = initialResults.filter { entity ->
            val rawTags = parseRawTags(entity)
            val visibleTags = userVisibleTags(rawTags)
            val tagsMatched = if (tags.isNotEmpty()) {
                matchesSelectedTags(visibleTags, tags)
            } else {
                true
            }
            tagsMatched && passesQuickFilter(entity, rawTags)
        }
        
        val total = filteredResults.size
        val offset = (page - 1) * pageSize
        val pagedResults = filteredResults.drop(offset).take(pageSize)
        
        SearchResult(
            items = pagedResults.map { it.toImageAsset() },
            total = total,
            page = page,
            pageSize = pageSize
        )
    }
    
    /**
     * 获取热门标签 (Flow，全程后台线程解析与统计，绝不阻塞主线程)
     */
    fun getPopularTagsFlow(limit: Int = 20): Flow<List<TagInfo>> {
        return kotlinx.coroutines.flow.flow {
            resultDao.getAllTagsJsonFlow().collect { tagsJsonList ->
                val tagCounts = HashMap<String, Int>(256)
                tagsJsonList.forEach { json ->
                    val tags = parseTagsJsonFast(json)
                    userVisibleTags(tags).forEach { tag ->
                        tagCounts[tag] = (tagCounts[tag] ?: 0) + 1
                    }
                }
                val result = tagCounts.entries
                    .sortedByDescending { it.value }
                    .take(limit)
                    .map { TagInfo(it.key, it.value) }
                emit(result)
            }
        }.flowOn(kotlinx.coroutines.Dispatchers.Default)
    }
    
    /**
     * 获取热门标签
     */
    suspend fun getPopularTags(limit: Int = 20): List<TagInfo> {
        val tagsJsonList = resultDao.getAllTagsJson()
        val tagCounts = mutableMapOf<String, Int>()
        
        val listType = object : TypeToken<List<String>>() {}.type
        
        // 1. 统计用户可见标签（剥离 PT*: 内部键值元数据）
        tagsJsonList.forEach { json ->
            try {
                val tags: List<String> = gson.fromJson(json, listType)
                userVisibleTags(tags).forEach { tag ->
                    tagCounts[tag] = (tagCounts[tag] ?: 0) + 1
                }
            } catch (e: Exception) {
                // ignore parsing error
            }
        }
        
        // 注意: 不再合并 category 计数，避免与同名标签重复计数
        // Flow 版本 getPopularTagsFlow() 已经不合并，此处保持一致
        
        return tagCounts.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { TagInfo(it.key, it.value) }
    }
    
    /**
     * 获取随机图片 (用于搜索页空闲轮播，自动排除隐私空间已锁定条目与失效本地路径，并可按需过滤 AList 远程图库)
     */
    suspend fun getRandomImages(limit: Int = 20, includeAlist: Boolean = true): List<ImageAsset> {
        val lockedPaths = privacyVaultService.activeLockedPaths()
        val fetchLimit = (limit * 2).coerceAtLeast(limit + 12)
        val raw = if (includeAlist) {
            resultDao.getRandomImages(fetchLimit)
        } else {
            resultDao.getRandomLocalImages(fetchLimit)
        }
        return raw
            .asSequence()
            .filter { entity ->
                entity.imagePath.lowercase() !in lockedPaths &&
                    (entity.imagePath.startsWith("alist://") || java.io.File(entity.imagePath).isFile)
            }
            .take(limit)
            .map { it.toImageAsset() }
            .toList()
    }
    
    /**
     * 更新图片元数据
     */
    suspend fun updateMetadata(
        path: String,
        category: String,
        subcategory: String,
        tags: List<String>,
        nsfw: Float,
        description: String
    ) {
        val existing = resultDao.getResultByPath(path)
        val existingTags: List<String> = existing?.tagsJson?.let {
            runCatching {
                val listType = object : TypeToken<List<String>>() {}.type
                gson.fromJson<List<String>>(it, listType)
            }.getOrNull()
        }.orEmpty()
        val mergedTags = mergeEditedTagsWithPtMetadata(tags.joinToString(","), existingTags)
        val tagsJson = gson.toJson(mergedTags)
        val resolvedCategory = category.trim().ifEmpty { "未分类" }
        val resolvedSubcategory = subcategory.trim().takeIf { it.isNotEmpty() }
        val resolvedDescription = description.trim().takeIf { it.isNotEmpty() }

        if (existing != null) {
            resultDao.updateMetadata(
                path = path,
                category = resolvedCategory,
                subcategory = resolvedSubcategory,
                tagsJson = tagsJson,
                nsfw = nsfw,
                description = resolvedDescription
            )
        } else {
            val fileSize = if (!path.startsWith("alist://")) {
                runCatching { java.io.File(path).takeIf { it.exists() }?.length() ?: 0L }.getOrDefault(0L)
            } else {
                0L
            }
            resultDao.insert(
                ImageResultEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    taskId = null,
                    imagePath = path,
                    status = "completed",
                    processedAt = System.currentTimeMillis().toString(),
                    category = resolvedCategory,
                    subcategory = resolvedSubcategory,
                    tagsJson = tagsJson,
                    description = resolvedDescription,
                    confidence = 1f,
                    nsfw = nsfw,
                    size = fileSize,
                    md5 = null,
                    organized = false
                )
            )
        }
    }
    
    private fun ImageResultEntity.toImageAsset(): ImageAsset {
        val tagsList: List<String> = parseTagsJsonFast(tagsJson)
        val localFile = if (!imagePath.startsWith("alist://")) java.io.File(imagePath) else null
        val realModified = resolveLocalFileModifiedString(imagePath, localFile)
        val realSize = if (size > 0L) size else (localFile?.takeIf { it.exists() }?.length() ?: 0L)

        return ImageAsset(
            // 与 Gallery 一致：使用路径作为 ID，确保“选中即路径”
            id = imagePath,
            path = imagePath,
            name = imagePath.substringAfterLast('/'),
            size = realSize,
            format = imagePath.substringAfterLast('.', "").uppercase(),
            modified = realModified,
            // 不再回退到 imagePath，避免画报把原图当缩略图加载
            thumbUrl = thumbUrl,
            rawUrl = rawUrl,
            status = if (category != null) ImageStatus.LABELED else ImageStatus.NEW,
            label = if (category != null) ImageLabel(
                category = category,
                subcategory = subcategory,
                tags = tagsList,
                description = description,
                confidence = confidence,
                nsfw = nsfw
            ) else null,
            md5 = md5,
            organized = organized
        )
    }
}

/**
 * 极速零反射解析 JSON 字符串数组（如 `["二次元","猫耳"]`），用于搜索与标签云热点循环，
 * 避免每条记录新建 Gson TypeToken 反射造成主线程/后台卡顿；遇转义或非标准结构自动回退 Gson。
 */
internal fun parseTagsJsonFast(tagsJson: String?): List<String> {
    if (tagsJson.isNullOrBlank()) return emptyList()
    val s = tagsJson.trim()
    if (s.length < 2 || s[0] != '[' || s[s.length - 1] != ']') return emptyList()
    if (s == "[]") return emptyList()
    // 若包含反斜杠转义，交由 Gson 精确解码
    if (s.indexOf('\\') >= 0) {
        return runCatching {
            Gson().fromJson(s, Array<String>::class.java)?.toList().orEmpty()
        }.getOrDefault(emptyList())
    }
    val out = ArrayList<String>(8)
    var i = 1
    val end = s.length - 1
    while (i < end) {
        val open = s.indexOf('"', i)
        if (open < 0 || open >= end) break
        val close = s.indexOf('"', open + 1)
        if (close < 0 || close >= end) break
        if (close > open + 1) {
            out.add(s.substring(open + 1, close))
        }
        i = close + 1
    }
    return out
}

/**
 * 读取图片真实文件系统修改时间（毫秒时间戳字符串）：
 * 绝不再用 AI 打标时间 `processedAt` 冒充文件的真实创建/修改时间。
 */
internal fun resolveLocalFileModifiedString(
    imagePath: String,
    preloadedFile: java.io.File? = null
): String {
    if (imagePath.startsWith("alist://")) return ""
    val file = preloadedFile ?: java.io.File(imagePath)
    return runCatching {
        if (file.exists()) {
            val lm = file.lastModified()
            if (lm > 0L) lm.toString() else ""
        } else ""
    }.getOrDefault("")
}

/**
 * 任务仓库 (本地实现)
 */
@Singleton
class TaskRepository @Inject constructor(
    private val database: AppDatabase,
    private val taskManagerService: TaskManagerService,
    private val aiClassificationService: com.example.albumassistant.data.service.AiClassificationService,
    private val localMnnVlmService: com.example.albumassistant.data.service.LocalMnnVlmService,
    private val configRepository: ConfigRepository
) {
    private val taskDao = database.taskDao()
    private val resultDao = database.imageResultDao()
    
    /**
     * 获取所有任务
     */
    fun getAllTasksFlow(): Flow<List<TaskInfo>> {
        return taskDao.getAllTasks().map { tasks ->
            val lastProcessedMap = runCatching {
                resultDao.getTaskLastProcessedAt().associate { it.taskId to it.lastProcessedAt }
            }.getOrDefault(emptyMap())
            tasks.map { it.toTaskInfo(lastProcessedMap[it.id]) }
        }
    }
    
    /**
     * 获取所有任务
     */
    suspend fun getAllTasks(): List<TaskInfo> {
        val lastProcessedMap = runCatching {
            resultDao.getTaskLastProcessedAt().associate { it.taskId to it.lastProcessedAt }
        }.getOrDefault(emptyMap())
        return taskDao.getAllTasksList().map { it.toTaskInfo(lastProcessedMap[it.id]) }
    }
    
    /**
     * 删除任务
     */
    suspend fun deleteTask(taskId: String) {
        // Stop the task first to ensure no background process is running and modify UI state
        taskManagerService.stopTask(taskId)
        taskDao.deleteById(taskId)
        // ForeignKey.SET_NULL preserves image metadata when removing task history.
    }

    /**
     * 获取任务的失败记录
     */
    suspend fun getTaskErrors(taskId: String): List<ImageResultEntity> {
        return resultDao.getFailedResultsByTaskId(taskId)
    }

    /**
     * 获取任务的所有处理结果
     */
    suspend fun getTaskResults(taskId: String): List<ImageResultEntity> {
        // Return all results (for backward compatibility if needed, but prefer paged)
        return resultDao.getResultsByTaskId(taskId).first()
    }

    suspend fun getTaskResultsPaged(taskId: String, page: Int, pageSize: Int): List<ImageResultEntity> {
        val offset = (page - 1) * pageSize
        return resultDao.getTaskResultsPaged(taskId, pageSize, offset)
    }

    suspend fun getTaskResultsCount(taskId: String): Int {
        return resultDao.countTaskResults(taskId)
    }

    private data class ResolvedAiRouting(
        val primaryProvider: String,
        val primaryBaseUrl: String,
        val primaryApiKey: String,
        val primaryModelName: String,
        val enableTwoStage: Boolean,
        val decisionProvider: String,
        val decisionBaseUrl: String,
        val decisionApiKey: String,
        val decisionModelName: String
    )

    /**
     * 统一按「运行策略 (aiRunMode)」+ 独立「大模型配置组」/「决策配置组」解析实际调用路由，
     * 确保切换「大模型 / 决策极速 / 智能两步 / 本地 ONNX」时互不串组、互不覆盖。
     */
    private fun resolveEffectiveAiRouting(config: AppConfig): ResolvedAiRouting {
        val llmProfile = config.apiProfiles.find {
            it.id == config.activeProfileId && com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(it.safeProvider)
        } ?: config.apiProfiles.firstOrNull {
            com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(it.safeProvider)
        }
        val decisionProfile = config.apiProfiles.find {
            it.id == config.decisionProfileId && com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(it.safeProvider)
        } ?: config.apiProfiles.firstOrNull {
            com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(it.safeProvider)
        }

        val llmProvider = llmProfile?.safeProvider?.takeIf { it.isNotBlank() }
            ?: config.provider.takeIf { com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(it) }
            ?: com.example.albumassistant.data.model.ApiProfile.PROVIDER_OPENAI
        val llmBaseUrl = llmProfile?.safeBaseUrl
            ?: config.modelBaseUrl.takeIf { com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(config.provider) }
            ?: com.example.albumassistant.data.model.ApiProfile.defaultBaseUrlFor(llmProvider)
        val llmApiKey = llmProfile?.safeApiKey
            ?: config.apiKey.takeIf { com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(config.provider) }
            ?: ""
        val llmModel = llmProfile?.safeModelName?.takeIf { it.isNotBlank() }
            ?: config.modelName.takeIf { com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(config.provider) }
            ?: com.example.albumassistant.data.model.ApiProfile.defaultModelFor(llmProvider)

        val decProvider = decisionProfile?.safeProvider?.takeIf { it.isNotBlank() }
            ?: config.provider.takeIf { com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(it) }
            ?: com.example.albumassistant.data.model.ApiProfile.PROVIDER_GEMINI_DECISIONS
        val decBaseUrl = decisionProfile?.safeBaseUrl
            ?: config.modelBaseUrl.takeIf { com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(config.provider) }
            ?: com.example.albumassistant.data.model.ApiProfile.defaultBaseUrlFor(decProvider)
        val decApiKey = decisionProfile?.safeApiKey
            ?: config.apiKey.takeIf { com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(config.provider) }
            ?: ""
        val decModel = decisionProfile?.safeModelName?.takeIf { it.isNotBlank() }
            ?: config.modelName.takeIf { com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(config.provider) }
            ?: com.example.albumassistant.data.model.ApiProfile.defaultModelFor(decProvider)

        return when (config.aiRunMode) {
            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_DECISION -> ResolvedAiRouting(
                primaryProvider = decProvider,
                primaryBaseUrl = decBaseUrl,
                primaryApiKey = decApiKey,
                primaryModelName = decModel,
                enableTwoStage = false,
                decisionProvider = decProvider,
                decisionBaseUrl = decBaseUrl,
                decisionApiKey = decApiKey,
                decisionModelName = decModel
            )
            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_TWO_STAGE -> ResolvedAiRouting(
                primaryProvider = llmProvider,
                primaryBaseUrl = llmBaseUrl,
                primaryApiKey = llmApiKey,
                primaryModelName = llmModel,
                enableTwoStage = decApiKey.isNotBlank(),
                decisionProvider = decProvider,
                decisionBaseUrl = decBaseUrl,
                decisionApiKey = decApiKey,
                decisionModelName = decModel
            )
            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> {
                val useMnn = config.localOfflineEngine == com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_MNN ||
                    config.localOfflineEngine == com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN
                if (useMnn) {
                    ResolvedAiRouting(
                        primaryProvider = com.example.albumassistant.data.model.ApiProfile.PROVIDER_LOCAL_MNN,
                        primaryBaseUrl = "local://mnn",
                        primaryApiKey = "",
                        primaryModelName = "local-mnn",
                        enableTwoStage = false,
                        decisionProvider = decProvider,
                        decisionBaseUrl = decBaseUrl,
                        decisionApiKey = decApiKey,
                        decisionModelName = decModel
                    )
                } else {
                    ResolvedAiRouting(
                        primaryProvider = com.example.albumassistant.data.model.ApiProfile.PROVIDER_LOCAL_ONNX,
                        primaryBaseUrl = "local://onnx",
                        primaryApiKey = "",
                        primaryModelName = "local-onnx",
                        enableTwoStage = false,
                        decisionProvider = decProvider,
                        decisionBaseUrl = decBaseUrl,
                        decisionApiKey = decApiKey,
                        decisionModelName = decModel
                    )
                }
            }
            else -> ResolvedAiRouting(
                primaryProvider = llmProvider,
                primaryBaseUrl = llmBaseUrl,
                primaryApiKey = llmApiKey,
                primaryModelName = llmModel,
                enableTwoStage = false,
                decisionProvider = decProvider,
                decisionBaseUrl = decBaseUrl,
                decisionApiKey = decApiKey,
                decisionModelName = decModel
            )
        }
    }
    
    /**
     * 开始分类任务
     */
    suspend fun startClassification(
        paths: List<String>,
        outputBasePath: String? = null,
        forceReprocess: Boolean = false,
        overrideTaskMode: String? = null,
        overrideSkipProcessed: Boolean? = null,
        onProgress: ((TaskProgressInfo) -> Unit)? = null
    ): String {
        val config = configRepository.loadConfig()
        val effectiveTaskMode = overrideTaskMode ?: config.taskMode
        val effectiveSkipProcessed = when {
            forceReprocess -> false
            overrideSkipProcessed != null -> overrideSkipProcessed
            else -> config.skipProcessed
        }
        
        // Auto-detect source mode based on paths
        val effectiveSourceMode = if (paths.isNotEmpty() && paths.first().startsWith("alist://")) {
            "alist"
        } else {
            "local"
        }

        val routing = resolveEffectiveAiRouting(config)
        val activeMnnName = if (com.example.albumassistant.data.model.ApiProfile.isLocalMnnProvider(routing.primaryProvider)) {
            val mnnPkgs = runCatching { localMnnVlmService.listPackages() }.getOrDefault(emptyList())
            (mnnPkgs.find { it.id == config.activeMnnPackageId } ?: mnnPkgs.firstOrNull())?.name ?: "本地 MNN 模型"
        } else {
            null
        }
        val effectiveEnableOnnxPreScreen = when {
            config.aiRunMode == com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX &&
                config.localOfflineEngine == com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN -> true
            config.aiRunMode != com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX ->
                config.enableLocalOnnxPreScreen
            else -> false
        }

        val classificationConfig = ClassificationConfig(
            sourceMode = effectiveSourceMode,
            alistUrl = config.alistUrl,
            alistUsername = config.alistUsername,
            alistPassword = config.alistPassword,
            alistToken = config.alistToken,
            modelBaseUrl = routing.primaryBaseUrl,
            apiKey = routing.primaryApiKey,
            modelName = activeMnnName ?: routing.primaryModelName,
            customPrompt = config.customPrompt.takeIf { it.isNotEmpty() },
            batchSize = config.batchSize,
            thumbSize = config.thumbSize,
            concurrency = config.concurrency,
            skipProcessed = effectiveSkipProcessed,
            subcategoryDepth = config.subcategoryDepth,
            paths = paths,
            // 仅“完整处理/仅整理”启用目录整理；
            // 仅打标签重命名由 TaskManagerService 的 renameFileOnly 负责，不能强制走 outputAlbums。
            outputAlbums = effectiveTaskMode == "full" || effectiveTaskMode == "organize",
            // 如果用户指定了根目录则使用，否则保持为空（让Service层决定使用源目录）
            albumsRoot = config.albumsRoot,
            outputBasePath = outputBasePath,
            moveMode = config.moveMode,
            provider = routing.primaryProvider,
            taskMode = effectiveTaskMode,
            timeoutSeconds = config.timeoutSeconds,
            maxRetries = config.maxRetries,
            aiBackground = config.aiBackground,
            enablePhantomTankDetection = config.enablePhantomTankDetection,
            gifSampleFps = config.gifSampleFps,
            videoSampleFrames = config.videoSampleFrames,
            videoSampleStrategy = config.videoSampleStrategy,
            enableRenameByRules = config.enableRenameByRules,
            renameIncludeCategory = config.renameIncludeCategory,
            renameIncludeSubcategory = config.renameIncludeSubcategory,
            renameIncludeTags = config.renameIncludeTags,
            renameIncludeResolution = config.renameIncludeResolution,
            renameIncludeNsfw = config.renameIncludeNsfw,
            renameIncludeTime = config.renameIncludeTime,
            renameSubcategoryLevels = config.renameSubcategoryLevels,
            renameTagsMaxCount = config.renameTagsMaxCount,
            renameOrder = config.renameOrder,
            renamePhantomTagSource = config.renamePhantomTagSource,
            enableTwoStageRouting = routing.enableTwoStage,
            twoStageStrategy = com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(config.twoStageStrategy),
            decisionProvider = routing.decisionProvider,
            decisionBaseUrl = routing.decisionBaseUrl,
            decisionApiKey = routing.decisionApiKey,
            decisionModelName = routing.decisionModelName,
            detailCategories = config.detailCategories.ifEmpty {
                com.example.albumassistant.data.service.DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES
            }.toList(),
            activeOnnxPackageId = config.activeOnnxPackageId,
            enableLocalOnnxPreScreen = effectiveEnableOnnxPreScreen,
            onnxTagRules = config.onnxTagRules,
            localOfflineEngine = config.localOfflineEngine,
            activeMnnPackageId = config.activeMnnPackageId,
            mnnBackend = config.mnnBackend,
            mnnImageSize = config.thumbSize.coerceIn(336, 512),
            enableTaxonomyNormalization = config.enableTaxonomyNormalization
        )
        
        return taskManagerService.startClassificationTask(classificationConfig, onProgress)
    }

    /**
     * 一键规范化全库已有分类路径（解决跨批次分类分裂，如 游戏/二次元/胡桃 -> 游戏/原神/胡桃）
     */
    suspend fun normalizeAllDatabaseTaxonomy(): com.example.albumassistant.data.service.TaxonomyNormalizationSummary {
        val config = configRepository.loadConfig()
        val routing = resolveEffectiveAiRouting(config)
        val useDecisionFirst = config.aiRunMode == com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_TWO_STAGE &&
            routing.decisionApiKey.isNotBlank()

        val normConfig = ClassificationConfig(
            modelBaseUrl = if (useDecisionFirst) routing.decisionBaseUrl else routing.primaryBaseUrl,
            apiKey = if (useDecisionFirst) routing.decisionApiKey else routing.primaryApiKey,
            modelName = if (useDecisionFirst) routing.decisionModelName else routing.primaryModelName,
            provider = if (useDecisionFirst) routing.decisionProvider else routing.primaryProvider,
            subcategoryDepth = config.subcategoryDepth,
            enableTwoStageRouting = routing.enableTwoStage,
            twoStageStrategy = com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(config.twoStageStrategy),
            decisionProvider = routing.decisionProvider,
            decisionBaseUrl = routing.decisionBaseUrl,
            decisionApiKey = routing.decisionApiKey,
            decisionModelName = routing.decisionModelName,
            enableTaxonomyNormalization = true
        )
        return taskManagerService.normalizeAllDatabaseTaxonomy(normConfig)
    }

    /**
     * 获取全库按目录汇总的已打标图片分组（用于跨目录统一整理）
     */
    suspend fun getLabeledFolderGroups(): List<com.example.albumassistant.data.service.LabeledFolderGroup> =
        taskManagerService.listLabeledFolderGroups()

    /**
     * 获取本地及已知 AList 目录分组（用于跨目录批量打标）
     */
    suspend fun getPhotoFolderGroupsForTagging(): List<com.example.albumassistant.data.service.PhotoFolderGroup> {
        val config = configRepository.loadConfig()
        return taskManagerService.listPhotoFolderGroupsForTagging(config.favoriteFolders)
    }

    /**
     * 当前生效 AI 识别策略的一句话摘要（供跨目录打标抽屉展示）
     */
    suspend fun currentAiEngineSummary(): String {
        val config = configRepository.loadConfig()
        val routing = resolveEffectiveAiRouting(config)
        return when (config.aiRunMode) {
            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX -> {
                val mnnPkgs = runCatching { localMnnVlmService.listPackages() }.getOrDefault(emptyList())
                val mnnName = (mnnPkgs.find { it.id == config.activeMnnPackageId } ?: mnnPkgs.firstOrNull())?.name
                    ?: "未安装 MNN 模型"
                when (config.localOfflineEngine) {
                    com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_MNN ->
                        "本地 MNN 视觉大模型 · $mnnName"
                    com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN ->
                        "离线两步 · ONNX → $mnnName"
                    else -> "本地 ONNX 极速模型"
                }
            }
            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_DECISION ->
                "决策极速 · ${routing.decisionModelName}"
            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_TWO_STAGE ->
                "智能两步 · ${routing.decisionModelName} → ${routing.primaryModelName}"
            else ->
                "大模型 · ${routing.primaryModelName}"
        }
    }

    /**
     * 跨目录统一整理：将分散在 A 文件夹、B 文件夹及多层子目录里已经打标的图片，按统一分类树一次性汇总整理到指定目标目录（0 AI 费用）。
     */
    suspend fun startCrossFolderOrganize(
        selectedImagePaths: List<String>,
        isLocalScope: Boolean,
        targetRootDir: String,
        moveMode: String,
        subcategoryDepth: Int,
        includeAlreadyOrganized: Boolean,
        normalizeBeforeOrganize: Boolean
    ): Pair<String, com.example.albumassistant.data.service.TaxonomyNormalizationSummary?> {
        require(selectedImagePaths.isNotEmpty()) { "请至少选择一个包含已打标图片的目录" }
        val normSummary = if (normalizeBeforeOrganize) {
            runCatching { normalizeAllDatabaseTaxonomy() }.getOrNull()
        } else {
            null
        }
        val config = configRepository.loadConfig()
        val trimmedTarget = targetRootDir.trim()
        val (resolvedAlbumsRoot, resolvedOutputBase) = if (isLocalScope) {
            val absRoot = when {
                trimmedTarget.startsWith("/storage") || trimmedTarget.startsWith("/data") -> trimmedTarget
                trimmedTarget.isBlank() -> "${android.os.Environment.getExternalStorageDirectory().absolutePath}/Pictures/AI相册整理"
                else -> "${android.os.Environment.getExternalStorageDirectory().absolutePath}/Pictures/${trimmedTarget.trimStart('/')}"
            }
            absRoot to null
        } else {
            val cleanAlistTarget = trimmedTarget.removePrefix("alist://").trim('/')
                .ifBlank { "AI相册整理" }
            "" to "alist:///$cleanAlistTarget"
        }

        val organizeConfig = ClassificationConfig(
            sourceMode = if (isLocalScope) "local" else "alist",
            alistUrl = config.alistUrl,
            alistUsername = config.alistUsername,
            alistPassword = config.alistPassword,
            alistToken = config.alistToken,
            batchSize = config.batchSize.coerceAtLeast(16),
            concurrency = config.concurrency.coerceIn(1, 4),
            skipProcessed = !includeAlreadyOrganized,
            subcategoryDepth = subcategoryDepth.coerceIn(1, 3),
            paths = selectedImagePaths.distinct(),
            outputAlbums = true,
            albumsRoot = resolvedAlbumsRoot,
            outputBasePath = resolvedOutputBase,
            moveMode = if (moveMode == "move") "move" else "copy",
            provider = config.provider,
            taskMode = "organize",
            enableRenameByRules = config.enableRenameByRules,
            renameIncludeCategory = config.renameIncludeCategory,
            renameIncludeSubcategory = config.renameIncludeSubcategory,
            renameIncludeTags = config.renameIncludeTags,
            renameIncludeResolution = config.renameIncludeResolution,
            renameIncludeNsfw = config.renameIncludeNsfw,
            renameIncludeTime = config.renameIncludeTime,
            renameSubcategoryLevels = config.renameSubcategoryLevels,
            renameTagsMaxCount = config.renameTagsMaxCount,
            renameOrder = config.renameOrder,
            renamePhantomTagSource = config.renamePhantomTagSource,
            enableTaxonomyNormalization = false,
            organizeFromDbRecords = true
        )
        val taskId = taskManagerService.startClassificationTask(organizeConfig)
        return taskId to normSummary
    }

    /**
     * 启动本地目录图片格式批量转换任务（完整接入「任务」页实时进度、暂停/停止与省空间历史）
     */
    suspend fun startFormatConvertFolderTask(
        folderPath: String,
        targetFormat: com.example.albumassistant.data.service.TargetImageFormat,
        quality: Int = targetFormat.defaultQuality,
        lossless: Boolean = false,
        maxSide: Int = 0,
        replaceOriginal: Boolean = false,
        recursive: Boolean = true,
        skipIfNotSmaller: Boolean = true,
        excludedPaths: Set<String> = emptySet(),
        imageTransformService: com.example.albumassistant.data.service.ImageTransformService
    ): Pair<String, Int> {
        val allPaths = imageTransformService.collectFolderImagePaths(
            folderPath = folderPath,
            recursive = recursive,
            maxFiles = 500
        ).filterNot { it in excludedPaths }
        val taskId = taskManagerService.startFormatConvertTask(
            sourcePaths = allPaths,
            labelPath = folderPath,
            targetFormat = targetFormat,
            quality = quality,
            lossless = lossless,
            maxSide = maxSide,
            replaceOriginal = replaceOriginal,
            skipIfNotSmaller = skipIfNotSmaller
        )
        return taskId to allPaths.size
    }

    /**
     * 启动多选图片格式批量转换任务（完整接入「任务」页实时进度与明细）
     */
    suspend fun startFormatConvertPathsTask(
        sourcePaths: List<String>,
        labelPath: String = "",
        targetFormat: com.example.albumassistant.data.service.TargetImageFormat,
        quality: Int = targetFormat.defaultQuality,
        lossless: Boolean = false,
        maxSide: Int = 0,
        replaceOriginal: Boolean = false,
        skipIfNotSmaller: Boolean = true
    ): String {
        return taskManagerService.startFormatConvertTask(
            sourcePaths = sourcePaths,
            labelPath = labelPath,
            targetFormat = targetFormat,
            quality = quality,
            lossless = lossless,
            maxSide = maxSide,
            replaceOriginal = replaceOriginal,
            skipIfNotSmaller = skipIfNotSmaller
        )
    }

    suspend fun startSingleMediaTransformTask(
        sourcePath: String,
        targetFormat: com.example.albumassistant.data.service.TargetImageFormat,
        quality: Int = targetFormat.defaultQuality,
        lossless: Boolean = false,
        edit: com.example.albumassistant.data.service.ImageEditSpec = com.example.albumassistant.data.service.ImageEditSpec(),
        replaceOriginal: Boolean = false,
        videoAnimOptions: com.example.albumassistant.data.service.AnimatedImageTranscoder.VideoToAnimatedOptions =
            com.example.albumassistant.data.service.AnimatedImageTranscoder.VideoToAnimatedOptions(),
        onFinished: ((Result<com.example.albumassistant.data.service.SingleTransformResult>) -> Unit)? = null
    ): String {
        return taskManagerService.startSingleMediaTransformTask(
            sourcePath = sourcePath,
            targetFormat = targetFormat,
            quality = quality,
            lossless = lossless,
            edit = edit,
            replaceOriginal = replaceOriginal,
            videoAnimOptions = videoAnimOptions,
            onFinished = onFinished
        )
    }

    suspend fun recordSingleImageTransformTask(
        sourcePath: String,
        result: com.example.albumassistant.data.service.SingleTransformResult
    ) {
        taskManagerService.recordSingleImageTransformTask(sourcePath, result)
    }

    private fun resolveGenerativeLlmProfile(
        config: AppConfig,
        selectedProfileId: String? = null
    ): Triple<String, String, Pair<String, String>> {
        val explicitProfile = selectedProfileId
            ?.takeIf { it.isNotBlank() && it != TaskManagerService.TAG_TOOL_LOCAL_DICT_ID }
            ?.let { id ->
                config.apiProfiles.find {
                    it.id == id && com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(it.safeProvider)
                }
            }
        val llmProfile = explicitProfile
            ?: config.apiProfiles.find {
                it.id == config.activeProfileId && com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(it.safeProvider)
            }
            ?: config.apiProfiles.firstOrNull {
                com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(it.safeProvider)
            }
        val provider = llmProfile?.safeProvider?.takeIf { it.isNotBlank() }
            ?: config.provider.takeIf { com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(it) }
            ?: com.example.albumassistant.data.model.ApiProfile.PROVIDER_OPENAI
        val baseUrl = llmProfile?.safeBaseUrl
            ?: config.modelBaseUrl.takeIf { com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(config.provider) }
            ?: com.example.albumassistant.data.model.ApiProfile.defaultBaseUrlFor(provider)
        val apiKey = llmProfile?.safeApiKey
            ?: config.apiKey.takeIf { com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(config.provider) }
            ?: ""
        val modelName = llmProfile?.safeModelName?.takeIf { it.isNotBlank() }
            ?: config.modelName.takeIf { com.example.albumassistant.data.model.ApiProfile.isGenerativeProvider(config.provider) }
            ?: com.example.albumassistant.data.model.ApiProfile.defaultModelFor(provider)
        return Triple(provider, baseUrl, apiKey to modelName)
    }

    /**
     * 使用选定生成式 LLM 一键生成/优化共享中文分类与标签词表
     */
    suspend fun generateTagVocabularyWithLlm(
        requirement: String,
        selectedProfileId: String? = null
    ): Result<com.example.albumassistant.data.service.AiClassificationService.GeneratedTagVocabulary> {
        val config = configRepository.loadConfig()
        val (provider, baseUrl, keyAndModel) = resolveGenerativeLlmProfile(config, selectedProfileId)
        val (apiKey, modelName) = keyAndModel
        return aiClassificationService.generateTagVocabularyWithLlm(
            provider = provider,
            baseUrl = baseUrl,
            apiKey = apiKey,
            modelName = modelName,
            requirement = requirement,
            currentCategories = config.onnxTagRules.effectiveCategories(),
            currentTags = config.onnxTagRules.effectiveTagPool()
        )
    }

    /**
     * 创建并启动「全库历史标签语言转换」真实后台任务（支持转中文 / 转双语 / 无损还原原标签，进入任务列表展示进度与变更明细）
     */
    suspend fun startTagLanguageTransformTask(
        targetMode: String,
        selectedProfileId: String?,
        filterNoiseTags: Boolean
    ): String {
        val config = configRepository.loadConfig()
        val useLocalOnly = selectedProfileId == TaskManagerService.TAG_TOOL_LOCAL_DICT_ID ||
            targetMode == TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN
        val (provider, baseUrl, apiKey, modelName, displayLabel) = if (useLocalOnly) {
            listOf(
                com.example.albumassistant.data.model.ApiProfile.PROVIDER_LOCAL_ONNX,
                "local://dict",
                "",
                "本地内置词典",
                if (targetMode == TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN) "本地原标签快照" else "仅本地内置词典"
            )
        } else {
            val (p, u, km) = resolveGenerativeLlmProfile(config, selectedProfileId)
            val (k, m) = km
            if (k.isNotBlank()) {
                val badge = com.example.albumassistant.data.model.ApiProfile.shortBadgeFor(p)
                listOf(p, u, k, m, "$badge · $m")
            } else {
                listOf(
                    com.example.albumassistant.data.model.ApiProfile.PROVIDER_LOCAL_ONNX,
                    "local://dict",
                    "",
                    "本地内置词典",
                    "本地内置词典（未填写 Key）"
                )
            }
        }
        return taskManagerService.startTagLanguageTransformTask(
            targetMode = targetMode,
            llmProvider = provider,
            llmBaseUrl = baseUrl,
            llmApiKey = apiKey,
            llmModelName = modelName,
            modelDisplayLabel = displayLabel,
            filterNoiseTags = filterNoiseTags,
            rules = config.onnxTagRules
        )
    }

    /**
     * 仅重试指定任务中的失败图片项
     */
    suspend fun retryFailedTaskItems(
        taskId: String,
        onProgress: ((TaskProgressInfo) -> Unit)? = null
    ): String {
        val task = taskDao.getTaskById(taskId) ?: error("未找到原任务")
        val failedEntities = resultDao.getFailedResultsByTaskId(taskId)
        val failedPaths = failedEntities.map { it.imagePath }.filter { it.isNotBlank() }.distinct()
        if (failedPaths.isEmpty()) {
            error("该任务没有需要重试的失败图片")
        }
        val latestAppConfig = configRepository.loadConfig()
        val savedTaskConfig = runCatching {
            task.configJson?.let { Gson().fromJson(it, ClassificationConfig::class.java) }
        }.getOrNull()

        if (savedTaskConfig != null) {
            val routing = resolveEffectiveAiRouting(latestAppConfig)
            val activeMnnName = if (com.example.albumassistant.data.model.ApiProfile.isLocalMnnProvider(routing.primaryProvider)) {
                val mnnPkgs = runCatching { localMnnVlmService.listPackages() }.getOrDefault(emptyList())
                (mnnPkgs.find { it.id == latestAppConfig.activeMnnPackageId } ?: mnnPkgs.firstOrNull())?.name ?: "本地 MNN 模型"
            } else {
                null
            }
            val effectiveRetryOnnxPreScreen = when {
                latestAppConfig.aiRunMode == com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX &&
                    latestAppConfig.localOfflineEngine == com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_ONNX_THEN_MNN -> true
                latestAppConfig.aiRunMode != com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX ->
                    latestAppConfig.enableLocalOnnxPreScreen
                else -> false
            }
            val retryConfig = savedTaskConfig.copy(
                alistUrl = latestAppConfig.alistUrl,
                alistUsername = latestAppConfig.alistUsername,
                alistPassword = latestAppConfig.alistPassword,
                alistToken = latestAppConfig.alistToken,
                modelBaseUrl = routing.primaryBaseUrl,
                apiKey = routing.primaryApiKey,
                modelName = activeMnnName ?: routing.primaryModelName,
                provider = routing.primaryProvider,
                enableTwoStageRouting = routing.enableTwoStage,
                decisionProvider = routing.decisionProvider,
                decisionBaseUrl = routing.decisionBaseUrl,
                decisionApiKey = routing.decisionApiKey,
                decisionModelName = routing.decisionModelName,
                detailCategories = latestAppConfig.detailCategories.ifEmpty {
                    com.example.albumassistant.data.service.DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES
                }.toList(),
                activeOnnxPackageId = latestAppConfig.activeOnnxPackageId,
                enableLocalOnnxPreScreen = effectiveRetryOnnxPreScreen,
                onnxTagRules = latestAppConfig.onnxTagRules,
                localOfflineEngine = latestAppConfig.localOfflineEngine,
                activeMnnPackageId = latestAppConfig.activeMnnPackageId,
                mnnBackend = latestAppConfig.mnnBackend,
                mnnImageSize = latestAppConfig.thumbSize.coerceIn(336, 512),
                enableTaxonomyNormalization = latestAppConfig.enableTaxonomyNormalization,
                paths = failedPaths,
                skipProcessed = false
            )
            return taskManagerService.startClassificationTask(retryConfig, onProgress)
        }

        return startClassification(
            paths = failedPaths,
            forceReprocess = true,
            onProgress = onProgress
        )
    }
    
    /**
     * 暂停任务
     */
    fun pauseTask(taskId: String) {
        taskManagerService.pauseTask(taskId)
    }
    
    /**
     * 恢复任务
     */
    fun resumeTask(taskId: String) {
        taskManagerService.resumeTask(taskId)
    }
    
    /**
     * 停止任务
     */
    fun stopTask(taskId: String) {
        taskManagerService.stopTask(taskId)
    }

    /**
     * 一键清除历史任务记录（保留运行中/暂停中任务，且不删除图片分类标签结果）
     */
    suspend fun clearHistoryTasks(): Int {
        return taskDao.deleteHistoryTasks()
    }
    
    private fun TaskEntity.toTaskInfo(fallbackLastProcessedAtMs: Long? = null): TaskInfo {
        // 解析 configJson 提取源路径、批大小、任务模式与耗时统计
        val config = try {
            configJson?.let { Gson().fromJson(it, ClassificationConfig::class.java) }
        } catch (_: Exception) { null }

        val parsedStartMs = startTime?.trim()?.toLongOrNull()?.let { raw ->
            if (raw in 1_000_000_000L..9_999_999_999L) raw * 1000L else raw
        }
        val parsedEndMs = config?.taskFinishedAtMs ?: fallbackLastProcessedAtMs?.let { raw ->
            if (raw in 1_000_000_000L..9_999_999_999L) raw * 1000L else raw
        }
        val resolvedElapsedMs = config?.taskElapsedMs?.takeIf { it >= 0L }
            ?: if (parsedStartMs != null && parsedEndMs != null && parsedEndMs >= parsedStartMs) {
                parsedEndMs - parsedStartMs
            } else {
                null
            }

        val resolvedModelSummary = if (config == null) {
            ""
        } else if (config.taskMode == TaskManagerService.TASK_MODE_FORMAT_CONVERT) {
            "本地转码 · 目标 ${config.modelName.ifBlank { "图片格式" }}"
        } else if (config.taskMode == "tag_translate") {
            val effPrimary = com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
                config.provider, config.modelName, config.modelBaseUrl
            )
            when {
                config.tagTransformMode == TaskManagerService.TAG_TRANSFORM_RESTORE_ORIGIN ->
                    "本地原标签快照"
                com.example.albumassistant.data.model.ApiProfile.isLocalOnnxProvider(effPrimary) ||
                    config.modelName == "本地内置词典" ||
                    config.apiKey.isBlank() ->
                    "本地内置词典"
                else -> "${com.example.albumassistant.data.model.ApiProfile.shortBadgeFor(effPrimary)} · ${config.modelName}"
            }
        } else if (config.taskMode == "organize") {
            "本地复用已有标签（不调用 AI）"
        } else {
            val effPrimary = com.example.albumassistant.data.model.ApiProfile.resolveEffectiveProvider(
                config.provider, config.modelName, config.modelBaseUrl
            )
            val primaryBadge = com.example.albumassistant.data.model.ApiProfile.shortBadgeFor(effPrimary)
            val primaryModel = config.modelName.ifBlank {
                com.example.albumassistant.data.model.ApiProfile.defaultModelFor(effPrimary)
            }
            when {
                com.example.albumassistant.data.model.ApiProfile.isLocalMnnProvider(effPrimary) -> {
                    if (config.enableLocalOnnxPreScreen && !config.activeOnnxPackageId.isNullOrBlank()) {
                        when (com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(config.twoStageStrategy)) {
                            com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION ->
                                "离线协同 · $primaryModel 提细 → ONNX 定框"
                            com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_ROUTING ->
                                "离线分流 · ONNX 初筛 → $primaryModel"
                            else -> "离线协同 · ONNX 定框 → $primaryModel 细分"
                        }
                    } else {
                        "本地 MNN · $primaryModel"
                    }
                }
                com.example.albumassistant.data.model.ApiProfile.isLocalOnnxProvider(effPrimary) ->
                    "本地 ONNX 离线推理"
                config.enableLocalOnnxPreScreen && !config.activeOnnxPackageId.isNullOrBlank() ->
                    "ONNX 协同 → $primaryModel"
                config.enableTwoStageRouting && config.decisionModelName.isNotBlank() -> {
                    when (com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(config.twoStageStrategy)) {
                        com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_VLM_THEN_DECISION ->
                            "$primaryModel 提细 → ${config.decisionModelName} 规划"
                        com.example.albumassistant.data.service.TwoStageFusionHelper.STRATEGY_ROUTING ->
                            "${config.decisionModelName} 分流 → $primaryModel"
                        else -> "${config.decisionModelName} 定框 → $primaryModel 细分"
                    }
                }
                else -> "$primaryBadge · $primaryModel"
            }
        }
        
        return TaskInfo(
            id = id,
            status = when (status) {
                TaskStatus.RUNNING.name -> com.example.albumassistant.domain.model.TaskStatus.RUNNING
                TaskStatus.PAUSED.name -> com.example.albumassistant.domain.model.TaskStatus.PAUSED
                TaskStatus.COMPLETED.name -> com.example.albumassistant.domain.model.TaskStatus.COMPLETED
                TaskStatus.ERROR.name -> com.example.albumassistant.domain.model.TaskStatus.ERROR
                TaskStatus.SCANNING.name -> com.example.albumassistant.domain.model.TaskStatus.SCANNING
                else -> com.example.albumassistant.domain.model.TaskStatus.IDLE
            },
            total = total,
            processed = processed,
            successful = successful,
            failed = failed,
            estimatedTimeRemaining = null,
            error = error,
            startTime = startTime,
            startTimeMs = parsedStartMs,
            endTimeMs = parsedEndMs,
            elapsedMs = resolvedElapsedMs,
            sourcePaths = config?.paths ?: emptyList(),
            batchSize = config?.effectiveBatchSize ?: config?.batchSize ?: 16,
            currentBatch = currentBatch,
            totalBatches = totalBatches,
            taskMode = config?.taskMode ?: "full",
            modelSummary = resolvedModelSummary,
            tagTransformMode = config?.tagTransformMode,
            tagTransformStats = config?.tagTransformStats,
            tagTransformLogs = config?.tagTransformLogs.orEmpty(),
            stage1SettledCount = config?.stage1SettledCount ?: 0,
            stage2RefinedCount = config?.stage2RefinedCount ?: 0
        )
    }
}

/**
 * 配置仓库
 */
@Singleton
class ConfigRepository @Inject constructor(
    private val dataStoreManager: DataStoreManager
) {
    private var cachedServerUrl: String = "http://localhost:8000"
    @Volatile
    private var cachedViewerBackground: String = "white"
    private val alistAuthMutex = Mutex()
    private val optimisticBackground = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    private val optimisticPalette = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    private val optimisticLanguage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    
    fun getServerUrl(): String = cachedServerUrl

    fun getLatestViewerBackground(): String = optimisticBackground.value ?: cachedViewerBackground

    /**
     * 主线程即时同步主题色/明暗背景/界面语言状态流（0ms 推送至 MainActivity 顶层 MaterialTheme），
     * 避免 ViewModel 局部 UI 已变黑而 DataStore 落盘回调慢半拍导致的上下屏撕裂闪烁。
     */
    fun updateThemeOptimistically(
        viewerBackground: String? = null,
        themePalette: String? = null,
        appLanguage: String? = null
    ) {
        if (viewerBackground != null) {
            cachedViewerBackground = viewerBackground
            optimisticBackground.value = viewerBackground
        }
        if (themePalette != null) optimisticPalette.value = themePalette
        if (appLanguage != null) optimisticLanguage.value = appLanguage
    }
    
    suspend fun loadConfig(): AppConfig {
        val config = dataStoreManager.loadConfig()
        cachedServerUrl = config.serverUrl
        cachedViewerBackground = optimisticBackground.value ?: config.viewerBackground
        return config
    }
    
    suspend fun saveConfig(config: AppConfig) {
        cachedServerUrl = config.serverUrl
        cachedViewerBackground = config.viewerBackground
        optimisticBackground.value = config.viewerBackground
        optimisticPalette.value = config.themePalette
        optimisticLanguage.value = config.appLanguage
        dataStoreManager.saveConfig(config)
    }
    
    val configFlow: Flow<AppConfig> = kotlinx.coroutines.flow.combine(
        dataStoreManager.getConfigFlow(),
        optimisticBackground,
        optimisticPalette,
        optimisticLanguage
    ) { persisted, optBg, optPalette, optLang ->
        cachedServerUrl = persisted.serverUrl
        val effBg = optBg ?: persisted.viewerBackground
        cachedViewerBackground = effBg
        persisted.copy(
            viewerBackground = effBg,
            themePalette = optPalette ?: persisted.themePalette,
            appLanguage = optLang ?: persisted.appLanguage
        )
    }.distinctUntilChanged()

    /**
     * 当缓存的 AList Token 过期或失效时，若已保存用户名与密码则自动重新登录并更新持久化的 Token。
     */
    suspend fun refreshAlistTokenIfPossible(alistService: AlistService): String? = alistAuthMutex.withLock {
        val current = loadConfig()
        if (current.alistUrl.isBlank() || current.alistUsername.isBlank() || current.alistPassword.isEmpty()) {
            return@withLock null
        }
        val loginResult = alistService.login(
            serverUrl = current.alistUrl.trim(),
            username = current.alistUsername.trim(),
            password = current.alistPassword
        )
        val newToken = loginResult.getOrNull()?.trim().orEmpty()
        if (newToken.isNotBlank()) {
            saveConfig(current.copy(alistToken = newToken))
            return@withLock newToken
        }
        return@withLock null
    }
}

/**
 * DataStore 管理器接口
 */
interface DataStoreManager {
    suspend fun loadConfig(): AppConfig
    suspend fun saveConfig(config: AppConfig)
    fun getConfigFlow(): Flow<AppConfig>
}
