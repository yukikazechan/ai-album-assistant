package com.example.albumassistant.domain.model

enum class SearchFilterMode(val label: String) {
    ALL("全部"),
    PHANTOM_TANK("仅幻影坦克"),
    GIF_ONLY("仅动图"),
    NSFW_SAFE("安全图"),
    NSFW_HIGH("高敏内容"),
    UNORGANIZED("未整理")
}

/** Text search and selected tags are independent, composable filters. */
data class SearchFilters(
    val query: String = "",
    val tags: Set<String> = emptySet(),
    val filterMode: SearchFilterMode = SearchFilterMode.ALL
) {
    fun toggle(tag: String) = copy(tags = if (tag in tags) tags - tag else tags + tag)
    fun openLink(link: String): SearchFilters = if (link.startsWith("tag:", ignoreCase = true)) {
        val tag = link.substringAfter(':')
        if (tag.isBlank()) this else copy(tags = tags + tag)
    } else copy(query = link, tags = emptySet())
}

fun matchesSelectedTags(actual: List<String>, selected: List<String>): Boolean =
    selected.all { tag -> actual.any { it.equals(tag, ignoreCase = true) } }

fun matchesQuickFilter(
    mode: SearchFilterMode,
    path: String,
    tags: List<String>,
    nsfw: Float?,
    organized: Boolean,
    nsfwThreshold: Float = 0.7f,
    background: String = "white"
): Boolean = when (mode) {
    SearchFilterMode.ALL -> true
    SearchFilterMode.PHANTOM_TANK -> isPhantomTankTagged(tags)
    SearchFilterMode.GIF_ONLY -> path.substringAfterLast('.', "").equals("gif", ignoreCase = true)
    SearchFilterMode.NSFW_SAFE -> (effectiveNsfwScore(tags, nsfw, background) ?: 0f) < nsfwThreshold
    SearchFilterMode.NSFW_HIGH -> (effectiveNsfwScore(tags, nsfw, background) ?: 0f) >= nsfwThreshold
    SearchFilterMode.UNORGANIZED -> !organized
}
