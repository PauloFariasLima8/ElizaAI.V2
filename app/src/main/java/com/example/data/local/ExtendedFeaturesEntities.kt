package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "long_term_memories")
data class LongTermMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val category: String,
    val memoryKey: String,
    val normalizedKey: String,
    val encryptedValue: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface LongTermMemoryDao {
    @Query("SELECT * FROM long_term_memories ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<LongTermMemoryEntity>>

    @Query("SELECT * FROM long_term_memories ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<LongTermMemoryEntity>

    @Query("SELECT * FROM long_term_memories WHERE normalizedKey = :normKey LIMIT 1")
    suspend fun findByKey(normKey: String): LongTermMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LongTermMemoryEntity)

    @Query("DELETE FROM long_term_memories WHERE normalizedKey = :normKey")
    suspend fun deleteByKey(normKey: String): Int

    @Query("DELETE FROM long_term_memories WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM long_term_memories")
    suspend fun clearAll()

    @Transaction
    suspend fun upsertByKey(entity: LongTermMemoryEntity) {
        deleteByKey(entity.normalizedKey)
        insert(entity)
    }
}

@Entity(tableName = "smart_devices")
data class SmartDeviceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val normalizedName: String,
    val deviceType: String,
    val endpointUrl: String,
    val httpMethod: String = "POST",
    val encryptedAuthToken: String = "",
    val payloadOn: String = "{\"state\":\"on\"}",
    val payloadOff: String = "{\"state\":\"off\"}",
    val isOn: Boolean = false,
    val lastTriggeredAt: Long = 0L
)

@Dao
interface SmartDeviceDao {
    @Query("SELECT * FROM smart_devices ORDER BY name ASC")
    fun observeAll(): Flow<List<SmartDeviceEntity>>

    @Query("SELECT * FROM smart_devices ORDER BY name ASC")
    suspend fun getAllOnce(): List<SmartDeviceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(device: SmartDeviceEntity): Long

    @Query("UPDATE smart_devices SET isOn = :isOn, lastTriggeredAt = :triggeredAt WHERE id = :id")
    suspend fun updateState(id: Long, isOn: Boolean, triggeredAt: Long)

    @Query("DELETE FROM smart_devices WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Entity(tableName = "autonomous_agents")
data class AutonomousAgentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val taskType: String,
    val payload: String,
    val intervalMinutes: Long,
    val enabled: Boolean = true,
    val lastRunAt: Long = 0L,
    val lastResultSummary: String = ""
)

@Dao
interface AutonomousAgentDao {
    @Query("SELECT * FROM autonomous_agents ORDER BY id DESC")
    fun observeAll(): Flow<List<AutonomousAgentEntity>>

    @Query("SELECT * FROM autonomous_agents WHERE enabled = 1")
    suspend fun getEnabledOnce(): List<AutonomousAgentEntity>

    @Query("SELECT * FROM autonomous_agents")
    suspend fun getAllOnce(): List<AutonomousAgentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(agent: AutonomousAgentEntity): Long

    @Query("UPDATE autonomous_agents SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE autonomous_agents SET lastRunAt = :runAt, lastResultSummary = :summary WHERE id = :id")
    suspend fun updateLastRun(id: Long, runAt: Long, summary: String)

    @Query("DELETE FROM autonomous_agents WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Entity(tableName = "eliza_tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val isCompleted: Boolean = false,
    val dueDate: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface TaskDao {
    @Query("SELECT * FROM eliza_tasks ORDER BY isCompleted ASC, createdAt DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM eliza_tasks")
    suspend fun getAllOnce(): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: TaskEntity): Long

    @Query("UPDATE eliza_tasks SET isCompleted = :completed WHERE id = :id")
    suspend fun setCompleted(id: Long, completed: Boolean)

    @Query("DELETE FROM eliza_tasks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Entity(tableName = "health_logs")
data class HealthLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val logType: String,
    val summary: String,
    val numericValue: Float = 0f,
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface HealthLogDao {
    @Query("SELECT * FROM health_logs ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<HealthLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: HealthLogEntity): Long

    @Query("DELETE FROM health_logs WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Entity(tableName = "voice_profiles")
data class VoiceProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val profileName: String,
    val passphraseHash: String,
    val salt: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface VoiceProfileDao {
    @Query("SELECT * FROM voice_profiles ORDER BY profileName ASC")
    fun observeAll(): Flow<List<VoiceProfileEntity>>

    @Query("SELECT * FROM voice_profiles")
    suspend fun getAllOnce(): List<VoiceProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: VoiceProfileEntity): Long

    @Query("DELETE FROM voice_profiles WHERE id = :id")
    suspend fun deleteById(id: Long)
}
