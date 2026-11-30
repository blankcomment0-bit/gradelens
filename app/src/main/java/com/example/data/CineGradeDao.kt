package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CineGradeDao {

    @Query("SELECT * FROM saved_looks ORDER BY createdAt DESC")
    fun getSavedLooks(): Flow<List<SavedLookEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLook(look: SavedLookEntity)

    @Query("DELETE FROM saved_looks WHERE id = :id")
    suspend fun deleteLookById(id: String)

    @Query("SELECT * FROM recorded_clips ORDER BY createdAt DESC")
    fun getRecordedClips(): Flow<List<RecordedClipEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClip(clip: RecordedClipEntity)

    @Query("DELETE FROM recorded_clips WHERE id = :id")
    suspend fun deleteClipById(id: Long)
}
