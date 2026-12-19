package com.wristmind.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConversationEntity::class, MessageEntity::class],
    version = 2,
    exportSchema = false
)
abstract class WristMindDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    companion object {
        private const val DATABASE_NAME = "wristmind.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN activeLeafId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE messages ADD COLUMN parentId TEXT DEFAULT NULL")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_messages_conversationId_parentId " +
                        "ON messages(conversationId, parentId)"
                )

                val conversationIds = mutableListOf<String>()
                db.query("SELECT DISTINCT conversationId FROM messages").use { cursor ->
                    while (cursor.moveToNext()) {
                        conversationIds += cursor.getString(0)
                    }
                }

                for (convId in conversationIds) {
                    val orderedIds = mutableListOf<String>()
                    db.query(
                        "SELECT id FROM messages WHERE conversationId = ? ORDER BY createdAt ASC, rowid ASC",
                        arrayOf(convId)
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            orderedIds += cursor.getString(0)
                        }
                    }

                    if (orderedIds.isEmpty()) continue
                    for (i in orderedIds.indices) {
                        val parentId: Any? = if (i == 0) null else orderedIds[i - 1]
                        if (parentId == null) {
                            db.execSQL(
                                "UPDATE messages SET parentId = NULL WHERE id = ?",
                                arrayOf(orderedIds[i])
                            )
                        } else {
                            db.execSQL(
                                "UPDATE messages SET parentId = ? WHERE id = ?",
                                arrayOf(parentId, orderedIds[i])
                            )
                        }
                    }
                    db.execSQL(
                        "UPDATE conversations SET activeLeafId = ? WHERE id = ?",
                        arrayOf(orderedIds.last(), convId)
                    )
                }
            }
        }

        @Volatile
        private var instance: WristMindDatabase? = null

        fun getInstance(context: Context): WristMindDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WristMindDatabase::class.java,
                    DATABASE_NAME
                ).addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
