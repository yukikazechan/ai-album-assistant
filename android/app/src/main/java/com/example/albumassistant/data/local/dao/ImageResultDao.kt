package com.example.albumassistant.data.local.dao

import androidx.room.*
import com.example.albumassistant.data.local.entity.ImageResultEntity
import kotlinx.coroutines.flow.Flow

/**
 * 图片结果数据访问对象
 */
@Dao
interface ImageResultDao {
    
    @Query("SELECT * FROM image_results WHERE taskId = :taskId ORDER BY processedAt DESC")
    fun getResultsByTaskId(taskId: String): Flow<List<ImageResultEntity>>

    @Query("SELECT * FROM image_results WHERE taskId = :taskId AND LOWER(status) != 'scanning' ORDER BY processedAt DESC LIMIT :limit OFFSET :offset")
    suspend fun getTaskResultsPaged(taskId: String, limit: Int, offset: Int): List<ImageResultEntity>

    @Query("SELECT COUNT(*) FROM image_results WHERE taskId = :taskId AND LOWER(status) != 'scanning'")
    suspend fun countTaskResults(taskId: String): Int

    @Query("SELECT * FROM image_results ORDER BY processedAt DESC")
    suspend fun getAllImages(): List<ImageResultEntity>

    @Query("SELECT * FROM image_results WHERE status IN ('completed', 'success') ORDER BY RANDOM() LIMIT :limit")
    suspend fun getRandomImages(limit: Int = 20): List<ImageResultEntity>

    @Query("SELECT * FROM image_results WHERE status IN ('completed', 'success') AND imagePath NOT LIKE 'alist://%' ORDER BY RANDOM() LIMIT :limit")
    suspend fun getRandomLocalImages(limit: Int = 20): List<ImageResultEntity>

    @Query("SELECT * FROM image_results WHERE taskId = :taskId AND status = 'error'")
    suspend fun getFailedResultsByTaskId(taskId: String): List<ImageResultEntity>
    
    @Query("SELECT * FROM image_results WHERE id = :id")
    suspend fun getResultById(id: String): ImageResultEntity?
    
    @Query("SELECT * FROM image_results WHERE imagePath = :path")
    suspend fun getResultByPath(path: String): ImageResultEntity?

    @Query("SELECT * FROM image_results WHERE imagePath = :path")
    fun getResultByPathFlow(path: String): Flow<ImageResultEntity?>
    
    @Query("SELECT * FROM image_results WHERE imagePath IN (:paths)")
    suspend fun getByPaths(paths: List<String>): List<ImageResultEntity>
    
    @Query("SELECT * FROM image_results WHERE md5 = :md5 AND status IN ('completed', 'success')")
    suspend fun getResultByMd5(md5: String): ImageResultEntity?

    @Query("SELECT * FROM image_results WHERE md5 = :md5 AND status IN ('completed', 'success') ORDER BY processedAt DESC")
    suspend fun getResultsByMd5(md5: String): List<ImageResultEntity>

    @Query("SELECT * FROM image_results WHERE md5 = :md5 ORDER BY processedAt DESC")
    suspend fun getAllResultsByMd5(md5: String): List<ImageResultEntity>
    
    @Query("""
        SELECT * FROM image_results 
        WHERE (category LIKE '%' || :query || '%' 
            OR subcategory LIKE '%' || :query || '%'
            OR tagsJson LIKE '%' || :query || '%'
            OR description LIKE '%' || :query || '%')
        ORDER BY processedAt DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun search(query: String, limit: Int = 25, offset: Int = 0): List<ImageResultEntity>
    
    @Query("""
        SELECT COUNT(*) FROM image_results 
        WHERE (category LIKE '%' || :query || '%' 
            OR subcategory LIKE '%' || :query || '%'
            OR tagsJson LIKE '%' || :query || '%'
            OR description LIKE '%' || :query || '%')
    """)
    suspend fun searchCount(query: String): Int
    
    @Query("SELECT DISTINCT category FROM image_results WHERE category IS NOT NULL")
    suspend fun getAllCategories(): List<String>

    @Query("""
        SELECT category, subcategory, COUNT(*) as count
        FROM image_results
        WHERE category IS NOT NULL AND status IN ('completed', 'success')
        GROUP BY category, subcategory
        ORDER BY count DESC
    """)
    suspend fun getTaxonomyCounts(): List<TaxonomyCount>

    @Query("""
        SELECT category, subcategory, COUNT(*) as count
        FROM image_results
        WHERE taskId = :taskId AND category IS NOT NULL AND status IN ('completed', 'success')
        GROUP BY category, subcategory
        ORDER BY count DESC
    """)
    suspend fun getTaskTaxonomyCounts(taskId: String): List<TaxonomyCount>

    @Query("SELECT * FROM image_results WHERE taskId = :taskId AND status IN ('completed', 'success') AND category IS NOT NULL")
    suspend fun getCompletedResultsByTaskId(taskId: String): List<ImageResultEntity>

    @Query("SELECT * FROM image_results WHERE status IN ('completed', 'success') AND category IS NOT NULL ORDER BY processedAt DESC")
    suspend fun getAllCompletedLabeledResults(): List<ImageResultEntity>

    @Query("UPDATE image_results SET tagsJson = :tagsJson WHERE id = :id")
    suspend fun updateTagsJson(id: String, tagsJson: String)

    @Query("""
        UPDATE image_results
        SET category = :toCategory, subcategory = :toSubcategory
        WHERE category = :fromCategory
          AND ((:fromSubcategory IS NULL AND (subcategory IS NULL OR subcategory = '')) OR subcategory = :fromSubcategory)
          AND status IN ('completed', 'success')
    """)
    suspend fun updateTaxonomyByExactMatch(
        fromCategory: String,
        fromSubcategory: String?,
        toCategory: String,
        toSubcategory: String?
    ): Int

    @Query("""
        UPDATE image_results
        SET category = :toCategory, subcategory = :toSubcategory
        WHERE taskId = :taskId
          AND category = :fromCategory
          AND ((:fromSubcategory IS NULL AND (subcategory IS NULL OR subcategory = '')) OR subcategory = :fromSubcategory)
          AND status IN ('completed', 'success')
    """)
    suspend fun updateTaskTaxonomyByExactMatch(
        taskId: String,
        fromCategory: String,
        fromSubcategory: String?,
        toCategory: String,
        toSubcategory: String?
    ): Int
    
    @Query("SELECT tagsJson FROM image_results WHERE tagsJson IS NOT NULL")
    suspend fun getAllTagsJson(): List<String>

    @Query("SELECT tagsJson FROM image_results WHERE tagsJson IS NOT NULL")
    fun getAllTagsJsonFlow(): Flow<List<String>>

    @Query("""
        SELECT category, COUNT(*) as count 
        FROM image_results 
        WHERE category IS NOT NULL 
        GROUP BY category 
        ORDER BY count DESC 
        LIMIT :limit
    """)
    suspend fun getPopularCategories(limit: Int = 20): List<CategoryCount>
    
    @Query("SELECT imagePath FROM image_results WHERE status IN ('completed', 'success')")
    suspend fun getProcessedPaths(): List<String>
    
    @Query("SELECT imagePath FROM image_results WHERE status IN ('completed', 'success') AND organized = 1")
    suspend fun getOrganizedPaths(): List<String>
    
    @Query("SELECT imagePath, md5, organized FROM image_results WHERE category IS NOT NULL AND status IN ('completed', 'success', 'error')")
    suspend fun getProcessedPathsWithMd5(): List<PathMd5>
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(result: ImageResultEntity)
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(results: List<ImageResultEntity>)
    
    @Update
    suspend fun update(result: ImageResultEntity)
    
    @Delete
    suspend fun delete(result: ImageResultEntity)
    
    @Query("DELETE FROM image_results WHERE taskId = :taskId")
    suspend fun deleteByTaskId(taskId: String)
    
    @Query("""
        UPDATE image_results 
        SET status = 'completed',
            category = :category,
            subcategory = :subcategory,
            tagsJson = :tagsJson,
            nsfw = :nsfw,
            description = :description
        WHERE imagePath = :path
    """)
    suspend fun updateMetadata(
        path: String,
        category: String,
        subcategory: String?,
        tagsJson: String,
        nsfw: Float,
        description: String?
    )
    @Query("SELECT COUNT(*) FROM image_results")
    suspend fun countAll(): Int

    @Query("SELECT COUNT(*) FROM image_results WHERE status IN ('completed', 'success')")
    suspend fun countLabeled(): Int

    @Query("SELECT COUNT(*) FROM image_results WHERE status = 'cleared'")
    suspend fun countCleared(): Int

    @Query("SELECT COUNT(*) FROM image_results WHERE status = 'error'")
    suspend fun countError(): Int

    @Query("DELETE FROM image_results WHERE status IN (:statuses)")
    suspend fun deleteByStatuses(statuses: List<String>): Int

    @Query("SELECT imagePath FROM image_results")
    suspend fun getAllPaths(): List<String>

    @Query("DELETE FROM image_results")
    suspend fun deleteAllResults()

    @Query("DELETE FROM image_results WHERE (imagePath = rtrim(:pathPrefix, '/') OR substr(imagePath, 1, length(rtrim(:pathPrefix, '/')) + 1) = rtrim(:pathPrefix, '/') || '/')")
    suspend fun deleteByPathPrefix(pathPrefix: String)

    @Query("SELECT * FROM image_results WHERE (imagePath = rtrim(:pathPrefix, '/') OR substr(imagePath, 1, length(rtrim(:pathPrefix, '/')) + 1) = rtrim(:pathPrefix, '/') || '/')")
    suspend fun getByPathPrefix(pathPrefix: String): List<ImageResultEntity>

    @Query("DELETE FROM image_results WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM image_results WHERE imagePath IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    @Query("""
        UPDATE image_results
        SET status = 'cleared',
            category = NULL,
            subcategory = NULL,
            tagsJson = NULL,
            description = NULL,
            confidence = 0,
            nsfw = NULL,
            organized = 0
        WHERE imagePath IN (:paths)
    """)
    suspend fun clearMetadataByPaths(paths: List<String>)

    @Query("""
        UPDATE image_results
        SET status = 'cleared',
            category = NULL,
            subcategory = NULL,
            tagsJson = NULL,
            description = NULL,
            confidence = 0,
            nsfw = NULL,
            organized = 0
        WHERE (imagePath = rtrim(:pathPrefix, '/') OR substr(imagePath, 1, length(rtrim(:pathPrefix, '/')) + 1) = rtrim(:pathPrefix, '/') || '/')
    """)
    suspend fun clearMetadataByPathPrefix(pathPrefix: String)

    @Query("""
        UPDATE image_results
        SET status = 'cleared',
            category = NULL,
            subcategory = NULL,
            tagsJson = NULL,
            description = NULL,
            confidence = 0,
            nsfw = NULL,
            organized = 0
        WHERE md5 IN (:md5List)
    """)
    suspend fun clearMetadataByMd5List(md5List: List<String>)

    @Query("UPDATE image_results SET organized = 0")
    suspend fun resetOrganizedStatus()

    @Query("""
        SELECT taskId, MAX(CAST(processedAt AS INTEGER)) AS lastProcessedAt
        FROM image_results
        WHERE taskId IS NOT NULL AND processedAt IS NOT NULL AND processedAt != ''
        GROUP BY taskId
    """)
    suspend fun getTaskLastProcessedAt(): List<TaskLastProcessedAt>
}

data class TaskLastProcessedAt(
    val taskId: String,
    val lastProcessedAt: Long?
)

/**
 * 分类统计结果
 */
data class CategoryCount(
    val category: String,
    val count: Int
)

data class TaxonomyCount(
    val category: String,
    val subcategory: String?,
    val count: Int
)

/**
 * 路径和MD5映射
 */
data class PathMd5(
    val imagePath: String,
    val md5: String?,
    val organized: Boolean = false
)
