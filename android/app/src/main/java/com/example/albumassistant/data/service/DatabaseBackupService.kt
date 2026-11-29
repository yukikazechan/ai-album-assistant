package com.example.albumassistant.data.service

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.withTransaction
import com.example.albumassistant.BuildConfig
import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.local.entity.TaskEntity
import com.example.albumassistant.data.repository.ConfigRepository
import com.example.albumassistant.domain.model.isInternalPtMetaTag
import com.example.albumassistant.ui.screens.settings.AppConfig
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class BackupExportOptions(
    val includeTagRules: Boolean = true,
    val includeCustomSkills: Boolean = true,
    val includeAppConfig: Boolean = true,
    val sanitizeSecrets: Boolean = true,
    val includeTagOriginBackup: Boolean = true
)

data class BackupPreviewInfo(
    val version: Int,
    val appVersion: String,
    val exportedAt: String,
    val taskCount: Int,
    val imageCount: Int,
    val hasTagRules: Boolean,
    val customSkillCount: Int,
    val hasAppConfig: Boolean,
    val sanitized: Boolean,
    val originBackupCount: Int
)

data class BackupImportReport(
    val taskCount: Int,
    val imageCount: Int,
    val mergeMode: Boolean,
    val restoredSkillsCount: Int = 0,
    val restoredTagRules: Boolean = false,
    val restoredAppConfig: Boolean = false,
    val restoredOriginBackupCount: Int = 0
) {
    fun toSummaryText(): String {
        val modeLabel = if (mergeMode) "智能合并" else "完全覆盖"
        val extras = mutableListOf<String>()
        if (restoredTagRules) extras.add("标签体系")
        if (restoredSkillsCount > 0) extras.add("自定义技能 $restoredSkillsCount 个")
        if (restoredAppConfig) extras.add("应用配置")
        if (restoredOriginBackupCount > 0) extras.add("原标签备份 $restoredOriginBackupCount 条")
        val extraSuffix = if (extras.isNotEmpty()) "（含 ${extras.joinToString("、")}）" else ""
        return "$modeLabel 完成：任务 $taskCount 条，图片记录 $imageCount 条$extraSuffix"
    }
}

data class DatabaseBackupPayload(
    @SerializedName("version") val version: Int = 2,
    @SerializedName("appVersion") val appVersion: String = BuildConfig.VERSION_NAME,
    @SerializedName("exportedAt") val exportedAt: String = "",
    @SerializedName("sanitized") val sanitized: Boolean = true,
    @SerializedName("tasks") val tasks: List<TaskEntity> = emptyList(),
    @SerializedName("imageResults") val imageResults: List<ImageResultEntity> = emptyList(),
    @SerializedName("tagOriginBackup") val tagOriginBackup: Map<String, List<String>>? = null,
    @SerializedName("customSkills") val customSkills: List<AlbumSkill>? = null,
    @SerializedName("onnxTagRules") val onnxTagRules: OnnxTagRulesConfig? = null,
    @SerializedName("appConfig") val appConfig: AppConfig? = null
)

@Singleton
class DatabaseBackupService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val configRepository: ConfigRepository,
    private val skillStore: AlbumSkillStore
) {
    private val gson: Gson = Gson()
    private val prettyGson: Gson = GsonBuilder().setPrettyPrinting().create()

    companion object {
        private val PURE_GSON = Gson()

        /**
         * 导出脱敏：剔除 API Key、AList 密码/Token 等敏感凭据，确保备份可安全同步或分享。
         */
        fun sanitizeAppConfig(config: AppConfig): AppConfig {
            return config.copy(
                apiKey = "",
                alistPassword = "",
                alistToken = "",
                apiProfiles = config.apiProfiles.map { profile ->
                    profile.copy(apiKey = "")
                }
            )
        }

        /**
         * 恢复脱敏配置时保留本机已填的 API Key 与 AList 凭据，防止导入脱敏备份清空现有密钥。
         */
        fun mergeAppConfigPreservingLocalSecrets(
            current: AppConfig,
            imported: AppConfig,
            wasSanitized: Boolean
        ): AppConfig {
            if (!wasSanitized) return imported
            val localKeyById = current.apiProfiles
                .filter { it.safeApiKey.isNotBlank() }
                .associate { it.id to it.safeApiKey }
            val localKeyByEndpoint = current.apiProfiles
                .filter { it.safeApiKey.isNotBlank() }
                .associate { "${it.safeProvider}|${it.safeBaseUrl}" to it.safeApiKey }

            val mergedProfiles = imported.apiProfiles.map { profile ->
                if (profile.safeApiKey.isNotBlank()) {
                    profile
                } else {
                    val preserved = localKeyById[profile.id]
                        ?: localKeyByEndpoint["${profile.safeProvider}|${profile.safeBaseUrl}"]
                        ?: ""
                    profile.copy(apiKey = preserved)
                }
            }
            return imported.copy(
                apiKey = imported.apiKey.ifBlank { current.apiKey },
                alistPassword = imported.alistPassword.ifBlank { current.alistPassword },
                alistToken = imported.alistToken.ifBlank { current.alistToken },
                apiProfiles = mergedProfiles,
                lastRunVersionCode = maxOf(current.lastRunVersionCode, imported.lastRunVersionCode)
            )
        }

        /**
         * 同 MD5 冲突归一化：统一采用“最新有效记录（processedAt DESC）”的标签元数据。
         */
        fun normalizeByMd5Latest(results: List<ImageResultEntity>): List<ImageResultEntity> {
            if (results.isEmpty()) return results

            val latestByMd5 = results
                .filter { !it.md5.isNullOrBlank() && (it.status == "completed" || it.status == "success") }
                .groupBy { it.md5!! }
                .mapValues { (_, list) ->
                    list.maxWithOrNull(
                        compareBy<ImageResultEntity> { it.processedAt ?: "" }
                            .thenBy { it.id }
                    )
                }

            return results.map { row ->
                val md5 = row.md5
                val canon = if (!md5.isNullOrBlank()) latestByMd5[md5] else null
                if (canon == null) row
                else row.copy(
                    status = canon.status,
                    category = canon.category,
                    subcategory = canon.subcategory,
                    tagsJson = canon.tagsJson,
                    description = canon.description,
                    confidence = canon.confidence,
                    nsfw = canon.nsfw,
                    organized = row.organized || canon.organized
                )
            }
        }

        /**
         * 智能合并图片记录：按 imagePath 合并，优先保留有效已打标记录及较新 processedAt；最后做 MD5 归一化。
         */
        fun mergeImageResults(
            existing: List<ImageResultEntity>,
            incoming: List<ImageResultEntity>
        ): List<ImageResultEntity> {
            val byPath = LinkedHashMap<String, ImageResultEntity>(existing.size + incoming.size)
            existing.forEach { byPath[it.imagePath] = it }
            incoming.forEach { candidate ->
                val prev = byPath[candidate.imagePath]
                if (prev == null || shouldReplaceResult(prev, candidate)) {
                    byPath[candidate.imagePath] = candidate
                }
            }
            return normalizeByMd5Latest(byPath.values.toList())
        }

        private fun shouldReplaceResult(prev: ImageResultEntity, candidate: ImageResultEntity): Boolean {
            val prevValid = prev.status == "completed" || prev.status == "success"
            val candValid = candidate.status == "completed" || candidate.status == "success"
            if (candValid && !prevValid) return true
            if (prevValid && !candValid) return false
            val prevTs = prev.processedAt.orEmpty()
            val candTs = candidate.processedAt.orEmpty()
            return candTs >= prevTs
        }

        /**
         * 智能合并任务列表：按 id 合并，同 ID 取进度更靠后或启动更晚的记录。
         */
        fun mergeTasks(existing: List<TaskEntity>, incoming: List<TaskEntity>): List<TaskEntity> {
            val byId = LinkedHashMap<String, TaskEntity>(existing.size + incoming.size)
            existing.forEach { byId[it.id] = it }
            incoming.forEach { cand ->
                val prev = byId[cand.id]
                if (prev == null || cand.processed >= prev.processed || cand.startTime.orEmpty() >= prev.startTime.orEmpty()) {
                    byId[cand.id] = cand
                }
            }
            return byId.values.toList()
        }

        fun escapeCsvCell(value: String?): String {
            val raw = (value ?: "").replace("\r\n", "\n").replace("\r", "\n")
            val mustQuote = raw.contains(',') || raw.contains('"') || raw.contains('\n')
            return if (mustQuote) "\"${raw.replace("\"", "\"\"")}\"" else raw
        }

        /**
         * 生成 Excel 兼容的 UTF-8 BOM CSV 表格内容。
         */
        fun buildCsvContent(images: List<ImageResultEntity>): String {
            val sb = StringBuilder(images.size * 128 + 256)
            sb.append('\uFEFF') // UTF-8 BOM，确保 Windows Excel 直接打开中文不乱码
            sb.append("图片路径,文件名,来源,状态,主分类,子分类,标签,画面描述,NSFW,置信度,已整理,MD5,处理时间\n")
            images.forEach { img ->
                val fileName = img.imagePath.substringAfterLast('/')
                val source = if (img.imagePath.startsWith("alist://")) "AList网盘" else "本地存储"
                val tags = parseVisibleTags(img.tagsJson).joinToString(" | ")
                val nsfwText = img.nsfw?.let { String.format(Locale.US, "%.2f", it) } ?: ""
                val confText = String.format(Locale.US, "%.2f", img.confidence)
                val row = listOf(
                    img.imagePath,
                    fileName,
                    source,
                    img.status,
                    img.category.orEmpty(),
                    img.subcategory.orEmpty(),
                    tags,
                    img.description.orEmpty(),
                    nsfwText,
                    confText,
                    if (img.organized) "是" else "否",
                    img.md5.orEmpty(),
                    img.processedAt.orEmpty()
                ).joinToString(",") { escapeCsvCell(it) }
                sb.append(row).append('\n')
            }
            return sb.toString()
        }

        /**
         * 生成结构化 Markdown 相册分析报告（适合归档到 Notion / Obsidian 或分享）。
         */
        fun buildMarkdownReport(
            images: List<ImageResultEntity>,
            tasks: List<TaskEntity>,
            exportedAt: String
        ): String {
            val labeled = images.filter { it.status == "completed" || it.status == "success" }
            val localCount = labeled.count { !it.imagePath.startsWith("alist://") }
            val alistCount = labeled.size - localCount
            val organizedCount = labeled.count { it.organized }
            val unorganizedCount = labeled.size - organizedCount
            val nsfwCount = labeled.count { (it.nsfw ?: 0f) >= 0.7f }

            val categoryCounts = labeled
                .mapNotNull { it.category?.trim()?.takeIf { c -> c.isNotEmpty() } }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }

            val tagCounts = linkedMapOf<String, Int>()
            labeled.forEach { img ->
                parseVisibleTags(img.tagsJson).forEach { tag ->
                    tagCounts[tag] = (tagCounts[tag] ?: 0) + 1
                }
            }
            val topTags = tagCounts.entries.sortedByDescending { it.value }.take(20)

            val duplicateGroups = labeled
                .filter { !it.md5.isNullOrBlank() }
                .groupBy { it.md5!! }
                .filter { it.value.size > 1 }
                .entries
                .sortedByDescending { it.value.size }

            val unorganizedFolders = labeled
                .filter { !it.organized }
                .groupBy { it.imagePath.substringBeforeLast('/', it.imagePath) }
                .entries
                .sortedByDescending { it.value.size }
                .take(15)

            return buildString {
                appendLine("# AI 相册助手 · 全库分析报告")
                appendLine()
                appendLine("> 导出时间：$exportedAt · 版本：v${BuildConfig.VERSION_NAME}")
                appendLine()
                appendLine("## 1. 全库概览")
                appendLine()
                appendLine("| 指标 | 数值 |")
                appendLine("| :--- | ---: |")
                appendLine("| 已打标图片 | ${labeled.size} 张（本地 $localCount · AList $alistCount） |")
                appendLine("| 已整理归档 | $organizedCount 张 |")
                appendLine("| 待整理图片 | $unorganizedCount 张 |")
                appendLine("| 主分类总数 | ${categoryCounts.size} 个 |")
                appendLine("| 敏感图（NSFW ≥ 0.7） | $nsfwCount 张 |")
                appendLine("| MD5 重复图组 | ${duplicateGroups.size} 组（冗余 ${duplicateGroups.sumOf { it.value.size - 1 }} 张） |")
                appendLine("| 历史任务记录 | ${tasks.size} 条 |")
                appendLine()
                appendLine("## 2. 主分类分布（Top 15）")
                appendLine()
                if (categoryCounts.isEmpty()) {
                    appendLine("暂无已分类图片。")
                } else {
                    appendLine("| 排名 | 主分类 | 图片数 | 占比 |")
                    appendLine("| :---: | :--- | ---: | ---: |")
                    categoryCounts.take(15).forEachIndexed { idx, (cat, count) ->
                        val pct = if (labeled.isNotEmpty()) count * 100.0 / labeled.size else 0.0
                        appendLine("| ${idx + 1} | $cat | $count | ${String.format(Locale.US, "%.1f%%", pct)} |")
                    }
                }
                appendLine()
                appendLine("## 3. 高频标签（Top 20）")
                appendLine()
                if (topTags.isEmpty()) {
                    appendLine("暂无标签数据。")
                } else {
                    appendLine(topTags.joinToString(" · ") { "`#${it.key}` (${it.value})" })
                }
                appendLine()
                appendLine("## 4. 待整理目录汇总（Top 15）")
                appendLine()
                if (unorganizedFolders.isEmpty()) {
                    appendLine("所有已打标图片均已完成整理归档。")
                } else {
                    appendLine("| 目录 | 待整理数 |")
                    appendLine("| :--- | ---: |")
                    unorganizedFolders.forEach { (dir, list) ->
                        appendLine("| `$dir` | ${list.size} 张 |")
                    }
                }
                if (duplicateGroups.isNotEmpty()) {
                    appendLine()
                    appendLine("## 5. 重复图片分组（Top 15）")
                    appendLine()
                    duplicateGroups.take(15).forEachIndexed { idx, (md5, list) ->
                        appendLine("${idx + 1}. **MD5 `${md5.take(12)}...`**（共 ${list.size} 份）")
                        list.take(4).forEach { item ->
                            appendLine("   - `${item.imagePath}`")
                        }
                    }
                }
            }
        }

        private fun parseVisibleTags(tagsJson: String?): List<String> {
            if (tagsJson.isNullOrBlank()) return emptyList()
            return runCatching {
                PURE_GSON.fromJson(tagsJson, Array<String>::class.java)
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() && !isInternalPtMetaTag(it) }
                    ?.distinct()
                    ?: emptyList()
            }.getOrDefault(emptyList())
        }
    }

    private fun originBackupFile(): File = File(context.filesDir, "tag_origin_backup.json")

    private fun readOriginBackup(): Map<String, List<String>> {
        val f = originBackupFile()
        if (!f.exists()) return emptyMap()
        return runCatching {
            val type = object : TypeToken<Map<String, List<String>>>() {}.type
            gson.fromJson<Map<String, List<String>>>(f.readText(Charsets.UTF_8), type) ?: emptyMap()
        }.getOrDefault(emptyMap())
    }

    private fun writeOriginBackup(map: Map<String, List<String>>) {
        runCatching {
            val file = originBackupFile()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(gson.toJson(map), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun defaultBackupFile(format: String = "json"): File {
        val dir = File(context.getExternalFilesDir(null), "backup")
        if (!dir.exists()) dir.mkdirs()
        val ext = if (format.equals("db", ignoreCase = true)) "db" else "json"
        return File(dir, "album_assistant_db_backup.$ext")
    }

    suspend fun buildBackupPayload(options: BackupExportOptions = BackupExportOptions()): DatabaseBackupPayload =
        withContext(Dispatchers.IO) {
            val taskDao = database.taskDao()
            val imageDao = database.imageResultDao()
            val (tasks, images) = database.withTransaction {
                taskDao.getAllTasksList() to imageDao.getAllImages()
            }
            val config = if (options.includeAppConfig || options.includeTagRules) {
                configRepository.loadConfig()
            } else null

            val exportedConfig = if (options.includeAppConfig && config != null) {
                if (options.sanitizeSecrets) sanitizeAppConfig(config) else config
            } else null

            val exportedTagRules = if (options.includeTagRules && config != null) {
                config.onnxTagRules
            } else null

            val exportedSkills = if (options.includeCustomSkills) {
                skillStore.listCustomSkills()
            } else null

            val exportedOrigin = if (options.includeTagOriginBackup) {
                readOriginBackup().takeIf { it.isNotEmpty() }
            } else null

            DatabaseBackupPayload(
                version = 2,
                appVersion = BuildConfig.VERSION_NAME,
                exportedAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date()),
                sanitized = options.sanitizeSecrets,
                tasks = tasks,
                imageResults = images,
                tagOriginBackup = exportedOrigin,
                customSkills = exportedSkills,
                onnxTagRules = exportedTagRules,
                appConfig = exportedConfig
            )
        }

    suspend fun exportToLocal(
        file: File = defaultBackupFile(),
        options: BackupExportOptions = BackupExportOptions()
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildBackupPayload(options)
            file.parentFile?.mkdirs()
            file.writeText(prettyGson.toJson(payload), Charsets.UTF_8)
            file
        }
    }

    suspend fun exportToUri(
        uri: Uri,
        options: BackupExportOptions = BackupExportOptions()
    ): Result<BackupPreviewInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildBackupPayload(options)
            val json = prettyGson.toJson(payload)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("无法写入目标文件（请检查授权）")
            previewFromPayload(payload)
        }
    }

    suspend fun exportCsvToFile(file: File): Result<Pair<File, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val images = database.imageResultDao().getAllImages()
            file.parentFile?.mkdirs()
            file.writeText(buildCsvContent(images), Charsets.UTF_8)
            file to images.size
        }
    }

    suspend fun exportCsvToUri(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val images = database.imageResultDao().getAllImages()
            val csv = buildCsvContent(images)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(csv.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("无法写入 CSV 文件")
            images.size
        }
    }

    suspend fun exportMarkdownReportToFile(file: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val images = database.imageResultDao().getAllImages()
            val tasks = database.taskDao().getAllTasksList()
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            file.parentFile?.mkdirs()
            file.writeText(buildMarkdownReport(images, tasks, ts), Charsets.UTF_8)
            file
        }
    }

    suspend fun exportMarkdownReportToUri(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val images = database.imageResultDao().getAllImages()
            val tasks = database.taskDao().getAllTasksList()
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            val md = buildMarkdownReport(images, tasks, ts)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(md.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("无法写入 Markdown 报告文件")
        }
    }

    suspend fun inspectBackupJson(json: String): Result<BackupPreviewInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = gson.fromJson(json, DatabaseBackupPayload::class.java)
                ?: error("备份 JSON 格式无效")
            previewFromPayload(payload)
        }
    }

    private fun previewFromPayload(payload: DatabaseBackupPayload): BackupPreviewInfo {
        return BackupPreviewInfo(
            version = payload.version,
            appVersion = payload.appVersion.ifBlank { if (payload.version >= 2) "2.0.0" else "1.x" },
            exportedAt = payload.exportedAt.ifBlank { "未知时间" },
            taskCount = payload.tasks.size,
            imageCount = payload.imageResults.size,
            hasTagRules = payload.onnxTagRules != null,
            customSkillCount = payload.customSkills?.size ?: 0,
            hasAppConfig = payload.appConfig != null,
            sanitized = payload.sanitized,
            originBackupCount = payload.tagOriginBackup?.size ?: 0
        )
    }

    suspend fun exportDbFileToLocal(file: File = defaultBackupFile("db")): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            val temporary = File.createTempFile("album-snapshot-", ".db", file.parentFile)
            try {
                database.withTransaction {
                    val source = database.openHelper.readableDatabase
                    SQLiteDatabase.openOrCreateDatabase(temporary, null).use { target ->
                        target.beginTransaction()
                        try {
                            val definitions = mutableListOf<String>()
                            source.query("SELECT sql FROM sqlite_master WHERE type IN ('table','index') AND sql IS NOT NULL AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata' ORDER BY CASE type WHEN 'table' THEN 0 ELSE 1 END").use { c ->
                                while (c.moveToNext()) definitions.add(c.getString(0))
                            }
                            definitions.forEach { target.execSQL(it) }
                            for (table in listOf("tasks", "image_results", "room_master_table")) {
                                source.query("SELECT * FROM `$table`").use { c ->
                                    while (c.moveToNext()) {
                                        val values = android.content.ContentValues()
                                        for (i in 0 until c.columnCount) {
                                            val name = c.getColumnName(i)
                                            when (c.getType(i)) {
                                                android.database.Cursor.FIELD_TYPE_NULL -> values.putNull(name)
                                                android.database.Cursor.FIELD_TYPE_INTEGER -> values.put(name, c.getLong(i))
                                                android.database.Cursor.FIELD_TYPE_FLOAT -> values.put(name, c.getDouble(i))
                                                android.database.Cursor.FIELD_TYPE_BLOB -> values.put(name, c.getBlob(i))
                                                else -> values.put(name, c.getString(i))
                                            }
                                        }
                                        target.insertOrThrow(table, null, values)
                                    }
                                }
                            }
                            target.version = source.version
                            target.setTransactionSuccessful()
                        } finally { target.endTransaction() }
                    }
                }
                check(isDbIntegrityOk(temporary)) { "导出数据库校验失败" }
                temporary.copyTo(file, overwrite = true)
            } finally { temporary.delete() }
            file
        }
    }

    suspend fun importFromLocal(
        file: File = defaultBackupFile(),
        mergeMode: Boolean = true,
        restoreExtras: Boolean = true
    ): Result<BackupImportReport> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists()) error("备份文件不存在: ${file.absolutePath}")
            if (file.extension.equals("db", ignoreCase = true)) {
                return@runCatching restoreDbFileFromLocalDetailed(file, mergeMode = mergeMode)
            }
            val json = file.readText(Charsets.UTF_8)
            importFromJsonDetailed(json, mergeMode = mergeMode, restoreExtras = restoreExtras)
        }
    }

    suspend fun importFromUri(
        uri: Uri,
        mergeMode: Boolean = true,
        restoreExtras: Boolean = true
    ): Result<BackupImportReport> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取所选备份文件")
            val isSqliteHeader = rawBytes.size >= 16 &&
                String(rawBytes, 0, 15, Charsets.US_ASCII) == "SQLite format 3"
            if (isSqliteHeader) {
                val tmp = File.createTempFile("restore-import-", ".db", context.cacheDir)
                try {
                    tmp.writeBytes(rawBytes)
                    return@runCatching restoreDbFileFromLocalDetailed(tmp, mergeMode = mergeMode)
                } finally {
                    tmp.delete()
                }
            }
            val json = String(rawBytes, Charsets.UTF_8).removePrefix("\uFEFF")
            importFromJsonDetailed(json, mergeMode = mergeMode, restoreExtras = restoreExtras)
        }
    }

    suspend fun restoreDbFileFromLocal(
        file: File = defaultBackupFile("db"),
        mergeMode: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            restoreDbFileFromLocalDetailed(file, mergeMode = mergeMode)
            true
        }.getOrDefault(false)
    }

    suspend fun restoreDbFileFromLocalDetailed(
        file: File = defaultBackupFile("db"),
        mergeMode: Boolean = false
    ): BackupImportReport = withContext(Dispatchers.IO) {
        check(isDbIntegrityOk(file)) { "备份数据库损坏或不是有效的 SQLite 文件" }
        val payload = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { source ->
            check(source.version == database.openHelper.readableDatabase.version) {
                "备份数据库版本不兼容（备份 v${source.version} ≠ 当前 v${database.openHelper.readableDatabase.version}）"
            }
            fun <T> readRows(table: String, type: Class<T>): List<T> {
                val rows = mutableListOf<T>()
                source.rawQuery("SELECT * FROM `$table`", null).use { c ->
                    while (c.moveToNext()) {
                        val obj = com.google.gson.JsonObject()
                        for (i in 0 until c.columnCount) {
                            val name = c.getColumnName(i)
                            when {
                                c.isNull(i) -> obj.add(name, com.google.gson.JsonNull.INSTANCE)
                                name == "organized" -> obj.addProperty(name, c.getInt(i) != 0)
                                c.getType(i) == android.database.Cursor.FIELD_TYPE_INTEGER -> obj.addProperty(name, c.getLong(i))
                                c.getType(i) == android.database.Cursor.FIELD_TYPE_FLOAT -> obj.addProperty(name, c.getDouble(i))
                                else -> obj.addProperty(name, c.getString(i))
                            }
                        }
                        rows.add(gson.fromJson(obj, type))
                    }
                }
                return rows
            }
            DatabaseBackupPayload(
                version = 1,
                exportedAt = "",
                tasks = readRows("tasks", TaskEntity::class.java),
                imageResults = readRows("image_results", ImageResultEntity::class.java)
            )
        }
        importFromJsonDetailed(gson.toJson(payload), mergeMode = mergeMode, restoreExtras = false)
    }

    private fun isDbIntegrityOk(dbFile: File): Boolean {
        if (!dbFile.exists()) return false
        return runCatching {
            SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            ).use { db ->
                db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                    if (!cursor.moveToFirst()) return false
                    val result = cursor.getString(0)
                    result.equals("ok", ignoreCase = true)
                }
            }
        }.getOrDefault(false)
    }

    suspend fun importFromJson(json: String): Pair<Int, Int> {
        val report = importFromJsonDetailed(json, mergeMode = false, restoreExtras = true)
        return report.taskCount to report.imageCount
    }

    suspend fun importFromJsonDetailed(
        json: String,
        mergeMode: Boolean = true,
        restoreExtras: Boolean = true
    ): BackupImportReport = withContext(Dispatchers.IO) {
        val cleanJson = json.removePrefix("\uFEFF")
        val payload = gson.fromJson(cleanJson, DatabaseBackupPayload::class.java)
            ?: error("备份文件格式错误")

        val taskDao = database.taskDao()
        val imageDao = database.imageResultDao()

        val (finalTasks, finalResults) = database.withTransaction {
            val nextTasks: List<TaskEntity>
            val nextResults: List<ImageResultEntity>
            if (mergeMode) {
                val existingTasks = taskDao.getAllTasksList()
                val existingImages = imageDao.getAllImages()
                nextTasks = mergeTasks(existingTasks, payload.tasks)
                nextResults = mergeImageResults(existingImages, payload.imageResults)
            } else {
                nextTasks = payload.tasks
                nextResults = normalizeByMd5Latest(payload.imageResults)
            }
            imageDao.deleteAllResults()
            taskDao.deleteAll()
            if (nextTasks.isNotEmpty()) taskDao.insertAll(nextTasks)
            if (nextResults.isNotEmpty()) imageDao.insertAll(nextResults)
            nextTasks to nextResults
        }

        var restoredSkills = 0
        var restoredTagRules = false
        var restoredAppConfig = false
        var restoredOriginCount = 0

        if (restoreExtras) {
            // 1. 恢复自定义 AI 技能
            payload.customSkills?.takeIf { it.isNotEmpty() }?.let { skills ->
                val existingCustom = skillStore.listCustomSkills()
                if (mergeMode) {
                    val existingIds = existingCustom.map { it.id }.toSet()
                    skills.forEach { s ->
                        if (s.id !in existingIds) {
                            skillStore.saveCustomSkill(s.copy(isBuiltIn = false))
                            restoredSkills++
                        }
                    }
                } else {
                    existingCustom.forEach { skillStore.deleteCustomSkill(it.id) }
                    skills.forEach { s ->
                        skillStore.saveCustomSkill(s.copy(isBuiltIn = false))
                        restoredSkills++
                    }
                }
            }

            // 2. 恢复配置与标签体系（支持脱敏配置保留本机密钥）
            val currentCfg = configRepository.loadConfig()
            var nextCfg = currentCfg
            if (payload.appConfig != null) {
                nextCfg = mergeAppConfigPreservingLocalSecrets(
                    current = currentCfg,
                    imported = payload.appConfig,
                    wasSanitized = payload.sanitized
                )
                restoredAppConfig = true
            }
            if (payload.onnxTagRules != null) {
                val mergedRules = if (mergeMode) {
                    payload.onnxTagRules.copy(
                        customAliases = currentCfg.onnxTagRules.customAliases + payload.onnxTagRules.customAliases,
                        sharedCategories = (currentCfg.onnxTagRules.sharedCategories.orEmpty() +
                            payload.onnxTagRules.sharedCategories.orEmpty()).distinct().takeIf { it.isNotEmpty() },
                        sharedTagPool = (currentCfg.onnxTagRules.sharedTagPool.orEmpty() +
                            payload.onnxTagRules.sharedTagPool.orEmpty()).distinct().take(128).takeIf { it.isNotEmpty() }
                    )
                } else {
                    payload.onnxTagRules
                }
                nextCfg = nextCfg.copy(onnxTagRules = mergedRules)
                restoredTagRules = true
            }
            if (restoredAppConfig || restoredTagRules) {
                configRepository.saveConfig(nextCfg)
            }

            // 3. 恢复原标签还原备份映射
            payload.tagOriginBackup?.takeIf { it.isNotEmpty() }?.let { incomingOrigin ->
                val mergedOrigin = if (mergeMode) {
                    val existing = readOriginBackup().toMutableMap()
                    incomingOrigin.forEach { (k, v) -> existing.putIfAbsent(k, v) }
                    existing
                } else {
                    incomingOrigin
                }
                writeOriginBackup(mergedOrigin)
                restoredOriginCount = incomingOrigin.size
            }
        }

        BackupImportReport(
            taskCount = finalTasks.size,
            imageCount = finalResults.size,
            mergeMode = mergeMode,
            restoredSkillsCount = restoredSkills,
            restoredTagRules = restoredTagRules,
            restoredAppConfig = restoredAppConfig,
            restoredOriginBackupCount = restoredOriginCount
        )
    }

    suspend fun exportAsJsonText(options: BackupExportOptions = BackupExportOptions()): String =
        withContext(Dispatchers.IO) {
            prettyGson.toJson(buildBackupPayload(options))
        }
}
