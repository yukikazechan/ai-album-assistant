package com.example.albumassistant.domain.model

private val INTERNAL_PT_PREFIXES = listOf(
    "PT模式:",
    "PT置信度:",
    "PT采样帧:",
    "PT黑底分类:",
    "PT白底分类:",
    "PT黑底子分类:",
    "PT白底子分类:",
    "PT黑底标签:",
    "PT白底标签:",
    "PT黑底描述:",
    "PT白底描述:",
    "PT黑底NSFW:",
    "PT白底NSFW:"
)

data class BreadcrumbSegment(val label: String, val path: String)

/** AList classification always stays under the directory where the task was started. */
fun remoteAlbumRoot(sourcePath: String, configuredRoot: String, currentDirectory: String? = null): String {
    val base = currentDirectory?.takeIf { it.startsWith("alist://") }
        ?.removePrefix("alist://") ?: sourcePath.removePrefix("alist://").substringBeforeLast('/', "")
    // Older settings may contain a leading slash; it never selects the server root.
    val relative = configuredRoot.trim().removePrefix("alist://").trim('/')
    val parts = relative.split('/').filter { it.isNotBlank() && it != "." }
    require(parts.none { it == ".." }) { "输出子目录不能包含 ..，请填写当前目录下的目录名" }
    return (listOf(base.trim('/')) + parts).filter { it.isNotEmpty() }
        .joinToString("/", prefix = "/").replace(Regex("/{2,}"), "/")
}

fun isInternalPtMetaTag(tag: String): Boolean =
    INTERNAL_PT_PREFIXES.any { prefix -> tag.startsWith(prefix) } ||
        tag.startsWith("GIF抽帧:")

fun isPhantomTankTagged(tags: List<String>): Boolean =
    tags.any { it == "幻影坦克" || isInternalPtMetaTag(it) }

/**
 * Extracts user-visible tags for cards, tag cloud, and tag search:
 * strips internal `PT*:` key-value metadata, expands dual-background tags, and preserves `幻影坦克`.
 */
fun userVisibleTags(tags: List<String>): List<String> {
    if (tags.isEmpty()) return emptyList()
    val normalTags = tags.map { it.trim() }
        .filter { it.isNotEmpty() && !isInternalPtMetaTag(it) && it != "幻影坦克" }
    val ptDualTags = listOf("PT白底标签:", "PT黑底标签:").flatMap { prefix ->
        tags.firstOrNull { it.startsWith(prefix) }
            ?.removePrefix(prefix)
            ?.split('、', ',', '，')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !isInternalPtMetaTag(it) && it != "幻影坦克" }
            .orEmpty()
    }
    val hasPt = isPhantomTankTagged(tags)
    return buildList {
        addAll(normalTags)
        addAll(ptDualTags)
        if (hasPt) add("幻影坦克")
    }.distinct()
}

/**
 * Merges user-edited comma-separated tags with existing internal `PT*:` metadata tags
 * so manual editing never corrupts or drops dual-layer Phantom Tank metadata.
 */
fun mergeEditedTagsWithPtMetadata(editedInput: String, existingTags: List<String>): List<String> {
    val userTags = editedInput
        .split(',', '，', '、')
        .map { it.trim() }
        .filter { it.isNotEmpty() && !isInternalPtMetaTag(it) }
    val preservedPtMeta = existingTags.filter { isInternalPtMetaTag(it) }
    return (userTags + preservedPtMeta).distinct()
}

fun effectiveNsfwScore(tags: List<String>, baseNsfw: Float?, background: String): Float? {
    val prefix = if (background.equals("black", ignoreCase = true)) "PT黑底NSFW:" else "PT白底NSFW:"
    return tags.firstOrNull { it.startsWith(prefix) }?.substringAfter(':')?.trim()?.toFloatOrNull() ?: baseNsfw
}

fun analysisNsfwText(image: ImageAsset, background: String): String? {
    val label = image.label ?: return null
    val score = effectiveNsfwScore(label.safeTags, label.nsfw, background)
    return if (score == null || !score.isFinite()) "NSFW: 未评分" else "NSFW: ${(score.coerceIn(0f, 1f) * 100).toInt()}%"
}

/**
 * 画报卡片展示语义模型（支持幻影坦克随白底/黑底主题实时切换双套分类、描述与标签）
 */
data class PosterPresentation(
    val isPhantomTank: Boolean,
    val isDarkTheme: Boolean,
    val categoryTitle: String?,
    val headlineText: String,
    val visibleTags: List<String>,
    val nsfwScore: Float
)

fun resolvePosterPresentation(image: ImageAsset, viewerBackground: String): PosterPresentation {
    val isDark = viewerBackground.equals("black", ignoreCase = true)
    val label = image.label
    val rawTags = label?.safeTags.orEmpty()
    val isPt = isPhantomTankTagged(rawTags)

    fun extractMeta(prefix: String): String? =
        rawTags.firstOrNull { it.startsWith(prefix) }
            ?.removePrefix(prefix)
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "未提取" }

    val ptCat = if (isDark) extractMeta("PT黑底分类:") else extractMeta("PT白底分类:")
    val ptSub = if (isDark) extractMeta("PT黑底子分类:") else extractMeta("PT白底子分类:")
    val ptDesc = if (isDark) extractMeta("PT黑底描述:") else extractMeta("PT白底描述:")
    val ptTagsRaw = if (isDark) extractMeta("PT黑底标签:") else extractMeta("PT白底标签:")

    val categoryTitle = if (isPt && (!ptCat.isNullOrBlank() || !ptSub.isNullOrBlank())) {
        listOfNotNull(
            ptCat ?: label?.safeCategory?.takeIf { it.isNotBlank() },
            ptSub ?: label?.subcategory?.takeIf { it.isNotBlank() }
        ).joinToString(" · ").takeIf { it.isNotBlank() }
    } else if (label != null) {
        listOfNotNull(
            label.safeCategory.takeIf { it.isNotBlank() },
            label.subcategory?.takeIf { it.isNotBlank() }
        ).joinToString(" · ").takeIf { it.isNotBlank() }
    } else {
        null
    }

    val headlineText = (if (isPt) ptDesc else null)
        ?: label?.description?.takeIf { it.isNotBlank() }
        ?: image.name.substringBeforeLast('.')

    val tags = if (isPt && !ptTagsRaw.isNullOrBlank()) {
        val activeLayerTags = ptTagsRaw.split('、', ',', '，')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !isInternalPtMetaTag(it) && it != "幻影坦克" }
        (activeLayerTags + "幻影坦克").distinct()
    } else {
        userVisibleTags(rawTags)
    }

    val nsfw = effectiveNsfwScore(rawTags, label?.nsfw, viewerBackground) ?: 0f

    return PosterPresentation(
        isPhantomTank = isPt,
        isDarkTheme = isDark,
        categoryTitle = categoryTitle,
        headlineText = headlineText,
        visibleTags = tags,
        nsfwScore = nsfw
    )
}

/**
 * 格式化任务耗时（毫秒 -> 可读中文时长；<10秒保留1位小数避免与单张耗时自相矛盾）
 */
fun formatTaskDuration(elapsedMs: Long): String {
    val safeMs = elapsedMs.coerceAtLeast(0L)
    if (safeMs < 100L) return "<1秒"
    if (safeMs < 10_000L) {
        return String.format(java.util.Locale.US, "%.1f秒", safeMs / 1000.0)
    }
    val totalSec = safeMs / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return when {
        hours > 0 -> "${hours}时${minutes}分${seconds}秒"
        minutes > 0 -> "${minutes}分${seconds}秒"
        else -> "${seconds}秒"
    }
}

/**
 * 格式化单张平均处理速度（仅在 ≥2 张时展示，避免单张任务出现总耗时与均速重复或误差）
 */
fun formatTaskSpeed(elapsedMs: Long, processed: Int): String? {
    if (processed < 2 || elapsedMs < 200L) return null
    val secPerImg = (elapsedMs / 1000.0) / processed.toDouble()
    return if (secPerImg >= 1.0) {
        String.format(java.util.Locale.US, "%.1f秒/张", secPerImg)
    } else {
        val imgPerSec = processed.toDouble() / (elapsedMs / 1000.0)
        String.format(java.util.Locale.US, "%.1f张/秒", imgPerSec)
    }
}

fun selectedClassificationPaths(selectedIds: Set<String>, selectedFolderPaths: Set<String>): List<String> =
    (selectedFolderPaths + selectedIds).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

fun buildBreadcrumbs(currentPath: String): List<BreadcrumbSegment> {
    val trimmed = currentPath.trim()
    if (trimmed.isEmpty()) return emptyList()
    if (trimmed == "favorites://images") {
        return listOf(
            BreadcrumbSegment("根目录", ""),
            BreadcrumbSegment("所有收藏图片", "favorites://images")
        )
    }
    if (trimmed.startsWith("alist://")) {
        val raw = trimmed.removePrefix("alist://").trim('/')
        val segments = mutableListOf(
            BreadcrumbSegment("根目录", ""),
            BreadcrumbSegment("AList", "alist://")
        )
        if (raw.isNotEmpty()) {
            var acc = "alist://"
            raw.split('/').filter { it.isNotEmpty() }.forEach { part ->
                acc = if (acc == "alist://") "alist://$part" else "$acc/$part"
                segments.add(BreadcrumbSegment(part, acc))
            }
        }
        return segments
    }
    val segments = mutableListOf(BreadcrumbSegment("根目录", ""))
    val storageRoot = "/storage/emulated/0"
    if (trimmed == storageRoot || trimmed.startsWith("$storageRoot/")) {
        segments.add(BreadcrumbSegment("内部存储", storageRoot))
        val rest = trimmed.removePrefix(storageRoot).trim('/')
        if (rest.isNotEmpty()) {
            var acc = storageRoot
            rest.split('/').filter { it.isNotEmpty() }.forEach { part ->
                acc = "$acc/$part"
                segments.add(BreadcrumbSegment(part, acc))
            }
        }
        return segments
    }
    var acc = ""
    trimmed.trim('/').split('/').filter { it.isNotEmpty() }.forEach { part ->
        acc = "$acc/$part"
        segments.add(BreadcrumbSegment(part, acc))
    }
    return segments
}
