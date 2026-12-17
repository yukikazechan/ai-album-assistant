package com.example.albumassistant.data.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.util.Log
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
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * 官方阿里 MNN-LLM 开源多模态视觉大模型预设（权重按需下载，不打入 APK）
 */
data class MnnVlmPreset(
    val id: String,
    val name: String,
    val modelScopeRepo: String,
    val hfRepo: String,
    val approxSizeBytes: Long,
    val approxSizeText: String,
    val minRamGb: Int,
    val badge: String,
    val description: String,
    val supportsThinkingSwitch: Boolean = false,
    val openclWarning: Boolean = false,
    val family: String = FAMILY_QWEN
) {
    companion object {
        const val FAMILY_GEMMA = "gemma"
        const val FAMILY_QWEN = "qwen"
        const val FAMILY_MINICPM = "minicpm"
        const val FAMILY_LITE = "lite"
    }
}

data class MnnDownloadProgress(
    val presetId: String,
    val stageText: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val currentFileIndex: Int = 0,
    val totalFiles: Int = 0
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null

    val sizeSummary: String
        get() {
            val dlMb = downloadedBytes / (1024.0 * 1024.0)
            return if (totalBytes > 0L) {
                val totMb = totalBytes / (1024.0 * 1024.0)
                if (totMb >= 1024.0) {
                    String.format(java.util.Locale.US, "%.2f / %.2f GB", dlMb / 1024.0, totMb / 1024.0)
                } else {
                    String.format(java.util.Locale.US, "%.1f / %.1f MB", dlMb, totMb)
                }
            } else {
                String.format(java.util.Locale.US, "%.1f MB", dlMb)
            }
        }
}

sealed class MnnDownloadEvent {
    data class Completed(val pkg: MnnVlmPackage) : MnnDownloadEvent()
    data class Paused(val presetId: String, val presetName: String, val cachedBytes: Long) : MnnDownloadEvent()
    data class Failed(val presetId: String, val presetName: String, val error: String, val cachedBytes: Long) : MnnDownloadEvent()
}

/**
 * 已安装的本地 MNN 视觉大模型包元数据
 */
data class MnnVlmPackage(
    val id: String,
    val name: String,
    val presetId: String? = null,
    val configFileName: String = "config.json",
    val sizeBytes: Long = 0L,
    val fileCount: Int = 0,
    val minRamGb: Int = 6,
    val supportsThinkingSwitch: Boolean = false,
    val openclWarning: Boolean = false,
    val importedAt: Long = System.currentTimeMillis()
) {
    val sizeDisplayText: String
        get() {
            val mb = sizeBytes / (1024.0 * 1024.0)
            return if (mb >= 1024.0) {
                String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
            } else {
                String.format(java.util.Locale.US, "%.0f MB", mb)
            }
        }
}

/**
 * 本地阿里 MNN 视觉大模型（0.45B ~ 4B）管理与离线推理服务：
 * - 官方 ModelScope（魔搭国内直连）+ HF-Mirror + HuggingFace 一键多文件断点续传下载
 * - 本地 ZIP 模型包导入（自动识别 config.json + .mnn 权重目录）
 * - 单例独占推理队列 + 45 秒空闲自动释放内存 + OpenCL 失败自动回退 CPU + 实时取消
 */
@Singleton
class LocalMnnVlmService @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "LocalMnnVlmService"
        private const val MODELS_DIR_NAME = "mnn_vlm_models"
        private const val MANIFEST_FILE = "pkg_manifest.json"
        private const val IDLE_UNLOAD_DELAY_MS = 45_000L

        const val BACKEND_CPU = "cpu"
        const val BACKEND_OPENCL = "opencl"
        // MNN OpenCL 官方高性能模式位掩码: MNN_GPU_MEMORY_BUFFER (64) | MNN_GPU_TUNING_FAST (4) = 68
        // 避免 Mali/Immortalis/Adreno 退化为慢速 Image2D 纹理计算
        const val OPENCL_MODE_BUFFER_FAST = 68

        /**
         * 纯函数解析 MNN 防上云复核 JSON 输出（100% JVM 可单测）：
         * 容错 Markdown 代码块、思考标签 `<think>...</think>` 与中英文布尔值。
         */
        fun parseMnnGuardVerificationResponse(
            rawText: String,
            modelName: String = ""
        ): MnnGuardVerificationResult {
            val cleaned = rawText
                .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("```json|```", RegexOption.IGNORE_CASE), "")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) {
                val jsonStr = cleaned.substring(start, end + 1)
                val parsed = runCatching {
                    @Suppress("DEPRECATION")
                    val obj = com.google.gson.JsonParser().parse(jsonStr).asJsonObject
                    val isDoc = (obj.get("is_doc") ?: obj.get("is_important_doc"))?.takeIf { !it.isJsonNull }?.let {
                        when {
                            it.isJsonPrimitive && it.asJsonPrimitive.isBoolean -> it.asBoolean
                            it.isJsonPrimitive -> it.asString.equals("true", ignoreCase = true) || it.asString == "1"
                            else -> false
                        }
                    } ?: false
                    val isNsfw = (obj.get("is_nsfw") ?: obj.get("is_privacy_nsfw"))?.takeIf { !it.isJsonNull }?.let {
                        when {
                            it.isJsonPrimitive && it.asJsonPrimitive.isBoolean -> it.asBoolean
                            it.isJsonPrimitive -> it.asString.equals("true", ignoreCase = true) || it.asString == "1"
                            else -> false
                        }
                    } ?: false
                    val docType = obj.get("doc_type")?.takeIf { !it.isJsonNull }?.asString?.trim()
                        ?.takeIf { it.isNotEmpty() && it != "无" && !it.equals("none", ignoreCase = true) }
                        .orEmpty()
                    val reason = obj.get("reason")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    MnnGuardVerificationResult(
                        isImportantDoc = isDoc,
                        docType = docType,
                        isPrivacyNsfw = isNsfw,
                        reason = reason,
                        rawText = rawText,
                        modelName = modelName
                    )
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return MnnGuardVerificationResult(
                isImportantDoc = false,
                docType = "",
                isPrivacyNsfw = false,
                reason = "",
                rawText = rawText,
                modelName = modelName,
                error = "MNN 复核输出无法解析为 JSON"
            )
        }

        /**
         * 智能判断当前模型与设备内存组合是否需要启用 MNN 磁盘 mmap 缓存：
         * - 12GB+ 旗舰机（如天玑 9500 / 骁龙 8 Elite）且可用内存充裕时，2B~4B 模型直接驻留高速 LPDDR5X 内存（use_mmap=false），消除闪存缺页卡顿；
         * - 8GB 机型运行 ≤1.2GB 轻量模型直接驻留内存，零磁盘 mmap 占用；
         * - 低内存机型或剩余内存紧张时自动启用 mmap 防 OOM，并在空闲卸载时立即回收目录。
         */
        internal fun shouldUseMmapFor(
            modelSizeBytes: Long,
            totalRamBytes: Long,
            availRamBytes: Long = 0L
        ): Boolean {
            if (totalRamBytes in 1L until 7_500_000_000L) return true
            if (availRamBytes > 0L) {
                val neededRam = (modelSizeBytes * 1.45).toLong() + 900_000_000L
                if (totalRamBytes >= 10_000_000_000L && availRamBytes >= neededRam) {
                    return false
                }
                if (modelSizeBytes <= 1_200_000_000L && availRamBytes >= modelSizeBytes + 900_000_000L) {
                    return false
                }
                return true
            }
            if (totalRamBytes >= 11_000_000_000L && modelSizeBytes <= 3_200_000_000L) {
                return false
            }
            return modelSizeBytes > 1_200_000_000L
        }

        /**
         * 按 CPU 大核拓扑计算最优推理线程数：
         * - 全大核/6+大核旗舰（如天玑 9500 1+3+4 全大核 / 骁龙 8 Elite 2+6）：LLM 与视觉塔均开启 6 线程充分吃满大核算力；
         * - 传统大小核（≤4大核）：保持 4 线程防止任务落到低频小核拖慢整体屏障同步。
         */
        internal fun computeOptimalCpuThreads(totalCores: Int, bigCoreCount: Int): Pair<Int, Int> {
            val safeCores = totalCores.coerceAtLeast(2)
            val llmThreads = when {
                bigCoreCount >= 6 -> 6.coerceAtMost(safeCores)
                bigCoreCount in 3..5 -> bigCoreCount
                else -> (safeCores / 2).coerceIn(2, 4)
            }
            val visionThreads = when {
                bigCoreCount >= 6 -> 6.coerceAtMost(safeCores)
                safeCores >= 6 -> 4
                else -> safeCores.coerceIn(2, 4)
            }
            return llmThreads to visionThreads
        }

        internal data class SynthesizedJinjaSpec(
            val chatTemplate: String,
            val bos: String,
            val eos: String
        )

        internal data class VisionSizePolicy(
            val supportsDynamicHw: Boolean,
            val nativeImageSize: Int
        )

        /**
         * 针对 FastVLM-0.5B/1.5B、InternVL2.5-1B、SmolVLM-256M/500M、Qwen2.5-VL-3B 等旧格式 MNN 模型：
         * 其 `llm_config.json` 只有 `system/user/assistant_prompt_template` 而无 `jinja.chat_template`，
         * 在 MNN 3.x 中会导致 `Tokenizer::apply_chat_template` 直接裸拼接文本、丢失 assistant 触发词进而返回空结果。
         * 此方法将旧三段模板精确转换为等价 Jinja2 `chat_template` 并在 `set_config` 时自动注入！
         */
        @Suppress("DEPRECATION")
        internal fun synthesizeLegacyJinjaSpec(llmConfigJson: String?): SynthesizedJinjaSpec? {
            if (llmConfigJson.isNullOrBlank()) return null
            val root = runCatching { com.google.gson.JsonParser().parse(llmConfigJson).asJsonObject }.getOrNull()
                ?: return null
            val existingJinja = root.getAsJsonObject("jinja")
            val existingTpl = existingJinja?.get("chat_template")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (existingTpl.isNotBlank()) return null

            val userTpl = root.get("user_prompt_template")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val asstTpl = root.get("assistant_prompt_template")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (userTpl.isBlank() && asstTpl.isBlank()) return null

            val sysTpl = root.get("system_prompt_template")?.takeIf { it.isJsonPrimitive }?.asString
                ?.takeIf { it.isNotBlank() }
                ?: "<|im_start|>system\n%s<|im_end|>\n"
            val effUserTpl = userTpl.ifBlank { "<|im_start|>user\n%s<|im_end|>\n" }
            val effAsstTpl = asstTpl.ifBlank { "<|im_start|>assistant\n%s<|im_end|>\n" }
            val bos = root.get("bos")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

            fun splitTpl(tpl: String): Pair<String, String> {
                val idx = tpl.indexOf("%s")
                return if (idx >= 0) tpl.substring(0, idx) to tpl.substring(idx + 2) else tpl to ""
            }

            val (sysPre, sysSuf) = splitTpl(sysTpl)
            val (usrPre, usrSuf) = splitTpl(effUserTpl)
            val (astPre, astSuf) = splitTpl(effAsstTpl)
            val eos = astSuf.trim().ifBlank { usrSuf.trim() }.ifBlank { "<|im_end|>" }

            val tpl = buildString {
                if (bos.isNotEmpty()) append("{{ bos_token }}")
                append("{% for message in messages %}")
                append("{% if message.role == 'system' %}")
                append(sysPre).append("{{ message.content }}").append(sysSuf)
                append("{% elif message.role == 'user' %}")
                append(usrPre).append("{{ message.content }}").append(usrSuf)
                append("{% elif message.role == 'assistant' %}")
                append(astPre).append("{{ message.content }}").append(astSuf)
                append("{% endif %}{% endfor %}")
                append("{% if add_generation_prompt %}")
                append(astPre)
                append("{% endif %}")
            }
            return SynthesizedJinjaSpec(chatTemplate = tpl, bos = bos, eos = eos)
        }

        /**
         * 判断模型视觉塔是否支持 `<hw>H,W</hw>` 动态缩放，以及原生建议尺寸：
         * - 固定分辨率（FastVLM 1024 / InternVL 448）与固定 512 切片（SmolVLM / LFM2-VL）不可强塞 `<hw>384,384</hw>`，
         *   必须走原生 `image_size`（JNI 传 `0` 跳过 `<hw>` 覆写）；
         * - 动态 Patch 家族（Qwen3.5 / Qwen3-VL / Qwen2.5-VL / MiniCPM-V / Gemma 4）可安全按用户分辨率提速。
         */
        @Suppress("DEPRECATION")
        internal fun resolveVisionSizePolicy(llmConfigJson: String?): VisionSizePolicy {
            if (llmConfigJson.isNullOrBlank()) return VisionSizePolicy(supportsDynamicHw = true, nativeImageSize = 448)
            val root = runCatching { com.google.gson.JsonParser().parse(llmConfigJson).asJsonObject }.getOrNull()
                ?: return VisionSizePolicy(supportsDynamicHw = true, nativeImageSize = 448)

            val modelType = root.get("model_type")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().lowercase()
            val visionType = root.get("vision_type")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().lowercase()
            val isMrope = root.get("is_mrope")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
            val nativeSize = root.get("image_size")?.takeIf { it.isJsonPrimitive }?.asInt ?: 448
            val sizeUnit = root.get("image_size_unit")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
            val visionStart = root.get("vision_start")?.takeIf { it.isJsonPrimitive }?.asInt ?: Int.MIN_VALUE

            // FastVLM (vision_start=-200, image_size=1024), SmolVLM/LFM2-VL (image_size_unit=512),
            // MiniCPM-V 4/4.7 (依赖原图真实长宽比动态切片，不可强塞正方形 <hw> 破坏长宽比),
            // Gemma 4 (原生 image_size=800 对齐 48 步长，跳过 <hw> 覆写按原生视觉流处理), InternVL (Fixed VisionProcessor)
            val isDynamic = when {
                sizeUnit >= 256 -> false // Idefics3 / SmolVLM / LFM2-VL 固定 512 tile
                visionStart == -200 -> false // FastVLM 静态 FastViTHD-1024
                modelType == "gemma4" || visionStart == 255999 -> false // Gemma 4 走原生 800->768 视觉流水线
                modelType.startsWith("minicpm") || visionType.startsWith("minicpm") || visionStart == 101 -> false // MiniCPM-V 4/4.7 原生多切片比例
                isMrope -> true // Qwen3.5 / Qwen3-VL
                modelType in setOf("qwen3_5", "qwen3_vl", "qwen2_5_vl", "qwen2_vl") -> true
                visionStart == 151652 -> true // Qwen2.5-VL / Qwen3-VL
                else -> false // InternVL2.5 等 Fixed VisionProcessor
            }
            return VisionSizePolicy(
                supportsDynamicHw = isDynamic,
                nativeImageSize = nativeSize.coerceIn(224, 1024)
            )
        }

        internal fun supportsThinkingDisable(llmConfigJson: String?, presetSupportsThinking: Boolean): Boolean {
            if (presetSupportsThinking) return true
            if (llmConfigJson.isNullOrBlank()) return false
            return llmConfigJson.contains("enable_thinking", ignoreCase = true)
        }

        /**
         * 17 款官方 ModelScope `MNN/` & HuggingFace `taobao-mnn/` 实测已验证多模态视觉大模型目录
         * 涵盖 Google Gemma 4、通义 Qwen3.5 / Qwen3-VL / Qwen2.5-VL、面壁 MiniCPM-V、书生 InternVL、Apple FastVLM、Liquid LFM2-VL 与 SmolVLM
         */
        val BUILTIN_PRESETS: List<MnnVlmPreset> = listOf(
            // ── Google Gemma 4 系列 ──
            MnnVlmPreset(
                id = "gemma4_e2b_mnn",
                name = "Gemma-4-E2B-it-MNN",
                modelScopeRepo = "MNN/gemma-4-E2B-it-MNN",
                hfRepo = "taobao-mnn/gemma-4-E2B-it-MNN",
                approxSizeBytes = 3_740_270_000L,
                approxSizeText = "~3.48 GB",
                minRamGb = 8,
                badge = "Google 2026 · 多模态新旗舰",
                description = "Google 最新 Gemma 4 E2B 多模态端侧模型（支持视觉+多语言），已开启高精度 CPU 视觉兼容路径防 OpenCL/FP16 溢出。",
                supportsThinkingSwitch = true,
                openclWarning = true,
                family = MnnVlmPreset.FAMILY_GEMMA
            ),
            MnnVlmPreset(
                id = "gemma4_e4b_mnn",
                name = "Gemma-4-E4B-it-MNN",
                modelScopeRepo = "MNN/gemma-4-E4B-it-MNN",
                hfRepo = "taobao-mnn/gemma-4-E4B-it-MNN",
                approxSizeBytes = 5_541_700_000L,
                approxSizeText = "~5.16 GB",
                minRamGb = 12,
                badge = "Google 旗舰 4B · 12GB+",
                description = "Google Gemma 4 E4B 满血端侧多模态版，已启用 FP32 激活与标准注意力避开滑窗溢出，适合 12GB/16GB 旗舰机。",
                supportsThinkingSwitch = true,
                openclWarning = true,
                family = MnnVlmPreset.FAMILY_GEMMA
            ),

            // ── 通义 Qwen 视觉系列 ──
            MnnVlmPreset(
                id = "qwen35_2b_mnn",
                name = "Qwen3.5-2B-MNN",
                modelScopeRepo = "MNN/Qwen3.5-2B-MNN",
                hfRepo = "taobao-mnn/Qwen3.5-2B-MNN",
                approxSizeBytes = 1_386_694_140L,
                approxSizeText = "~1.29 GB",
                minRamGb = 6,
                badge = "推荐主力 · 中文极强",
                description = "综合表现极强的 2B 视觉模型，中文相册理解、自然描述与截图文字识别全面；已针对大核 CPU 自动优化并关闭长思考提速。",
                supportsThinkingSwitch = true,
                openclWarning = true,
                family = MnnVlmPreset.FAMILY_QWEN
            ),
            MnnVlmPreset(
                id = "qwen35_08b_mnn",
                name = "Qwen3.5-0.8B-MNN",
                modelScopeRepo = "MNN/Qwen3.5-0.8B-MNN",
                hfRepo = "taobao-mnn/Qwen3.5-0.8B-MNN",
                approxSizeBytes = 547_648_308L,
                approxSizeText = "~522 MB",
                minRamGb = 4,
                badge = "轻量极速 · 中文友好",
                description = "仅 ~522 MB 超轻多模态模型，中端与旗舰机均能快速离线看图分类与中文描述（自动规避 OpenCL 慢速同步）。",
                supportsThinkingSwitch = true,
                openclWarning = true,
                family = MnnVlmPreset.FAMILY_QWEN
            ),
            MnnVlmPreset(
                id = "qwen35_4b_mnn",
                name = "Qwen3.5-4B-MNN",
                modelScopeRepo = "MNN/Qwen3.5-4B-MNN",
                hfRepo = "taobao-mnn/Qwen3.5-4B-MNN",
                approxSizeBytes = 2_845_946_907L,
                approxSizeText = "~2.65 GB",
                minRamGb = 8,
                badge = "旗舰精标 · 12GB 直驻内存",
                description = "接近云端小模型水准的细粒度理解与 OCR 精度；12GB+ 旗舰机自动启用纯内存驻留大幅提速。",
                supportsThinkingSwitch = true,
                openclWarning = true,
                family = MnnVlmPreset.FAMILY_QWEN
            ),
            MnnVlmPreset(
                id = "qwen3_vl_2b_mnn",
                name = "Qwen3-VL-2B-Instruct-MNN",
                modelScopeRepo = "MNN/Qwen3-VL-2B-Instruct-MNN",
                hfRepo = "taobao-mnn/Qwen3-VL-2B-Instruct-MNN",
                approxSizeBytes = 1_475_249_000L,
                approxSizeText = "~1.37 GB",
                minRamGb = 6,
                badge = "稳定 · 支持 OpenCL GPU",
                description = "标准 Transformer 视觉大模型，结构化 JSON 稳定，完美兼容 CPU 与 OpenCL Buffer GPU 加速。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_QWEN
            ),
            MnnVlmPreset(
                id = "qwen3_vl_4b_mnn",
                name = "Qwen3-VL-4B-Instruct-MNN",
                modelScopeRepo = "MNN/Qwen3-VL-4B-Instruct-MNN",
                hfRepo = "taobao-mnn/Qwen3-VL-4B-Instruct-MNN",
                approxSizeBytes = 2_958_030_000L,
                approxSizeText = "~2.76 GB",
                minRamGb = 8,
                badge = "4B GPU 加速版",
                description = "Qwen3-VL 4B 非思考高精版，兼顾高准确率与 OpenCL Buffer GPU 加速能力，无 GatedDeltaNet 同步瓶颈。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_QWEN
            ),
            MnnVlmPreset(
                id = "qwen25_vl_3b_mnn",
                name = "Qwen2.5-VL-3B-Instruct-MNN",
                modelScopeRepo = "MNN/Qwen2.5-VL-3B-Instruct-MNN",
                hfRepo = "taobao-mnn/Qwen2.5-VL-3B-Instruct-MNN",
                approxSizeBytes = 2_735_730_000L,
                approxSizeText = "~2.55 GB",
                minRamGb = 8,
                badge = "经典 3B · 强文档 OCR",
                description = "口碑极佳的经典 3B 多模态视觉模型，擅长票据、截图、表格文档和动漫角色识别，兼容 GPU 加速。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_QWEN
            ),

            // ── 面壁 MiniCPM-V & 书生 InternVL 系列 ──
            MnnVlmPreset(
                id = "minicpm_v47_1b_mnn",
                name = "MiniCPM-V-4.7-1B-MNN",
                modelScopeRepo = "MNN/MiniCPM-V-4.7-1B-MNN",
                hfRepo = "taobao-mnn/MiniCPM-V-4.7-1B-MNN",
                approxSizeBytes = 1_533_020_000L,
                approxSizeText = "~1.43 GB",
                minRamGb = 6,
                badge = "面壁小钢炮 · 高能效",
                description = "面壁智能端侧小钢炮 1B（Qwen3.5 底座 + 16x 视觉压缩），已自动关闭长思考并切高速 CPU 防 OpenCL 异常。",
                supportsThinkingSwitch = true,
                openclWarning = true,
                family = MnnVlmPreset.FAMILY_MINICPM
            ),
            MnnVlmPreset(
                id = "minicpm_v4_mnn",
                name = "MiniCPM-V-4-MNN",
                modelScopeRepo = "MNN/MiniCPM-V-4-MNN",
                hfRepo = "taobao-mnn/MiniCPM-V-4-MNN",
                approxSizeBytes = 2_834_300_000L,
                approxSizeText = "~2.64 GB",
                minRamGb = 8,
                badge = "面壁小钢炮 4 · 高清看图",
                description = "高分辨率视觉编码强项，擅长精细构图、复杂海报文字与多主体场景理解（自动走稳定 CPU 视觉切片通道）。",
                supportsThinkingSwitch = false,
                openclWarning = true,
                family = MnnVlmPreset.FAMILY_MINICPM
            ),
            MnnVlmPreset(
                id = "internvl25_1b_mnn",
                name = "InternVL2_5-1B-MNN",
                modelScopeRepo = "MNN/InternVL2_5-1B-MNN",
                hfRepo = "taobao-mnn/InternVL2_5-1B-MNN",
                approxSizeBytes = 887_100_000L,
                approxSizeText = "~846 MB",
                minRamGb = 4,
                badge = "书生 1B · 轻量均衡",
                description = "上海 AI Lab 书生 InternVL 2.5 1B 轻量化视觉模型（<900 MB），中英文均衡、速度快且内存占用低。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_MINICPM
            ),

            // ── 极速轻量系列（Apple FastVLM / Liquid LFM2-VL / SmolVLM）──
            MnnVlmPreset(
                id = "fastvlm_05b_mnn",
                name = "FastVLM-0.5B-Stage3-MNN",
                modelScopeRepo = "MNN/FastVLM-0.5B-Stage3-MNN",
                hfRepo = "taobao-mnn/FastVLM-0.5B-Stage3-MNN",
                approxSizeBytes = 519_045_000L,
                approxSizeText = "~495 MB",
                minRamGb = 4,
                badge = "Apple 极速视觉塔",
                description = "Apple 开源 FastViTHD 混合视觉架构，图像编码速度比常规 ViT 快数倍，极适合大批量离线快速扫图。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_LITE
            ),
            MnnVlmPreset(
                id = "fastvlm_15b_mnn",
                name = "FastVLM-1.5B-Stage3-MNN",
                modelScopeRepo = "MNN/FastVLM-1.5B-Stage3-MNN",
                hfRepo = "taobao-mnn/FastVLM-1.5B-Stage3-MNN",
                approxSizeBytes = 1_227_880_000L,
                approxSizeText = "~1.14 GB",
                minRamGb = 6,
                badge = "Apple 1.5B · 速度与精度兼得",
                description = "Apple FastVLM 1.5B 进阶版，大幅缩短图像编码阶段耗时，同时具备扎实的通用视觉分类与描述能力。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_LITE
            ),
            MnnVlmPreset(
                id = "lfm2_vl_16b_mnn",
                name = "LFM2-VL-1.6B-MNN",
                modelScopeRepo = "MNN/LFM2-VL-1.6B-MNN",
                hfRepo = "taobao-mnn/LFM2-VL-1.6B-MNN",
                approxSizeBytes = 1_169_160_000L,
                approxSizeText = "~1.09 GB",
                minRamGb = 6,
                badge = "Liquid 1.6B · 端侧低延迟",
                description = "Liquid AI 专为移动端低延迟设计的 1.6B 多模态模型，解码吞吐高、发热量小。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_LITE
            ),
            MnnVlmPreset(
                id = "lfm2_vl_450m_mnn",
                name = "LFM2-VL-450M-MNN",
                modelScopeRepo = "MNN/LFM2-VL-450M-MNN",
                hfRepo = "taobao-mnn/LFM2-VL-450M-MNN",
                approxSizeBytes = 327_132_700L,
                approxSizeText = "~312 MB",
                minRamGb = 3,
                badge = "超小 312MB",
                description = "Liquid AI 超紧凑 450M 视觉模型（仅 312 MB），老机型/小存储也能低门槛体验本地看图。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_LITE
            ),
            MnnVlmPreset(
                id = "smolvlm_500m_mnn",
                name = "SmolVLM-500M-Instruct-MNN",
                modelScopeRepo = "MNN/SmolVLM-500M-Instruct-MNN",
                hfRepo = "taobao-mnn/SmolVLM-500M-Instruct-MNN",
                approxSizeBytes = 607_125_000L,
                approxSizeText = "~579 MB",
                minRamGb = 4,
                badge = "HuggingFace 500M",
                description = "HuggingFace 官方轻量视觉模型，支持 GPU 加速，适合英文/通用场景极速离线识别。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_LITE
            ),
            MnnVlmPreset(
                id = "smolvlm_256m_mnn",
                name = "SmolVLM-256M-Instruct-MNN",
                modelScopeRepo = "MNN/SmolVLM-256M-Instruct-MNN",
                hfRepo = "taobao-mnn/SmolVLM-256M-Instruct-MNN",
                approxSizeBytes = 311_427_000L,
                approxSizeText = "~297 MB",
                minRamGb = 3,
                badge = "最小 256M · 极速尝鲜",
                description = "仅 297 MB 的超微型端侧视觉模型，几乎零内存负担，秒级加载响应。",
                supportsThinkingSwitch = false,
                openclWarning = false,
                family = MnnVlmPreset.FAMILY_LITE
            )
        )
    }

    private val gson = Gson()
    private val sessionMutex = Mutex()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var activeDownloadJob: Job? = null
    @Volatile
    private var activeHttpCall: okhttp3.Call? = null

    private var idleUnloadJob: Job? = null
    @Volatile
    private var activeHandle: Long = 0L
    private var loadedPackageId: String? = null
    private var loadedBackend: String? = null

    private val _downloadProgressFlow = MutableStateFlow<MnnDownloadProgress?>(null)
    val downloadProgressFlow: StateFlow<MnnDownloadProgress?> = _downloadProgressFlow.asStateFlow()

    private val _downloadEventFlow = MutableSharedFlow<MnnDownloadEvent>(extraBufferCapacity = 4)
    val downloadEventFlow: SharedFlow<MnnDownloadEvent> = _downloadEventFlow.asSharedFlow()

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
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val modelsRootDir: File by lazy {
        File(context.filesDir, MODELS_DIR_NAME).apply { mkdirs() }
    }

    private val mmapCacheRootDir: File by lazy {
        File(context.cacheDir, "mnn_vlm_mmap").apply { mkdirs() }
    }

    private val openclCacheRootDir: File by lazy {
        File(context.filesDir, "mnn_opencl_cache").apply { mkdirs() }
    }

    private var loadedUsedMmap: Boolean = false
    private var loadedAutoFallbackNote: String? = null
    private var loadedSupportsDynamicHw: Boolean = true
    private var loadedNativeImageSize: Int = 448

    private val optimalThreadPair: Pair<Int, Int> by lazy {
        val totalCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val bigCores = detectBigCoreCount(totalCores)
        computeOptimalCpuThreads(totalCores, bigCores).also { (llmT, visT) ->
            Log.i(TAG, "CPU 拓扑检测: totalCores=$totalCores, bigCores(>=2.2GHz)=$bigCores -> llmThreads=$llmT, visionThreads=$visT")
        }
    }

    private fun detectBigCoreCount(totalCores: Int): Int {
        var count = 0
        for (cpu in 0 until totalCores.coerceAtMost(16)) {
            val freqFile = File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq")
            val khz = runCatching { freqFile.takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() }.getOrNull() ?: 0L
            if (khz >= 2_200_000L) count++
        }
        return count
    }

    fun inspectDeviceCapability(): MnnVlmBridge.DeviceCapability =
        MnnVlmBridge.inspectDeviceCapability(context)

    private fun stagingDirFor(presetId: String): File =
        File(modelsRootDir, ".staging_$presetId")

    suspend fun listPackages(): List<MnnVlmPackage> = withContext(Dispatchers.IO) {
        val dirs = modelsRootDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?: return@withContext emptyList()
        dirs.mapNotNull { dir ->
            val manifest = File(dir, MANIFEST_FILE)
            if (!manifest.exists()) return@mapNotNull null
            runCatching {
                val pkg = gson.fromJson(manifest.readText(), MnnVlmPackage::class.java)
                val cfgFile = File(dir, pkg.configFileName)
                if (cfgFile.exists()) pkg else null
            }.getOrNull()
        }.sortedByDescending { it.importedAt }
    }

    suspend fun listPartialCacheBytes(): Map<String, Long> = withContext(Dispatchers.IO) {
        BUILTIN_PRESETS.mapNotNull { preset ->
            val dir = stagingDirFor(preset.id)
            if (!dir.exists()) return@mapNotNull null
            val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            if (bytes > 0L) preset.id to bytes else null
        }.toMap()
    }

    suspend fun clearPartialCache(presetId: String) = withContext(Dispatchers.IO) {
        if (_downloadProgressFlow.value?.presetId == presetId) {
            pauseActiveDownload()
        }
        stagingDirFor(presetId).deleteRecursively()
    }

    fun startPresetDownload(preset: MnnVlmPreset, useDomesticSource: Boolean) {
        if (activeDownloadJob?.isActive == true) {
            Log.w(TAG, "已有进行中的 MNN 模型下载任务，忽略重复触发")
            return
        }
        activeDownloadJob = serviceScope.launch {
            try {
                val pkg = downloadPresetInternal(preset, useDomesticSource)
                notifyPackagesChanged(completedPkgId = pkg.id)
                _downloadProgressFlow.value = null
                _downloadEventFlow.emit(MnnDownloadEvent.Completed(pkg))
            } catch (_: CancellationException) {
                val cached = stagingBytesOf(preset.id)
                _downloadProgressFlow.value = null
                _downloadEventFlow.emit(MnnDownloadEvent.Paused(preset.id, preset.name, cached))
            } catch (e: Exception) {
                val cached = stagingBytesOf(preset.id)
                _downloadProgressFlow.value = null
                _downloadEventFlow.emit(
                    MnnDownloadEvent.Failed(
                        presetId = preset.id,
                        presetName = preset.name,
                        error = e.message ?: "网络中断",
                        cachedBytes = cached
                    )
                )
            } finally {
                activeHttpCall = null
            }
        }
    }

    fun pauseActiveDownload() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        runCatching { activeHttpCall?.cancel() }
        activeHttpCall = null
        _downloadProgressFlow.value = null
    }

    private fun stagingBytesOf(presetId: String): Long {
        val dir = stagingDirFor(presetId)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private enum class DownloadMirrorSource(val label: String) {
        MODELSCOPE("魔搭 ModelScope"),
        HF_MIRROR("HF 国内镜像"),
        HUGGINGFACE("HuggingFace 官方")
    }

    private suspend fun downloadPresetInternal(
        preset: MnnVlmPreset,
        useDomesticSource: Boolean
    ): MnnVlmPackage = withContext(Dispatchers.IO) {
        val stagingDir = stagingDirFor(preset.id).apply { mkdirs() }

        val candidateSources = if (useDomesticSource) {
            listOf(DownloadMirrorSource.MODELSCOPE, DownloadMirrorSource.HF_MIRROR)
        } else {
            listOf(DownloadMirrorSource.HUGGINGFACE, DownloadMirrorSource.MODELSCOPE)
        }

        var chosenSource: DownloadMirrorSource? = null
        var fileList: List<MnnVlmResponseParser.RepoFileEntry> = emptyList()
        var lastListError: String? = null

        for (source in candidateSources) {
            coroutineContext.ensureActive()
            _downloadProgressFlow.value = MnnDownloadProgress(
                presetId = preset.id,
                stageText = "连接 ${source.label} 获取 ${preset.name} 文件清单..."
            )
            val attempt = runCatching { fetchRepoFileList(preset, source) }
            val entries = attempt.getOrNull().orEmpty()
            if (entries.any { it.path.endsWith("config.json", ignoreCase = true) }) {
                chosenSource = source
                fileList = entries
                break
            } else {
                lastListError = attempt.exceptionOrNull()?.message ?: "未找到 config.json"
                Log.w(TAG, "获取 ${preset.name} 文件清单失败 (${source.label}): $lastListError")
            }
        }

        val activeSource = chosenSource
            ?: error("无法获取 ${preset.name} 模型清单（${lastListError ?: "请检查网络或切换下载源"}）")

        val declaredTotal = fileList.sumOf { it.size }.takeIf { it > 0L } ?: preset.approxSizeBytes
        val totalFiles = fileList.size
        var completedFilesBytes = 0L

        fileList.forEachIndexed { idx, entry ->
            coroutineContext.ensureActive()
            val targetFile = File(stagingDir, entry.path)
            targetFile.parentFile?.mkdirs()
            val partFile = File(targetFile.parentFile, "${targetFile.name}.part")

            // 已经完整下载的文件直接跳过，实现跨文件断点续传
            if (targetFile.exists() && targetFile.length() > 0L && (entry.size <= 0L || targetFile.length() == entry.size)) {
                completedFilesBytes += targetFile.length()
                _downloadProgressFlow.value = MnnDownloadProgress(
                    presetId = preset.id,
                    stageText = "已复用缓存 (${idx + 1}/$totalFiles) ${targetFile.name}",
                    downloadedBytes = completedFilesBytes,
                    totalBytes = declaredTotal,
                    currentFileIndex = idx + 1,
                    totalFiles = totalFiles
                )
                return@forEachIndexed
            }

            val fileUrl = buildFileDownloadUrl(preset, activeSource, entry.path)
            downloadSingleFileResumable(
                url = fileUrl,
                partFile = partFile,
                expectedSize = entry.size,
                presetId = preset.id,
                sourceLabel = activeSource.label,
                fileDisplayName = targetFile.name,
                fileIndex = idx + 1,
                totalFiles = totalFiles,
                completedBeforeBytes = completedFilesBytes,
                declaredTotalBytes = declaredTotal
            )
            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            completedFilesBytes += targetFile.length()
        }

        val configFile = findConfigJsonFile(stagingDir)
            ?: error("下载校验失败：未找到 config.json")
        val hasMnnGraph = stagingDir.walkTopDown().any { it.isFile && it.name.endsWith(".mnn", ignoreCase = true) }
        if (!hasMnnGraph) {
            error("下载校验失败：缺少 .mnn 计算图权重文件")
        }

        // 若旧版同名预设已存在则覆盖更新，避免重复占满空间
        val existingSamePreset = listPackages().firstOrNull { it.presetId == preset.id || it.name == preset.name }
        val pkgId = existingSamePreset?.id ?: "mnn_${preset.id}_${UUID.randomUUID().toString().take(6)}"
        val finalDir = File(modelsRootDir, pkgId)
        if (finalDir.exists()) {
            unloadIfMatches(pkgId)
            finalDir.deleteRecursively()
        }
        val sourceRoot = configFile.parentFile ?: stagingDir
        if (!sourceRoot.renameTo(finalDir)) {
            sourceRoot.copyRecursively(finalDir, overwrite = true)
        }
        stagingDir.deleteRecursively()

        val installedFiles = finalDir.walkTopDown().filter { it.isFile && it.name != MANIFEST_FILE }.toList()
        val totalInstalledSize = installedFiles.sumOf { it.length() }
        val pkg = MnnVlmPackage(
            id = pkgId,
            name = preset.name,
            presetId = preset.id,
            configFileName = "config.json",
            sizeBytes = totalInstalledSize,
            fileCount = installedFiles.size,
            minRamGb = preset.minRamGb,
            supportsThinkingSwitch = preset.supportsThinkingSwitch,
            openclWarning = preset.openclWarning,
            importedAt = System.currentTimeMillis()
        )
        File(finalDir, MANIFEST_FILE).writeText(gson.toJson(pkg))
        pkg
    }

    private fun fetchRepoFileList(
        preset: MnnVlmPreset,
        source: DownloadMirrorSource
    ): List<MnnVlmResponseParser.RepoFileEntry> {
        val url = when (source) {
            DownloadMirrorSource.MODELSCOPE ->
                "https://modelscope.cn/api/v1/models/${preset.modelScopeRepo}/repo/files?Recursive=True"
            DownloadMirrorSource.HF_MIRROR ->
                "https://hf-mirror.com/api/models/${preset.hfRepo}/tree/main?recursive=true"
            DownloadMirrorSource.HUGGINGFACE ->
                "https://huggingface.co/api/models/${preset.hfRepo}/tree/main?recursive=true"
        }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "AIAlbumAssistant/1.4 (Android; MNN-VLM)")
            .build()
        val call = downloadClient.newCall(req)
        activeHttpCall = call
        call.execute().use { resp ->
            if (!resp.isSuccessful) {
                error("HTTP ${resp.code} (${source.label})")
            }
            val body = resp.body?.string().orEmpty()
            return when (source) {
                DownloadMirrorSource.MODELSCOPE -> MnnVlmResponseParser.parseModelScopeFilesJson(body)
                DownloadMirrorSource.HF_MIRROR, DownloadMirrorSource.HUGGINGFACE ->
                    MnnVlmResponseParser.parseHuggingFaceFilesJson(body)
            }
        }
    }

    private fun buildFileDownloadUrl(
        preset: MnnVlmPreset,
        source: DownloadMirrorSource,
        relativePath: String
    ): String {
        val encoded = relativePath.split('/').joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
        return when (source) {
            DownloadMirrorSource.MODELSCOPE ->
                "https://modelscope.cn/models/${preset.modelScopeRepo}/resolve/master/$encoded"
            DownloadMirrorSource.HF_MIRROR ->
                "https://hf-mirror.com/${preset.hfRepo}/resolve/main/$encoded"
            DownloadMirrorSource.HUGGINGFACE ->
                "https://huggingface.co/${preset.hfRepo}/resolve/main/$encoded"
        }
    }

    private suspend fun downloadSingleFileResumable(
        url: String,
        partFile: File,
        expectedSize: Long,
        presetId: String,
        sourceLabel: String,
        fileDisplayName: String,
        fileIndex: Int,
        totalFiles: Int,
        completedBeforeBytes: Long,
        declaredTotalBytes: Long
    ) {
        val maxAttempts = 8
        var lastException: Exception? = null

        for (attempt in 1..maxAttempts) {
            coroutineContext.ensureActive()
            val existingOffset = if (partFile.exists()) partFile.length() else 0L
            if (expectedSize > 0L && existingOffset == expectedSize) {
                return
            }
            if (expectedSize > 0L && existingOffset > expectedSize) {
                partFile.delete()
            }
            val safeOffset = if (partFile.exists()) partFile.length() else 0L
            val stagePrefix = if (attempt == 1) {
                "[$sourceLabel] ($fileIndex/$totalFiles) $fileDisplayName"
            } else {
                "自动重连 ($attempt/$maxAttempts) $fileDisplayName"
            }

            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "AIAlbumAssistant/1.4 (Android; MNN-VLM)")
                    .header("Accept-Encoding", "identity")
                if (safeOffset > 0L) {
                    reqBuilder.header("Range", "bytes=$safeOffset-")
                }
                val call = downloadClient.newCall(reqBuilder.build())
                activeHttpCall = call

                call.execute().use { resp ->
                    if (resp.code == 416 && safeOffset > 0L) {
                        if (expectedSize <= 0L || safeOffset == expectedSize) return
                        partFile.delete()
                        throw java.io.IOException("Range 416 校验重置，重新拉取")
                    }
                    if (!resp.isSuccessful && resp.code != 206) {
                        throw java.io.IOException("HTTP ${resp.code}: ${resp.message}")
                    }
                    val body = resp.body ?: throw java.io.IOException("响应体为空")
                    val append = resp.code == 206 && safeOffset > 0L
                    var currentFileBytes = if (append) safeOffset else 0L
                    val effectiveTotal = declaredTotalBytes.coerceAtLeast(
                        completedBeforeBytes + currentFileBytes + body.contentLength().coerceAtLeast(0L)
                    )

                    _downloadProgressFlow.value = MnnDownloadProgress(
                        presetId = presetId,
                        stageText = stagePrefix,
                        downloadedBytes = completedBeforeBytes + currentFileBytes,
                        totalBytes = effectiveTotal,
                        currentFileIndex = fileIndex,
                        totalFiles = totalFiles
                    )

                    FileOutputStream(partFile, append).use { fos ->
                        val buffer = ByteArray(128 * 1024)
                        val input = body.byteStream()
                        var lastEmit = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            fos.write(buffer, 0, n)
                            currentFileBytes += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 160L) {
                                lastEmit = now
                                _downloadProgressFlow.value = MnnDownloadProgress(
                                    presetId = presetId,
                                    stageText = stagePrefix,
                                    downloadedBytes = completedBeforeBytes + currentFileBytes,
                                    totalBytes = effectiveTotal,
                                    currentFileIndex = fileIndex,
                                    totalFiles = totalFiles
                                )
                            }
                        }
                        fos.flush()
                    }
                    if (expectedSize > 0L && partFile.length() < expectedSize) {
                        throw java.io.IOException("连接提前断开 (${partFile.length()}/$expectedSize)")
                    }
                    return
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastException = e
                Log.w(TAG, "下载 $fileDisplayName 第 $attempt 次失败: ${e.message}")
                if (attempt < maxAttempts) {
                    delay((attempt * 1200L).coerceAtMost(6000L))
                }
            }
        }
        throw lastException ?: java.io.IOException("下载失败：$fileDisplayName")
    }

    /**
     * 导入本地 MNN 模型 .zip 压缩包（包内需包含 config.json 及 .mnn 模型文件）
     */
    suspend fun importModelZipFromUri(uri: Uri): Result<MnnVlmPackage> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = resolveDisplayName(uri) ?: "custom_mnn_vlm.zip"
            val pkgId = "mnn_local_${UUID.randomUUID().toString().take(8)}"
            val extractDir = File(modelsRootDir, ".import_$pkgId").apply { mkdirs() }
            try {
                context.contentResolver.openInputStream(uri)?.use { rawIn ->
                    ZipInputStream(rawIn).use { zis ->
                        var entry = zis.nextEntry
                        val buffer = ByteArray(64 * 1024)
                        while (entry != null) {
                            val name = entry.name.replace('\\', '/').trimStart('/')
                            if (!entry.isDirectory && name.isNotBlank() && !name.contains("..")) {
                                val outFile = File(extractDir, name)
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos ->
                                    while (true) {
                                        val read = zis.read(buffer)
                                        if (read < 0) break
                                        fos.write(buffer, 0, read)
                                    }
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                } ?: error("无法读取所选 ZIP 文件")

                val configFile = findConfigJsonFile(extractDir)
                    ?: error("ZIP 包中未找到 config.json，请确认这是标准的 MNN-LLM 视觉模型目录压缩包")
                val sourceRoot = configFile.parentFile ?: extractDir
                val hasMnn = sourceRoot.walkTopDown().any { it.isFile && it.name.endsWith(".mnn", ignoreCase = true) }
                if (!hasMnn) {
                    error("ZIP 包中未找到 .mnn 权重文件，请勿导入非 MNN 模型")
                }

                val finalDir = File(modelsRootDir, pkgId)
                if (!sourceRoot.renameTo(finalDir)) {
                    sourceRoot.copyRecursively(finalDir, overwrite = true)
                }
                val files = finalDir.walkTopDown().filter { it.isFile && it.name != MANIFEST_FILE }.toList()
                val totalSize = files.sumOf { it.length() }
                val cleanName = displayName.substringBeforeLast('.').ifBlank { "本地 MNN 模型" }
                val pkg = MnnVlmPackage(
                    id = pkgId,
                    name = cleanName,
                    presetId = null,
                    configFileName = "config.json",
                    sizeBytes = totalSize,
                    fileCount = files.size,
                    minRamGb = if (totalSize > 2_000_000_000L) 8 else if (totalSize > 900_000_000L) 6 else 4,
                    supportsThinkingSwitch = cleanName.contains("qwen3.5", ignoreCase = true) ||
                        cleanName.contains("qwen3_5", ignoreCase = true),
                    openclWarning = cleanName.contains("qwen3.5", ignoreCase = true),
                    importedAt = System.currentTimeMillis()
                )
                File(finalDir, MANIFEST_FILE).writeText(gson.toJson(pkg))
                notifyPackagesChanged(completedPkgId = pkg.id)
                pkg
            } finally {
                extractDir.deleteRecursively()
            }
        }
    }

    suspend fun deletePackage(packageId: String) = withContext(Dispatchers.IO) {
        unloadIfMatches(packageId)
        File(modelsRootDir, packageId).deleteRecursively()
        File(mmapCacheRootDir, packageId).deleteRecursively()
        File(openclCacheRootDir, packageId).deleteRecursively()
        notifyPackagesChanged()
    }

    fun cancelActiveInference() {
        val h = activeHandle
        if (h != 0L) {
            MnnVlmBridge.cancel(h)
        }
    }

    suspend fun unloadActiveModel() = sessionMutex.withLock {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
        if (activeHandle != 0L) {
            MnnVlmBridge.release(activeHandle)
            activeHandle = 0L
        }
        loadedPackageId = null
        loadedBackend = null
        // 卸载后立刻回收 MNN 临时权重映射目录，防止 600MB~1.2GB mmap 文件长期滞留 cacheDir
        runCatching {
            mmapCacheRootDir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    private suspend fun unloadIfMatches(packageId: String) {
        if (loadedPackageId == packageId) {
            unloadActiveModel()
        }
    }

    private fun scheduleIdleUnload() {
        idleUnloadJob?.cancel()
        idleUnloadJob = serviceScope.launch {
            delay(IDLE_UNLOAD_DELAY_MS)
            unloadActiveModel()
            Log.i(TAG, "MNN 本地视觉大模型空闲超时，已自动释放常驻内存并回收 mmap 临时缓存")
        }
    }

    private fun shouldUseMmap(pkg: MnnVlmPackage): Boolean {
        val (totalRamBytes, availRamBytes) = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            mi.totalMem to mi.availMem
        }.getOrDefault(0L to 0L)
        return shouldUseMmapFor(pkg.sizeBytes, totalRamBytes, availRamBytes)
    }

    @Suppress("DEPRECATION")
    internal fun buildExtraConfigJsonForTest(
        backend: String,
        useMmap: Boolean,
        mmapPath: String?,
        openclCachePath: String?,
        llmCpuThreads: Int,
        visionCpuThreads: Int,
        llmConfigJson: String? = null,
        presetSupportsThinking: Boolean = true
    ): String {
        val isOpenCl = backend == BACKEND_OPENCL
        val parsedLlmConfig = llmConfigJson?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { com.google.gson.JsonParser().parse(raw).asJsonObject }.getOrNull()
        }
        val modelType = parsedLlmConfig?.get("model_type")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().lowercase()
        val visionType = parsedLlmConfig?.get("vision_type")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().lowercase()
        val visionStart = parsedLlmConfig?.get("vision_start")?.takeIf { it.isJsonPrimitive }?.asInt ?: Int.MIN_VALUE
        val isGemma4 = modelType == "gemma4" || visionStart == 255999
        val isMiniCpm = modelType.startsWith("minicpm") || visionType.startsWith("minicpm") || visionStart == 101
        val hasExplicitVisionProcessor = parsedLlmConfig?.has("vision_processor") == true

        val root = JSONObject().apply {
            put("backend_type", backend)
            // OpenCL 后端使用 MNN_GPU_MEMORY_BUFFER (64) | MNN_GPU_TUNING_FAST (4) = 68，彻底规避 Mali/Immortalis Image2D 慢速路径
            put("thread_num", if (isOpenCl) OPENCL_MODE_BUFFER_FAST else llmCpuThreads)
            // Gemma 4（含 scale_emb/ple_embed_scale）与 MiniCPM-V-4（float attention_mask + 官方标准注意力）统一使用 FP32 激活与标准精确注意力(0)，
            // 避免 FP16 溢出或 FlashAttention(8)+reuse_kv=false 引发 KV 错位导致生成 2 个 token 即误触 EOS！
            put("precision", if (isGemma4 || isMiniCpm) "normal" else "low")
            put("memory", "low")
            put("attention_mode", if (isGemma4 || isMiniCpm) 0 else 8)
            put("reuse_kv", !(isGemma4 || isMiniCpm))
            put("use_mmap", useMmap)
            if (useMmap && !mmapPath.isNullOrBlank()) {
                put("tmp_path", mmapPath)
            }
            if (isOpenCl && !openclCachePath.isNullOrBlank()) {
                // 持久化 OpenCL 编译核缓存，避免每次加载重新调优 Mali/Adreno 着色器
                put("cache_path", openclCachePath)
            }
            // 视觉编码器 mllm 统一走高主频多核 CPU，且对 Gemma 4 / MiniCPM 显式保留 precision="normal"(FP32) 防 ViT 半精度溢出
            put(
                "mllm",
                JSONObject().apply {
                    put("backend_type", BACKEND_CPU)
                    put("thread_num", visionCpuThreads)
                    put("memory", "low")
                    if (isGemma4 || isMiniCpm) {
                        put("precision", "normal")
                    }
                }
            )
            // 修复 ModelScope 官方 Gemma-4-E2B/E4B-it-MNN 缺失 vision_processor 时，MNN omni.cpp 误设 patch_size=14 导致视觉编码失败的 Bug
            if (isGemma4 && !hasExplicitVisionProcessor) {
                val hiddenSize = parsedLlmConfig?.get("hidden_size")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1536
                val outputScale = 1.0 / kotlin.math.sqrt(hiddenSize.coerceAtLeast(256).toDouble())
                put(
                    "vision_processor",
                    JSONObject().apply {
                        put("family", "gemma4")
                        put("input_layout", "native")
                        put("output_layout", "btc")
                        put("patch_size", 16)
                        put("pooling_size", 3)
                        put("max_tokens", 280)
                        put("output_scale", outputScale)
                    }
                )
            }
            // 使用带重复惩罚的确定性 greedy 采样：零 Top-K 词表排序开销，同时彻底杜绝 4-bit 端侧模型陷入无限复读循环（如"需要我需要我..."）
            put("sampler_type", "penalty")
            put("penalty_sampler", "greedy")
            put("repetition_penalty", 1.15)
            put("penalty", 1.15)
            put("n_gram", 4)
            put("ngram_factor", 1.18)
            put("penalty_window", 64)
            // 放宽至 280 tokens，避免 Gemma 4 / MiniCPM 输出完整中文描述与标签时在末尾 exposure/nsfw 字段处被提前截断（正常结束遇 EOS 会即刻停止，无额外延迟）
            put("max_new_tokens", 280)
            put("use_template", true)

            val synthesized = synthesizeLegacyJinjaSpec(llmConfigJson)
            val needDisableThinking = supportsThinkingDisable(llmConfigJson, presetSupportsThinking)
            if (synthesized != null || needDisableThinking) {
                val jinjaObj = JSONObject()
                if (synthesized != null) {
                    jinjaObj.put("chat_template", synthesized.chatTemplate)
                    if (synthesized.bos.isNotEmpty()) {
                        jinjaObj.put("bos", synthesized.bos)
                    }
                    if (synthesized.eos.isNotEmpty()) {
                        jinjaObj.put("eos", synthesized.eos)
                    }
                }
                if (needDisableThinking) {
                    // 关闭 Qwen3.5 / Gemma 4 等 ThinkingSwitch 模型的长思考链，加速直出结构化 JSON
                    jinjaObj.put(
                        "context",
                        JSONObject().put("enable_thinking", false)
                    )
                }
                put("jinja", jinjaObj)
            }
        }
        return root.toString()
    }

    private fun buildExtraConfigJson(
        pkg: MnnVlmPackage,
        backend: String,
        mmapDir: File,
        openclCacheDir: File,
        enableMmap: Boolean,
        llmConfigJson: String?
    ): String {
        val (llmT, visT) = optimalThreadPair
        val matchedPreset = pkg.presetId?.let { pid -> BUILTIN_PRESETS.find { it.id == pid } }
        return buildExtraConfigJsonForTest(
            backend = backend,
            useMmap = enableMmap,
            mmapPath = if (enableMmap) mmapDir.absolutePath else null,
            openclCachePath = if (backend == BACKEND_OPENCL) openclCacheDir.absolutePath else null,
            llmCpuThreads = llmT,
            visionCpuThreads = visT,
            llmConfigJson = llmConfigJson,
            presetSupportsThinking = pkg.supportsThinkingSwitch || matchedPreset?.supportsThinkingSwitch == true
        )
    }

    private fun readLlmConfigText(modelDir: File, configFile: File): String? {
        return runCatching {
            val cfgObj = runCatching {
                com.google.gson.JsonParser().parse(configFile.readText()).asJsonObject
            }.getOrNull()
            val llmCfgName = cfgObj?.get("llm_config")?.takeIf { it.isJsonPrimitive }?.asString
                ?.takeIf { it.isNotBlank() } ?: "llm_config.json"
            val f = File(modelDir, llmCfgName)
            if (f.exists() && f.isFile) f.readText() else null
        }.getOrNull()
    }

    /**
     * 确保目标 MNN 模型已加载（带 Qwen3.5 OpenCL 慢速同步自动防护 + OpenCL 失败自动回退 CPU）
     */
    private suspend fun ensureLoadedLocked(
        packageId: String?,
        requestedBackend: String
    ): Pair<MnnVlmPackage, Long> {
        if (!MnnVlmBridge.isNativeAvailable()) {
            error(MnnVlmBridge.getUnavailableReason() ?: "当前设备不支持本地 MNN 原生引擎")
        }
        val allPkgs = listPackages()
        val pkg = (if (!packageId.isNullOrBlank()) allPkgs.find { it.id == packageId } else null)
            ?: allPkgs.firstOrNull()
            ?: error("未安装本地 MNN 视觉大模型，请先在「本地模型商店」下载或导入")

        val matchedPreset = pkg.presetId?.let { pid -> BUILTIN_PRESETS.find { it.id == pid } }
        val lowerPkgName = pkg.name.lowercase()
        val effectiveOpenClWarning = pkg.openclWarning ||
            matchedPreset?.openclWarning == true ||
            "gemma" in lowerPkgName ||
            "minicpm" in lowerPkgName ||
            "qwen3.5" in lowerPkgName ||
            "qwen3_5" in lowerPkgName
        // Qwen3.5 / MiniCPM-V-4.7 / Gemma 4 在 Mali/Adreno OpenCL 上存在线性注意力回读或滑窗注意力精度溢出，自动切高速 CPU
        val isOpenClGuarded = requestedBackend == BACKEND_OPENCL && effectiveOpenClWarning
        val effectiveBackend = when {
            isOpenClGuarded -> BACKEND_CPU
            requestedBackend == BACKEND_OPENCL -> BACKEND_OPENCL
            else -> BACKEND_CPU
        }
        val fallbackNote = if (isOpenClGuarded) "已为该模型自动切换大核 CPU 以避开 OpenCL 兼容/精度异常" else null

        if (activeHandle != 0L && loadedPackageId == pkg.id && loadedBackend == effectiveBackend) {
            loadedAutoFallbackNote = fallbackNote
            return pkg to activeHandle
        }

        if (activeHandle != 0L) {
            MnnVlmBridge.release(activeHandle)
            activeHandle = 0L
            loadedPackageId = null
            loadedBackend = null
            loadedUsedMmap = false
            loadedAutoFallbackNote = null
            runCatching {
                mmapCacheRootDir.listFiles()?.forEach { it.deleteRecursively() }
            }
        }

        val modelDir = File(modelsRootDir, pkg.id)
        val configFile = File(modelDir, pkg.configFileName)
        if (!configFile.exists()) {
            error("模型配置文件丢失: ${configFile.name}，请重新下载该模型")
        }
        val llmConfigJson = readLlmConfigText(modelDir, configFile)
        val visionPolicy = resolveVisionSizePolicy(llmConfigJson)
        val enableMmap = shouldUseMmap(pkg)
        val mmapDir = File(mmapCacheRootDir, pkg.id).apply {
            if (enableMmap) mkdirs()
        }
        val openclCacheDir = File(openclCacheRootDir, pkg.id).apply {
            if (effectiveBackend == BACKEND_OPENCL) mkdirs()
        }

        var chosenBackend = effectiveBackend
        var handle = MnnVlmBridge.createSession(
            configPath = configFile.absolutePath,
            extraConfigJson = buildExtraConfigJson(pkg, chosenBackend, mmapDir, openclCacheDir, enableMmap, llmConfigJson)
        )
        if (handle == 0L && chosenBackend == BACKEND_OPENCL) {
            Log.w(TAG, "OpenCL 加载 ${pkg.name} 失败，自动回退 CPU 后端")
            chosenBackend = BACKEND_CPU
            handle = MnnVlmBridge.createSession(
                configPath = configFile.absolutePath,
                extraConfigJson = buildExtraConfigJson(pkg, BACKEND_CPU, mmapDir, openclCacheDir, enableMmap, llmConfigJson)
            )
        }
        if (handle == 0L) {
            val detail = MnnVlmBridge.getLastNativeError().ifBlank { "请检查剩余内存是否充足或模型文件是否完整" }
            error("加载本地 MNN 模型「${pkg.name}」失败：$detail")
        }

        activeHandle = handle
        loadedPackageId = pkg.id
        loadedBackend = chosenBackend
        loadedUsedMmap = enableMmap
        loadedAutoFallbackNote = fallbackNote
        loadedSupportsDynamicHw = visionPolicy.supportsDynamicHw
        loadedNativeImageSize = visionPolicy.nativeImageSize
        Log.i(
            TAG,
            "MNN 模型就绪「${pkg.name}」backend=$chosenBackend mmap=$enableMmap dynamicHw=${visionPolicy.supportsDynamicHw} nativeSize=${visionPolicy.nativeImageSize}"
        )
        return pkg to handle
    }

    /**
     * 批量对图片执行本地 MNN 视觉大模型离线推理（串行单张执行，支持实时取消与按图回调）
     */
    suspend fun classifyImages(
        packageId: String?,
        images: List<Pair<String, ByteArray>>,
        existingCategories: List<String> = emptyList(),
        tagHints: List<String> = emptyList(),
        subcategoryDepth: Int = 1,
        customPrompt: String? = null,
        aiBackground: String = "white",
        gifImageIds: Set<String> = emptySet(),
        backend: String = BACKEND_CPU,
        imageSize: Int = 448,
        onnxTagRules: OnnxTagRulesConfig? = null,
        stage1PriorHints: Map<String, ClassificationResult> = emptyMap(),
        shouldCancel: () -> Boolean = { false }
    ): List<ClassificationResult> = withContext(Dispatchers.IO) {
        if (images.isEmpty()) return@withContext emptyList()
        val safeImageSize = imageSize.coerceIn(280, 672)

        sessionMutex.withLock {
            idleUnloadJob?.cancel()
            val (pkg, handle) = try {
                ensureLoadedLocked(packageId, backend)
            } catch (e: Exception) {
                return@withContext images.map { (id, _) ->
                    ClassificationResult(
                        id = id,
                        category = null,
                        subcategory = null,
                        tags = emptyList(),
                        description = null,
                        confidence = 0f,
                        nsfw = null,
                        error = e.message ?: "本地 MNN 模型加载失败"
                    )
                }
            }

            val results = mutableListOf<ClassificationResult>()
            // 固定分辨率/切片视觉塔（如 FastVLM 1024 / InternVL 448 / SmolVLM 512）跳过 <hw> 覆写，按原生尺寸解码避免畸变与返回空
            val effectiveDecodeMaxSide = if (loadedSupportsDynamicHw) safeImageSize else loadedNativeImageSize.coerceIn(384, 1024)
            val jniImageSize = if (loadedSupportsDynamicHw) safeImageSize else 0
            // 批次内并行预解码为临时缩略 JPEG（减少每张图之间解码等待，finally 保证 100% 清理）
            val preparedTemps: List<Pair<String, File?>> = coroutineScope {
                images.map { (id, rawBytes) ->
                    async(Dispatchers.Default) {
                        id to writePreprocessedTempJpeg(rawBytes, effectiveDecodeMaxSide, aiBackground)
                    }
                }.awaitAll()
            }
            try {
                for ((id, tempFile) in preparedTemps) {
                    if (shouldCancel()) {
                        MnnVlmBridge.cancel(handle)
                        break
                    }
                    coroutineContext.ensureActive()
                    if (tempFile == null) {
                        results.add(
                            ClassificationResult(
                                id = id,
                                category = null,
                                subcategory = null,
                                tags = emptyList(),
                                description = null,
                                confidence = 0f,
                                nsfw = null,
                                error = "无法解码图片字节"
                            )
                        )
                        continue
                    }
                    try {
                        val modelId = pkg.presetId?.takeIf { it.isNotBlank() } ?: pkg.name
                        val priorHint = stage1PriorHints[id]?.let { s1 ->
                            TwoStageFusionHelper.buildStage1PriorHintForVlm(
                                stage1 = s1,
                                compactEnglish = MnnVlmResponseParser.isCompactEnglishFirstVlm(modelId)
                            )
                        }
                        val (sysPrompt, userPrompt) = MnnVlmResponseParser.buildPrompts(
                            existingCategories = existingCategories,
                            tagHints = tagHints,
                            subcategoryDepth = subcategoryDepth,
                            customPrompt = customPrompt,
                            isGifStoryboard = id in gifImageIds,
                            modelNameOrId = modelId,
                            stage1PriorHint = priorHint
                        )
                        val resp = MnnVlmBridge.analyzeImage(
                            handle = handle,
                            imagePath = tempFile.absolutePath,
                            systemPrompt = sysPrompt,
                            userPrompt = userPrompt,
                            imageSize = jniImageSize,
                            maxNewTokens = 280
                        )
                        if (!resp.ok) {
                            results.add(
                                ClassificationResult(
                                    id = id,
                                    category = null,
                                    subcategory = null,
                                    tags = emptyList(),
                                    description = null,
                                    confidence = 0f,
                                    nsfw = null,
                                    error = resp.error ?: "MNN 推理失败"
                                )
                            )
                        } else if (resp.cancelled) {
                            break
                        } else {
                            Log.d(
                                TAG,
                                "[${pkg.name}] vision=${resp.visionMs}ms prefill=${resp.prefillMs}ms decode=${resp.decodeMs}ms prompt=${resp.promptTokens} gen=${resp.genTokens} (${String.format(java.util.Locale.US, "%.1f", resp.decodeTokensPerSec)} tok/s)"
                            )
                            val parsed = MnnVlmResponseParser.parseClassificationResult(
                                imageId = id,
                                rawText = resp.text,
                                subcategoryDepth = subcategoryDepth,
                                onnxTagRules = onnxTagRules
                            )
                            val enriched = if (parsed.error != null) {
                                val snippet = resp.text.replace(Regex("\\s+"), " ").trim().take(64)
                                parsed.copy(
                                    error = "${parsed.error} [backend=${loadedBackend ?: backend}, vision=${resp.visionMs}ms, prompt=${resp.promptTokens}tok, gen=${resp.genTokens}tok${if (snippet.isNotBlank()) " · 输出: $snippet" else ""}]"
                                )
                            } else {
                                parsed
                            }
                            results.add(enriched)
                        }
                    } finally {
                        runCatching { tempFile.delete() }
                    }
                }
            } finally {
                preparedTemps.forEach { (_, f) -> runCatching { f?.delete() } }
                scheduleIdleUnload()
            }
            results
        }
    }

    /**
     * 本地 MNN 视觉大模型防上云精准复核结果（用于边缘疑似图二次确认或直接作为本地防上云主引擎）。
     */
    data class MnnGuardVerificationResult(
        val isImportantDoc: Boolean,
        val docType: String,
        val isPrivacyNsfw: Boolean,
        val reason: String,
        val rawText: String,
        val modelName: String = "",
        val error: String? = null
    )

    /**
     * 对单张图片运行本地 MNN 视觉大模型进行重要文件与隐私敏感精准复核：
     * - 仅输出简短 JSON（maxNewTokens = 96），有效读懂中文证件/银行卡/合同/病历并排除日常聊天截图、美食、风景与动漫误报。
     */
    suspend fun verifyCloudGuardImage(
        packageId: String?,
        imageBytes: ByteArray,
        detectDocs: Boolean = true,
        detectNsfw: Boolean = true,
        customDocKeywords: List<String> = emptyList(),
        aiBackground: String = "white",
        backend: String = BACKEND_CPU,
        imageSize: Int = 448
    ): MnnGuardVerificationResult = withContext(Dispatchers.IO) {
        if (imageBytes.isEmpty()) {
            return@withContext MnnGuardVerificationResult(false, "", false, "", "", error = "图片字节为空")
        }
        sessionMutex.withLock {
            idleUnloadJob?.cancel()
            val (pkg, handle) = try {
                ensureLoadedLocked(packageId, backend)
            } catch (e: Exception) {
                return@withContext MnnGuardVerificationResult(false, "", false, "", "", error = e.message ?: "MNN 模型加载失败")
            }
            val effectiveDecodeMaxSide = if (loadedSupportsDynamicHw) imageSize.coerceIn(280, 560) else loadedNativeImageSize.coerceIn(384, 896)
            val jniImageSize = if (loadedSupportsDynamicHw) imageSize.coerceIn(280, 560) else 0
            val tempFile = writePreprocessedTempJpeg(imageBytes, effectiveDecodeMaxSide, aiBackground)
                ?: return@withContext MnnGuardVerificationResult(false, "", false, "", "", modelName = pkg.name, error = "无法解码图片")
            try {
                val extraKw = customDocKeywords.filter { it.isNotBlank() }.take(8).joinToString("、")
                val sysPrompt = "You are a strict local photo privacy reviewer. Reply ONLY with a single valid JSON object, no markdown."
                val userPrompt = buildString {
                    append("严格审视这张图片：")
                    if (detectDocs) {
                        append("1) is_doc: 仅当图片真实包含身份证、护照、驾照、银行卡、带公章合同/证书、医院病历/化验单、密码/助记词")
                        if (extraKw.isNotEmpty()) append("、或($extraKw)")
                        append("时才为 true；日常聊天截图、商品页、美食、风景、普通动漫或表情包一律为 false。")
                    }
                    if (detectNsfw) {
                        append("2) is_nsfw: 仅当存在明显裸露或成人色情隐私内容时为 true；普通自拍、常规穿衣或健康二次元立绘为 false。")
                    }
                    append("严格返回 JSON：{\"is_doc\":false,\"doc_type\":\"无\",\"is_nsfw\":false,\"reason\":\"简短中文理由\"}")
                }
                val resp = MnnVlmBridge.analyzeImage(
                    handle = handle,
                    imagePath = tempFile.absolutePath,
                    systemPrompt = sysPrompt,
                    userPrompt = userPrompt,
                    imageSize = jniImageSize,
                    maxNewTokens = 96
                )
                if (!resp.ok) {
                    MnnGuardVerificationResult(false, "", false, "", resp.text, modelName = pkg.name, error = resp.error ?: "MNN 复核失败")
                } else {
                    parseMnnGuardVerificationResponse(resp.text, modelName = pkg.name)
                }
            } finally {
                runCatching { tempFile.delete() }
                scheduleIdleUnload()
            }
        }
    }

    /**
     * 纯文本离线推理接口（供 v2.0 AI 助手在无云端 API Key 时使用本地 MNN Qwen3.5 驱动工具调用与技能编排）
     */
    suspend fun completeTextPrompt(
        packageId: String?,
        systemPrompt: String,
        userPrompt: String,
        backend: String = BACKEND_CPU,
        maxNewTokens: Int = 360
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            sessionMutex.withLock {
                idleUnloadJob?.cancel()
                val (_, handle) = ensureLoadedLocked(packageId, backend)
                val resp = MnnVlmBridge.analyzeImage(
                    handle = handle,
                    imagePath = "",
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    imageSize = 384,
                    maxNewTokens = maxNewTokens.coerceIn(64, 512)
                )
                scheduleIdleUnload()
                if (!resp.ok) {
                    error(resp.error ?: "本地 MNN 文本推理失败")
                }
                resp.text
            }
        }
    }

    /**
     * 对指定 MNN 模型包执行一次真实端到端测试推理（内置合成测试图，测速并验证视觉编码+解码链路）
     */
    suspend fun verifyPackageWithTestInference(
        packageId: String,
        backend: String = BACKEND_CPU,
        imageSize: Int = 384
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val startAll = System.currentTimeMillis()
            val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.rgb(235, 244, 255))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.rgb(245, 166, 35)
            canvas.drawCircle(128f, 108f, 46f, paint)
            paint.color = Color.rgb(52, 168, 83)
            canvas.drawRect(0f, 178f, 256f, 256f, paint)
            val baos = java.io.ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, baos)
            bmp.recycle()

            val tempFile = writePreprocessedTempJpeg(baos.toByteArray(), imageSize.coerceIn(256, 512), "white")
                ?: error("生成测试图片失败")
            try {
                sessionMutex.withLock {
                    idleUnloadJob?.cancel()
                    val (pkg, handle) = ensureLoadedLocked(packageId, backend)
                    val loadElapsed = System.currentTimeMillis() - startAll
                    val probeJniImageSize = if (loadedSupportsDynamicHw) imageSize.coerceIn(256, 448) else 0
                    val (probeSys, probeUser) = if (MnnVlmResponseParser.isCompactEnglishFirstVlm(pkg.presetId?.takeIf { it.isNotBlank() } ?: pkg.name)) {
                        "You are a concise photo organizer." to "Answer in 2 short lines:\nCategory: one word\nDescription: one short sentence describing this image"
                    } else {
                        "你是相册分类助手，仅输出简短中文 JSON。" to "返回 {\"category\":\"分类\",\"description\":\"一句话描述\"}："
                    }
                    val resp = MnnVlmBridge.analyzeImage(
                        handle = handle,
                        imagePath = tempFile.absolutePath,
                        systemPrompt = probeSys,
                        userPrompt = probeUser,
                        imageSize = probeJniImageSize,
                        maxNewTokens = 96
                    )
                    scheduleIdleUnload()
                    if (!resp.ok) {
                        error(resp.error ?: "MNN 推理返回错误")
                    }
                    val parsed = MnnVlmResponseParser.parseClassificationResult("probe", resp.text)
                    if (resp.text.isBlank() || (parsed.category.isNullOrBlank() && parsed.error != null)) {
                        error("「${pkg.name}」返回空内容（prompt=${resp.promptTokens}, gen=${resp.genTokens}, vision=${resp.visionMs}ms）")
                    }
                    val (llmT, _) = optimalThreadPair
                    val backendLabel = if (loadedBackend == BACKEND_OPENCL) "OpenCL Buffer GPU" else "CPU ${llmT}核"
                    val memLabel = if (loadedUsedMmap) "mmap" else "内存常驻"
                    val tpsText = if (resp.decodeTokensPerSec > 0.1) {
                        String.format(java.util.Locale.US, "%.1f tok/s", resp.decodeTokensPerSec)
                    } else {
                        "${resp.decodeMs}ms"
                    }
                    val note = loadedAutoFallbackNote?.let { " · $it" } ?: ""
                    "「${pkg.name}」自检通过 ($backendLabel/$memLabel · 加载 ${loadElapsed}ms · 视觉 ${resp.visionMs}ms · 预填充 ${resp.prefillMs}ms · 生成 ${resp.decodeMs}ms/$tpsText$note) → 分类：${parsed.category ?: "已识别"}${parsed.description?.let { " · ${it.take(28)}" } ?: ""}"
                }
            } finally {
                runCatching { tempFile.delete() }
            }
        }
    }

    private fun writePreprocessedTempJpeg(
        rawBytes: ByteArray,
        maxSide: Int,
        aiBackground: String
    ): File? {
        return try {
            val decoded = ImageDecodeCompat.decodeBitmap(
                bytes = rawBytes,
                maxSide = maxSide * 2,
                cacheDir = context.cacheDir
            ) ?: return null

            val scale = minOf(1f, maxSide.toFloat() / maxOf(decoded.width, decoded.height).toFloat())
            val outW = (decoded.width * scale).toInt().coerceAtLeast(32)
            val outH = (decoded.height * scale).toInt().coerceAtLeast(32)

            val scaled = if (outW != decoded.width || outH != decoded.height) {
                Bitmap.createScaledBitmap(decoded, outW, outH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val finalBmp = if (scaled.hasAlpha()) {
                val composed = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(composed)
                canvas.drawColor(if (aiBackground == "black") Color.BLACK else Color.WHITE)
                canvas.drawBitmap(scaled, 0f, 0f, null)
                scaled.recycle()
                composed
            } else {
                scaled
            }

            val tempFile = File(context.cacheDir, "mnn_img_${UUID.randomUUID().toString().take(8)}.jpg")
            FileOutputStream(tempFile).use { fos ->
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            finalBmp.recycle()
            tempFile
        } catch (e: Exception) {
            Log.e(TAG, "预处理 MNN 临时图片失败: ${e.message}")
            null
        }
    }

    private fun findConfigJsonFile(root: File): File? {
        val direct = File(root, "config.json")
        if (direct.exists() && direct.isFile) return direct
        return root.walkTopDown()
            .filter { it.isFile && it.name.equals("config.json", ignoreCase = true) }
            .minByOrNull { it.absolutePath.length }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }
}
