package com.example.albumassistant.data.service

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AList 文件信息
 */
data class AlistFileInfo(
    val path: String,
    val name: String,
    val size: Long,
    val modified: String,
    val isDirectory: Boolean,
    val thumbUrl: String? = null,
    val rawUrl: String? = null,
    val sign: String? = null,
    val rawHeaders: Map<String, String> = emptyMap()
)

/**
 * AList 服务 - 访问 AList 远程文件系统
 */
@Singleton
class AlistService @Inject constructor() {
    
    companion object {
        private const val TAG = "AlistService"
        private const val TIMEOUT_SECONDS = 60L
        
        private val IMAGE_EXTENSIONS = SupportedImageFormats.MEDIA_EXTENSIONS

        fun isAuthError(message: String?): Boolean {
            if (message.isNullOrBlank()) return false
            val lower = message.lowercase()
            return lower.contains("401") ||
                lower.contains("token") ||
                lower.contains("unauthorized") ||
                lower.contains("expired") ||
                lower.contains("invalidated") ||
                lower.contains("guest user is disabled") ||
                lower.contains("please log in") ||
                lower.contains("signature")
        }

        fun isSameHost(serverUrl: String, targetUrl: String): Boolean {
            if (serverUrl.isBlank() || targetUrl.isBlank()) return false
            return runCatching {
                val a = java.net.URI(serverUrl.trim())
                val b = java.net.URI(targetUrl.trim())
                a.host != null && a.host.equals(b.host, ignoreCase = true) && a.port == b.port
            }.getOrDefault(false)
        }

        fun isBaiduHost(url: String): Boolean {
            val lower = url.lowercase()
            return lower.contains("baidupcs.com") || lower.contains("pcs.baidu.com") || lower.contains("pcsdata.baidu.com")
        }

        fun parseAlistHeaderMap(rawHeader: Any?): Map<String, String> {
            val jsonStr = when (rawHeader) {
                is JSONObject -> rawHeader.toString()
                is String -> rawHeader.trim()
                else -> return emptyMap()
            }
            if (!jsonStr.startsWith("{")) return emptyMap()
            val out = LinkedHashMap<String, String>()
            runCatching {
                @Suppress("DEPRECATION")
                val obj = com.google.gson.JsonParser().parse(jsonStr).asJsonObject
                for ((k, elem) in obj.entrySet()) {
                    if (k.isNotBlank() && elem != null && elem.isJsonPrimitive) {
                        val v = elem.asString.trim()
                        if (v.isNotBlank()) out[k] = v
                    }
                }
            }
            return out
        }

        fun buildDownloadUrl(serverUrl: String, path: String, sign: String? = null): String {
            if (serverUrl.isBlank()) return path
            val relativePath = path.removePrefix("alist://").trimStart('/')
            val encodedPath = relativePath.split("/").filter { it.isNotEmpty() }.joinToString("/") {
                java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")
            }
            val base = "${serverUrl.trimEnd('/')}/d/$encodedPath"
            return if (!sign.isNullOrBlank()) {
                val encodedSign = java.net.URLEncoder.encode(sign, "UTF-8")
                "$base?sign=$encodedSign"
            } else {
                base
            }
        }
    }
    
    private val client = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private val streamDownloadClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    private fun normalizeUrl(serverUrl: String, raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return when {
            raw.startsWith("http://") || raw.startsWith("https://") -> raw
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> "${serverUrl.trimEnd('/')}$raw"
            else -> "${serverUrl.trimEnd('/')}/$raw"
        }
    }

    private suspend fun executeByteDownload(
        targetUrl: String,
        serverUrl: String,
        token: String?,
        rejectTextErrorBody: Boolean = false
    ): Result<ByteArray> = kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        val requestBuilder = Request.Builder().url(targetUrl)
        // 仅同源 AList 请求携带 Authorization，避免污染 PikPak / 百度等外部网盘直链导致 400/403
        if (!token.isNullOrBlank() && (serverUrl.isBlank() || isSameHost(serverUrl, targetUrl))) {
            requestBuilder.addHeader("Authorization", token)
        }
        if (isBaiduHost(targetUrl)) {
            requestBuilder.header("User-Agent", "pan.baidu.com")
        }
        val request = requestBuilder.build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }

        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                if (continuation.isActive) {
                    continuation.resume(Result.failure(e), null)
                }
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                if (continuation.isActive) {
                    try {
                        if (!response.isSuccessful) {
                            continuation.resume(Result.failure(Exception("Download failed: ${response.code}")), null)
                            return
                        }
                        val contentType = response.header("Content-Type").orEmpty().lowercase()
                        val bytes = response.body?.bytes()
                        if (bytes == null || bytes.isEmpty()) {
                            continuation.resume(Result.failure(Exception("Empty response")), null)
                            return
                        }
                        if (rejectTextErrorBody &&
                            (contentType.contains("text/html") ||
                                contentType.contains("application/json") ||
                                contentType.contains("text/plain") ||
                                ImageDecodeCompat.looksLikeTextErrorPayload(bytes))
                        ) {
                            continuation.resume(
                                Result.failure(Exception("Non-image error payload (Content-Type=$contentType)")),
                                null
                            )
                            return
                        }
                        continuation.resume(Result.success(bytes), null)
                    } catch (e: Exception) {
                        continuation.resume(Result.failure(e), null)
                    } finally {
                        response.close()
                    }
                }
            }
        })
    }

    /**
     * 下载文件（支持 raw_url 优先 + 同源鉴权隔离 + 百度 UA 适配 + 失败自动回退签名 /d/ 代理下载）
     */
    suspend fun downloadFile(
        serverUrl: String,
        token: String?,
        path: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val fileInfo = getFileInfo(serverUrl, token, path)
            if (fileInfo.isFailure) {
                return@withContext Result.failure(fileInfo.exceptionOrNull() ?: Exception("Failed to get file info"))
            }

            val info = fileInfo.getOrNull()
            val rawUrl = info?.rawUrl
            val signedDownloadUrl = buildDownloadUrl(serverUrl, path, info?.sign)
            val candidates = listOfNotNull(rawUrl?.takeIf { it.isNotBlank() }, signedDownloadUrl).distinct()

            var lastFailure: Throwable? = null
            for (url in candidates) {
                Log.d(TAG, "Downloading file from: $url (rawUrl=$rawUrl)")
                val res = executeByteDownload(
                    targetUrl = url,
                    serverUrl = serverUrl,
                    token = token,
                    rejectTextErrorBody = true
                )
                if (res.isSuccess) return@withContext res
                lastFailure = res.exceptionOrNull()
                Log.w(TAG, "Download candidate failed ($url): ${lastFailure?.message}")
            }
            Result.failure(lastFailure ?: Exception("Download failed"))
        } catch (e: Exception) {
            Log.e(TAG, "下载文件失败: $path", e)
            Result.failure(e)
        }
    }

    /**
     * 流式下载文件到本地并支持 HTTP Range 断点续传（避免 700MB+ 大视频内存溢出，意外中断后保留 `.part` 续传）。
     */
    suspend fun downloadFileToFileWithResume(
        serverUrl: String,
        token: String?,
        path: String,
        destFile: java.io.File,
        expectedSize: Long = -1L,
        httpClient: OkHttpClient = streamDownloadClient,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ): Result<java.io.File> = withContext(Dispatchers.IO) {
        try {
            val fileInfo = getFileInfo(serverUrl, token, path)
            val info = fileInfo.getOrNull()
            val targetSize = if (expectedSize > 0L) expectedSize else (info?.size ?: -1L)
            val rawUrl = info?.rawUrl
            val signedDownloadUrl = buildDownloadUrl(serverUrl, path, info?.sign)
            val candidates = listOfNotNull(rawUrl?.takeIf { it.isNotBlank() }, signedDownloadUrl).distinct()
            if (candidates.isEmpty()) {
                return@withContext Result.failure(fileInfo.exceptionOrNull() ?: Exception("无可用下载地址"))
            }

            destFile.parentFile?.mkdirs()
            val partFile = java.io.File(destFile.parentFile, "${destFile.name}.part")
            var lastFailure: Throwable? = null

            for (url in candidates) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val existing = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
                if (targetSize > 0L && existing == targetSize) {
                    if (destFile.exists()) destFile.delete()
                    if (partFile.renameTo(destFile)) return@withContext Result.success(destFile)
                }
                val canResume = existing > 0L && (targetSize <= 0L || existing < targetSize)
                val reqBuilder = Request.Builder().url(url)
                if (!token.isNullOrBlank() && (serverUrl.isBlank() || isSameHost(serverUrl, url))) {
                    reqBuilder.addHeader("Authorization", token)
                }
                if (isBaiduHost(url)) {
                    reqBuilder.header("User-Agent", "pan.baidu.com")
                }
                if (canResume) {
                    reqBuilder.header("Range", "bytes=$existing-")
                }

                val res = runCatching {
                    val call = httpClient.newCall(reqBuilder.build())
                    val cancelHandle = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { cause ->
                        if (cause != null) call.cancel()
                    }
                    try {
                        call.execute().use { response ->
                            if (response.code == 416) {
                                if (targetSize > 0L && partFile.length() == targetSize) {
                                    if (destFile.exists()) destFile.delete()
                                    if (partFile.renameTo(destFile)) {
                                        onProgress?.invoke(targetSize, targetSize)
                                        return@use Result.success(destFile)
                                    }
                                }
                                partFile.delete()
                                throw java.io.IOException("Range not satisfiable (HTTP 416), cleared stale .part file")
                            }
                            if (!response.isSuccessful) {
                                throw java.io.IOException("Download failed: HTTP ${response.code}")
                            }
                            val ct = response.header("Content-Type").orEmpty().lowercase()
                            if (ct.contains("text/html") || ct.contains("application/json")) {
                                throw java.io.IOException("Non-media error payload (Content-Type=$ct)")
                            }
                            val body = response.body ?: throw java.io.IOException("Empty response body")
                            val append = canResume && response.code == 206
                            val effectiveTotal = if (targetSize > 0L) {
                                targetSize
                            } else {
                                val contentLen = body.contentLength()
                                if (contentLen > 0L) (if (append) existing + contentLen else contentLen) else -1L
                            }
                            var downloaded = if (append) existing else 0L
                            var lastReportNs = System.nanoTime()
                            onProgress?.invoke(downloaded, effectiveTotal)
                            val buf = ByteArray(64 * 1024)
                            java.io.FileOutputStream(partFile, append).use { out ->
                                body.byteStream().use { input ->
                                    while (true) {
                                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                        val read = input.read(buf)
                                        if (read == -1) break
                                        out.write(buf, 0, read)
                                        downloaded += read
                                        if (onProgress != null) {
                                            val now = System.nanoTime()
                                            if (now - lastReportNs >= 150_000_000L || (effectiveTotal > 0L && downloaded >= effectiveTotal)) {
                                                lastReportNs = now
                                                onProgress.invoke(downloaded, effectiveTotal)
                                            }
                                        }
                                    }
                                }
                            }
                            onProgress?.invoke(downloaded, if (effectiveTotal > 0L) effectiveTotal else downloaded)
                            if (destFile.exists()) destFile.delete()
                            if (!partFile.renameTo(destFile)) {
                                partFile.copyTo(destFile, overwrite = true)
                                partFile.delete()
                            }
                            Result.success(destFile)
                        }
                    } finally {
                        cancelHandle?.dispose()
                    }
                }
                if (res.isSuccess) return@withContext res.getOrThrow()
                lastFailure = res.exceptionOrNull()
                Log.w(TAG, "Resumable download candidate failed ($url): ${lastFailure?.message}")
            }
            Result.failure(lastFailure ?: Exception("Download failed"))
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "流式断点下载失败: $path", e)
            Result.failure(e)
        }
    }

    /**
     * 下载指定 URL 的内容（用于 AList 缩略图等；拒绝 HTML/JSON 假成功错误响应）
     */
    suspend fun downloadUrl(
        url: String,
        serverUrl: String = "",
        token: String? = null
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            executeByteDownload(
                targetUrl = url,
                serverUrl = serverUrl,
                token = token,
                rejectTextErrorBody = true
            )
        } catch (e: Exception) {
            Log.e(TAG, "Download url failed: $url", e)
            Result.failure(e)
        }
    }

    /**
     * 列出目录内容
     */
    suspend fun listDirectory(
        serverUrl: String,
        token: String?,
        path: String,
        refresh: Boolean = false
    ): Result<List<AlistFileInfo>> = withContext(Dispatchers.IO) {
        try {
            val requestBody = JSONObject().apply {
                put("path", path)
                put("refresh", refresh)
            }
            
            val requestBuilder = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/api/fs/list")
                .addHeader("Content-Type", "application/json")
                .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
            
            if (!token.isNullOrEmpty()) {
                requestBuilder.addHeader("Authorization", token)
            }
            
            val response = client.newCall(requestBuilder.build()).execute()
            val responseBody = response.body?.string() ?: ""
            
            val json = JSONObject(responseBody)
            val code = json.optInt("code", -1)
            
            if (code != 200) {
                val message = json.optString("message", "Unknown error")
                return@withContext Result.failure(Exception("AList API Error: $message"))
            }
            
            val data = json.optJSONObject("data")
            val content = data?.optJSONArray("content") ?: JSONArray()
            
            val files = mutableListOf<AlistFileInfo>()
            for (i in 0 until content.length()) {
                val item = content.getJSONObject(i)
                files.add(AlistFileInfo(
                    path = "$path/${item.getString("name")}".replace("//", "/"),
                    name = item.getString("name"),
                    size = item.optLong("size", 0),
                    modified = item.optString("modified", ""),
                    isDirectory = item.optBoolean("is_dir", false),
                    thumbUrl = normalizeUrl(serverUrl, item.optString("thumb")),
                    sign = item.optString("sign").takeIf { it.isNotBlank() }
                ))
            }
            
            Result.success(files)
        } catch (e: Exception) {
            Log.e(TAG, "列出目录失败: $path", e)
            Result.failure(e)
        }
    }
    
    /**
     * 获取文件详情（包括下载链接）
     */
    suspend fun getFileInfo(
        serverUrl: String,
        token: String?,
        path: String
    ): Result<AlistFileInfo> = withContext(Dispatchers.IO) {
        try {
            val requestBody = JSONObject().apply {
                put("path", path)
            }
            
            val requestBuilder = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/api/fs/get")
                .addHeader("Content-Type", "application/json")
                .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
            
            if (!token.isNullOrEmpty()) {
                requestBuilder.addHeader("Authorization", token)
            }
            
            val response = client.newCall(requestBuilder.build()).execute()
            val responseBody = response.body?.string() ?: ""
            
            val json = JSONObject(responseBody)
            val code = json.optInt("code", -1)
            
            if (code != 200) {
                val message = json.optString("message", "Unknown error")
                return@withContext Result.failure(Exception("AList API Error: $message"))
            }
            
            val data = json.getJSONObject("data")
            val parsedHeaders = parseAlistHeaderMap(data.opt("header"))
            
            Result.success(AlistFileInfo(
                path = path,
                name = data.getString("name"),
                size = data.optLong("size", 0),
                modified = data.optString("modified", ""),
                isDirectory = data.optBoolean("is_dir", false),
                thumbUrl = normalizeUrl(serverUrl, data.optString("thumb")),
                rawUrl = normalizeUrl(serverUrl, data.optString("raw_url")),
                sign = data.optString("sign").takeIf { it.isNotBlank() },
                rawHeaders = parsedHeaders
            ))
        } catch (e: Exception) {
            Log.e(TAG, "获取文件信息失败: $path", e)
            Result.failure(e)
        }
    }
    
    /**
     * 递归扫描目录中的图片
     */
    suspend fun scanImagesRecursive(
        serverUrl: String,
        token: String?,
        path: String,
        maxDepth: Int = 10,
        onProgress: ((Int) -> Unit)? = null
    ): List<AlistFileInfo> = withContext(Dispatchers.IO) {
        val results = mutableListOf<AlistFileInfo>()
        var count = 0
        
        // Check if the input path is a file first
        val fileInfoResult = getFileInfo(serverUrl, token, path)
        if (fileInfoResult.isSuccess) {
            val fileInfo = fileInfoResult.getOrNull()
            if (fileInfo != null && !fileInfo.isDirectory) {
                // It's a single file
                val ext = fileInfo.name.substringAfterLast('.', "").lowercase()
                if (ext in IMAGE_EXTENSIONS) {
                    results.add(fileInfo)
                    onProgress?.invoke(1)
                    return@withContext results
                }
            }
        }
        
        suspend fun scanDir(dirPath: String, depth: Int) {
            if (depth < 0) return
            
            val listResult = listDirectory(serverUrl, token, dirPath)
            if (listResult.isFailure) throw (listResult.exceptionOrNull() ?: Exception("无法读取目录: $dirPath"))
            
            val files = listResult.getOrNull() ?: return
            
            for (file in files) {
                if (file.isDirectory) {
                    // 跳过特殊目录
                    if (file.name.startsWith(".") || 
                        file.name.startsWith("@") || 
                        file.name.startsWith("#")) {
                        continue
                    }
                    scanDir(file.path, depth - 1)
                } else {
                    val ext = file.name.substringAfterLast('.', "").lowercase()
                    if (ext in IMAGE_EXTENSIONS) {
                        results.add(file)
                        count++
                        if (count % 50 == 0) {
                            onProgress?.invoke(count)
                        }
                    }
                }
            }
        }
        
        scanDir(path, maxDepth)
        
        Log.d(TAG, "AList 扫描完成: ${results.size} 张图片")
        results
    }
    

    /**
     * 登录获取 Token
     */
    suspend fun login(
        serverUrl: String,
        username: String,
        password: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val requestBody = JSONObject().apply {
                put("username", username)
                put("password", password)
            }
            
            val request = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/api/auth/login")
                .addHeader("Content-Type", "application/json")
                .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
                .build()
                
            val response = client.newCall(request).execute()
            val responseBody = response.body?.string() ?: ""
            
            val json = JSONObject(responseBody)
            val code = json.optInt("code", -1)
            
            if (code != 200) {
                return@withContext Result.failure(Exception("Login failed: ${json.optString("message")}"))
            }
            
            val data = json.getJSONObject("data")
            val token = data.getString("token")
            
            Result.success(token)
        } catch (e: Exception) {
            Log.e(TAG, "Login failed", e)
            Result.failure(e)
        }
    }
    
    private val fileOperations = AlistFileOperations()

    suspend fun prepareOutputDirectories(serverUrl: String, token: String?, sourcePaths: List<String>, configuredRoot: String, currentDirectory: String? = null) =
        fileOperations.prepareOutputDirectories(serverUrl, token, sourcePaths, configuredRoot, currentDirectory)

    suspend fun mkdir(serverUrl: String, token: String?, path: String): Boolean =
        fileOperations.mkdir(serverUrl, token, path)

    suspend fun moveFile(serverUrl: String, token: String?, srcDir: String, dstDir: String, fileName: String): Boolean =
        fileOperations.transfer(serverUrl, token, srcDir, dstDir, fileName, move = true)

    suspend fun copyFile(serverUrl: String, token: String?, srcDir: String, dstDir: String, fileName: String): Boolean =
        fileOperations.transfer(serverUrl, token, srcDir, dstDir, fileName, move = false)

    suspend fun removeFiles(serverUrl: String, token: String?, dir: String, names: List<String>): Boolean =
        fileOperations.remove(serverUrl, token, dir, names)

    suspend fun uploadFile(
        serverUrl: String,
        token: String?,
        remoteDir: String,
        localFile: java.io.File,
        remoteName: String = localFile.name,
        onProgress: ((writtenBytes: Long, totalBytes: Long) -> Unit)? = null,
        onServerTaskProgress: ((percent: Float) -> Unit)? = null
    ): Boolean = fileOperations.uploadFile(
        server = serverUrl,
        token = token,
        remoteDir = remoteDir,
        localFile = localFile,
        remoteName = remoteName,
        onProgress = onProgress,
        onServerTaskProgress = onServerTaskProgress
    )
}
