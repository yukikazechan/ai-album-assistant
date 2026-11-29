package com.example.albumassistant.data.service

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WebDavService @Inject constructor() {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun auth(username: String, password: String): String {
        val src = "$username:$password"
        val token = Base64.encodeToString(src.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "Basic $token"
    }

    private fun buildUrl(baseUrl: String, remotePath: String): String {
        val cleanBase = baseUrl.trimEnd('/')
        val cleanPath = remotePath.trim().trimStart('/')
        val encoded = cleanPath.split('/').joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }
        return "$cleanBase/$encoded"
    }

    suspend fun uploadText(
        baseUrl: String,
        username: String,
        password: String,
        remotePath: String,
        content: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(buildUrl(baseUrl, remotePath))
                .addHeader("Authorization", auth(username, password))
                .put(content.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("WebDAV 上传失败: HTTP ${resp.code}")
            }
        }
    }

    suspend fun downloadText(
        baseUrl: String,
        username: String,
        password: String,
        remotePath: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(buildUrl(baseUrl, remotePath))
                .addHeader("Authorization", auth(username, password))
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("WebDAV 下载失败: HTTP ${resp.code}")
                resp.body?.string() ?: error("WebDAV 返回空内容")
            }
        }
    }
    suspend fun uploadBytes(
        baseUrl: String,
        username: String,
        password: String,
        remotePath: String,
        content: ByteArray,
        contentType: String = "application/octet-stream"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(buildUrl(baseUrl, remotePath))
                .addHeader("Authorization", auth(username, password))
                .put(content.toRequestBody(contentType.toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("WebDAV 上传失败: HTTP ${resp.code}")
            }
        }
    }

    suspend fun downloadBytes(
        baseUrl: String,
        username: String,
        password: String,
        remotePath: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(buildUrl(baseUrl, remotePath))
                .addHeader("Authorization", auth(username, password))
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("WebDAV 下载失败: HTTP ${resp.code}")
                resp.body?.bytes() ?: error("WebDAV 返回空内容")
            }
        }
    }
}
