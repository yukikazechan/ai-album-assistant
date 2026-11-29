package com.example.albumassistant.domain.model

/**
 * 文件夹节点
 */
data class FolderNode(
    val name: String,
    val path: String,
    val imageCount: Int? = null,
    val children: List<FolderNode>? = null,
    val isLoaded: Boolean = false,
    val isExpanded: Boolean = false
)

/**
 * 图片资产
 */
data class ImageAsset(
    val id: String,
    val path: String,
    val name: String,
    val size: Long = 0,
    val format: String = "",
    val modified: String = "",
    val thumbUrl: String? = null,
    val rawUrl: String? = null,
    val alistSign: String? = null,
    val status: ImageStatus = ImageStatus.NEW,
    val label: ImageLabel? = null,
    val md5: String? = null,
    val organized: Boolean = false
) {
    val isVideo: Boolean
        get() = com.example.albumassistant.data.service.SupportedImageFormats.isVideoName(name.ifBlank { path })
}

/**
 * 图片状态
 */
enum class ImageStatus {
    NEW,
    THUMBED,
    LABELED,
    WRITTEN,
    SKIPPED,
    ERROR
}

/**
 * 图片标签
 */
data class ImageLabel(
    val category: String = "",
    val subcategory: String? = null,
    val album: String = "",
    val tags: List<String> = emptyList(),
    val caption: String = "",
    val description: String? = null,
    val confidence: Float = 0f,
    val nsfw: Float? = null
) {
    /** Gson 可能将 non-null 字段反序列化为 null，安全访问 */
    val safeCategory: String get() = category ?: ""
    val safeTags: List<String> get() = tags?.filterNotNull()?.filter { it.isNotEmpty() } ?: emptyList()
    val safeCaption: String get() = caption ?: ""
}

/**
 * 标签信息
 */
data class TagInfo(
    val name: String,
    val count: Int
)

/**
 * 任务信息
 */
data class TaskInfo(
    val id: String,
    val status: TaskStatus,
    val total: Int = 0,
    val processed: Int = 0,
    val successful: Int = 0,
    val failed: Int = 0,
    val estimatedTimeRemaining: Int? = null,
    val error: String? = null,
    val startTime: String? = null,
    val startTimeMs: Long? = null,
    val endTimeMs: Long? = null,
    val elapsedMs: Long? = null,
    val sourcePaths: List<String> = emptyList(),
    val batchSize: Int = 16,
    val currentBatch: Int = 0,
    val totalBatches: Int = 0,
    val taskMode: String = "full",
    val modelSummary: String = "",
    val tagTransformMode: String? = null,
    val tagTransformStats: String? = null,
    val tagTransformLogs: List<String> = emptyList(),
    val stage1SettledCount: Int = 0,
    val stage2RefinedCount: Int = 0
) {
    val progress: Float get() = if (total > 0) processed.toFloat() / total else 0f
    val isActive: Boolean
        get() = status == TaskStatus.RUNNING || status == TaskStatus.PAUSED || status == TaskStatus.SCANNING
}

/**
 * 任务状态
 */
enum class TaskStatus(val displayName: String) {
    IDLE("空闲"),
    SCANNING("扫描中"),
    RUNNING("处理中"),
    PAUSED("已暂停"),
    COMPLETED("已完成"),
    ERROR("出错")
}

/**
 * 文件夹内容
 */
data class FolderContents(
    val folders: List<FolderNode>,
    val images: List<ImageAsset>,
    val totalCount: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 20
)

/**
 * 搜索结果
 */
data class SearchResult(
    val items: List<ImageAsset>,
    val total: Int,
    val page: Int,
    val pageSize: Int
)
