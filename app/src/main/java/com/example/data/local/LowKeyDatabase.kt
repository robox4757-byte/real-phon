package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ChatMessageEntity::class, VideoProjectEntity::class],
    version = 1,
    exportSchema = false
)
abstract class LowKeyDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun videoProjectDao(): VideoProjectDao

    companion object {
        @Volatile
        private var INSTANCE: LowKeyDatabase? = null

        fun getInstance(context: Context): LowKeyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LowKeyDatabase::class.java,
                    "lowkey_ai.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
