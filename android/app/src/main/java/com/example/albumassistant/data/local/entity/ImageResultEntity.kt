package com.example.albumassistant.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 图片分类结果实体 - 对应 Python backend 的 ImageResultModel
 */
@Entity(
    tableName = "image_results",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["imagePath"], unique = true),
        Index(value = ["taskId"]),
        Index(value = ["md5"]),
        Index(value = ["category"])
    ]
)
data class ImageResultEntity(
    @PrimaryKey
    val id: String,
    val taskId: String?,
    
    // File info
    val imagePath: String,
    val thumbUrl: String? = null,
    val rawUrl: String? = null, // 原图完整URL（AList模式使用）
    val status: String = "new", // new, completed, error
    val processedAt: String? = null,
    
    // Classification data
    val category: String? = null,
    val subcategory: String? = null,
    val tagsJson: String? = null, // JSON array of tags
    val description: String? = null,
    val confidence: Float = 0f,
    val nsfw: Float? = null,
    
    // File metadata
    val size: Long = 0,
    val md5: String? = null,
    val organized: Boolean = false // 是否已整理（移动/复制到相册目录）
)
