package com.example.albumassistant

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * AI Album Assistant Application
 * 
 * 使用 Hilt 进行依赖注入的 Application 类
 */
@HiltAndroidApp
class AlbumAssistantApp : Application(), coil.ImageLoaderFactory {

    @javax.inject.Inject
    lateinit var alistAutoSyncService: com.example.albumassistant.data.service.AlistAutoSyncService
    
    override fun onCreate() {
        super.onCreate()
        // 初始化 Root 工具（从 SharedPreferences 读取开关状态）
        com.example.albumassistant.data.utils.RootUtils.init(applicationContext)
        // 启动 AList 自动云同步新媒体监听器（仅在用户开启自动同步时生效）
        runCatching { alistAutoSyncService.ensureObserverStarted() }
        // 启动时静默清理超过 7 天的临时预览/解码残留文件，并异步预热 Rust 核心原生引擎
        Thread {
            runCatching {
                com.example.albumassistant.data.service.RustAlbumCore.isAvailable()
            }
            runCatching {
                com.example.albumassistant.data.service.StorageMaintenanceService
                    .cleanupStaleTempFilesQuietly(applicationContext, maxAgeDays = 7)
            }
        }.start()
    }

    override fun newImageLoader(): coil.ImageLoader {
        val cacheLimitMb = com.example.albumassistant.data.service.StorageMaintenanceService
            .readCoilDiskCacheLimitMb(applicationContext)
        return coil.ImageLoader.Builder(this)
            .components {
                // 本地视频封面原生抽帧 Fetcher（零外部依赖，支持 mp4/mkv/mov/webm 等）
                add(com.example.albumassistant.data.service.VideoFrameThumbnailFetcher.Factory(this@AlbumAssistantApp))
                // 并发限流 + 严格降采样原生 libjxl 解码器：彻底消除百张 JXL 极速滑动时的线程风暴与 Native OOM 闪退
                add(com.example.albumassistant.data.service.ThrottledJxlDecoder.Factory())
                // 并发限流 + 硬件优先 + 零拷贝降采样原生 libavif/libheif 解码器，全面兼容本地及 AList AVIF/HEIC
                add(com.example.albumassistant.data.service.ThrottledHeifAvifDecoder.Factory())
                // 全格式本地高清静图（JPG / PNG / 静态 WebP / BMP）持久化磁盘缩略图加速解码器
                add(com.example.albumassistant.data.service.FastStandardLocalThumbDecoder.Factory())

                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    add(coil.decode.ImageDecoderDecoder.Factory())
                } else {
                    add(coil.decode.GifDecoder.Factory())
                }
            }
            .allowHardware(false) // Disable hardware bitmaps to avoid native decoder crashes on some devices
            .memoryCache {
                coil.memory.MemoryCache.Builder(applicationContext)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(applicationContext.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(cacheLimitMb.toLong() * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
