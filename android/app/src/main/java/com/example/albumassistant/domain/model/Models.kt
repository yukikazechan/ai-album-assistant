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

private val TIMELINE_PARSE_CALENDAR = object : ThreadLocal<java.util.Calendar>() {
    override fun initialValue(): java.util.Calendar = java.util.Calendar.getInstance()
}

private val TIMELINE_FALLBACK_FORMATS = object : ThreadLocal<Array<java.text.SimpleDateFormat>>() {
    override fun initialValue(): Array<java.text.SimpleDateFormat> = arrayOf(
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US),
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US),
        java.text.SimpleDateFormat("yyyy/MM/dd HH:mm:ss", java.util.Locale.US),
        java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US),
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US),
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US),
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
    )
}

private fun parseAsciiInt(s: String, start: Int, len: Int): Int {
    if (start < 0 || start + len > s.length) return -1
    var acc = 0
    for (i in start until start + len) {
        val d = s[i] - '0'
        if (d !in 0..9) return -1
        acc = acc * 10 + d
    }
    return acc
}

/**
 * 零分配高速解析 `ImageAsset.modified` 为毫秒时间戳：
 * - 纯数字 epoch 直接解析；
 * - 常见 ISO/日期串 `YYYY-MM-DD[ T]HH:MM[:SS]` 纯整数快路径，零 `SimpleDateFormat` 堆分配；
 * - 仅非常规格式回退 `ThreadLocal<SimpleDateFormat>`。
 */
fun parseTimelineEpochMs(modified: String): Long {
    val len = modified.length
    if (len == 0) return 0L
    var start = 0
    var end = len
    while (start < end && modified[start] <= ' ') start++
    while (end > start && modified[end - 1] <= ' ') end--
    val trimmedLen = end - start
    if (trimmedLen <= 0) return 0L

    // 1. 纯数字时间戳快路径（零字符串拷贝）
    var allDigits = true
    var num = 0L
    if (trimmedLen <= 16) {
        for (i in start until end) {
            val d = modified[i] - '0'
            if (d !in 0..9) {
                allDigits = false
                break
            }
            num = num * 10L + d
        }
        if (allDigits) {
            return when {
                num > 1_000_000_000_000L -> num
                num > 1_000_000_000L -> num * 1000L
                else -> num
            }
        }
    }

    // 2. YYYY-MM-DD / YYYY/MM/DD [T| ]HH:MM[:SS] 零分配快路径
    if (trimmedLen >= 10) {
        val sep1 = modified[start + 4]
        val sep2 = modified[start + 7]
        if ((sep1 == '-' || sep1 == '/') && sep2 == sep1) {
            val year = parseAsciiInt(modified, start, 4)
            val month = parseAsciiInt(modified, start + 5, 2)
            val day = parseAsciiInt(modified, start + 8, 2)
            if (year in 1970..2200 && month in 1..12 && day in 1..31) {
                var hour = 0
                var minute = 0
                var second = 0
                if (trimmedLen >= 16) {
                    val mid = modified[start + 10]
                    if ((mid == ' ' || mid == 'T') && modified[start + 13] == ':') {
                        val h = parseAsciiInt(modified, start + 11, 2)
                        val m = parseAsciiInt(modified, start + 14, 2)
                        if (h in 0..23 && m in 0..59) {
                            hour = h
                            minute = m
                            if (trimmedLen >= 19 && modified[start + 16] == ':') {
                                val sec = parseAsciiInt(modified, start + 17, 2)
                                if (sec in 0..59) second = sec
                            }
                        }
                    }
                }
                val cal = TIMELINE_PARSE_CALENDAR.get()!!
                cal.clear()
                cal.set(year, month - 1, day, hour, minute, second)
                return cal.timeInMillis
            }
        }
    }

    // 3. 兜底回退（复用 ThreadLocal SimpleDateFormat）
    val raw = if (start == 0 && end == len) modified else modified.substring(start, end)
    val formats = TIMELINE_FALLBACK_FORMATS.get()!!
    for (fmt in formats) {
        try {
            val parsed = fmt.parse(raw)?.time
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
