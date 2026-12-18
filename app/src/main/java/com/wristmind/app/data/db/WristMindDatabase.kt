package com.wristmind.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ConversationEntity::class, MessageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class WristMindDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    companion object {
        private const val DATABASE_NAME = "wristmind.db"

        @Volatile
        private var instance: WristMindDatabase? = null

        fun getInstance(context: Context): WristMindDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WristMindDatabase::class.java,
                    DATABASE_NAME
                ).build().also { instance = it }
            }
    }
}
