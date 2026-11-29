package com.example.albumassistant.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * 文件夹列表 DTO
 */
data class FolderListDto(
    val folders: List<FolderDto>,
    val files: List<FileDto>
)

data class FolderDto(
    val name: String,
    val path: String,
    @SerializedName("image_count")
    val imageCount: Int? = null
)

data class FileDto(
    val name: String,
    val path: String,
    val size: Long = 0,
    @SerializedName("is_dir")
    val isDir: Boolean = false,
    val modified: String = "",
    val thumb: String? = null,
    val type: Int? = null,
    val extra: FileExtraDto? = null
)

data class FileExtraDto(
    val classification: ClassificationDto? = null
)

/**
 * 分类结果 DTO
 */
data class ClassificationDto(
    val category: String? = null,
    val subcategory: String? = null,
    val tags: List<String> = emptyList(),
    val description: String? = null,
    val confidence: Float = 0f,
    val nsfw: Float? = null
)

/**
 * 任务相关 DTO
 */
data class ScanRequestDto(
    val alist: AlistConfigDto,
    val paths: List<String>
)

data class StartTaskRequestDto(
    val alist: AlistConfigDto,
    val model: ModelConfigDto,
    val settings: SettingsDto,
    val paths: List<String>,
    val taskMode: String = "full"
)

data class AlistConfigDto(
    val url: String = "",
    val token: String? = null,
    val username: String? = null,
    val password: String? = null,
    val source: String = "local"
)

data class ModelConfigDto(
    val baseUrl: String,
    val apiKey: String,
    @SerializedName("model")
    val modelName: String,
    val customPrompt: String? = null,
    val provider: String = "openai",
    val customHeaders: Map<String, String>? = null
)

data class SettingsDto(
    val batchSize: Int = 16,
    val thumbSize: Int = 768,
    val outputAlbums: Boolean = true,
    val outputSidecar: Boolean = false,
    val albumsRoot: String = "/Albums",
    val customPrompt: String? = null,
    val subcategoryDepth: Int = 1,
    val skipProcessed: Boolean = true,
    val concurrency: Int = 3,
    val copyConcurrency: Int = 5,
    val generateReadme: Boolean = false,
    val language: String = "Chinese",
    val sourceMode: String = "local",
    val fastMode: Boolean = false,
    val nsfwThreshold: Float = 0.7f,
    val normBatchSize: Int = 100,
    val moveMode: String = "copy"
)

data class TaskResponseDto(
    val taskId: String,
    val status: String,
    val progress: TaskProgressDto? = null,
    val currentBatch: Int? = null,
    val totalBatches: Int? = null,
    val startTime: String? = null,
    val estimatedTimeRemaining: Int? = null,
    val error: String? = null
)

data class TaskProgressDto(
    val total: Int = 0,
    val processed: Int = 0,
    val successful: Int = 0,
    val failed: Int = 0,
    val percentage: Float = 0f
)

/**
 * 搜索结果 DTO
 */
data class SearchResultDto(
    val results: List<ImageResultDto>,
    val total: Int,
    val page: Int,
    val limit: Int
)

data class ImageResultDto(
    val id: String,
    val imagePath: String,
    val thumbUrl: String? = null,
    val status: String = "labeled",
    val processedAt: String? = null,
    val classification: ClassificationDto? = null,
    val size: Long = 0
)

/**
 * 标签 DTO
 */
data class TagDto(
    val name: String,
    val count: Int
)

/**
 * 配置 DTO
 */
data class ConfigDto(
    val alist: AlistConfigDto? = null,
    val ai: AiConfigDto? = null,
    val settings: SettingsDto? = null
)

data class AiConfigDto(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val customPrompt: String? = null,
    val provider: String = "openai",
    val customHeaders: Map<String, String>? = null
)

data class SaveConfigDto(
    val alist: AlistConfigDto? = null,
    val ai: AiConfigDto? = null,
    val settings: SaveSettingsDto? = null
)

data class SaveSettingsDto(
    val batchSize: Int? = null,
    val thumbSize: Int? = null,
    val outputAlbums: Boolean? = null,
    val outputSidecar: Boolean? = null,
    val albumsRoot: String? = null,
    val skipProcessed: Boolean? = null,
    val concurrency: Int? = null,
    val copyConcurrency: Int? = null,
    val fastMode: Boolean? = null,
    val language: String? = null,
    val sourceMode: String? = null,
    val nsfwThreshold: Float? = null,
    val lastSelectedPath: String? = null
)
