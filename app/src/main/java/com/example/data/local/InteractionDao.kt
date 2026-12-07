package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface InteractionDao {
    @Query("SELECT * FROM interactions ORDER BY timestamp DESC, id DESC")
    fun observeAll(): Flow<List<InteractionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(interaction: InteractionEntity): Long

    @Query("DELETE FROM interactions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM interactions")
    suspend fun clearAll()
}
