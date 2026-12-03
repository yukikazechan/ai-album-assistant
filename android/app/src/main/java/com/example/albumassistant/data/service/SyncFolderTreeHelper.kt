package com.example.albumassistant.data.service

import java.util.Locale

enum class SyncFolderCheckState {
    OFF,
    INDETERMINATE,
    ON
}

data class SyncFolderNode(
    val path: String,
    val name: String,
    val relativePath: String,
    val recursiveItemCount: Int,
    val recursiveBytes: Long,
    val directItemCount: Int,
    val childDirCount: Int
)

/**
 * 纯 Kotlin 目录树聚合与三态勾选运算工具：
 * 将原本平铺的末级相册清单重组为类似文件管理器的层级目录树，
 * 支持面包屑导航、父目录包含子目录、以及从全选父目录中单独取消某个子目录时的自动拆分。
 */
internal object SyncFolderTreeHelper {

    private val MULTI_SLASH_REGEX = Regex("/{2,}")
    private val IGNORED_SYSTEM_DIRS = setOf(
        "android", "cache", "temp", "thumbnails", "obb", "aialbumrecovered", "aialbumrestored"
    )

    fun normalizePath(path: String): String {
        val replaced = path.trim().replace('\\', '/').replace(MULTI_SLASH_REGEX, "/")
        if (replaced.isEmpty() || replaced == "/") return replaced
        return replaced.trimEnd('/')
    }

    fun isSameOrDescendantPath(candidatePath: String, ancestorPath: String): Boolean {
        val c = normalizePath(candidatePath).lowercase(Locale.ROOT)
        val a = normalizePath(ancestorPath).lowercase(Locale.ROOT)
        if (c.isEmpty() || a.isEmpty()) return false
        if (a == "/") return c.startsWith("/")
        return c == a || c.startsWith("$a/")
    }

    fun isStrictDescendantPath(candidatePath: String, ancestorPath: String): Boolean {
        val c = normalizePath(candidatePath).lowercase(Locale.ROOT)
        val a = normalizePath(ancestorPath).lowercase(Locale.ROOT)
        if (c.isEmpty() || a.isEmpty() || c.length <= a.length) return false
        if (a == "/") return c.startsWith("/") && c.length > 1
        return c.startsWith("$a/")
    }

    fun isHiddenOrSystemDirName(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() || clean.startsWith(".")) return true
        return clean.lowercase(Locale.ROOT) in IGNORED_SYSTEM_DIRS
    }

    fun toRelativeDisplayName(
        path: String,
        storageRoot: String,
        rootLabel: String = "内部存储"
    ): String {
        val normPath = normalizePath(path)
        val normRoot = normalizePath(storageRoot)
        if (normPath.equals(normRoot, ignoreCase = true)) return rootLabel
        if (normRoot.isNotEmpty() && isStrictDescendantPath(normPath, normRoot)) {
            return normPath.substring(normRoot.length).trimStart('/')
        }
        return normPath.substringAfterLast('/').ifBlank { normPath }
    }

    fun breadcrumbsFor(
        currentDir: String,
        storageRoot: String,
        rootLabel: String = "内部存储"
    ): List<Pair<String, String>> {
        val normRoot = normalizePath(storageRoot)
        val normCur = normalizePath(currentDir)
        if (normRoot.isEmpty() || !isSameOrDescendantPath(normCur, normRoot)) {
            return listOf(rootLabel to normCur)
        }
        val result = mutableListOf(rootLabel to normRoot)
        if (normCur.equals(normRoot, ignoreCase = true)) return result
        val rel = normCur.substring(normRoot.length).trimStart('/')
        var acc = normRoot
        for (seg in rel.split('/').filter { it.isNotBlank() }) {
            acc = "$acc/$seg"
            result.add(seg to acc)
        }
        return result
    }

    fun buildDirectoryChildren(
        currentDir: String,
        storageRoot: String,
        discoveredMediaFolders: List<LocalAlbumSyncFolder>,
        extraImmediateSubDirs: List<String> = emptyList(),
        childSubDirCounts: Map<String, Int> = emptyMap()
    ): List<SyncFolderNode> {
        val normCurrent = normalizePath(currentDir)
        if (normCurrent.isEmpty()) return emptyList()
        val childPrefix = if (normCurrent == "/") "/" else "$normCurrent/"

        // key = lowercase child name -> display name
        val immediateChildNames = LinkedHashMap<String, String>()
        val folderChildSubNames = HashMap<String, HashSet<String>>()
        val exactCounts = HashMap<String, Int>()
        val recCounts = HashMap<String, Int>()
        val recBytes = HashMap<String, Long>()

        for (folder in discoveredMediaFolders) {
            val normFolder = normalizePath(folder.path)
            if (normFolder.equals(normCurrent, ignoreCase = true)) {
                continue
            }
            if (!isStrictDescendantPath(normFolder, normCurrent)) continue
            val remainder = normFolder.substring(childPrefix.length).trimStart('/')
            if (remainder.isEmpty()) continue
            val parts = remainder.split('/')
            val childName = parts.firstOrNull()?.takeIf { !isHiddenOrSystemDirName(it) } ?: continue
            val childKey = childName.lowercase(Locale.ROOT)
            immediateChildNames.putIfAbsent(childKey, childName)

            recCounts[childKey] = (recCounts[childKey] ?: 0) + folder.itemCount
            recBytes[childKey] = (recBytes[childKey] ?: 0L) + folder.totalBytes

            if (parts.size == 1) {
                exactCounts[childKey] = (exactCounts[childKey] ?: 0) + folder.itemCount
            } else {
                val subChild = parts[1]
                if (!isHiddenOrSystemDirName(subChild)) {
                    folderChildSubNames.getOrPut(childKey) { HashSet() }
                        .add(subChild.lowercase(Locale.ROOT))
                }
            }
        }

        for (rawExtra in extraImmediateSubDirs) {
            val trimmed = rawExtra.trim().trim('/')
            val name = trimmed.substringAfterLast('/').takeIf { !isHiddenOrSystemDirName(it) } ?: continue
            immediateChildNames.putIfAbsent(name.lowercase(Locale.ROOT), name)
        }

        return immediateChildNames.entries.map { (childKey, displayName) ->
            val absPath = if (normCurrent == "/") "/$displayName" else "$normCurrent/$displayName"
            val fsSubCount = childSubDirCounts[absPath.lowercase(Locale.ROOT)] ?: 0
            val discoveredSubCount = folderChildSubNames[childKey]?.size ?: 0
            val count = recCounts[childKey] ?: 0
            SyncFolderNode(
                path = absPath,
                name = displayName,
                relativePath = toRelativeDisplayName(absPath, storageRoot),
                recursiveItemCount = count,
                recursiveBytes = recBytes[childKey] ?: 0L,
                directItemCount = exactCounts[childKey] ?: 0,
                childDirCount = maxOf(fsSubCount, discoveredSubCount)
            )
        }.sortedWith(
            compareByDescending<SyncFolderNode> { it.recursiveItemCount > 0 }
                .thenByDescending { it.recursiveItemCount }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    }

    /**
     * 为搜索模式构造可检索的目录节点（包含中间层级父目录与末级目录，并去重汇总体积）。
     */
    fun buildSearchNodes(
        storageRoot: String,
        discoveredMediaFolders: List<LocalAlbumSyncFolder>,
        query: String
    ): List<SyncFolderNode> {
        val normRoot = normalizePath(storageRoot)
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty() || normRoot.isEmpty()) return emptyList()

        val allDirPaths = LinkedHashMap<String, String>()
        val childMap = HashMap<String, HashSet<String>>()
        for (folder in discoveredMediaFolders) {
            val normFolder = normalizePath(folder.path)
            if (!isStrictDescendantPath(normFolder, normRoot)) continue
            val rel = normFolder.substring(normRoot.length).trimStart('/')
            var acc = normRoot
            var parentKey: String? = null
            for (seg in rel.split('/').filter { it.isNotBlank() && !isHiddenOrSystemDirName(it) }) {
                acc = "$acc/$seg"
                val key = acc.lowercase(Locale.ROOT)
                allDirPaths.putIfAbsent(key, acc)
                if (parentKey != null) {
                    childMap.getOrPut(parentKey) { HashSet() }.add(key)
                }
                parentKey = key
            }
        }

        return allDirPaths.entries.mapNotNull { (key, absPath) ->
            val rel = toRelativeDisplayName(absPath, normRoot)
            val name = absPath.substringAfterLast('/')
            if (!name.lowercase(Locale.ROOT).contains(q) && !rel.lowercase(Locale.ROOT).contains(q)) {
                return@mapNotNull null
            }
            var recCount = 0
            var recBytes = 0L
            var directCount = 0
            for (f in discoveredMediaFolders) {
                val nf = normalizePath(f.path)
                if (isSameOrDescendantPath(nf, absPath)) {
                    recCount += f.itemCount
                    recBytes += f.totalBytes
                    if (nf.equals(absPath, ignoreCase = true)) {
                        directCount += f.itemCount
                    }
                }
            }
            SyncFolderNode(
                path = absPath,
                name = name,
                relativePath = rel,
                recursiveItemCount = recCount,
                recursiveBytes = recBytes,
                directItemCount = directCount,
                childDirCount = childMap[key]?.size ?: 0
            )
        }.sortedWith(
            compareByDescending<SyncFolderNode> { it.name.lowercase(Locale.ROOT) == q }
                .thenByDescending { it.recursiveItemCount }
                .thenBy { it.relativePath.lowercase(Locale.ROOT) }
        )
    }

    fun selectionStateOf(dirPath: String, selectedDirs: List<String>): SyncFolderCheckState {
        val normTarget = normalizePath(dirPath)
        if (normTarget.isEmpty() || selectedDirs.isEmpty()) return SyncFolderCheckState.OFF
        if (selectedDirs.any { isSameOrDescendantPath(normTarget, it) }) {
            return SyncFolderCheckState.ON
        }
        if (selectedDirs.any { isStrictDescendantPath(it, normTarget) }) {
            return SyncFolderCheckState.INDETERMINATE
        }
        return SyncFolderCheckState.OFF
    }

    fun countSelectedDescendants(dirPath: String, selectedDirs: List<String>): Int {
        val normTarget = normalizePath(dirPath)
        if (normTarget.isEmpty() || selectedDirs.isEmpty()) return 0
        return selectedDirs.count { isStrictDescendantPath(it, normTarget) }
    }

    fun toggleDirectorySelection(
        targetPath: String,
        selectedDirs: List<String>,
        siblingProvider: (parentPath: String) -> List<String>
    ): List<String> {
        val normTarget = normalizePath(targetPath)
        if (normTarget.isEmpty()) return selectedDirs
        val normSelected = selectedDirs
            .map { normalizePath(it) }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        val state = selectionStateOf(normTarget, normSelected)
        if (state == SyncFolderCheckState.OFF || state == SyncFolderCheckState.INDETERMINATE) {
            val filtered = normSelected.filterNot { isSameOrDescendantPath(it, normTarget) }
            return (filtered + normTarget).distinctBy { it.lowercase(Locale.ROOT) }
        }

        // state == ON:
        val exactIdx = normSelected.indexOfFirst { it.equals(normTarget, ignoreCase = true) }
        if (exactIdx >= 0) {
            return normSelected.toMutableList().apply { removeAt(exactIdx) }
        }

        // Covered by a strict ancestor -> split ancestor down to normTarget keeping siblings selected
        val ancestor = normSelected.firstOrNull { isStrictDescendantPath(normTarget, it) }
            ?: return normSelected

        val next = normSelected.toMutableList()
        next.removeAll { it.equals(ancestor, ignoreCase = true) }

        val relSegments = normTarget.substring(normalizePath(ancestor).length)
            .trimStart('/')
            .split('/')
            .filter { it.isNotBlank() }

        var cursor = normalizePath(ancestor)
        for (segment in relSegments) {
            val excludeChild = if (cursor == "/") "/$segment" else "$cursor/$segment"
            val siblings = siblingProvider(cursor)
                .map { normalizePath(it) }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase(Locale.ROOT) }
            for (sibling in siblings) {
                if (!sibling.equals(excludeChild, ignoreCase = true) &&
                    next.none { isSameOrDescendantPath(sibling, it) }
                ) {
                    next.add(sibling)
                }
            }
            cursor = excludeChild
        }

        return next.distinctBy { it.lowercase(Locale.ROOT) }
    }

    fun summarizeSelectedMedia(
        selectedDirs: List<String>,
        discoveredMediaFolders: List<LocalAlbumSyncFolder>
    ): Pair<Int, Long> {
        if (selectedDirs.isEmpty() || discoveredMediaFolders.isEmpty()) return 0 to 0L
        var count = 0
        var bytes = 0L
        for (folder in discoveredMediaFolders) {
            if (selectedDirs.any { sel -> isSameOrDescendantPath(folder.path, sel) }) {
                count += folder.itemCount
                bytes += folder.totalBytes
            }
        }
        return count to bytes
    }
}
