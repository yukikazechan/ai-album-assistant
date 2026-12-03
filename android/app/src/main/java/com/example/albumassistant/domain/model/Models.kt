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
data class TimelineMonthIndexItem(
    val key: String,
    val title: String,
    val year: Int,
    val month: Int,
    val count: Int
)

data class FolderContents(
    val folders: List<FolderNode>,
    val images: List<ImageAsset>,
    val totalCount: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 20,
    val timelineMonthIndex: List<TimelineMonthIndexItem> = emptyList()
)

fun parseTimelineEpochMs(modified: String): Long {
    val raw = modified.trim()
    if (raw.isEmpty()) return 0L
    raw.toLongOrNull()?.let { value ->
        return when {
            value > 1_000_000_000_000L -> value
            value > 1_000_000_000L -> value * 1000L
            else -> value
        }
    }
    val patterns = listOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy/MM/dd HH:mm:ss",
        "yyyy/MM/dd HH:mm",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd"
    )
    for (p in patterns) {
        try {
            val parsed = java.text.SimpleDateFormat(p, java.util.Locale.US).parse(raw)?.time
            if (parsed != null && parsed > 0L) return parsed
        } catch (_: Exception) {
        }
    }
    return 0L
}

fun buildTimelineMonthIndexFromEpochMs(
    epochsMs: Iterable<Long>,
    isEnglish: Boolean = false
): List<TimelineMonthIndexItem> {
    val cal = java.util.Calendar.getInstance()
    val counts = LinkedHashMap<String, Triple<Int, Int, Int>>() // key -> (year, month, count)
    for (rawEpoch in epochsMs) {
        val epoch = when {
            rawEpoch > 1_000_000_000_000L -> rawEpoch
            rawEpoch > 1_000_000_000L -> rawEpoch * 1000L
            else -> 0L
        }
        if (epoch <= 0L) {
            val prev = counts["0000-00"]
            counts["0000-00"] = Triple(0, 0, (prev?.third ?: 0) + 1)
        } else {
            cal.timeInMillis = epoch
            val y = cal.get(java.util.Calendar.YEAR)
            val m = cal.get(java.util.Calendar.MONTH) + 1
            val key = String.format(java.util.Locale.US, "%04d-%02d", y, m)
            val prev = counts[key]
            counts[key] = Triple(y, m, (prev?.third ?: 0) + 1)
        }
    }
    return counts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Triple<Int, Int, Int>>> { it.value.first }.thenByDescending { it.value.second })
        .map { (key, info) ->
            val (y, m, count) = info
            val title = if (y == 0) {
                if (isEnglish) "Earlier" else "更早 / 未知时间"
            } else if (isEnglish) {
                cal.set(y, (m - 1).coerceIn(0, 11), 1)
                java.text.SimpleDateFormat("MMM yyyy", java.util.Locale.US).format(cal.time)
            } else {
                "${y}年${m}月"
            }
            TimelineMonthIndexItem(
                key = key,
                title = title,
                year = y,
                month = m,
                count = count
            )
        }
}

fun buildTimelineMonthIndexFromModified(
    modifiedValues: Iterable<String>,
    isEnglish: Boolean = false
): List<TimelineMonthIndexItem> =
    buildTimelineMonthIndexFromEpochMs(modifiedValues.map { parseTimelineEpochMs(it) }, isEnglish)

fun buildTimelineMonthIndex(
    images: List<ImageAsset>,
    isEnglish: Boolean = false
): List<TimelineMonthIndexItem> =
    buildTimelineMonthIndexFromModified(images.map { it.modified }, isEnglish)

/**
 * 搜索结果
 */
data class SearchResult(
    val items: List<ImageAsset>,
    val total: Int,
    val page: Int,
    val pageSize: Int
)
