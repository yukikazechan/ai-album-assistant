package com.example.albumassistant.domain.model

data class ClassificationHierarchy(val category: String, val subcategory: String?)

private fun hierarchyParts(value: String?): List<String> = value.orEmpty()
    .split(Regex("(?:->|[\\\\/／＞>→、,，;；])+")).map { it.trim() }
    .filter { it.isNotEmpty() && it != "." && it != ".." }

fun normalizeHierarchy(category: String?, subcategory: String?, depth: Int): ClassificationHierarchy {
    val categories = hierarchyParts(category)
    val main = categories.firstOrNull() ?: "未分类"
    val explicit = hierarchyParts(subcategory).dropWhile { it.equals(main, true) }
    val children = (if (explicit.isEmpty()) categories.drop(1) else explicit).take((depth - 1).coerceAtLeast(0))
    return ClassificationHierarchy(main, children.joinToString("/").ifBlank { null })
}

fun normalizeSubcategory(value: String?, depth: Int): String? =
    hierarchyParts(value).take((depth - 1).coerceAtLeast(0)).joinToString("/").ifBlank { null }

fun classificationDirectory(category: String?, subcategory: String?, depth: Int): String {
    val normalized = normalizeHierarchy(category, subcategory, depth)
    fun safe(segment: String) = segment.replace(Regex("[<>:\"|?*\\p{Cntrl}]"), "_")
    return (listOf(normalized.category) + normalized.subcategory.orEmpty().split('/').filter { it.isNotEmpty() })
        .joinToString("/") { safe(it) }
}
