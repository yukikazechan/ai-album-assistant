package com.example.albumassistant.data.service

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class ProgressCountingRequestBody(
    private val file: File,
    private val contentType: MediaType,
    private val onProgress: ((writtenBytes: Long, totalBytes: Long) -> Unit)? = null,
    private val isCancelled: () -> Boolean = { false },
    private val throttleMs: Long = 150L
) : RequestBody() {
    override fun contentType(): MediaType = contentType
    override fun contentLength(): Long = file.length().coerceAtLeast(0L)

    override fun writeTo(sink: BufferedSink) {
        val total = contentLength()
        var written = 0L
        val throttleNs = throttleMs.coerceAtLeast(1L) * 1_000_000L
        var lastReportNs = System.nanoTime()
        onProgress?.invoke(0L, total)
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                if (isCancelled() || Thread.currentThread().isInterrupted) {
                    throw IOException("上传已取消")
                }
                val read = input.read(buffer)
                if (read == -1) break
                sink.write(buffer, 0, read)
                written += read
                if (onProgress != null) {
                    val now = System.nanoTime()
                    if (now - lastReportNs >= throttleNs || written >= total) {
                        lastReportNs = now
                        onProgress.invoke(written, total)
                    }
                }
            }
        }
        onProgress?.invoke(written, total)
    }
}

/** AList writes report success only after the remote task and destination are confirmed. */
class AlistFileOperations(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build(),
    private val pollDelayMs: Long = 1000,
    private val maxPolls: Int = 120
) {
    private class ApiError(val code: Int, val serverMessage: String, endpoint: String): IOException("AList $endpoint：$serverMessage（$code）")
    private fun path(value: String): String = "/" + value.removePrefix("alist://").trim('/').replace(Regex("/{2,}"), "/")

    private fun encodeHeaderPath(rawPath: String): String {
        val norm = path(rawPath)
        if (norm == "/") return "/"
        return "/" + norm.trimStart('/').split('/').filter { it.isNotEmpty() }.joinToString("/") { seg ->
            java.net.URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
    }

    private suspend fun request(server: String, token: String?, endpoint: String, body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val req = Request.Builder().url(server.trimEnd('/') + endpoint)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
        if (!token.isNullOrBlank()) req.header("Authorization", token.trim())
        client.newCall(req.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JsonParser().parse(text).asJsonObject }.getOrNull()
                ?: throw IOException("AList $endpoint 返回无效内容（HTTP ${response.code}）")
            val code = json.get("code")?.asInt ?: response.code
            if (!response.isSuccessful || code != 200) throw ApiError(code, json.get("message")?.asString ?: "请求失败", endpoint)
            currentCoroutineContext().ensureActive()
            json
        }
    }

    suspend fun mkdir(server: String, token: String?, directory: String): Boolean {
        val raw = path(directory)
        if (raw == "/") return true
        try {
            request(server, token, "/api/fs/mkdir", JsonObject().apply { addProperty("path", raw) })
        } catch (error: IOException) {
            if (error is ApiError && error.serverMessage.contains("storage not found", ignoreCase = true)) {
                throw IOException("目标目录没有对应的 AList 存储：$raw\n请先在相册中进入照片所在的 AList 存储目录，再开始分类。输出子目录留空，或填写目录名（如：分类测试）。已有标签可用“仅整理”重试。\n服务端：${error.message}", error)
            }
            val info = runCatching { request(server, token, "/api/fs/get", JsonObject().apply { addProperty("path", raw) }) }.getOrNull()
            currentCoroutineContext().ensureActive()
            if (info?.getAsJsonObject("data")?.get("is_dir")?.asBoolean != true) throw error
        }
        return true
    }

    /** Prepare the actual output roots once, before spending requests on image analysis. */
    suspend fun prepareOutputDirectories(server: String, token: String?, sourcePaths: List<String>, configuredRoot: String, currentDirectory: String? = null) {
        val roots = sourcePaths.filter { it.startsWith("alist://") }
            .map { com.example.albumassistant.domain.model.remoteAlbumRoot(it, configuredRoot, currentDirectory) }.distinct()
        for (root in roots) {
            try {
                mkdir(server, token, root)
            } catch (e: IOException) {
                throw IOException("输出目录检查未通过，本次尚未开始分析图片。\n${e.message}", e)
            }
        }
    }

    suspend fun transfer(server: String, token: String?, source: String, destination: String, name: String, move: Boolean): Boolean {
        val src = path(source)
        val dst = path(destination)
        require(src != dst) { "源目录与目标目录相同，请选择其他目录" }
        require(name.isNotBlank() && '/' !in name && name != "." && name != "..") { "无效文件名" }
        mkdir(server, token, dst)
        val reply = request(server, token, if (move) "/api/fs/move" else "/api/fs/copy", JsonObject().apply {
            addProperty("src_dir", src)
            addProperty("dst_dir", dst)
            add("names", JsonArray().apply { add(name) })
        })
        val data = reply.get("data")?.takeUnless { it.isJsonNull }?.asJsonObject
        val tasks = data?.getAsJsonArray("tasks") ?: JsonArray()
        for (entry in tasks) {
            val task = entry.asJsonObject
            val id = task.get("id")?.asString ?: throw IOException("AList 返回任务但缺少任务编号")
            var state = task.get("state")?.asInt ?: 0
            var last = task
            var attempts = 0
            while (state != 2 && attempts++ < maxPolls) {
                if (state == 4 || state == 7) throw IOException("AList 复制任务失败：${last.get("error")?.asString.orEmpty().ifBlank { "任务已取消或失败" }}")
                delay(pollDelayMs)
                val encoded = java.net.URLEncoder.encode(id, "UTF-8")
                val status = try {
                    request(server, token, "/api/task/copy/info?tid=$encoded", JsonObject())
                } catch (e: ApiError) {
                    if (e.code != 404) throw e
                    request(server, token, "/api/admin/task/copy/info?tid=$encoded", JsonObject())
                }
                last = status.getAsJsonObject("data") ?: throw IOException("AList 任务状态为空")
                state = last.get("state")?.asInt ?: throw IOException("AList 任务缺少状态")
            }
            if (state == 4 || state == 7) throw IOException("AList 复制任务失败：${last.get("error")?.asString.orEmpty().ifBlank { "任务已取消或失败" }}")
            if (state != 2) throw IOException("AList 后台复制尚未完成，请在 AList 检查任务；本次未标记为已整理")
        }
        // Refresh the server's directory cache before checking the destination.
        val listing = request(server, token, "/api/fs/list", JsonObject().apply {
            addProperty("path", dst); addProperty("refresh", true); addProperty("per_page", 0)
        })
        val found = listing.getAsJsonObject("data")?.getAsJsonArray("content")?.firstOrNull { it.asJsonObject.get("name")?.asString == name }
        if (found == null) throw IOException("AList 已接受请求，但目标目录未找到 $name；请检查服务端任务与存储状态")
        if (tasks.size() > 0 && found.asJsonObject.get("is_dir")?.asBoolean == true) {
            throw IOException("AList 目录复制包含后台子任务，请在服务端确认全部完成；本次未标记为完成")
        }
        if (move) {
            val remaining = request(server, token, "/api/fs/list", JsonObject().apply {
                addProperty("path", src); addProperty("refresh", true); addProperty("per_page", 0)
            }).getAsJsonObject("data")?.getAsJsonArray("content")
            if (remaining == null || remaining.any { it.asJsonObject.get("name")?.asString == name })
                throw IOException("目标文件已出现，但源文件仍存在或无法确认，尚不能认定移动完成")
        }
        return true
    }

    /**
     * 删除 AList 目录下的文件或子文件夹（POST /api/fs/remove），并刷新目录二次确认已移除。
     */
    suspend fun remove(server: String, token: String?, directory: String, names: List<String>): Boolean {
        val dir = path(directory)
        val validNames = names.map { it.trim() }.filter { it.isNotBlank() && '/' !in it && it != "." && it != ".." }.distinct()
        require(validNames.isNotEmpty()) { "无效删除文件名" }
        request(server, token, "/api/fs/remove", JsonObject().apply {
            addProperty("dir", dir)
            add("names", JsonArray().apply { validNames.forEach { add(it) } })
        })
        val listing = request(server, token, "/api/fs/list", JsonObject().apply {
            addProperty("path", dir); addProperty("refresh", true); addProperty("per_page", 0)
        })
        val content = listing.getAsJsonObject("data")?.getAsJsonArray("content")
        if (content != null) {
            val stillPresent = validNames.filter { target ->
                content.any { it.asJsonObject.get("name")?.asString == target }
            }
            if (stillPresent.isNotEmpty()) {
                throw IOException("AList 已接受删除请求，但 ${stillPresent.joinToString("、")} 仍在目录中，请检查网盘写入/删除权限")
            }
        }
        return true
    }

    /**
     * 流式上传本机文件到 AList 指定目录（PUT /api/fs/put，零整文件堆内存拷贝，支持 HTTP/1.1 大文件稳健传输、字节进度回调与后台上传任务轮询）。
     */
    suspend fun uploadFile(
        server: String,
        token: String?,
        remoteDir: String,
        localFile: File,
        remoteName: String = localFile.name,
        onProgress: ((writtenBytes: Long, totalBytes: Long) -> Unit)? = null,
        onServerTaskProgress: ((percent: Float) -> Unit)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        require(localFile.exists() && localFile.isFile) { "本地源文件不存在：${localFile.absolutePath}" }
        require(remoteName.isNotBlank() && '/' !in remoteName && remoteName != "." && remoteName != "..") { "无效目标文件名" }

        val dst = path(remoteDir)
        if (dst == "/") {
            throw IOException("无法直接上传到 AList 根目录，请先进入具体的网盘存储目录再粘贴")
        }
        mkdir(server, token, dst)

        val fileSize = localFile.length().coerceAtLeast(0L)
        val useHttp1Upload = fileSize >= 8L * 1024L * 1024L
        val isLargeFile = fileSize >= 16L * 1024L * 1024L
        val fullRemotePath = "$dst/$remoteName".replace(Regex("/{2,}"), "/")
        val encodedHeader = encodeHeaderPath(fullRemotePath)
        val coroutineJob = currentCoroutineContext()[Job]
        val requestBody = ProgressCountingRequestBody(
            file = localFile,
            contentType = "application/octet-stream".toMediaType(),
            onProgress = onProgress,
            isCancelled = { coroutineJob?.isActive == false }
        )
        val reqBuilder = Request.Builder()
            .url(server.trimEnd('/') + "/api/fs/put")
            .header("File-Path", encodedHeader)
            .header("As-Task", if (isLargeFile) "true" else "false")
            .put(requestBody)
        if (!token.isNullOrBlank()) {
            reqBuilder.header("Authorization", token.trim())
        }

        // 大文件（>= 8MB）强制走 HTTP/1.1 并关闭自动重发，规避反代/Cloudflare/Go HTTP/2 的 RST_STREAM(CANCEL) 与 connection closed
        val uploadClient = if (useHttp1Upload) {
            client.newBuilder()
                .protocols(listOf(Protocol.HTTP_1_1))
                .retryOnConnectionFailure(false)
                .connectTimeout(45, TimeUnit.SECONDS)
                .readTimeout(600, TimeUnit.SECONDS)
                .writeTimeout(600, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.SECONDS)
                .build()
        } else {
            client
        }

        val call = uploadClient.newCall(reqBuilder.build())
        val cancelHandle = coroutineJob?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        val reply = try {
            call.execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (response.code == 413) {
                    throw IOException("HTTP 413：单文件体积超过服务端反代网关上限（当前 AList 接口不支持分片断点上传）")
                }
                val json = runCatching { JsonParser().parse(text).asJsonObject }.getOrNull()
                    ?: throw IOException("AList /api/fs/put 返回无效内容（HTTP ${response.code}）")
                val code = json.get("code")?.asInt ?: response.code
                if (!response.isSuccessful || code != 200) {
                    throw ApiError(code, json.get("message")?.asString ?: "上传失败", "/api/fs/put")
                }
                json
            }
        } finally {
            cancelHandle?.dispose()
        }

        // 若服务端启用了异步上传任务，轮询直到上传完成（大文件放宽轮询上限以等待网盘后端转存）
        val effectiveMaxPolls = if (isLargeFile && pollDelayMs > 0L) maxOf(maxPolls, 1800) else maxPolls
        val taskObj = reply.get("data")?.takeUnless { it.isJsonNull }?.asJsonObject
            ?.get("task")?.takeUnless { it.isJsonNull }?.asJsonObject
        val taskId = taskObj?.get("id")?.asString?.takeIf { it.isNotBlank() }
        if (taskId != null && taskObj != null) {
            var state = taskObj.get("state")?.asInt ?: 0
            var last: JsonObject = taskObj
            var attempts = 0
            taskObj.get("progress")?.takeUnless { it.isJsonNull }?.asFloat?.let { pct ->
                onServerTaskProgress?.invoke(pct.coerceIn(0f, 100f))
            }
            while (state != 2 && attempts++ < effectiveMaxPolls) {
                if (state == 4 || state == 7) {
                    throw IOException("AList 上传任务失败：${last.get("error")?.asString.orEmpty().ifBlank { "任务已取消或失败" }}")
                }
                delay(pollDelayMs)
                val encoded = java.net.URLEncoder.encode(taskId, "UTF-8")
                val status = try {
                    request(server, token, "/api/task/upload/info?tid=$encoded", JsonObject())
                } catch (e: ApiError) {
                    if (e.code != 404) throw e
                    request(server, token, "/api/admin/task/upload/info?tid=$encoded", JsonObject())
                }
                last = status.getAsJsonObject("data") ?: throw IOException("AList 上传任务状态为空")
                state = last.get("state")?.asInt ?: throw IOException("AList 上传任务缺少状态")
                last.get("progress")?.takeUnless { it.isJsonNull }?.asFloat?.let { pct ->
                    onServerTaskProgress?.invoke(pct.coerceIn(0f, 100f))
                }
            }
            if (state == 4 || state == 7) {
                throw IOException("AList 上传任务失败：${last.get("error")?.asString.orEmpty().ifBlank { "任务已取消或失败" }}")
            }
            if (state != 2) {
                throw IOException("AList 后台上传尚未完成，请在 AList 任务页确认")
            }
            onServerTaskProgress?.invoke(100f)
        }

        // 刷新目标目录二次确认上传落盘
        val listing = request(server, token, "/api/fs/list", JsonObject().apply {
            addProperty("path", dst); addProperty("refresh", true); addProperty("per_page", 0)
        })
        val found = listing.getAsJsonObject("data")?.getAsJsonArray("content")
            ?.firstOrNull { it.asJsonObject.get("name")?.asString == remoteName }
        if (found == null) {
            throw IOException("AList 已接受上传，但目标目录未找到 $remoteName，请检查网盘写入权限或剩余空间")
        }
        true
    }
}
