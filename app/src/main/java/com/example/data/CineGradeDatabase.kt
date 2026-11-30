package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SavedLookEntity::class, RecordedClipEntity::class],
    version = 1,
    exportSchema = false
)
abstract class CineGradeDatabase : RoomDatabase() {
    abstract fun cineGradeDao(): CineGradeDao

    companion object {
        @Volatile
        private var INSTANCE: CineGradeDatabase? = null

        fun getInstance(context: Context): CineGradeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CineGradeDatabase::class.java,
                    "cinegrade.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
