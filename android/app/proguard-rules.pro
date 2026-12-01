# AI Album Assistant ProGuard / R8 Rules (v2.0.2 optimized)

# Keep Kotlin annotations & generic signatures required by Hilt / Retrofit / Gson
-keepattributes RuntimeVisibleAnnotations,Signature,*Annotation*,EnclosingMethod,InnerClasses

# Retrofit (consumer rules handle core; preserve service interface methods)
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Gson - 保留 TypeToken 及其所有子类（包括匿名内部类）的泛型签名，防止 R8 full mode 裁剪
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken { *; }
-keep class com.google.gson.JsonElement { *; }

# 保留所有枚举值方法，防止 Gson 反序列化枚举字段失败
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# DTO 数据类
-keep class com.example.albumassistant.data.api.dto.** { *; }

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Hilt FragmentContextWrapper safety
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager.FragmentContextWrapper { *; }

# Keep domain/data/config models serialized with Gson or persisted
-keep class com.example.albumassistant.domain.model.** { *; }
-keep class com.example.albumassistant.data.model.** { *; }
-keep class com.example.albumassistant.ui.screens.settings.AppConfig { *; }

# ONNX Runtime Android (JNI native bindings)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# MNN-LLM Local VLM & v2.0 / v2.0.2 / v2.0.3 Services (JNI native bindings & Gson-persisted models/backups)
-keep class com.example.albumassistant.data.service.MnnVlmBridge { *; }
-keep class com.example.albumassistant.data.service.RustAlbumCore { *; }
-keep class com.example.albumassistant.data.service.RustAlbumCore$** { *; }
-keep class com.example.albumassistant.data.service.MnnVlmPackage { *; }
-keep class com.example.albumassistant.data.service.OnnxModelPackage { *; }
-keep class com.example.albumassistant.data.service.Siglip2ZeroShotEngine$** { *; }
-keep class com.example.albumassistant.data.service.OnnxTagRulesConfig { *; }
-keep class com.example.albumassistant.data.service.OnnxCategoryRoute { *; }
-keep class com.example.albumassistant.data.service.ClassificationConfig { *; }
-keep class com.example.albumassistant.data.service.AlbumSkill { *; }
-keep class com.example.albumassistant.data.service.AlbumToolRiskLevel { *; }
-keep class com.example.albumassistant.data.service.AlbumToolParam { *; }
-keep class com.example.albumassistant.data.service.AlbumToolSpec { *; }
-keep class com.example.albumassistant.data.service.AgentToolCall { *; }
-keep class com.example.albumassistant.data.service.AgentNavigationAction { *; }
-keep class com.example.albumassistant.data.service.PlanExecutionState { *; }
-keep class com.example.albumassistant.data.service.AgentChatSessionArchive { *; }
-keep class com.example.albumassistant.data.service.AgentChatSession { *; }
-keep class com.example.albumassistant.data.service.AgentChatMessage { *; }
-keep class com.example.albumassistant.data.service.PendingActionPlan { *; }
-keep class com.example.albumassistant.data.service.AgentToolExecutionRecord { *; }
-keep class com.example.albumassistant.data.service.DatabaseBackupPayload { *; }
-keep class com.example.albumassistant.data.service.TargetImageFormat { *; }
-keep class com.example.albumassistant.data.service.CropAspectPreset { *; }
-keep class com.example.albumassistant.data.service.ImageFilterPreset { *; }
-keep class com.example.albumassistant.data.service.ImageEditSpec { *; }
-keep class com.example.albumassistant.data.service.MarkupTool { *; }
-keep class com.example.albumassistant.data.service.MarkupPoint { *; }
-keep class com.example.albumassistant.data.service.ImageMarkupOp { *; }
-keep class com.example.albumassistant.data.service.FolderFormatStat { *; }
-keep class com.example.albumassistant.data.service.FolderStorageAnalysis { *; }
-keep class com.example.albumassistant.data.service.ImageTransformResult { *; }
-keep class com.example.albumassistant.data.service.SingleTransformResult { *; }
-keep class com.example.albumassistant.data.service.BatchConvertResult { *; }
-keep class com.example.albumassistant.data.service.BatchConvertSummary { *; }
-keep class com.example.albumassistant.data.service.AnimatedImageTranscoder { *; }
-keep class com.example.albumassistant.data.service.TwoStageFusionHelper { *; }
-keep class com.example.albumassistant.data.service.VaultEntry { *; }
-keep class com.example.albumassistant.data.service.VaultIsolationMode { *; }
-keep class com.example.albumassistant.data.service.PhantomTankHidePolicy { *; }
-keep class com.example.albumassistant.data.service.PrivacyShieldConfig { *; }
-keep class com.example.albumassistant.data.service.FastScreenLogEntry { *; }
-keep class com.example.albumassistant.data.service.AlistSyncConfig { *; }
-keep class com.example.albumassistant.data.service.AlistSyncedFileRecord { *; }
-keep class com.example.albumassistant.data.service.AlistSyncLogEntry { *; }
-keep class com.example.albumassistant.data.service.LocalAlbumSyncFolder { *; }
-keep class com.example.albumassistant.data.service.AlistSyncRuntimeState { *; }
-keep class com.example.albumassistant.data.service.AlistCloudTagEntry { *; }
-keep class com.example.albumassistant.data.service.AlistCloudTagManifest { *; }
-keep class com.example.albumassistant.data.local.entity.** { *; }

# Native JPEG XL & AVIF/HEIF (JNI bindings & custom exceptions)
-keep class com.awxkee.jxlcoder.** { *; }
-dontwarn com.awxkee.jxlcoder.**
-keep class com.radzivon.bartoshyk.avif.coder.** { *; }
-dontwarn com.radzivon.bartoshyk.avif.coder.**
-keep class com.github.awxkee.avifcoil.** { *; }
-dontwarn com.github.awxkee.avifcoil.**
