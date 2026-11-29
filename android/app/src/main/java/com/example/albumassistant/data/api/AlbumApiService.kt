package com.example.albumassistant.data.api

import com.example.albumassistant.data.api.dto.*
import retrofit2.http.*

/**
 * 后端 API 服务接口
 */
interface AlbumApiService {
    
    // ==================== 文件浏览 ====================
    
    /**
     * 列出目录内容
     */
    @GET("api/local/list")
    suspend fun listLocalFolder(
        @Query("path") path: String
    ): ApiResponse<FolderListDto>
    
    /**
     * 获取缩略图 URL
     */
    @GET("api/local/file")
    suspend fun getFileUrl(
        @Query("path") path: String,
        @Query("thumb") thumb: Boolean = false,
        @Query("size") size: Int = 300
    ): String
    
    // ==================== 任务管理 ====================
    
    /**
     * 扫描目录
     */
    @POST("api/tasks/scan")
    suspend fun scanDirectories(
        @Body request: ScanRequestDto
    ): ApiResponse<TaskResponseDto>
    
    /**
     * 开始分类任务
     */
    @POST("api/tasks/start")
    suspend fun startClassification(
        @Body request: StartTaskRequestDto
    ): ApiResponse<TaskResponseDto>
    
    /**
     * 获取任务状态
     */
    @GET("api/tasks/{taskId}")
    suspend fun getTaskStatus(
        @Path("taskId") taskId: String
    ): ApiResponse<TaskResponseDto>
    
    /**
     * 获取所有任务
     */
    @GET("api/tasks")
    suspend fun getAllTasks(): ApiResponse<List<TaskResponseDto>>
    
    /**
     * 暂停任务
     */
    @POST("api/tasks/{taskId}/pause")
    suspend fun pauseTask(
        @Path("taskId") taskId: String
    ): ApiResponse<TaskResponseDto>
    
    /**
     * 恢复任务
     */
    @POST("api/tasks/{taskId}/resume")
    suspend fun resumeTask(
        @Path("taskId") taskId: String
    ): ApiResponse<TaskResponseDto>
    
    /**
     * 停止任务
     */
    @POST("api/tasks/{taskId}/stop")
    suspend fun stopTask(
        @Path("taskId") taskId: String
    ): ApiResponse<TaskResponseDto>
    
    // ==================== 搜索结果 ====================
    
    /**
     * 搜索图片
     */
    @GET("api/results/search")
    suspend fun searchResults(
        @Query("q") query: String,
        @Query("tags") tags: String? = null,
        @Query("basePath") basePath: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 25
    ): ApiResponse<SearchResultDto>
    
    /**
     * 获取热门标签
     */
    @GET("api/results/tags")
    suspend fun getPopularTags(
        @Query("limit") limit: Int = 20
    ): ApiResponse<List<TagDto>>
    
    // ==================== 配置 ====================
    
    /**
     * 加载配置
     */
    @GET("api/config")
    suspend fun loadConfig(): ApiResponse<ConfigDto>
    
    /**
     * 保存配置
     */
    @POST("api/config")
    suspend fun saveConfig(
        @Body config: SaveConfigDto
    ): ApiResponse<Unit>
}

/**
 * 通用 API 响应
 */
data class ApiResponse<T>(
    val success: Boolean,
    val data: T?,
    val error: String? = null
)
