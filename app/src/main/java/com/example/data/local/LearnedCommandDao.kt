package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LearnedCommandDao {
    @Query("SELECT * FROM learned_commands ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<LearnedCommandEntity>>

    @Query("SELECT * FROM learned_commands ORDER BY createdAt DESC, id DESC")
    suspend fun getAllOnce(): List<LearnedCommandEntity>

    @Query("SELECT * FROM learned_commands WHERE normalizedTrigger = :normalizedTrigger LIMIT 1")
    suspend fun findByNormalizedTrigger(normalizedTrigger: String): LearnedCommandEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(command: LearnedCommandEntity): Long

    @Query("DELETE FROM learned_commands WHERE normalizedTrigger = :normalizedTrigger")
    suspend fun deleteByNormalizedTrigger(normalizedTrigger: String): Int

    @Query("DELETE FROM learned_commands WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM learned_commands")
    suspend fun clearAll()

    @Transaction
    suspend fun upsertByTrigger(command: LearnedCommandEntity): Long {
        deleteByNormalizedTrigger(command.normalizedTrigger)
        return insert(command)
    }
}
