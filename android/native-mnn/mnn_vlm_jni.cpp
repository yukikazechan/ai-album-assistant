#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <mutex>
#include <sstream>
#include <string>
#include <vector>

#include "MNN/MNNDefine.h"
#include "llm/llm.hpp"

#define LOG_TAG "MnnVlmJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

using MNN::Transformer::ChatMessages;
using MNN::Transformer::Llm;
using MNN::Transformer::LlmContext;
using MNN::Transformer::LlmStatus;

std::mutex g_error_mutex;
std::string g_last_error;

void setLastError(const std::string& msg) {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    g_last_error = msg;
    if (!msg.empty()) {
        LOGE("%s", msg.c_str());
    }
}

std::string getLastError() {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    return g_last_error;
}

std::string jstringToStdString(JNIEnv* env, jstring jstr) {
    if (jstr == nullptr) {
        return {};
    }
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    if (chars == nullptr) {
        return {};
    }
    std::string out(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return out;
}

std::string jsonEscape(const std::string& input) {
    std::string out;
    out.reserve(input.size() + 32);
    for (unsigned char c : input) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned int>(c));
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
                break;
        }
    }
    return out;
}

std::string buildErrorJson(const std::string& error) {
    return "{\"ok\":false,\"error\":\"" + jsonEscape(error) + "\"}";
}

struct MnnVlmHandle {
    std::mutex mutex;
    Llm* llm = nullptr;
    std::atomic<bool> stop_requested{false};
};

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_example_albumassistant_data_service_MnnVlmBridge_nativeGetEngineVersion(
        JNIEnv* env,
        jobject /* thiz */) {
    std::ostringstream oss;
    oss << "MNN-" << MNN_VERSION_MAJOR << "." << MNN_VERSION_MINOR << "." << MNN_VERSION_PATCH << "-Vision";
    return env->NewStringUTF(oss.str().c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_albumassistant_data_service_MnnVlmBridge_nativeGetLastError(
        JNIEnv* env,
        jobject /* thiz */) {
    std::string err = getLastError();
    return env->NewStringUTF(err.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_example_albumassistant_data_service_MnnVlmBridge_nativeCreate(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jConfigPath,
        jstring jExtraConfigJson) {
    setLastError("");
    const std::string configPath = jstringToStdString(env, jConfigPath);
    const std::string extraConfig = jstringToStdString(env, jExtraConfigJson);

    if (configPath.empty()) {
        setLastError("MNN config.json path is empty");
        return 0L;
    }

    LOGI("Creating MNN LLM from %s", configPath.c_str());
    Llm* llm = Llm::createLLM(configPath);
    if (llm == nullptr) {
        setLastError("Llm::createLLM failed: config.json missing or unsupported model format (" + configPath + ")");
        return 0L;
    }

    if (!extraConfig.empty()) {
        LOGI("Applying extra config: %s", extraConfig.c_str());
        if (!llm->set_config(extraConfig)) {
            LOGE("set_config returned false (continuing with defaults): %s", extraConfig.c_str());
        }
    }

    bool loaded = llm->load();
    if (!loaded) {
        std::string nativeLog = llm->getLog();
        Llm::destroy(llm);
        std::string msg = "MNN model load() failed";
        if (!nativeLog.empty()) {
            if (nativeLog.size() > 600) {
                nativeLog = nativeLog.substr(nativeLog.size() - 600);
            }
            msg += ": " + nativeLog;
        }
        setLastError(msg);
        return 0L;
    }

    auto* handle = new MnnVlmHandle();
    handle->llm = llm;
    LOGI("MNN LLM loaded successfully (handle=%p)", handle);
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT jstring JNICALL
Java_com_example_albumassistant_data_service_MnnVlmBridge_nativeAnalyzeImage(
        JNIEnv* env,
        jobject /* thiz */,
        jlong handlePtr,
        jstring jImagePath,
        jstring jSystemPrompt,
        jstring jUserPrompt,
        jint imageSize,
        jint maxNewTokens) {
    if (handlePtr == 0L) {
        return env->NewStringUTF(buildErrorJson("MNN handle is null").c_str());
    }

    auto* handle = reinterpret_cast<MnnVlmHandle*>(handlePtr);
    const std::string imagePath = jstringToStdString(env, jImagePath);
    const std::string systemPrompt = jstringToStdString(env, jSystemPrompt);
    const std::string userPrompt = jstringToStdString(env, jUserPrompt);
    const int safeMaxTokens = std::max(16, std::min(static_cast<int>(maxNewTokens), 1024));
    // imageSize <= 0 表示遵循 llm_config.json 原生分辨率（如 FastVLM 1024 / InternVL 448 / SmolVLM 512），不注入 <hw> 覆写
    const int safeImageSize = (imageSize > 0) ? std::max(224, std::min(static_cast<int>(imageSize), 1024)) : 0;

    std::lock_guard<std::mutex> lock(handle->mutex);
    if (handle->llm == nullptr) {
        return env->NewStringUTF(buildErrorJson("MNN LLM instance has been released").c_str());
    }

    handle->stop_requested.store(false, std::memory_order_relaxed);
    Llm* llm = handle->llm;
    llm->reset();

    auto* ctx = const_cast<LlmContext*>(llm->getContext());
    if (ctx != nullptr) {
        if (ctx->status == LlmStatus::NORMAL_FINISHED ||
            ctx->status == LlmStatus::MAX_TOKENS_FINISHED ||
            ctx->status == LlmStatus::USER_CANCEL) {
            ctx->status = LlmStatus::RUNNING;
        }
    }

    ChatMessages messages;
    if (!systemPrompt.empty()) {
        messages.emplace_back("system", systemPrompt);
    }

    std::string userContent;
    if (!imagePath.empty()) {
        if (safeImageSize > 0) {
            userContent = "<img><hw>" + std::to_string(safeImageSize) + "," +
                          std::to_string(safeImageSize) + "</hw>" + imagePath + "</img>\n" + userPrompt;
        } else {
            userContent = "<img>" + imagePath + "</img>\n" + userPrompt;
        }
    } else {
        userContent = userPrompt;
    }
    messages.emplace_back("user", userContent);

    std::ostringstream oss;
    // Prefill + first token (max_new_tokens=0 runs prefill only in MNN Llm::response)
    llm->response(messages, &oss, "", 0);

    int generated = 0;
    while (!handle->stop_requested.load(std::memory_order_relaxed) && generated < safeMaxTokens) {
        ctx = const_cast<LlmContext*>(llm->getContext());
        if (ctx == nullptr) {
            break;
        }
        if (ctx->status == LlmStatus::INTERNAL_ERROR ||
            ctx->status == LlmStatus::NOT_LOADED ||
            ctx->status == LlmStatus::TIMEOUT) {
            break;
        }
        if (llm->stoped()) {
            break;
        }
        if (ctx->status == LlmStatus::NORMAL_FINISHED ||
            ctx->status == LlmStatus::MAX_TOKENS_FINISHED) {
            ctx->status = LlmStatus::RUNNING;
        }
        const int step = std::min(4, safeMaxTokens - generated);
        llm->generate(step);
        generated += step;
        if (llm->stoped()) {
            break;
        }
        if (ctx->status == LlmStatus::INTERNAL_ERROR ||
            ctx->status == LlmStatus::TIMEOUT ||
            ctx->status == LlmStatus::USER_CANCEL) {
            break;
        }
    }

    const LlmContext* finalCtx = llm->getContext();
    const bool cancelled = handle->stop_requested.load(std::memory_order_relaxed);
    if (finalCtx != nullptr &&
        (finalCtx->status == LlmStatus::INTERNAL_ERROR || finalCtx->status == LlmStatus::NOT_LOADED)) {
        std::string nativeLog = llm->getLog();
        if (nativeLog.size() > 500) {
            nativeLog = nativeLog.substr(nativeLog.size() - 500);
        }
        std::string errMsg = "MNN inference internal error";
        if (!nativeLog.empty()) {
            errMsg += ": " + nativeLog;
        }
        return env->NewStringUTF(buildErrorJson(errMsg).c_str());
    }

    const int64_t visionMs = finalCtx ? (finalCtx->vision_us / 1000) : 0;
    const int64_t prefillMs = finalCtx ? (finalCtx->prefill_us / 1000) : 0;
    const int64_t decodeMs = finalCtx ? (finalCtx->decode_us / 1000) : 0;
    const int promptTokens = finalCtx ? finalCtx->prompt_len : 0;
    const int genTokens = finalCtx ? finalCtx->gen_seq_len : generated;

    std::ostringstream res;
    res << "{\"ok\":true"
        << ",\"cancelled\":" << (cancelled ? "true" : "false")
        << ",\"text\":\"" << jsonEscape(oss.str()) << "\""
        << ",\"vision_ms\":" << visionMs
        << ",\"prefill_ms\":" << prefillMs
        << ",\"decode_ms\":" << decodeMs
        << ",\"prompt_tokens\":" << promptTokens
        << ",\"gen_tokens\":" << genTokens
        << "}";
    return env->NewStringUTF(res.str().c_str());
}

JNIEXPORT void JNICALL
Java_com_example_albumassistant_data_service_MnnVlmBridge_nativeCancel(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong handlePtr) {
    if (handlePtr == 0L) {
        return;
    }
    auto* handle = reinterpret_cast<MnnVlmHandle*>(handlePtr);
    handle->stop_requested.store(true, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_example_albumassistant_data_service_MnnVlmBridge_nativeRelease(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong handlePtr) {
    if (handlePtr == 0L) {
        return;
    }
    auto* handle = reinterpret_cast<MnnVlmHandle*>(handlePtr);
    handle->stop_requested.store(true, std::memory_order_relaxed);
    {
        std::lock_guard<std::mutex> lock(handle->mutex);
        if (handle->llm != nullptr) {
            LOGI("Destroying MNN LLM (handle=%p)", handle);
            Llm::destroy(handle->llm);
            handle->llm = nullptr;
        }
    }
    delete handle;
}

} // extern "C"
