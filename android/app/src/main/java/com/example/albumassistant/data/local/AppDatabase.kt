package com.example.albumassistant.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.albumassistant.data.local.dao.ImageResultDao
import com.example.albumassistant.data.local.dao.TaskDao
import com.example.albumassistant.data.local.entity.ImageResultEntity
import com.example.albumassistant.data.local.entity.TaskEntity

/**
 * Room 数据库 - 应用的本地数据存储
 */
@Database(
    entities = [
        TaskEntity::class,
        ImageResultEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    
    abstract fun taskDao(): TaskDao
    abstract fun imageResultDao(): ImageResultDao
    
    companion object {
        private const val DATABASE_NAME = "album_assistant.db"
        
        @Volatile
        private var INSTANCE: AppDatabase? = null
        
        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
