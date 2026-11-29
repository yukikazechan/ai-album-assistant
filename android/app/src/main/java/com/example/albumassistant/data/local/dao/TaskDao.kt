package com.example.albumassistant.data.local.dao

import androidx.room.*
import com.example.albumassistant.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.Flow

/**
 * 任务数据访问对象
 */
@Dao
interface TaskDao {
    
    @Query("SELECT * FROM tasks ORDER BY startTime DESC")
    fun getAllTasks(): Flow<List<TaskEntity>>
    
    @Query("SELECT * FROM tasks WHERE id = :taskId")
    suspend fun getTaskById(taskId: String): TaskEntity?
    
    @Query("SELECT * FROM tasks WHERE id = :taskId")
    fun getTaskByIdFlow(taskId: String): Flow<TaskEntity?>
    
    @Query("SELECT * FROM tasks WHERE status IN ('RUNNING', 'PAUSED', 'SCANNING')")
    suspend fun getActiveTasks(): List<TaskEntity>
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<TaskEntity>)
    
    @Update
    suspend fun update(task: TaskEntity)
    
    @Delete
    suspend fun delete(task: TaskEntity)
    
    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun deleteById(taskId: String)

    @Query("DELETE FROM tasks")
    suspend fun deleteAll()

    @Query("DELETE FROM tasks WHERE status NOT IN ('RUNNING', 'PAUSED', 'SCANNING')")
    suspend fun deleteHistoryTasks(): Int

    @Query("SELECT COUNT(*) FROM tasks")
    suspend fun countAll(): Int

    @Query("SELECT COUNT(*) FROM tasks WHERE status NOT IN ('RUNNING', 'PAUSED', 'SCANNING')")
    suspend fun countHistoryTasks(): Int

    @Query("""
        DELETE FROM tasks
        WHERE status NOT IN ('RUNNING', 'PAUSED', 'SCANNING')
          AND id NOT IN (
              SELECT id FROM tasks
              WHERE status NOT IN ('RUNNING', 'PAUSED', 'SCANNING')
              ORDER BY startTime DESC
              LIMIT :keepCount
          )
    """)
    suspend fun deleteHistoryTasksKeepRecent(keepCount: Int): Int
    
    @Query("SELECT * FROM tasks ORDER BY startTime DESC")
    suspend fun getAllTasksList(): List<TaskEntity>
    
    @Query("""
        UPDATE tasks SET
            status = :status,
            processed = :processed,
            successful = :successful,
            failed = :failed,
            percentage = :percentage,
            currentBatch = :currentBatch,
            totalBatches = :totalBatches,
            error = :error
        WHERE id = :taskId
    """)
    suspend fun updateProgress(
        taskId: String,
        status: String,
        processed: Int,
        successful: Int,
        failed: Int,
        percentage: Float,
        currentBatch: Int,
        totalBatches: Int,
        error: String?
    )
    @Query("UPDATE tasks SET configJson = :configJson WHERE id = :taskId")
    suspend fun updateConfigJson(taskId: String, configJson: String)
}
