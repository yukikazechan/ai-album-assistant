package com.example.albumassistant.data.service

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.util.Log
import com.example.albumassistant.data.model.ApiProfile
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * 内置可一键下载的开源 ONNX 视觉标签 / 零样本模型目录（权重不打进 APK，按需直链拉取）
 */
data class OnnxModelPreset(
    val id: String,
    val name: String,
    val repoId: String,
    val modelFile: String,
    val labelFile: String,
    val approxSizeText: String,
    val badge: String,
    val description: String,
    val modelKind: String = LocalOnnxClassifierService.KIND_TAGGER,
    val textModelFile: String? = null,
    val tokenizerFile: String? = null,
    val logitScaleExp: Float = Siglip2ZeroShotEngine.DEFAULT_LOGIT_SCALE_EXP,
    val logitBias: Float = Siglip2ZeroShotEngine.DEFAULT_LOGIT_BIAS
) {
    val isSiglip2: Boolean
        get() = modelKind.equals(LocalOnnxClassifierService.KIND_SIGLIP2, ignoreCase = true)

    val isNsfwFast: Boolean
        get() = modelKind.equals(LocalOnnxClassifierService.KIND_NSFW_FAST, ignoreCase = true)

    val localModelFileName: String
        get() = modelFile.substringAfterLast('/')

    val localLabelFileName: String
        get() = labelFile.substringAfterLast('/')

    val localTextModelFileName: String?
        get() = textModelFile?.substringAfterLast('/')

    val localTokenizerFileName: String?
        get() = tokenizerFile?.substringAfterLast('/')

    fun fileUrl(relativePath: String, useMirror: Boolean): String {
        val host = if (useMirror) "https://hf-mirror.com" else "https://huggingface.co"
        return "$host/$repoId/resolve/main/$relativePath"
    }

    fun modelUrl(useMirror: Boolean): String = fileUrl(modelFile, useMirror)

    fun labelUrl(useMirror: Boolean): String = fileUrl(labelFile, useMirror)
}

data class OnnxDownloadProgress(
    val presetId: String,
    val stageText: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null

    val sizeSummary: String
        get() {
            val dlMb = downloadedBytes / (1024.0 * 1024.0)
            return if (totalBytes > 0L) {
                val totMb = totalBytes / (1024.0 * 1024.0)
                String.format(java.util.Locale.US, "%.1f / %.1f MB", dlMb, totMb)
            } else {
                String.format(java.util.Locale.US, "%.1f MB", dlMb)
            }
        }
}

/**
 * 已导入的本地 ONNX 开源模型包元数据
 */
data class OnnxModelPackage(
    val id: String,
    val name: String,
    val modelFileName: String,
    val labelFileName: String? = null,
    val sizeBytes: Long = 0L,
    val inputWidth: Int = 448,
    val inputHeight: Int = 448,
    val isNchw: Boolean = false,
    val isBgr: Boolean = true,
    val normalizeUnit: Boolean = false, // true = [0,1] ImageNet norm; false = [0,255] raw float (WD14)
    val tagCount: Int = 0,
    val outputDim: Int = 0,
    val importedAt: Long = System.currentTimeMillis(),
    val modelKind: String = LocalOnnxClassifierService.KIND_TAGGER,
    val textModelFileName: String? = null,
    val tokenizerFileName: String? = null,
    val normalizeMeanHalf: Boolean = false,
    val logitScaleExp: Float = Siglip2ZeroShotEngine.DEFAULT_LOGIT_SCALE_EXP,
    val logitBias: Float = Siglip2ZeroShotEngine.DEFAULT_LOGIT_BIAS
) {
    val isSiglip2: Boolean
        get() = modelKind.equals(LocalOnnxClassifierService.KIND_SIGLIP2, ignoreCase = true)

    val isNsfwFast: Boolean
        get() = modelKind.equals(LocalOnnxClassifierService.KIND_NSFW_FAST, ignoreCase = true)

    val shapeSummary: String
        get() = when {
            isSiglip2 -> "${inputWidth}×${inputHeight} · SigLIP 2 零样本"
            isNsfwFast -> "${inputWidth}×${inputHeight} · 隐私极速 NSFW"
            else -> "${inputWidth}×${inputHeight} · ${if (isNchw) "NCHW-RGB" else "NHWC-BGR"}"
        }

    val sizeMbText: String
        get() = String.format(java.util.Locale.US, "%.1f MB", sizeBytes / (1024.0 * 1024.0))
}

/**
 * 本地 ONNX 离线推理与外置模型包管理服务：
 * - 支持 Google SigLIP 2 多语言开放零样本多标签引擎（中英文自定义标签免训练生效）
 * - 支持 WD14 (NHWC BGR 448x448)、Camie Tagger v2 / PixAI / ViT (NCHW RGB) 专用打标器
 * - 支持纯离线 0 费用打标，或作为云端大模型 / 本地 MNN 前的高速初筛引擎
 */
@Singleton
class LocalOnnxClassifierService @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "LocalOnnxClassifier"
        private const val MODELS_DIR_NAME = "onnx_models"
        private const val MANIFEST_FILE = "manifest.json"

        const val KIND_TAGGER = "tagger"
        const val KIND_SIGLIP2 = "siglip2"
        const val KIND_NSFW_FAST = "nsfw_fast"
        const val PRESET_ID_NSFW_FAST = "nsfw_vit_224_fast"
        const val PRESET_ID_SIGLIP2_BASE_224 = "siglip2_base_224"

        val BUILTIN_PRESETS: List<OnnxModelPreset> = listOf(
            OnnxModelPreset(
                id = PRESET_ID_NSFW_FAST,
                name = "Falconsai NSFW 极速首筛",
                repoId = "onnx-community/nsfw_image_detection-ONNX",
                modelFile = "onnx/model_uint8.onnx",
                labelFile = "",
                approxSizeText = "~83 MB",
                badge = "隐私首筛专职 · 实拍+二次元",
                description = "Apache-2.0 开源 ViT-224 uint8 量化专职 NSFW 分类器，同时兼容真实实拍与二次元图，端侧单张约 40~80ms 快速判别是否移入隐私空间。",
                modelKind = KIND_NSFW_FAST
            ),
            OnnxModelPreset(
                id = "siglip2_base_224",
                name = "SigLIP 2 Base 224",
                repoId = "onnx-community/siglip2-base-patch16-224-ONNX",
                modelFile = "onnx/vision_model_uint8.onnx",
                labelFile = "",
                approxSizeText = "~365 MB",
                badge = "通用首选 · 中英零样本",
                description = "Google Apache-2.0 开源多语言图文对齐模型（Android CPU 兼容 uint8 版），支持风景/人像/美食/宠物/截图/文档/动漫全场景独立多标签；在「共享词表」新增任意中文标签免训练立刻生效，识图仅常驻 90MB 视觉塔。",
                modelKind = KIND_SIGLIP2,
                textModelFile = "onnx/text_model_uint8.onnx",
                tokenizerFile = "tokenizer.model"
            ),
            OnnxModelPreset(
                id = "siglip2_base_384",
                name = "SigLIP 2 Base 384",
                repoId = "onnx-community/siglip2-base-patch16-384-ONNX",
                modelFile = "onnx/vision_model_uint8.onnx",
                labelFile = "",
                approxSizeText = "~366 MB",
                badge = "高精零样本 · 384px",
                description = "384×384 高分辨率版 SigLIP 2（Android CPU 兼容 uint8 版），对手机截图、文档票据、远景小物体与构图细节的多标签识别更准确。",
                modelKind = KIND_SIGLIP2,
                textModelFile = "onnx/text_model_uint8.onnx",
                tokenizerFile = "tokenizer.model",
                logitScaleExp = Siglip2ZeroShotEngine.BASE_384_LOGIT_SCALE_EXP,
                logitBias = Siglip2ZeroShotEngine.BASE_384_LOGIT_BIAS
            ),
            OnnxModelPreset(
                id = "wd14_convnext_v3",
                name = "WD14 ConvNeXt v3",
                repoId = "SmilingWolf/wd-convnext-tagger-v3",
                modelFile = "model.onnx",
                labelFile = "selected_tags.csv",
                approxSizeText = "~395 MB",
                badge = "二次元推荐 · 均衡",
                description = "Apache-2.0 开源，自带 4 档 NSFW 分级 + 10,800+ 作品/角色/通用标签，手机端二次元打标速度与精度最均衡。"
            ),
            OnnxModelPreset(
                id = "wd14_swinv2_v3",
                name = "WD14 SwinV2 v3",
                repoId = "SmilingWolf/wd-swinv2-tagger-v3",
                modelFile = "model.onnx",
                labelFile = "selected_tags.csv",
                approxSizeText = "~467 MB",
                badge = "二次元高精度",
                description = "SwinV2 视觉架构，二次元人物、画风与细节识别准确度更高。"
            ),
            OnnxModelPreset(
                id = "wd14_eva02_large_v3",
                name = "WD14 EVA02-Large v3",
                repoId = "SmilingWolf/wd-eva02-large-tagger-v3",
                modelFile = "model.onnx",
                labelFile = "selected_tags.csv",
                approxSizeText = "~1.2 GB",
                badge = "二次元旗舰精度",
                description = "WD v3 家族最高精度版本，适合内存充足（≥8GB）的旗舰手机离线深度打标。"
            ),
            OnnxModelPreset(
                id = "camie_tagger_v2",
                name = "Camie Tagger v2",
                repoId = "Camais03/camie-tagger-v2",
                modelFile = "camie-tagger-v2.onnx",
                labelFile = "camie-tagger-v2-metadata.json",
                approxSizeText = "~789 MB",
                badge = "7万+ 新番标签",
                description = "基于 Danbooru 2024 训练集的新一代开源模型，覆盖大量 2024~2025 新番与新游角色。"
            )
        )

        private const val ONNX_MICRO_BATCH_MAX = 4

        /**
         * 将 ONNX 批量输出张量扁平数组按 batchCount 均匀切片为每张图的得分向量。
         */
        internal fun splitBatchedOutput(flatOutput: FloatArray, batchCount: Int): List<FloatArray> {
            if (batchCount <= 0) return emptyList()
            if (batchCount == 1) return listOf(flatOutput)
            if (flatOutput.isEmpty() || flatOutput.size % batchCount != 0) return emptyList()
            val stride = flatOutput.size / batchCount
            return List(batchCount) { idx ->
                flatOutput.copyOfRange(idx * stride, (idx + 1) * stride)
            }
        }

        /**
         * Falconsai 2 类 NSFW 分类器输出（[normalLogit, nsfwLogit]）数值稳定 Softmax 概率计算（纯函数，便于单测）。
         */
        fun computeBinaryNsfwProbability(logits: FloatArray): Float {
            if (logits.isEmpty()) return 0f
            if (logits.size == 1) {
                val x = logits[0].coerceIn(-30f, 30f)
                return (1.0 / (1.0 + kotlin.math.exp(-x.toDouble()))).toFloat().coerceIn(0f, 1f)
            }
            val a = logits[0].toDouble()
            val b = logits[1].toDouble()
            if (!a.isFinite() || !b.isFinite()) return 0f
            val m = maxOf(a, b)
            val ea = kotlin.math.exp(a - m)
            val eb = kotlin.math.exp(b - m)
            return (eb / (ea + eb)).toFloat().coerceIn(0f, 1f)
        }

        /**
         * 隐私新图首筛模型显式解析顺序（纯函数，便于单测）：
         * 1. 用户在隐私工作台显式选定的模型包；
         * 2. 已安装的专职 NSFW 极速首筛模型（KIND_NSFW_FAST）；
         * 3. 设置页当前激活的 ONNX 模型包；
         * 4. 任意其他已安装 ONNX 模型包。
         */
        fun resolveBestNsfwScreenerPackage(
            packages: List<OnnxModelPackage>,
            preferredId: String?,
            activeAppOnnxId: String?
        ): OnnxModelPackage? {
            if (packages.isEmpty()) return null
            if (!preferredId.isNullOrBlank()) {
                packages.firstOrNull { it.id == preferredId }?.let { return it }
            }
            packages.firstOrNull { it.isNsfwFast }?.let { return it }
            if (!activeAppOnnxId.isNullOrBlank()) {
                packages.firstOrNull { it.id == activeAppOnnxId }?.let { return it }
            }
            return packages.firstOrNull()
        }

        /**
         * 重要文件 / 证件防上云识别模型优选顺序（纯函数，便于单测）：
         * 1. 用户显式选定模型包；
         * 2. 已安装的 SigLIP 2 零样本多语言模型（唯一原生支持中文/英文任意重要文件关键词零样本检测）；
         * 3. 通用标签模型（非纯 NSFW 二分类模型）。
         */
        fun resolveBestDocGuardPackage(
            packages: List<OnnxModelPackage>,
            preferredId: String?,
            activeAppOnnxId: String?
        ): OnnxModelPackage? {
            if (packages.isEmpty()) return null
            if (!preferredId.isNullOrBlank()) {
                packages.firstOrNull { it.id == preferredId && !it.isNsfwFast }?.let { return it }
            }
            packages.firstOrNull { it.isSiglip2 }?.let { return it }
            if (!activeAppOnnxId.isNullOrBlank()) {
                packages.firstOrNull { it.id == activeAppOnnxId && !it.isNsfwFast }?.let { return it }
            }
            return packages.firstOrNull { !it.isNsfwFast }
        }
    }

    private val gson = Gson()
    private val sessionMutex = Mutex()
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeDownloadJob: Job? = null
    @Volatile
    private var activeHttpCall: okhttp3.Call? = null

    private val _downloadProgressFlow = MutableStateFlow<OnnxDownloadProgress?>(null)
    val downloadProgressFlow: StateFlow<OnnxDownloadProgress?> = _downloadProgressFlow.asStateFlow()

    private val _downloadEventFlow = MutableSharedFlow<OnnxDownloadEvent>(extraBufferCapacity = 4)
    val downloadEventFlow: SharedFlow<OnnxDownloadEvent> = _downloadEventFlow.asSharedFlow()

    // 持久化模型包变更版本与最新安装 ID：即使下载完成时用户不在设置页，返回设置页也会立即感知并自动激活
    private val _packagesVersionFlow = MutableStateFlow(0L)
    val packagesVersionFlow: StateFlow<Long> = _packagesVersionFlow.asStateFlow()

    private val _lastCompletedPackageIdFlow = MutableStateFlow<String?>(null)
    val lastCompletedPackageIdFlow: StateFlow<String?> = _lastCompletedPackageIdFlow.asStateFlow()

    fun consumeLastCompletedPackageId() {
        _lastCompletedPackageIdFlow.value = null
    }

    private fun notifyPackagesChanged(completedPkgId: String? = null) {
        if (!completedPkgId.isNullOrBlank()) {
            _lastCompletedPackageIdFlow.value = completedPkgId
        }
        _packagesVersionFlow.value = _packagesVersionFlow.value + 1L
    }

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
    private val modelsRootDir: File by lazy {
        File(context.filesDir, MODELS_DIR_NAME).apply { mkdirs() }
    }

    private var loadedPackageId: String? = null
    private var loadedSession: OrtSession? = null
    private var loadedInputName: String? = null
    private var loadedOutputIndex: Int = 0
    private var loadedPackage: OnnxModelPackage? = null
    private var loadedLabels: List<OnnxTagParser.OnnxTagEntry> = emptyList()
    private var loadedSupportsDynamicBatch: Boolean = false
    private var loadedSiglip2TextCache: Pair<String, Siglip2ZeroShotEngine.CachedTextEmbeddings>? = null

    /**
     * 列出已导入的全部本地 ONNX 模型包（同步清理旧版校验失败遗留的无 manifest 孤儿目录，释放空间）
     */
    suspend fun listPackages(): List<OnnxModelPackage> = withContext(Dispatchers.IO) {
        val dirs = modelsRootDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") } ?: return@withContext emptyList()
        val isDownloading = activeDownloadJob?.isActive == true
        val now = System.currentTimeMillis()
        dirs.mapNotNull { dir ->
            val manifest = File(dir, MANIFEST_FILE)
            if (!manifest.exists()) {
                // 清理历史异常中断遗留的孤儿目录（无 manifest.json 且非正在写入中），防止 365MB+ 死文件占满空间
                if (!isDownloading && now - dir.lastModified() > 30_000L) {
                    runCatching { dir.deleteRecursively() }
                }
                return@mapNotNull null
            }
            runCatching {
                val rawPkg = gson.fromJson(manifest.readText(), OnnxModelPackage::class.java) ?: return@mapNotNull null
                // Gson 反序列化旧版 manifest.json（无 modelKind 字段）时反射可能写入 null，必须做空安全兜底
                val safeKind = (rawPkg.modelKind as String?).orEmpty().ifBlank { KIND_TAGGER }
                val pkg = rawPkg.copy(
                    modelKind = safeKind,
                    logitScaleExp = if (rawPkg.logitScaleExp > 0f) rawPkg.logitScaleExp else Siglip2ZeroShotEngine.DEFAULT_LOGIT_SCALE_EXP,
                    logitBias = if (rawPkg.logitBias != 0f) rawPkg.logitBias else Siglip2ZeroShotEngine.DEFAULT_LOGIT_BIAS
                )
                val modelFile = File(dir, pkg.modelFileName)
                if (!modelFile.exists() || modelFile.length() <= 0L) return@mapNotNull null
                if (pkg.isSiglip2) {
                    val txtOk = pkg.textModelFileName?.let { File(dir, it).let { f -> f.exists() && f.length() > 0L } } == true
                    val tokOk = pkg.tokenizerFileName?.let { File(dir, it).let { f -> f.exists() && f.length() > 0L } } == true
                    if (!txtOk || !tokOk) return@mapNotNull null
                }
                pkg
            }.getOrNull()
        }.sortedByDescending { it.importedAt }
    }

    fun getPackageDir(pkg: OnnxModelPackage): File = File(modelsRootDir, pkg.id)
    fun getModelFile(pkg: OnnxModelPackage): File = File(getPackageDir(pkg), pkg.modelFileName)
    fun getLabelFile(pkg: OnnxModelPackage): File? =
        pkg.labelFileName?.takeIf { it.isNotBlank() }?.let { File(getPackageDir(pkg), it) }
    fun getTextModelFile(pkg: OnnxModelPackage): File? =
        pkg.textModelFileName?.takeIf { it.isNotBlank() }?.let { File(getPackageDir(pkg), it) }
    fun getTokenizerFile(pkg: OnnxModelPackage): File? =
        pkg.tokenizerFileName?.takeIf { it.isNotBlank() }?.let { File(getPackageDir(pkg), it) }

    private fun stagingDirFor(presetId: String): File =
        File(modelsRootDir, ".staging_$presetId")

    private fun stagingBytesOf(presetId: String): Long {
        val dir = stagingDirFor(presetId)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * 返回每个内置模型当前已缓存的断点续传字节数
     */
    suspend fun listPartialCacheBytes(): Map<String, Long> = withContext(Dispatchers.IO) {
        BUILTIN_PRESETS.mapNotNull { preset ->
            val bytes = stagingBytesOf(preset.id)
            if (bytes > 0L) preset.id to bytes else null
        }.toMap()
    }

    /**
     * 清理指定模型的断点续传缓存
     */
    suspend fun clearPartialCache(presetId: String) = withContext(Dispatchers.IO) {
        if (_downloadProgressFlow.value?.presetId == presetId) {
            pauseActiveDownload()
        }
        stagingDirFor(presetId).deleteRecursively()
    }

    /**
     * 暂停当前下载（保留已下载的 .part 文件，下次一键断点续传，绝不白瞎流量）
     */
    fun pauseActiveDownload() {
        activeHttpCall?.cancel()
        activeHttpCall = null
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        _downloadProgressFlow.value = null
    }

    /**
     * 在应用级后台协程启动断点续传下载（切页面/关抽屉/旋屏都不会中断）
     * - 兼容标准 Tagger（标签表 + ONNX 主权重）与 SigLIP 2 零样本双塔（tokenizer.model + vision_model_int8.onnx + text_model_int8.onnx）
     */
    fun startPresetDownloadInBackground(
        preset: OnnxModelPreset,
        useMirror: Boolean = true
    ) {
        if (activeDownloadJob?.isActive == true) return
        activeDownloadJob = downloadScope.launch {
            val stagingDir = stagingDirFor(preset.id).apply { mkdirs() }
            val existingCachedBytes = stagingBytesOf(preset.id)

            _downloadProgressFlow.value = OnnxDownloadProgress(
                presetId = preset.id,
                stageText = if (existingCachedBytes > 0L) {
                    "正在断点续传 ${preset.name}..."
                } else {
                    "正在连接 ${if (useMirror) "国内镜像" else "HuggingFace"}..."
                },
                downloadedBytes = existingCachedBytes
            )

            try {
                if (preset.isSiglip2) {
                    // 清理旧版本残留在断点目录中的不兼容 int8 权重（保留通用 tokenizer.model 免重复下载）
                    listOf("vision_model_int8.onnx", "vision_model_int8.onnx.part", "text_model_int8.onnx", "text_model_int8.onnx.part")
                        .forEach { stale -> runCatching { File(stagingDir, stale).takeIf { it.exists() }?.delete() } }

                    val tokRemote = preset.tokenizerFile ?: "tokenizer.model"
                    val txtRemote = preset.textModelFile ?: "onnx/text_model_uint8.onnx"
                    val visRemote = preset.modelFile

                    val tokReady = downloadPresetArtifactToStaging(
                        preset = preset,
                        stagingDir = stagingDir,
                        remotePath = tokRemote,
                        localName = preset.localTokenizerFileName ?: "tokenizer.model",
                        useMirror = useMirror,
                        stagePrefix = "(1/3) 下载多语言分词词表"
                    )
                    val visReady = downloadPresetArtifactToStaging(
                        preset = preset,
                        stagingDir = stagingDir,
                        remotePath = visRemote,
                        localName = preset.localModelFileName,
                        useMirror = useMirror,
                        stagePrefix = "(2/3) 下载 SigLIP 2 视觉编码器"
                    )
                    val txtReady = downloadPresetArtifactToStaging(
                        preset = preset,
                        stagingDir = stagingDir,
                        remotePath = txtRemote,
                        localName = preset.localTextModelFileName ?: "text_model_uint8.onnx",
                        useMirror = useMirror,
                        stagePrefix = "(3/3) 下载 SigLIP 2 文本编码器"
                    )

                    // 先在 stagingDir 原地校验视觉塔规格：若校验失败绝不移走缓存、绝不遗留孤儿目录！
                    _downloadProgressFlow.value = OnnxDownloadProgress(
                        presetId = preset.id,
                        stageText = "正在校验 SigLIP 2 视觉编码器..."
                    )
                    val spec = inspectOnnxModelSpec(
                        pkgId = preset.id,
                        onnxFile = visReady,
                        isSiglip2 = true
                    )

                    // 替换旧版同名预设，避免重复下载占用双倍存储空间
                    val existingSame = listPackages().filter { it.name == preset.name || it.id.startsWith("${preset.id}_") }
                    val pkgId = "${preset.id}_${System.currentTimeMillis().toString().takeLast(5)}"
                    val finalDir = File(modelsRootDir, pkgId).apply { mkdirs() }
                    val pkg = try {
                        val finalTok = moveOrCopy(tokReady, File(finalDir, tokReady.name))
                        val finalVis = moveOrCopy(visReady, File(finalDir, visReady.name))
                        val finalTxt = moveOrCopy(txtReady, File(finalDir, txtReady.name))
                        writeManifestFromSpec(
                            pkgId = pkgId,
                            pkgName = preset.name,
                            targetDir = finalDir,
                            onnxFile = finalVis,
                            labelFile = null,
                            spec = spec,
                            modelKind = KIND_SIGLIP2,
                            textModelFile = finalTxt,
                            tokenizerFile = finalTok,
                            logitScaleExp = preset.logitScaleExp,
                            logitBias = preset.logitBias
                        )
                    } catch (moveErr: Exception) {
                        runCatching { finalDir.deleteRecursively() }
                        throw moveErr
                    }

                    // 清理旧同名包并移除 staging 临时目录（manifest 已落盘，模型此时已 100% 安装完毕）
                    existingSame.forEach { old -> runCatching { deletePackageInternal(old.id) } }
                    stagingDir.deleteRecursively()

                    // 预热内置多语言概念向量缓存，编码完成后立即释放 270MB 文本编码器（即使跳过也不影响已安装状态）
                    _downloadProgressFlow.value = OnnxDownloadProgress(
                        presetId = preset.id,
                        stageText = "正在预编码中文零样本向量缓存（仅首次）..."
                    )
                    runCatching {
                        Siglip2ZeroShotEngine.loadOrBuildTextEmbeddings(
                            packageDir = finalDir,
                            textModelFile = File(finalDir, pkg.textModelFileName ?: "text_model_uint8.onnx"),
                            tokenizerFile = File(finalDir, pkg.tokenizerFileName ?: "tokenizer.model"),
                            concepts = Siglip2ZeroShotEngine.BUILTIN_CONCEPTS
                        )
                    }.onFailure {
                        Log.w(TAG, "预编码 SigLIP 2 文本缓存跳过（将在首次识图时自动构建）: ${it.message}")
                    }
                    notifyPackagesChanged(completedPkgId = pkg.id)
                    _downloadProgressFlow.value = null
                    _downloadEventFlow.tryEmit(OnnxDownloadEvent.Completed(pkg))
                    return@launch
                }

                if (preset.isNsfwFast) {
                    val modelReadyFile = downloadPresetArtifactToStaging(
                        preset = preset,
                        stagingDir = stagingDir,
                        remotePath = preset.modelFile,
                        localName = preset.localModelFileName,
                        useMirror = useMirror,
                        stagePrefix = "下载 ${preset.name}"
                    )
                    _downloadProgressFlow.value = OnnxDownloadProgress(
                        presetId = preset.id,
                        stageText = "正在校验 NSFW 首筛模型规格...",
                        downloadedBytes = modelReadyFile.length(),
                        totalBytes = modelReadyFile.length()
                    )
                    val spec = inspectOnnxModelSpec(
                        pkgId = preset.id,
                        onnxFile = modelReadyFile,
                        isSiglip2 = true // 224x224 NCHW RGB mean=0.5 std=0.5 规格一致
                    )
                    val existingSame = listPackages().filter { it.name == preset.name || it.id.startsWith("${preset.id}_") }
                    val pkgId = "${preset.id}_${System.currentTimeMillis().toString().takeLast(5)}"
                    val finalDir = File(modelsRootDir, pkgId).apply { mkdirs() }
                    val pkg = try {
                        val finalModel = moveOrCopy(modelReadyFile, File(finalDir, modelReadyFile.name))
                        writeManifestFromSpec(
                            pkgId = pkgId,
                            pkgName = preset.name,
                            targetDir = finalDir,
                            onnxFile = finalModel,
                            labelFile = null,
                            spec = spec,
                            modelKind = KIND_NSFW_FAST
                        )
                    } catch (moveErr: Exception) {
                        runCatching { finalDir.deleteRecursively() }
                        throw moveErr
                    }
                    existingSame.forEach { old -> runCatching { deletePackageInternal(old.id) } }
                    stagingDir.deleteRecursively()
                    notifyPackagesChanged(completedPkgId = pkg.id)
                    _downloadProgressFlow.value = null
                    _downloadEventFlow.tryEmit(OnnxDownloadEvent.Completed(pkg))
                    return@launch
                }

                // 标准 Tagger 下载（标签词表 + ONNX 主权重）
                val labelReadyFile = downloadPresetArtifactToStaging(
                    preset = preset,
                    stagingDir = stagingDir,
                    remotePath = preset.labelFile,
                    localName = preset.localLabelFileName,
                    useMirror = useMirror,
                    stagePrefix = "下载标签词表"
                )
                val modelReadyFile = downloadPresetArtifactToStaging(
                    preset = preset,
                    stagingDir = stagingDir,
                    remotePath = preset.modelFile,
                    localName = preset.localModelFileName,
                    useMirror = useMirror,
                    stagePrefix = "下载 ${preset.name}"
                )

                _downloadProgressFlow.value = OnnxDownloadProgress(
                    presetId = preset.id,
                    stageText = "正在校验模型张量规格...",
                    downloadedBytes = modelReadyFile.length(),
                    totalBytes = modelReadyFile.length()
                )
                // 原地校验，失败不销毁断点缓存
                val spec = inspectOnnxModelSpec(
                    pkgId = preset.id,
                    onnxFile = modelReadyFile,
                    isSiglip2 = false
                )
                val existingSame = listPackages().filter { it.name == preset.name || it.id.startsWith("${preset.id}_") }
                val pkgId = "${preset.id}_${System.currentTimeMillis().toString().takeLast(5)}"
                val finalDir = File(modelsRootDir, pkgId).apply { mkdirs() }
                val pkg = try {
                    val finalLabel = moveOrCopy(labelReadyFile, File(finalDir, labelReadyFile.name))
                    val finalModel = moveOrCopy(modelReadyFile, File(finalDir, modelReadyFile.name))
                    writeManifestFromSpec(
                        pkgId = pkgId,
                        pkgName = preset.name,
                        targetDir = finalDir,
                        onnxFile = finalModel,
                        labelFile = finalLabel,
                        spec = spec
                    )
                } catch (moveErr: Exception) {
                    runCatching { finalDir.deleteRecursively() }
                    throw moveErr
                }
                existingSame.forEach { old -> runCatching { deletePackageInternal(old.id) } }
                stagingDir.deleteRecursively()
                notifyPackagesChanged(completedPkgId = pkg.id)
                _downloadProgressFlow.value = null
                _downloadEventFlow.tryEmit(OnnxDownloadEvent.Completed(pkg))
            } catch (e: CancellationException) {
                val cached = stagingBytesOf(preset.id)
                _downloadProgressFlow.value = null
                _downloadEventFlow.tryEmit(OnnxDownloadEvent.Paused(preset.name, cached))
                throw e
            } catch (e: Exception) {
                val cached = stagingBytesOf(preset.id)
                Log.e(TAG, "下载内置 ONNX 模型中断（已保留 ${cached / (1024 * 1024)}MB 断点）: ${preset.name}", e)
                _downloadProgressFlow.value = null
                _downloadEventFlow.tryEmit(
                    OnnxDownloadEvent.Failed(
                        presetName = preset.name,
                        error = e.message ?: "网络连接中断",
                        cachedBytes = cached
                    )
                )
            } finally {
                activeHttpCall = null
            }
        }
    }

    private suspend fun downloadPresetArtifactToStaging(
        preset: OnnxModelPreset,
        stagingDir: File,
        remotePath: String,
        localName: String,
        useMirror: Boolean,
        stagePrefix: String
    ): File {
        val readyFile = File(stagingDir, localName)
        if (readyFile.exists() && readyFile.length() > 0L) return readyFile
        val partFile = File(stagingDir, "$localName.part")
        downloadFileWithResumeAndRetry(
            presetId = preset.id,
            url = preset.fileUrl(remotePath, useMirror),
            partFile = partFile,
            stagePrefix = stagePrefix
        )
        if (readyFile.exists()) readyFile.delete()
        if (!partFile.renameTo(readyFile)) {
            partFile.copyTo(readyFile, overwrite = true)
            partFile.delete()
        }
        return readyFile
    }

    private fun moveOrCopy(src: File, dst: File): File {
        dst.parentFile?.mkdirs()
        if (dst.exists()) dst.delete()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
        return dst
    }

    /**
     * 带 HTTP Range 断点续传 + 自动重连（最多 8 次）的流式下载器
     */
    private suspend fun downloadFileWithResumeAndRetry(
        presetId: String,
        url: String,
        partFile: File,
        stagePrefix: String,
        maxReconnects: Int = 8
    ) {
        var lastError: Exception? = null
        var knownTotalBytes = -1L

        for (attempt in 0..maxReconnects) {
            coroutineContext.ensureActive()
            val existingBytes = if (partFile.exists()) partFile.length() else 0L
            if (attempt > 0) {
                val waitSec = (attempt * 2).coerceAtMost(8)
                _downloadProgressFlow.value = OnnxDownloadProgress(
                    presetId = presetId,
                    stageText = "网络波动，${waitSec}s 后自动断点续传 ($attempt/$maxReconnects)...",
                    downloadedBytes = existingBytes,
                    totalBytes = knownTotalBytes
                )
                delay(waitSec * 1000L)
            }

            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "AIAlbumAssistant/1.3")
                    .header("Accept-Encoding", "identity")
                    .get()
                if (existingBytes > 0L) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                }
                val call = downloadClient.newCall(reqBuilder.build())
                activeHttpCall = call
                call.execute().use { response ->
                    // HTTP 416: 可能本地 .part 已下完，核对 Content-Range 总长度
                    if (response.code == 416) {
                        val contentRange = response.header("Content-Range").orEmpty()
                        val serverTotal = contentRange.substringAfter('/', "").toLongOrNull()
                        if (serverTotal != null && existingBytes >= serverTotal) {
                            knownTotalBytes = serverTotal
                            _downloadProgressFlow.value = OnnxDownloadProgress(presetId, stagePrefix, serverTotal, serverTotal)
                            return
                        }
                        // 范围异常，清空重下
                        partFile.delete()
                        throw java.io.IOException("服务器返回 416，已重置分片准备重连")
                    }
                    if (!response.isSuccessful && response.code != 206) {
                        error("HTTP ${response.code}: ${response.message}")
                    }

                    val isPartial = response.code == 206 && existingBytes > 0L
                    val body = response.body ?: error("响应体为空")
                    val contentLen = body.contentLength()
                    val rangeTotal = response.header("Content-Range")
                        ?.substringAfter('/', "")
                        ?.toLongOrNull()
                    knownTotalBytes = when {
                        rangeTotal != null && rangeTotal > 0L -> rangeTotal
                        isPartial && contentLen > 0L -> existingBytes + contentLen
                        !isPartial && contentLen > 0L -> contentLen
                        else -> knownTotalBytes
                    }

                    var downloaded = if (isPartial) existingBytes else 0L
                    var lastReportMs = 0L
                    val buffer = ByteArray(64 * 1024)
                    val label = if (isPartial) "续传中 · $stagePrefix" else stagePrefix

                    body.byteStream().use { input ->
                        FileOutputStream(partFile, isPartial).use { out ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastReportMs >= 180L) {
                                    lastReportMs = now
                                    _downloadProgressFlow.value = OnnxDownloadProgress(
                                        presetId = presetId,
                                        stageText = label,
                                        downloadedBytes = downloaded,
                                        totalBytes = knownTotalBytes
                                    )
                                }
                            }
                            out.flush()
                        }
                    }

                    // 校验是否提前截断（服务器声明了总长度但实际不足 -> 触发自动续传）
                    if (knownTotalBytes > 0L && downloaded < knownTotalBytes) {
                        throw java.io.IOException("连接提前断开 ($downloaded / $knownTotalBytes)")
                    }

                    _downloadProgressFlow.value = OnnxDownloadProgress(
                        presetId = presetId,
                        stageText = stagePrefix,
                        downloadedBytes = downloaded,
                        totalBytes = if (knownTotalBytes > 0L) knownTotalBytes else downloaded
                    )
                    return
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val msg = e.message.orEmpty()
                if (msg.contains("HTTP 401") || msg.contains("HTTP 403") || msg.contains("HTTP 404")) {
                    throw e
                }
            }
        }
        throw lastError ?: java.io.IOException("多次自动重连后仍未完成，已保留本地断点缓存")
    }

    /**
     * 从 SAF Uri 导入外置模型包（支持 .zip 打包文件或单文件 .onnx）
     */
    suspend fun importModelUri(
        uri: Uri,
        displayName: String? = null
    ): Result<OnnxModelPackage> = withContext(Dispatchers.IO) {
        val rawName = (displayName?.takeIf { it.isNotBlank() }
            ?: queryDisplayName(uri)
            ?: "local_model_${System.currentTimeMillis()}").trim()
        val lower = rawName.lowercase()
        val pkgId = UUID.randomUUID().toString().take(12)
        val targetDir = File(modelsRootDir, pkgId).apply { mkdirs() }

        try {
            var onnxFile: File? = null
            var labelFile: File? = null

            if (lower.endsWith(".zip")) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    ZipInputStream(input).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                val entryName = File(entry.name).name // 防止 Zip Slip 路径穿越
                                val entryLower = entryName.lowercase()
                                val dest = File(targetDir, entryName)
                                if (entryLower.endsWith(".onnx") ||
                                    entryLower.endsWith(".onnx.data") ||
                                    entryLower.endsWith(".data") ||
                                    entryLower.endsWith(".csv") ||
                                    entryLower.endsWith(".json") ||
                                    entryLower.endsWith(".txt")
                                ) {
                                    FileOutputStream(dest).use { out ->
                                        zis.copyTo(out)
                                    }
                                    when {
                                        entryLower.endsWith(".onnx") && onnxFile == null -> onnxFile = dest
                                        (entryLower.endsWith(".csv") || entryLower.endsWith(".json") || entryLower.endsWith(".txt")) &&
                                            entryLower != MANIFEST_FILE -> {
                                            if (labelFile == null || entryLower.contains("tag") || entryLower.contains("label") || entryLower.contains("meta")) {
                                                labelFile = dest
                                            }
                                        }
                                    }
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                } ?: error("无法读取所选 ZIP 文件")
            } else if (lower.endsWith(".onnx")) {
                val dest = File(targetDir, rawName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { out -> input.copyTo(out) }
                } ?: error("无法读取所选 ONNX 文件")
                onnxFile = dest
            } else {
                error("仅支持 .zip 模型包或 .onnx 模型文件")
            }

            val resolvedOnnx = onnxFile ?: error("未在所选文件中找到 .onnx 模型权重")
            val pkgName = rawName.substringBeforeLast('.').ifBlank { resolvedOnnx.nameWithoutExtension }
            val pkg = inspectAndWriteManifest(
                pkgId = pkgId,
                pkgName = pkgName,
                targetDir = targetDir,
                onnxFile = resolvedOnnx,
                labelFile = labelFile
            )
            notifyPackagesChanged(completedPkgId = pkg.id)
            Result.success(pkg)
        } catch (e: Exception) {
            targetDir.deleteRecursively()
            Log.e(TAG, "导入 ONNX 模型失败", e)
            Result.failure(e)
        }
    }

    /**
     * 为已导入的 ONNX 模型补挂/替换标签表（.csv / .json / .txt）
     */
    suspend fun attachLabelFile(
        packageId: String,
        labelUri: Uri,
        displayName: String? = null
    ): Result<OnnxModelPackage> = withContext(Dispatchers.IO) {
        try {
            val packages = listPackages()
            val existing = packages.find { it.id == packageId } ?: error("未找到模型包")
            val dir = File(modelsRootDir, existing.id)
            val rawName = (displayName?.takeIf { it.isNotBlank() }
                ?: queryDisplayName(labelUri)
                ?: "selected_tags.csv").trim()
            val dest = File(dir, File(rawName).name)
            context.contentResolver.openInputStream(labelUri)?.use { input ->
                FileOutputStream(dest).use { out -> input.copyTo(out) }
            } ?: error("无法读取标签文件")

            val parsed = OnnxTagParser.parseLabelFile(dest.name, dest.readText())
            if (parsed.isEmpty()) {
                dest.delete()
                error("标签文件解析为空，请检查是否为标准 CSV/JSON/TXT 格式")
            }

            val updated = existing.copy(
                labelFileName = dest.name,
                tagCount = parsed.size
            )
            File(dir, MANIFEST_FILE).writeText(gson.toJson(updated))
            sessionMutex.withLock {
                if (loadedPackageId == packageId) {
                    loadedPackage = updated
                    loadedLabels = parsed
                }
            }
            Result.success(updated)
        } catch (e: Exception) {
            Log.e(TAG, "绑定标签表失败", e)
            Result.failure(e)
        }
    }

    /**
     * 读取指定 ONNX 模型包当前绑定的原始标签索引表（供「标签表管理」抽屉浏览、检索并联动共享词表）
     */
    suspend fun loadPackageLabels(packageId: String): List<OnnxTagParser.OnnxTagEntry> = withContext(Dispatchers.IO) {
        val pkg = listPackages().find { it.id == packageId } ?: return@withContext emptyList()
        if (pkg.isSiglip2) {
            return@withContext Siglip2ZeroShotEngine.BUILTIN_CONCEPTS
                .filterNot { it.isNsfwProbeOnly }
                .mapIndexed { idx, c ->
                    OnnxTagParser.OnnxTagEntry(
                        index = idx,
                        name = c.displayTag,
                        category = OnnxTagParser.CAT_GENERAL
                    )
                }
        }
        val labelFile = getLabelFile(pkg)?.takeIf { it.exists() } ?: return@withContext emptyList()
        runCatching {
            OnnxTagParser.parseLabelFile(labelFile.name, labelFile.readText())
        }.getOrDefault(emptyList())
    }

    private suspend fun deletePackageInternal(packageId: String) {
        sessionMutex.withLock {
            if (loadedPackageId == packageId) {
                runCatching { loadedSession?.close() }
                loadedSession = null
                loadedPackageId = null
                loadedPackage = null
                loadedLabels = emptyList()
                loadedOutputIndex = 0
            }
            if (loadedSiglip2TextCache?.first == packageId) {
                loadedSiglip2TextCache = null
            }
        }
        File(modelsRootDir, packageId).deleteRecursively()
    }

    suspend fun deletePackage(packageId: String) = withContext(Dispatchers.IO) {
        deletePackageInternal(packageId)
        notifyPackagesChanged()
    }

    private fun ensureSiglip2TextCacheLocked(
        pkg: OnnxModelPackage,
        rules: OnnxTagRulesConfig,
        extraImportantDocKeywords: List<String> = emptyList()
    ): Siglip2ZeroShotEngine.CachedTextEmbeddings {
        val concepts = if (extraImportantDocKeywords.isEmpty()) {
            Siglip2ZeroShotEngine.buildActiveConcepts(rules)
        } else {
            Siglip2ZeroShotEngine.buildGuardConcepts(rules, extraImportantDocKeywords)
        }
        val txtFile = getTextModelFile(pkg) ?: error("SigLIP 2 模型包缺少 text_model_int8.onnx")
        val tokFile = getTokenizerFile(pkg) ?: error("SigLIP 2 模型包缺少 tokenizer.model")
        val expectedFp = Siglip2ZeroShotEngine.computeFingerprint(concepts, txtFile.length())
        val existing = loadedSiglip2TextCache
        if (existing != null && existing.first == pkg.id && existing.second.fingerprint == expectedFp) {
            return existing.second
        }
        val built = Siglip2ZeroShotEngine.loadOrBuildTextEmbeddings(
            packageDir = getPackageDir(pkg),
            textModelFile = txtFile,
            tokenizerFile = tokFile,
            concepts = concepts
        )
        loadedSiglip2TextCache = pkg.id to built
        return built
    }

    /**
     * 使用本地 SigLIP 2 零样本模型批量检测重要文件（证件/银行卡/合同/病历/票据/密码 + 自定义关键词）与 NSFW 风险分。
     * 返回 `imageId -> ImportantDocProbeResult`。
     */
    suspend fun screenImportantDocsWithSiglip2(
        packageId: String?,
        images: List<Pair<String, ByteArray>>,
        docThreshold: Float,
        customDocKeywords: List<String> = emptyList(),
        aiBackground: String = "white",
        tagRules: OnnxTagRulesConfig = OnnxTagRulesConfig(),
        enabledDocCategories: Set<String> = Siglip2ZeroShotEngine.DEFAULT_ENABLED_DOC_CATEGORIES,
        minNonDocMargin: Float = -0.06f
    ): Map<String, Siglip2ZeroShotEngine.ImportantDocProbeResult> = withContext(Dispatchers.IO) {
        if (images.isEmpty()) return@withContext emptyMap()
        val pkg = resolvePackage(packageId)?.takeIf { it.isSiglip2 }
            ?: listPackages().firstOrNull { it.isSiglip2 }
            ?: return@withContext emptyMap()

        val (supportsDynamicBatch, textCache) = runCatching {
            sessionMutex.withLock {
                ensureSessionLoadedLocked(pkg)
                val cache = ensureSiglip2TextCacheLocked(pkg, tagRules, customDocKeywords)
                loadedSupportsDynamicBatch to cache
            }
        }.getOrElse { e ->
            Log.w(TAG, "SigLIP 2 防火墙重要文件会话初始化失败: ${e.message}")
            return@withContext emptyMap()
        }

        val microBatchSize = if (supportsDynamicBatch) ONNX_MICRO_BATCH_MAX else 1
        val out = LinkedHashMap<String, Siglip2ZeroShotEngine.ImportantDocProbeResult>(images.size)
        for (chunk in images.chunked(microBatchSize)) {
            val prepared = coroutineScope {
                chunk.map { (id, rawBytes) ->
                    async(Dispatchers.Default) {
                        val floatData = runCatching {
                            val bmp = decodeBitmapForOnnx(rawBytes, maxOf(pkg.inputWidth, pkg.inputHeight), aiBackground)
                                ?: return@runCatching null
                            try {
                                bitmapToFloatArray(
                                    bitmap = bmp,
                                    targetW = pkg.inputWidth,
                                    targetH = pkg.inputHeight,
                                    isNchw = pkg.isNchw,
                                    isBgr = pkg.isBgr,
                                    normalizeUnit = pkg.normalizeUnit,
                                    normalizeMeanHalf = true
                                )
                            } finally {
                                bmp.recycle()
                            }
                        }.getOrNull()
                        id to floatData
                    }
                }.awaitAll()
            }
            val valid = prepared.mapNotNull { (id, arr) -> if (arr != null) id to arr else null }
            if (valid.isEmpty()) continue
            val embById = HashMap<String, FloatArray>(valid.size)
            val batchAttempt = if (valid.size > 1 && loadedSupportsDynamicBatch) {
                runCatching { runFloatBatchInference(pkg, valid.map { it.second }) }
            } else null
            if (batchAttempt != null && batchAttempt.isSuccess && batchAttempt.getOrThrow().size == valid.size) {
                batchAttempt.getOrThrow().forEachIndexed { idx, vec ->
                    embById[valid[idx].first] = vec
                }
            } else {
                for ((id, arr) in valid) {
                    runCatching { runFloatBatchInference(pkg, listOf(arr)).first() }.getOrNull()?.let {
                        embById[id] = it
                    }
                }
            }
            for ((id, vec) in embById) {
                out[id] = Siglip2ZeroShotEngine.scoreImportantDocFromEmbedding(
                    rawImageEmbedding = vec,
                    textCache = textCache,
                    docThreshold = docThreshold,
                    logitScaleExp = pkg.logitScaleExp,
                    logitBias = pkg.logitBias,
                    enabledDocCategories = enabledDocCategories,
                    minNonDocMargin = minNonDocMargin
                )
            }
        }
        out
    }

    /**
     * 实测加载模型并执行一次推理，返回输入张量规格与耗时
     */
    suspend fun verifyPackage(packageId: String?): ProtocolProbeResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val pkg = resolvePackage(packageId)
                ?: return@withContext ProtocolProbeResult(
                    success = false,
                    effectiveProvider = ApiProfile.PROVIDER_LOCAL_ONNX,
                    endpointUrl = "local://onnx",
                    latencyMs = 0L,
                    summary = "尚未导入本地 ONNX 模型包",
                    detail = "请先在「本地 ONNX 模型包管理」导入 .zip 或 .onnx 文件"
                )

            val textCacheCount = if (pkg.isSiglip2) {
                sessionMutex.withLock {
                    ensureSiglip2TextCacheLocked(pkg, OnnxTagRulesConfig()).conceptCount
                }
            } else pkg.tagCount

            val dummyBitmap = Bitmap.createBitmap(pkg.inputWidth.coerceIn(64, 512), pkg.inputHeight.coerceIn(64, 512), Bitmap.Config.ARGB_8888)
            dummyBitmap.eraseColor(Color.WHITE)
            val scores = runSingleBitmapInference(pkg, dummyBitmap)
            dummyBitmap.recycle()
            val elapsed = System.currentTimeMillis() - start
            ProtocolProbeResult(
                success = true,
                effectiveProvider = ApiProfile.PROVIDER_LOCAL_ONNX,
                endpointUrl = "local://${pkg.name} (${pkg.shapeSummary})",
                latencyMs = elapsed,
                summary = when {
                    pkg.isSiglip2 -> "SigLIP 2 零样本推理正常 · ${elapsed}ms · 向量 ${scores.size} 维 · 概念 $textCacheCount 项"
                    pkg.isNsfwFast -> "NSFW 极速首筛推理正常 · ${elapsed}ms · 输出 ${scores.size} 类"
                    else -> "本地推理正常 · ${elapsed}ms · 输出 ${scores.size} 维 · 标签 ${pkg.tagCount} 项"
                }
            )
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - start
            ProtocolProbeResult(
                success = false,
                effectiveProvider = ApiProfile.PROVIDER_LOCAL_ONNX,
                endpointUrl = "local://onnx",
                latencyMs = elapsed,
                summary = "本地 ONNX 推理失败 (${elapsed}ms)",
                detail = e.message?.take(220)
            )
        }
    }

    /**
     * 使用本地 ONNX 模型对一批图片进行离线推理打标：
     * - 批次内并行解码预处理为浮点张量并立即释放 Bitmap；
     * - 若模型第一维支持动态批次（如 WD14 / Camie / PixAI / SigLIP 常见 [-1, ...]），以微批（最高 4 张）一次执行 session.run 提升吞吐；
     * - 静态批次（[1, ...]）或微批执行异常时无缝回退单图推理，确保 100% 兼容任意第三方 ONNX 模型。
     */
    suspend fun classifyImages(
        packageId: String?,
        images: List<Pair<String, ByteArray>>,
        aiBackground: String = "white",
        gifImageIds: Set<String> = emptySet(),
        detailCategories: Set<String> = DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES,
        tagRules: OnnxTagRulesConfig = OnnxTagRulesConfig()
    ): List<OnnxTagParser.OnnxParsedPrediction> = withContext(Dispatchers.IO) {
        if (images.isEmpty()) return@withContext emptyList()
        val pkg = resolvePackage(packageId)
            ?: return@withContext images.map { (id, _) ->
                OnnxTagParser.OnnxParsedPrediction(
                    result = ClassificationResult(
                        id = id, category = null, subcategory = null, tags = emptyList(),
                        description = null, confidence = 0f, nsfw = null,
                        error = "未找到可用的本地 ONNX 模型包，请先在设置页导入"
                    ),
                    needsCloudRefinement = true,
                    topScore = 0f
                )
            }

        val (supportsDynamicBatch, labels, siglip2TextCache) = try {
            sessionMutex.withLock {
                ensureSessionLoadedLocked(pkg)
                val s2Cache = if (pkg.isSiglip2) {
                    ensureSiglip2TextCacheLocked(pkg, tagRules)
                } else null
                Triple(loadedSupportsDynamicBatch, loadedLabels, s2Cache)
            }
        } catch (e: Exception) {
            Log.e(TAG, "初始化本地 ONNX 会话失败", e)
            return@withContext images.map { (id, _) ->
                OnnxTagParser.OnnxParsedPrediction(
                    result = ClassificationResult(
                        id = id, category = null, subcategory = null, tags = emptyList(),
                        description = null, confidence = 0f, nsfw = null,
                        error = "本地 ONNX 会话初始化失败: ${e.message}"
                    ),
                    needsCloudRefinement = true,
                    topScore = 0f
                )
            }
        }

        val microBatchSize = if (supportsDynamicBatch) ONNX_MICRO_BATCH_MAX else 1
        val outPredictions = ArrayList<OnnxTagParser.OnnxParsedPrediction>(images.size)

        for (chunk in images.chunked(microBatchSize)) {
            val prepared: List<Pair<String, FloatArray?>> = coroutineScope {
                chunk.map { (id, rawBytes) ->
                    async(Dispatchers.Default) {
                        val floatData = runCatching {
                            val bmp = decodeBitmapForOnnx(rawBytes, maxOf(pkg.inputWidth, pkg.inputHeight), aiBackground)
                                ?: return@runCatching null
                            try {
                                bitmapToFloatArray(
                                    bitmap = bmp,
                                    targetW = pkg.inputWidth,
                                    targetH = pkg.inputHeight,
                                    isNchw = pkg.isNchw,
                                    isBgr = pkg.isBgr,
                                    normalizeUnit = pkg.normalizeUnit,
                                    normalizeMeanHalf = pkg.normalizeMeanHalf || pkg.isSiglip2
                                )
                            } finally {
                                bmp.recycle()
                            }
                        }.getOrNull()
                        id to floatData
                    }
                }.awaitAll()
            }

            val validItems = prepared.mapNotNull { (id, arr) -> if (arr != null) id to arr else null }
            val scoresById = HashMap<String, Result<FloatArray>>(validItems.size)

            if (validItems.isNotEmpty()) {
                val batchAttempt = if (validItems.size > 1 && loadedSupportsDynamicBatch) {
                    runCatching {
                        runFloatBatchInference(pkg, validItems.map { it.second })
                    }
                } else {
                    null
                }

                if (batchAttempt != null && batchAttempt.isSuccess) {
                    val scoreRows = batchAttempt.getOrThrow()
                    if (scoreRows.size == validItems.size) {
                        validItems.forEachIndexed { idx, (id, _) ->
                            scoresById[id] = Result.success(scoreRows[idx])
                        }
                    } else {
                        loadedSupportsDynamicBatch = false
                    }
                } else if (batchAttempt != null && batchAttempt.isFailure) {
                    Log.w(TAG, "ONNX 动态微批(${validItems.size}) 失败，自动回退单图推理: ${batchAttempt.exceptionOrNull()?.message}")
                    loadedSupportsDynamicBatch = false
                }

                if (scoresById.size != validItems.size) {
                    for ((id, arr) in validItems) {
                        if (id in scoresById) continue
                        scoresById[id] = runCatching {
                            runFloatBatchInference(pkg, listOf(arr)).first()
                        }
                    }
                }
            }

            for ((id, floatArr) in prepared) {
                if (floatArr == null) {
                    outPredictions.add(
                        OnnxTagParser.OnnxParsedPrediction(
                            result = ClassificationResult(
                                id = id, category = null, subcategory = null, tags = emptyList(),
                                description = null, confidence = 0f, nsfw = null,
                                error = "图片解码失败"
                            ),
                            needsCloudRefinement = true,
                            topScore = 0f
                        )
                    )
                    continue
                }
                val res = scoresById[id]
                if (res != null && res.isSuccess) {
                    val prediction = if (pkg.isNsfwFast) {
                        val nsfwProb = computeBinaryNsfwProbability(res.getOrThrow())
                        OnnxTagParser.OnnxParsedPrediction(
                            result = ClassificationResult(
                                id = id,
                                category = if (nsfwProb >= 0.5f) "敏感内容" else "常规图片",
                                subcategory = null,
                                tags = if (nsfwProb >= 0.5f) listOf("NSFW") else emptyList(),
                                description = null,
                                confidence = maxOf(nsfwProb, 1f - nsfwProb),
                                nsfw = nsfwProb,
                                error = null
                            ),
                            needsCloudRefinement = false,
                            topScore = maxOf(nsfwProb, 1f - nsfwProb)
                        )
                    } else if (pkg.isSiglip2 && siglip2TextCache != null) {
                        Siglip2ZeroShotEngine.scoreImageEmbedding(
                            imageId = id,
                            rawImageEmbedding = res.getOrThrow(),
                            textCache = siglip2TextCache,
                            detailCategories = detailCategories,
                            isGif = id in gifImageIds,
                            rules = tagRules,
                            logitScaleExp = pkg.logitScaleExp,
                            logitBias = pkg.logitBias
                        )
                    } else {
                        OnnxTagParser.postProcessScores(
                            imageId = id,
                            rawScores = res.getOrThrow(),
                            labels = labels,
                            detailCategories = detailCategories,
                            isGif = id in gifImageIds,
                            rules = tagRules
                        )
                    }
                    outPredictions.add(prediction)
                } else {
                    val err = res?.exceptionOrNull()
                    Log.e(TAG, "本地 ONNX 推理失败: $id", err)
                    outPredictions.add(
                        OnnxTagParser.OnnxParsedPrediction(
                            result = ClassificationResult(
                                id = id, category = null, subcategory = null, tags = emptyList(),
                                description = null, confidence = 0f, nsfw = null,
                                error = "本地 ONNX 推理异常: ${err?.message ?: "未知错误"}"
                            ),
                            needsCloudRefinement = true,
                            topScore = 0f
                        )
                    )
                }
            }
        }
        outPredictions
    }

    private suspend fun resolvePackage(packageId: String?): OnnxModelPackage? {
        val all = listPackages()
        if (all.isEmpty()) return null
        if (!packageId.isNullOrBlank()) {
            all.find { it.id == packageId }?.let { return it }
        }
        return all.first()
    }

    private data class InspectedOnnxSpec(
        val inputWidth: Int,
        val inputHeight: Int,
        val isNchw: Boolean,
        val isBgr: Boolean,
        val normalizeUnit: Boolean,
        val outputDim: Int
    )

    private fun inspectOnnxModelSpec(
        pkgId: String,
        onnxFile: File,
        isSiglip2: Boolean
    ): InspectedOnnxSpec {
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
        }
        var inputW = if (isSiglip2) (if (pkgId.contains("384")) 384 else 224) else 448
        var inputH = inputW
        var isNchw = isSiglip2
        var isBgr = !isSiglip2
        var normalizeUnit = !isSiglip2
        var outputDim = 0

        try {
            env.createSession(onnxFile.absolutePath, opts).use { session ->
                val firstInput = session.inputInfo.values.firstOrNull()?.info as? TensorInfo
                val shape = firstInput?.shape
                if (shape != null && shape.size == 4) {
                    val d1 = shape[1].toInt()
                    val d2 = shape[2].toInt()
                    val d3 = shape[3].toInt()
                    if (d1 == 3) {
                        // NCHW: [B, 3, H, W] — SigLIP 2 / Camie Tagger v2 / PixAI / ViT / ConvNeXt
                        isNchw = true
                        isBgr = false
                        normalizeUnit = !isSiglip2
                        val fallbackDim = if (isSiglip2) {
                            if (pkgId.contains("384")) 384 else 224
                        } else 512
                        inputH = if (d2 > 0) d2 else fallbackDim
                        inputW = if (d3 > 0) d3 else fallbackDim
                    } else if (d3 == 3) {
                        // NHWC: [B, H, W, 3] — WD14 SmilingWolf 系列 (448x448 BGR [0..255])
                        isNchw = false
                        isBgr = true
                        normalizeUnit = false
                        inputH = if (d1 > 0) d1 else 448
                        inputW = if (d2 > 0) d2 else 448
                    }
                }
                val outIdx = if (isSiglip2) Siglip2ZeroShotEngine.findEmbeddingOutputIndex(session) else 0
                val outName = session.outputNames.elementAtOrNull(outIdx) ?: session.outputNames.firstOrNull()
                val selectedOut = outName?.let { session.outputInfo[it]?.info as? TensorInfo }
                val outShape = selectedOut?.shape
                if (outShape != null && outShape.isNotEmpty()) {
                    outputDim = outShape.last().toInt().coerceAtLeast(0)
                }
            }
        } finally {
            runCatching { opts.close() }
        }
        return InspectedOnnxSpec(
            inputWidth = inputW,
            inputHeight = inputH,
            isNchw = isNchw,
            isBgr = isBgr,
            normalizeUnit = normalizeUnit,
            outputDim = outputDim
        )
    }

    private fun writeManifestFromSpec(
        pkgId: String,
        pkgName: String,
        targetDir: File,
        onnxFile: File,
        labelFile: File?,
        spec: InspectedOnnxSpec,
        modelKind: String = KIND_TAGGER,
        textModelFile: File? = null,
        tokenizerFile: File? = null,
        logitScaleExp: Float = Siglip2ZeroShotEngine.DEFAULT_LOGIT_SCALE_EXP,
        logitBias: Float = Siglip2ZeroShotEngine.DEFAULT_LOGIT_BIAS
    ): OnnxModelPackage {
        val isSiglip2 = modelKind.equals(KIND_SIGLIP2, ignoreCase = true)
        val isNsfwFast = modelKind.equals(KIND_NSFW_FAST, ignoreCase = true)
        val tagCount = when {
            isSiglip2 -> Siglip2ZeroShotEngine.BUILTIN_CONCEPTS.count { !it.isNsfwProbeOnly }
            isNsfwFast -> 2
            else -> labelFile?.let {
                runCatching { OnnxTagParser.parseLabelFile(it.name, it.readText()).size }.getOrDefault(0)
            } ?: 0
        }

        val totalSize = targetDir.listFiles()?.sumOf { it.length() } ?: onnxFile.length()
        val pkg = OnnxModelPackage(
            id = pkgId,
            name = pkgName,
            modelFileName = onnxFile.name,
            labelFileName = labelFile?.name,
            sizeBytes = totalSize,
            inputWidth = spec.inputWidth,
            inputHeight = spec.inputHeight,
            isNchw = spec.isNchw,
            isBgr = spec.isBgr,
            normalizeUnit = spec.normalizeUnit,
            tagCount = tagCount,
            outputDim = spec.outputDim,
            importedAt = System.currentTimeMillis(),
            modelKind = modelKind,
            textModelFileName = textModelFile?.name,
            tokenizerFileName = tokenizerFile?.name,
            normalizeMeanHalf = isSiglip2 || isNsfwFast,
            logitScaleExp = logitScaleExp,
            logitBias = logitBias
        )
        val tmpManifest = File(targetDir, "$MANIFEST_FILE.tmp")
        val finalManifest = File(targetDir, MANIFEST_FILE)
        tmpManifest.writeText(gson.toJson(pkg))
        if (finalManifest.exists()) finalManifest.delete()
        if (!tmpManifest.renameTo(finalManifest)) {
            tmpManifest.copyTo(finalManifest, overwrite = true)
            tmpManifest.delete()
        }
        return pkg
    }

    private fun inspectAndWriteManifest(
        pkgId: String,
        pkgName: String,
        targetDir: File,
        onnxFile: File,
        labelFile: File?,
        modelKind: String = KIND_TAGGER,
        textModelFile: File? = null,
        tokenizerFile: File? = null,
        logitScaleExp: Float = Siglip2ZeroShotEngine.DEFAULT_LOGIT_SCALE_EXP,
        logitBias: Float = Siglip2ZeroShotEngine.DEFAULT_LOGIT_BIAS
    ): OnnxModelPackage {
        val isSiglip2 = modelKind.equals(KIND_SIGLIP2, ignoreCase = true)
        val spec = inspectOnnxModelSpec(pkgId = pkgId, onnxFile = onnxFile, isSiglip2 = isSiglip2)
        return writeManifestFromSpec(
            pkgId = pkgId,
            pkgName = pkgName,
            targetDir = targetDir,
            onnxFile = onnxFile,
            labelFile = labelFile,
            spec = spec,
            modelKind = modelKind,
            textModelFile = textModelFile,
            tokenizerFile = tokenizerFile,
            logitScaleExp = logitScaleExp,
            logitBias = logitBias
        )
    }

    private suspend fun runSingleBitmapInference(pkg: OnnxModelPackage, bitmap: Bitmap): FloatArray {
        val data = bitmapToFloatArray(
            bitmap = bitmap,
            targetW = pkg.inputWidth,
            targetH = pkg.inputHeight,
            isNchw = pkg.isNchw,
            isBgr = pkg.isBgr,
            normalizeUnit = pkg.normalizeUnit,
            normalizeMeanHalf = pkg.normalizeMeanHalf || pkg.isSiglip2
        )
        return runFloatBatchInference(pkg, listOf(data)).first()
    }

    private suspend fun runFloatBatchInference(
        pkg: OnnxModelPackage,
        batchArrays: List<FloatArray>
    ): List<FloatArray> {
        val batchCount = batchArrays.size
        if (batchCount == 0) return emptyList()
        val singleSize = batchArrays[0].size
        val packed = if (batchCount == 1) {
            batchArrays[0]
        } else {
            FloatArray(singleSize * batchCount).also { dst ->
                batchArrays.forEachIndexed { i, src ->
                    System.arraycopy(src, 0, dst, i * singleSize, singleSize)
                }
            }
        }
        val tensorShape = if (pkg.isNchw) {
            longArrayOf(batchCount.toLong(), 3L, pkg.inputHeight.toLong(), pkg.inputWidth.toLong())
        } else {
            longArrayOf(batchCount.toLong(), pkg.inputHeight.toLong(), pkg.inputWidth.toLong(), 3L)
        }
        return sessionMutex.withLock {
            ensureSessionLoadedLocked(pkg)
            val session = loadedSession ?: error("ONNX 会话初始化失败")
            val inputName = loadedInputName ?: session.inputNames.first()
            val outIdx = loadedOutputIndex
            val env = OrtEnvironment.getEnvironment()

            OnnxTensor.createTensor(env, FloatBuffer.wrap(packed), tensorShape).use { inputTensor ->
                session.run(mapOf(inputName to inputTensor)).use { result ->
                    val targetOut = result[outIdx.coerceIn(0, (result.size() - 1).coerceAtLeast(0))] as? OnnxTensor
                        ?: error("ONNX 输出不是有效张量")
                    val flat = extractFloatArray(targetOut)
                    val rows = splitBatchedOutput(flat, batchCount)
                    if (rows.size != batchCount) {
                        error("ONNX 批量输出维度不匹配: flat=${flat.size}, batch=$batchCount")
                    }
                    rows
                }
            }
        }
    }

    private fun ensureSessionLoadedLocked(pkg: OnnxModelPackage) {
        if (loadedPackageId == pkg.id && loadedSession != null) return
        runCatching { loadedSession?.close() }
        loadedSession = null
        loadedPackageId = null

        val modelFile = getModelFile(pkg)
        if (!modelFile.exists()) error("模型文件缺失: ${modelFile.name}")
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
            setIntraOpNumThreads(cores)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val session = env.createSession(modelFile.absolutePath, opts)
        val firstInputInfo = session.inputInfo.values.firstOrNull()?.info as? TensorInfo
        val dynamicBatch = firstInputInfo?.shape?.firstOrNull()?.let { it <= 0L } ?: false
        val labels = if (pkg.isSiglip2) {
            emptyList()
        } else {
            getLabelFile(pkg)?.takeIf { it.exists() }?.let { lf ->
                runCatching { OnnxTagParser.parseLabelFile(lf.name, lf.readText()) }.getOrDefault(emptyList())
            }.orEmpty()
        }

        loadedSession = session
        loadedInputName = session.inputNames.firstOrNull()
        loadedOutputIndex = if (pkg.isSiglip2) Siglip2ZeroShotEngine.findEmbeddingOutputIndex(session) else 0
        loadedPackageId = pkg.id
        loadedPackage = pkg
        loadedLabels = labels
        loadedSupportsDynamicBatch = dynamicBatch
    }

    private fun extractFloatArray(tensor: OnnxTensor): FloatArray {
        tensor.floatBuffer?.let { fb ->
            val out = FloatArray(fb.remaining())
            fb.get(out)
            return out
        }
        return when (val v = tensor.value) {
            is FloatArray -> v
            is Array<*> -> {
                val rows = v.mapNotNull { it as? FloatArray }
                if (rows.isEmpty()) return FloatArray(0)
                if (rows.size == 1) return rows[0]
                val total = rows.sumOf { it.size }
                val merged = FloatArray(total)
                var pos = 0
                for (r in rows) {
                    System.arraycopy(r, 0, merged, pos, r.size)
                    pos += r.size
                }
                merged
            }
            else -> FloatArray(0)
        }
    }

    private fun bitmapToFloatArray(
        bitmap: Bitmap,
        targetW: Int,
        targetH: Int,
        isNchw: Boolean,
        isBgr: Boolean,
        normalizeUnit: Boolean,
        normalizeMeanHalf: Boolean = false
    ): FloatArray {
        val pixelCount = targetW * targetH
        val pixels = IntArray(pixelCount)
        if (normalizeMeanHalf) {
            // SigLIP 2 官方预处理：直接缩放至目标分辨率（mean=0.5, std=0.5，无白边留白）
            val resized = if (bitmap.width == targetW && bitmap.height == targetH) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            }
            resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
            if (resized != bitmap) resized.recycle()
        } else {
            // 等比缩放并居中填充至目标画布（与 WD14 / Camie 官方预处理保持一致）
            val canvasBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(canvasBitmap)
            canvas.drawColor(Color.WHITE)

            val scale = minOf(targetW.toFloat() / bitmap.width.coerceAtLeast(1), targetH.toFloat() / bitmap.height.coerceAtLeast(1))
            val scaledW = (bitmap.width * scale).toInt().coerceIn(1, targetW)
            val scaledH = (bitmap.height * scale).toInt().coerceIn(1, targetH)
            val resized = Bitmap.createScaledBitmap(bitmap, scaledW, scaledH, true)
            val left = (targetW - scaledW) / 2f
            val top = (targetH - scaledH) / 2f
            canvas.drawBitmap(resized, left, top, null)
            if (resized != bitmap) resized.recycle()

            canvasBitmap.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
            canvasBitmap.recycle()
        }

        val data = FloatArray(pixelCount * 3)
        if (isNchw) {
            val offsetG = pixelCount
            val offsetB = pixelCount * 2
            if (normalizeMeanHalf) {
                // SigLIP 2 官方 (x / 255 - 0.5) / 0.5 == x / 127.5 - 1.0
                for (i in 0 until pixelCount) {
                    val px = pixels[i]
                    data[i] = ((px shr 16) and 0xFF) / 127.5f - 1.0f
                    data[offsetG + i] = ((px shr 8) and 0xFF) / 127.5f - 1.0f
                    data[offsetB + i] = (px and 0xFF) / 127.5f - 1.0f
                }
                return data
            }
            // ImageNet 均值/方差归一化（适用于 Camie / PixAI / ViT / ConvNeXt）
            val meanR = 0.485f
            val meanG = 0.456f
            val meanB = 0.406f
            val stdR = 0.229f
            val stdG = 0.224f
            val stdB = 0.225f
            for (i in 0 until pixelCount) {
                val px = pixels[i]
                val r = ((px shr 16) and 0xFF) / 255f
                val g = ((px shr 8) and 0xFF) / 255f
                val b = (px and 0xFF) / 255f
                if (normalizeUnit) {
                    data[i] = (r - meanR) / stdR
                    data[offsetG + i] = (g - meanG) / stdG
                    data[offsetB + i] = (b - meanB) / stdB
                } else {
                    data[i] = r
                    data[offsetG + i] = g
                    data[offsetB + i] = b
                }
            }
            return data
        } else {
            var idx = 0
            for (i in 0 until pixelCount) {
                val px = pixels[i]
                val r = ((px shr 16) and 0xFF).toFloat()
                val g = ((px shr 8) and 0xFF).toFloat()
                val b = (px and 0xFF).toFloat()
                if (isBgr) {
                    data[idx++] = b
                    data[idx++] = g
                    data[idx++] = r
                } else {
                    data[idx++] = r
                    data[idx++] = g
                    data[idx++] = b
                }
            }
            return data
        }
    }

    private fun decodeBitmapForOnnx(bytes: ByteArray, maxDim: Int, aiBackground: String): Bitmap? {
        val raw = ImageDecodeCompat.decodeBitmap(bytes, maxSide = maxDim * 2) ?: return null
        val bgColor = if (aiBackground.equals("black", ignoreCase = true)) Color.BLACK else Color.WHITE
        val composed = Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888)
        Canvas(composed).apply {
            drawColor(bgColor)
            drawBitmap(raw, 0f, 0f, null)
        }
        raw.recycle()
        return composed
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
sealed class OnnxDownloadEvent {
    data class Completed(val pkg: OnnxModelPackage) : OnnxDownloadEvent()
    data class Paused(val presetName: String, val cachedBytes: Long) : OnnxDownloadEvent()
    data class Failed(val presetName: String, val error: String, val cachedBytes: Long) : OnnxDownloadEvent()
}

