package com.example.albumassistant.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 任务状态枚举
 */
enum class TaskStatus {
    IDLE,
    SCANNING,
    RUNNING,
    PAUSED,
    COMPLETED,
    ERROR
}

/**
 * 任务实体 - 对应 Python backend 的 TaskModel
 */
@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey
    val id: String,
    val status: String = TaskStatus.IDLE.name,
    val startTime: String? = null,
    
    // Progress
    val total: Int = 0,
    val processed: Int = 0,
    val successful: Int = 0,
    val failed: Int = 0,
    val percentage: Float = 0f,
    val currentBatch: Int = 0,
    val totalBatches: Int = 0,
    
    // Error info
    val error: String? = null,
    
    // Config JSON (serialized)
    val configJson: String? = null
)
