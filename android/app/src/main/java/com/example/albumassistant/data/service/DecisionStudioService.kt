package com.example.albumassistant.data.service

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.util.Base64
import android.util.Log
import com.example.albumassistant.data.local.AppDatabase
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.model.ApiProfile
import com.example.albumassistant.data.repository.ConfigRepository
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

data class DecisionStudioItemResult(
    val path: String,
    val name: String,
    val size: Long,
    val modifiedMs: Long,
    val primaryScore: Float,
    val aestheticScore: Float,
    val badges: List<String>,
    val assignedBucket: String? = null,
    val bucketConfidence: Float = 0f,
    val ruleScores: Map<String, Float> = emptyMap(),
    val error: String? = null
)

data class DecisionStudioRunState(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val guardedCount: Int = 0,
    val stageText: String = "",
    val modelSummary: String = ""
)

data class DecisionStudioRunResult(
    val mode: DecisionModelCodec.StudioMode,
    val items: List<DecisionStudioItemResult>,
    val guardedLocallyCount: Int,
    val elapsedMs: Long,
    val modelSummary: String,
    val error: String? = null
)

/**
 * 谷歌 Gemini Decision 2 / 决策模型专属相册工坊服务：
 * - 零输出 Token、120~170ms 极速单次前向并行评估（高并发支持）；
 * - 三大决策原生场景：1) 智能选大片/挑壁纸；2) 智能找废片/一键清理；3) 自定义自然语言零训练筛图与多路分桶；
 * - 严格联动 [LocalCloudGuardService]：若用户开启了本地防上云防火墙，发送给决策模型前先本地拦截重要文件与隐私图片。
 */
@Singleton
class DecisionStudioService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val configRepository: ConfigRepository,
    private val localFileService: LocalFileService,
    private val privacyVaultService: PrivacyVaultService,
    private val localCloudGuardService: LocalCloudGuardService,
    private val database: AppDatabase
) {
    companion object {
        private const val TAG = "DecisionStudio"
        private val gson = Gson()
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val _runState = MutableStateFlow(DecisionStudioRunState())
    val runState: StateFlow<DecisionStudioRunState> = _runState.asStateFlow()

    data class ResolvedDecisionEndpoint(
        val provider: String,
        val baseUrl: String,
        val apiKey: String,
        val modelName: String
    )

    suspend fun resolveActiveDecisionEndpoint(): ResolvedDecisionEndpoint? {
        val cfg = configRepository.loadConfig()
        val decProfile = cfg.apiProfiles.firstOrNull {
            it.id == cfg.decisionProfileId && ApiProfile.isDecisionProvider(it.safeProvider)
        } ?: cfg.apiProfiles.firstOrNull { ApiProfile.isDecisionProvider(it.safeProvider) }

        if (decProfile != null && decProfile.safeApiKey.isNotBlank()) {
            val effProv = ApiProfile.resolveEffectiveProvider(
                decProfile.safeProvider, decProfile.safeModelName, decProfile.safeBaseUrl
            )
            return ResolvedDecisionEndpoint(
                provider = effProv,
                baseUrl = decProfile.safeBaseUrl.ifBlank { ApiProfile.defaultBaseUrlFor(effProv) },
                apiKey = decProfile.safeApiKey,
                modelName = decProfile.safeModelName.ifBlank { ApiProfile.defaultModelFor(effProv) }
            )
        }

        val effPrimary = ApiProfile.resolveEffectiveProvider(cfg.provider, cfg.modelName, cfg.modelBaseUrl)
        if (ApiProfile.isDecisionProvider(effPrimary) && cfg.apiKey.isNotBlank()) {
            return ResolvedDecisionEndpoint(
                provider = effPrimary,
                baseUrl = cfg.modelBaseUrl.ifBlank { ApiProfile.defaultBaseUrlFor(effPrimary) },
                apiKey = cfg.apiKey,
                modelName = cfg.modelName.ifBlank { ApiProfile.defaultModelFor(effPrimary) }
            )
        }
        return null
    }

    suspend fun runStudioScan(
        mode: DecisionModelCodec.StudioMode,
        scopeDir: String = "",
        maxPhotos: Int = 60,
        customRules: List<String> = emptyList(),
        customBuckets: List<String> = emptyList()
    ): DecisionStudioRunResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val endpoint = resolveActiveDecisionEndpoint()
            ?: return@withContext DecisionStudioRunResult(
                mode = mode,
                items = emptyList(),
                guardedLocallyCount = 0,
                elapsedMs = 0L,
                modelSummary = "",
                error = "请先在「设置 → AI 模型 → 决策极速 / 智能两步」配置决策模型（如 gemini-decision-2）与 API Key"
            )

        val modelLabel = "${ApiProfile.shortBadgeFor(endpoint.provider)} · ${endpoint.modelName}"
        _runState.value = DecisionStudioRunState(
            isRunning = true,
            stageText = "正在扫描待评估照片...",
            modelSummary = modelLabel
        )

        try {
            val cfg = configRepository.loadConfig()
            val lockedPaths = privacyVaultService.allVaultOriginalPaths()
            val guardCfg = localCloudGuardService.currentConfig()
            val protectedRoot = localCloudGuardService.effectiveProtectedAlbumPath(guardCfg)

            val media = localFileService.queryAllMediaFlattened(
                scopePrefix = scopeDir,
                maxItems = (maxPhotos * 2).coerceIn(40, 800),
                excludedPaths = lockedPaths
            ).filter { entry ->
                !entry.isVideo &&
                    File(entry.path).isFile &&
                    (!guardCfg.enabled || !LocalCloudGuardService.isPathInsideProtectedAlbum(entry.path, protectedRoot))
            }.take(maxPhotos.coerceIn(10, 200))

            if (media.isEmpty()) {
                return@withContext DecisionStudioRunResult(
                    mode = mode,
                    items = emptyList(),
                    guardedLocallyCount = 0,
                    elapsedMs = System.currentTimeMillis() - startMs,
                    modelSummary = modelLabel,
                    error = "所选范围内未找到可评估的本地图片"
                )
            }

            // 1. 生成轻量缩略图字节（512px 极省输入 Token）
            _runState.value = DecisionStudioRunState(
                isRunning = true,
                processed = 0,
                total = media.size,
                stageText = if (guardCfg.enabled) "正在执行本地 ONNX 防上云预筛..." else "正在准备图片缩略图...",
                modelSummary = modelLabel
            )

            val thumbPairs = ArrayList<Pair<String, ByteArray>>(media.size)
            val entryByPath = HashMap<String, FlatMediaEntry>(media.size)
            val fileInfoByPath = HashMap<String, FileInfo>(media.size)
            for (m in media) {
                coroutineContext.ensureActive()
                val bytes = runCatching {
                    localFileService.generateThumbnail(m.path, 512) ?: File(m.path).readBytes()
                }.getOrNull() ?: continue
                thumbPairs.add(m.path to bytes)
                entryByPath[m.path] = m
                fileInfoByPath[m.path] = FileInfo(m.path, m.name, m.size, m.modifiedMs, false)
            }

            // 2. 若开启本地防上云防火墙，严格在调用决策模型前先本地拦截重要文件与隐私图片
            var guardedCount = 0
            val allowedPairs = if (guardCfg.enabled && thumbPairs.isNotEmpty()) {
                val guardOutcome = localCloudGuardService.screenAndIsolateBeforeCloud(
                    images = thumbPairs,
                    fileMap = fileInfoByPath,
                    aiBackground = cfg.aiBackground,
                    activeAppOnnxId = cfg.activeOnnxPackageId,
                    tagRules = cfg.onnxTagRules
                )
                guardedCount = guardOutcome.interceptedResults.size
                guardOutcome.passedImages
            } else {
                thumbPairs
            }

            if (allowedPairs.isEmpty()) {
                return@withContext DecisionStudioRunResult(
                    mode = mode,
                    items = emptyList(),
                    guardedLocallyCount = guardedCount,
                    elapsedMs = System.currentTimeMillis() - startMs,
                    modelSummary = modelLabel,
                    error = if (guardedCount > 0) "全部 $guardedCount 张均被本地防上云防火墙拦截，未上传云端" else "没有可评估的图片"
                )
            }

            // 3. 高并发执行决策模型单次前向评估（0 输出 Token）
            val doneCounter = AtomicInteger(0)
            val concurrency = cfg.concurrency.coerceIn(2, 10)
            val sem = Semaphore(concurrency)
            val results = coroutineScope {
                allowedPairs.map { (path, bytes) ->
                    async {
                        sem.withPermit {
                            coroutineContext.ensureActive()
                            val meta = entryByPath[path]!!
                            val outcome = evaluateSingleImageWithDecisionApi(
                                endpoint = endpoint,
                                imageId = path,
                                jpegBytes = bytes,
                                mode = mode,
                                customRules = customRules,
                                customBuckets = customBuckets
                            )
                            val done = doneCounter.incrementAndGet()
                            _runState.value = DecisionStudioRunState(
                                isRunning = true,
                                processed = done,
                                total = allowedPairs.size,
                                guardedCount = guardedCount,
                                stageText = "${endpoint.modelName} 极速评估中（$done/${allowedPairs.size}）...",
                                modelSummary = modelLabel
                            )
                            DecisionStudioItemResult(
                                path = meta.path,
                                name = meta.name,
                                size = meta.size,
                                modifiedMs = meta.modifiedMs,
                                primaryScore = outcome.primaryScore,
                                aestheticScore = outcome.aestheticScore,
                                badges = outcome.matchedBadges,
                                assignedBucket = outcome.assignedBucket,
                                bucketConfidence = outcome.bucketConfidence,
                                ruleScores = outcome.ruleScores,
                                error = outcome.error
                            )
                        }
                    }
                }.awaitAll()
            }

            val sorted = results.sortedWith(
                compareBy<DecisionStudioItemResult> { it.error != null }
                    .thenByDescending { it.primaryScore }
                    .thenByDescending { it.aestheticScore }
            )

            DecisionStudioRunResult(
                mode = mode,
                items = sorted,
                guardedLocallyCount = guardedCount,
                elapsedMs = System.currentTimeMillis() - startMs,
                modelSummary = modelLabel
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "决策工坊评估异常", e)
            DecisionStudioRunResult(
                mode = mode,
                items = emptyList(),
                guardedLocallyCount = 0,
                elapsedMs = System.currentTimeMillis() - startMs,
                modelSummary = modelLabel,
                error = "评估失败：${e.message}"
            )
        } finally {
            _runState.value = DecisionStudioRunState(isRunning = false)
        }
    }

    private fun evaluateSingleImageWithDecisionApi(
        endpoint: ResolvedDecisionEndpoint,
        imageId: String,
        jpegBytes: ByteArray,
        mode: DecisionModelCodec.StudioMode,
        customRules: List<String>,
        customBuckets: List<String>
    ): DecisionModelCodec.StudioParsedOutcome {
        return try {
            val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            val (payload, bucketMap) = DecisionModelCodec.buildStudioDecisionRequest(
                provider = endpoint.provider,
                modelName = endpoint.modelName,
                imageBase64 = base64,
                mimeType = "image/jpeg",
                mode = mode,
                customRules = customRules,
                customBuckets = customBuckets
            )
            val url = when (endpoint.provider) {
                ApiProfile.PROVIDER_TYPESAFE_JEV -> ClassificationEngine.resolveJevUrl(endpoint.baseUrl)
                ApiProfile.PROVIDER_OPENAI_DECISIONS -> ClassificationEngine.resolveOpenAiDecisionsUrl(endpoint.baseUrl)
                else -> ClassificationEngine.resolveGeminiDecisionsUrl(endpoint.baseUrl)
            }
            val reqBuilder = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
            when (endpoint.provider) {
                ApiProfile.PROVIDER_GEMINI_DECISIONS -> reqBuilder.addHeader("x-goog-api-key", endpoint.apiKey)
                ApiProfile.PROVIDER_TYPESAFE_JEV -> {
                    reqBuilder.addHeader("Authorization", "Bearer ${endpoint.apiKey}")
                    reqBuilder.addHeader("TypeSafe-Danger-Zone-Images", "true")
                }
                else -> reqBuilder.addHeader("Authorization", "Bearer ${endpoint.apiKey}")
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return DecisionModelCodec.StudioParsedOutcome(
                        imageId = imageId,
                        primaryScore = 0f,
                        aestheticScore = 0f,
                        matchedBadges = emptyList(),
                        error = "HTTP ${resp.code}: ${body.take(120)}"
                    )
                }
                DecisionModelCodec.parseStudioDecisionResponse(
                    imageId = imageId,
                    responseBody = body,
                    mode = mode,
                    customRules = customRules,
                    bucketKeyMap = bucketMap
                )
            }
        } catch (e: Exception) {
            DecisionModelCodec.StudioParsedOutcome(
                imageId = imageId,
                primaryScore = 0f,
                aestheticScore = 0f,
                matchedBadges = emptyList(),
                error = e.message?.take(120) ?: "请求异常"
            )
        }
    }

    /** 批量写入精选/清理/自定义标签到 Room 数据库 */
    suspend fun applyTagToImages(paths: List<String>, tagToAdd: String): Int = withContext(Dispatchers.IO) {
        val cleanTag = tagToAdd.trim()
        if (paths.isEmpty() || cleanTag.isEmpty()) return@withContext 0
        val dao = database.imageResultDao()
        var count = 0
        for (p in paths) {
            runCatching {
                val existing = dao.getResultByPath(p)
                if (existing != null) {
                    val prev = existing.tagsJson?.takeIf { it.isNotBlank() }?.let { raw ->
                        runCatching { gson.fromJson(raw, Array<String>::class.java)?.filterNotNull().orEmpty() }.getOrDefault(emptyList())
                    }.orEmpty()
                    val merged = (prev + cleanTag).distinct()
                    dao.updateMetadata(
                        path = p,
                        category = existing.category ?: "精选",
                        subcategory = existing.subcategory,
                        tagsJson = gson.toJson(merged),
                        nsfw = existing.nsfw ?: 0f,
                        description = existing.description
                    )
                } else {
                    val f = File(p)
                    dao.insert(
                        ImageResultEntity(
                            id = UUID.randomUUID().toString(),
                            taskId = null,
                            imagePath = p,
                            status = "completed",
                            processedAt = System.currentTimeMillis().toString(),
                            category = cleanTag,
                            subcategory = null,
                            tagsJson = gson.toJson(listOf(cleanTag)),
                            description = null,
                            confidence = 0.9f,
                            nsfw = 0f,
                            size = if (f.isFile) f.length() else 0L,
                            md5 = null,
                            organized = false
                        )
                    )
                }
                count++
            }
        }
        count
    }

    /** 批量将筛选出的照片移动到独立相册目录（如 Pictures/决策精选/<albumName>） */
    suspend fun moveImagesToAlbum(paths: List<String>, albumFolderName: String): Int = withContext(Dispatchers.IO) {
        val safeFolder = albumFolderName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "决策精选" }
        val pics = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val targetDir = File(pics, safeFolder).apply { mkdirs() }
        val dao = database.imageResultDao()
        var movedCount = 0
        val scanPaths = mutableListOf<String>()
        for (p in paths) {
            val src = File(p)
            if (!src.isFile) continue
            val origMod = src.lastModified()
            var dst = File(targetDir, src.name)
            var seq = 1
            while (dst.exists() && seq <= 999) {
                val ext = dst.extension
                val base = src.nameWithoutExtension
                dst = File(targetDir, if (ext.isNotEmpty()) "${base}_$seq.$ext" else "${base}_$seq")
                seq++
            }
            if (localFileService.moveFile(src.absolutePath, dst.absolutePath) && dst.isFile) {
                if (origMod > 0L) runCatching { dst.setLastModified(origMod) }
                scanPaths.add(src.absolutePath)
                scanPaths.add(dst.absolutePath)
                runCatching {
                    val old = dao.getResultByPath(p)
                    if (old != null) {
                        dao.deleteByPaths(listOf(p))
                        dao.insert(old.copy(imagePath = dst.absolutePath, organized = true))
                    }
                }
                movedCount++
            }
        }
        if (scanPaths.isNotEmpty()) {
            runCatching { MediaScannerConnection.scanFile(context, scanPaths.toTypedArray(), null, null) }
        }
        movedCount
    }

    /** 批量删除确认后的废片并清理 Room 与 MediaStore */
    suspend fun deleteClutterImages(paths: List<String>): Int = withContext(Dispatchers.IO) {
        val dao = database.imageResultDao()
        var deletedCount = 0
        val scanPaths = mutableListOf<String>()
        for (p in paths) {
            if (localFileService.deleteFile(p)) {
                deletedCount++
                scanPaths.add(p)
            }
        }
        if (scanPaths.isNotEmpty()) {
            runCatching { dao.deleteByPaths(scanPaths) }
            runCatching { MediaScannerConnection.scanFile(context, scanPaths.toTypedArray(), null, null) }
        }
        deletedCount
    }
}
