package com.example.albumassistant.data.service

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.util.Log
import com.google.gson.JsonParser

/**
 * 阿里 MNN-LLM 视觉大模型 JNI 桥接层：
 * - 仅在 arm64-v8a 设备打包原生 libMNN.so + libmnn_vlm_jni.so + libc++_shared.so
 * - 在 armeabi-v7a / x86 / x86_64 模拟器上优雅降级，绝不因 UnsatisfiedLinkError 崩溃
 */
object MnnVlmBridge {
    private const val TAG = "MnnVlmBridge"

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var nativeReady: Boolean = false

    @Volatile
    private var initError: String? = null

    data class DeviceCapability(
        val primaryAbi: String,
        val isArm64: Boolean,
        val totalRamMb: Long,
        val availRamMb: Long,
        val cpuCores: Int,
        val nativeLibraryLoaded: Boolean,
        val unavailableReason: String? = null
    ) {
        val totalRamGb: Double get() = totalRamMb / 1024.0

        val recommendedTierText: String
            get() = when {
                !isArm64 -> "需 64 位 ARM 真机"
                totalRamMb >= 10_240L -> "推荐 2B ~ 4B 旗舰模型"
                totalRamMb >= 5_600L -> "推荐 0.8B ~ 2B 主力模型"
                else -> "推荐 450M ~ 0.8B 轻量模型"
            }

        fun checkRamWarningFor(minRamGb: Int): String? {
            if (!isArm64) return "当前设备架构为 $primaryAbi，暂不支持本地 MNN 推理（需 64 位 ARM 真机）"
            val minMb = minRamGb * 920L // 考虑 Android 实际可用总内存略低于标称值（如 8GB 手机上报 ~7.4GB）
            if (totalRamMb in 1L until minMb) {
                return String.format(
                    java.util.Locale.US,
                    "当前设备总内存约 %.1f GB，低于该模型建议的 %d GB，运行时可能卡顿或被系统回收",
                    totalRamGb,
                    minRamGb
                )
            }
            return null
        }
    }

    data class NativeInferenceResponse(
        val ok: Boolean,
        val text: String = "",
        val error: String? = null,
        val cancelled: Boolean = false,
        val visionMs: Long = 0L,
        val prefillMs: Long = 0L,
        val decodeMs: Long = 0L,
        val promptTokens: Int = 0,
        val genTokens: Int = 0
    ) {
        val totalMs: Long get() = visionMs + prefillMs + decodeMs
        val decodeTokensPerSec: Double
            get() = if (decodeMs > 0L && genTokens > 0) genTokens * 1000.0 / decodeMs else 0.0
    }

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (initialized) return nativeReady
        initialized = true
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val hasArm64 = abis.any { it.equals("arm64-v8a", ignoreCase = true) }
        if (!hasArm64) {
            nativeReady = false
            initError = "当前设备架构为 ${abis.firstOrNull() ?: "unknown"}，本地 MNN 视觉大模型需要 64 位 ARM (arm64-v8a) 设备运行"
            Log.w(TAG, initError!!)
            return false
        }
        return try {
            // 按依赖顺序显式加载，避免部分老版本 ROM linker 找不到同目录传递依赖
            runCatching { System.loadLibrary("c++_shared") }
            System.loadLibrary("MNN")
            System.loadLibrary("mnn_vlm_jni")
            nativeReady = true
            initError = null
            Log.i(TAG, "MNN native bridge loaded: ${runCatching { nativeGetEngineVersion() }.getOrDefault("unknown")}")
            true
        } catch (t: Throwable) {
            nativeReady = false
            initError = "MNN 原生推理引擎加载失败: ${t.message ?: t.javaClass.simpleName}"
            Log.e(TAG, initError!!, t)
            false
        }
    }

    fun isNativeAvailable(): Boolean = ensureLoaded()

    fun getUnavailableReason(): String? {
        ensureLoaded()
        return initError
    }

    fun getEngineVersion(): String {
        if (!ensureLoaded()) return "未加载"
        return runCatching { nativeGetEngineVersion() }.getOrDefault("MNN-Vision")
    }

    fun inspectDeviceCapability(context: Context): DeviceCapability {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val primaryAbi = abis.firstOrNull() ?: "unknown"
        val isArm64 = abis.any { it.equals("arm64-v8a", ignoreCase = true) }
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        if (am != null) {
            runCatching { am.getMemoryInfo(memInfo) }
        }
        val totalMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
        val availMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val loaded = ensureLoaded()
        return DeviceCapability(
            primaryAbi = primaryAbi,
            isArm64 = isArm64,
            totalRamMb = totalMb,
            availRamMb = availMb,
            cpuCores = cores,
            nativeLibraryLoaded = loaded,
            unavailableReason = if (loaded) null else initError
        )
    }

    fun createSession(configPath: String, extraConfigJson: String): Long {
        if (!ensureLoaded()) return 0L
        return nativeCreate(configPath, extraConfigJson)
    }

    fun getLastNativeError(): String {
        if (!ensureLoaded()) return initError ?: "MNN 原生库未加载"
        return runCatching { nativeGetLastError() }.getOrDefault("")
    }

    fun analyzeImage(
        handle: Long,
        imagePath: String,
        systemPrompt: String,
        userPrompt: String,
        imageSize: Int,
        maxNewTokens: Int
    ): NativeInferenceResponse {
        if (!ensureLoaded()) {
            return NativeInferenceResponse(ok = false, error = initError ?: "MNN 原生库未加载")
        }
        if (handle == 0L) {
            return NativeInferenceResponse(ok = false, error = "MNN 会话未初始化")
        }
        val rawJson = runCatching {
            nativeAnalyzeImage(handle, imagePath, systemPrompt, userPrompt, imageSize, maxNewTokens)
        }.getOrElse { e ->
            return NativeInferenceResponse(ok = false, error = "MNN JNI 调用异常: ${e.message}")
        }
        return parseNativeResponseJson(rawJson)
    }

    fun cancel(handle: Long) {
        if (handle != 0L && nativeReady) {
            runCatching { nativeCancel(handle) }
        }
    }

    fun release(handle: Long) {
        if (handle != 0L && nativeReady) {
            runCatching { nativeRelease(handle) }
        }
    }

    internal fun parseNativeResponseJson(rawJson: String): NativeInferenceResponse {
        return try {
            @Suppress("DEPRECATION")
            val obj = JsonParser().parse(rawJson).asJsonObject
            val ok = obj.get("ok")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
            if (!ok) {
                NativeInferenceResponse(
                    ok = false,
                    error = obj.get("error")?.takeIf { !it.isJsonNull }?.asString ?: "MNN 推理失败"
                )
            } else {
                NativeInferenceResponse(
                    ok = true,
                    text = obj.get("text")?.takeIf { !it.isJsonNull }?.asString ?: "",
                    cancelled = obj.get("cancelled")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                    visionMs = obj.get("vision_ms")?.takeIf { !it.isJsonNull }?.asLong ?: 0L,
                    prefillMs = obj.get("prefill_ms")?.takeIf { !it.isJsonNull }?.asLong ?: 0L,
                    decodeMs = obj.get("decode_ms")?.takeIf { !it.isJsonNull }?.asLong ?: 0L,
                    promptTokens = obj.get("prompt_tokens")?.takeIf { !it.isJsonNull }?.asInt ?: 0,
                    genTokens = obj.get("gen_tokens")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                )
            }
        } catch (e: Exception) {
            NativeInferenceResponse(ok = false, error = "解析 MNN 返回失败: ${e.message}")
        }
    }

    private external fun nativeGetEngineVersion(): String
    private external fun nativeGetLastError(): String
    private external fun nativeCreate(configPath: String, extraConfigJson: String): Long
    private external fun nativeAnalyzeImage(
        handle: Long,
        imagePath: String,
        systemPrompt: String,
        userPrompt: String,
        imageSize: Int,
        maxNewTokens: Int
    ): String
    private external fun nativeCancel(handle: Long)
    private external fun nativeRelease(handle: Long)
}
