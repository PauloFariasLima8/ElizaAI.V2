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
    val normalizedName: String = "",
    val isOwner: Boolean = false,
    val isAllowed: Boolean = true,
    val encryptedEmbedding: String = "",
    val sampleCount: Int = 1,
    val passphraseHash: String = "",
    val salt: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lastVerifiedAt: Long = 0L
)

@Dao
interface VoiceProfileDao {
    @Query("SELECT * FROM voice_profiles ORDER BY isOwner DESC, profileName ASC")
    fun observeAll(): Flow<List<VoiceProfileEntity>>

    @Query("SELECT * FROM voice_profiles ORDER BY isOwner DESC, profileName ASC")
    suspend fun getAllOnce(): List<VoiceProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: VoiceProfileEntity): Long

    @Query("UPDATE voice_profiles SET isOwner = 0")
    suspend fun clearOwners()

    @Query("UPDATE voice_profiles SET isAllowed = :allowed WHERE id = :id")
    suspend fun updateAllowed(id: Long, allowed: Boolean)

    @Query("UPDATE voice_profiles SET encryptedEmbedding = :encryptedEmbedding, sampleCount = :sampleCount, lastVerifiedAt = :verifiedAt WHERE id = :id")
    suspend fun updateEmbedding(
        id: Long,
        encryptedEmbedding: String,
        sampleCount: Int,
        verifiedAt: Long
    )

    @Query("UPDATE voice_profiles SET lastVerifiedAt = :verifiedAt WHERE id = :id")
    suspend fun updateLastVerified(id: Long, verifiedAt: Long)

    @Query("DELETE FROM voice_profiles WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Entity(tableName = "ai_providers")
data class AiProviderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val displayName: String,
    val normalizedName: String,
    val providerType: String, // OPENAI_COMPAT, ANTHROPIC, GEMINI_KEY
    val baseUrl: String,
    val modelId: String,
    val encryptedApiKey: String,
    val specialty: String = "geral", // geral, codigo, pesquisa, criativo, rapido
    val priority: Int = 1,
    val enabled: Boolean = true,
    val isDefault: Boolean = false,
    val lastUsedAt: Long = 0L
)

@Dao
interface AiProviderDao {
    @Query("SELECT * FROM ai_providers ORDER BY isDefault DESC, priority ASC, id ASC")
    fun observeAll(): Flow<List<AiProviderEntity>>

    @Query("SELECT * FROM ai_providers ORDER BY isDefault DESC, priority ASC, id ASC")
    suspend fun getAllOnce(): List<AiProviderEntity>

    @Query("SELECT * FROM ai_providers WHERE enabled = 1 ORDER BY isDefault DESC, priority ASC, id ASC")
    suspend fun getEnabledOnce(): List<AiProviderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(provider: AiProviderEntity): Long

    @Query("UPDATE ai_providers SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE ai_providers SET isDefault = 0")
    suspend fun clearDefaults()

    @Query("UPDATE ai_providers SET isDefault = 1, enabled = 1 WHERE id = :id")
    suspend fun markDefault(id: Long)

    @Transaction
    suspend fun setAsDefault(id: Long) {
        clearDefaults()
        markDefault(id)
    }

    @Query("UPDATE ai_providers SET lastUsedAt = :usedAt WHERE id = :id")
    suspend fun markUsed(id: Long, usedAt: Long)

    @Query("DELETE FROM ai_providers WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Entity(tableName = "project_workspaces")
data class ProjectWorkspaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val normalizedName: String,
    val sourceType: String, // SAF_FOLDER, GITHUB, GENERATED
    val treeUriString: String = "",
    val githubRepo: String = "",
    val detectedStack: String = "Projeto Geral",
    val webhookUrl: String = "",
    val encryptedWebhookToken: String = "",
    val lastReviewSummary: String = "",
    val lastAuditedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface ProjectWorkspaceDao {
    @Query("SELECT * FROM project_workspaces ORDER BY lastAuditedAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<ProjectWorkspaceEntity>>

    @Query("SELECT * FROM project_workspaces ORDER BY lastAuditedAt DESC, createdAt DESC")
    suspend fun getAllOnce(): List<ProjectWorkspaceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(workspace: ProjectWorkspaceEntity): Long

    @Query("UPDATE project_workspaces SET detectedStack = :stack, lastReviewSummary = :summary, lastAuditedAt = :auditedAt WHERE id = :id")
    suspend fun updateAudit(id: Long, stack: String, summary: String, auditedAt: Long)

    @Query("UPDATE project_workspaces SET webhookUrl = :webhookUrl, encryptedWebhookToken = :encryptedToken WHERE id = :id")
    suspend fun updateWebhook(id: Long, webhookUrl: String, encryptedToken: String)

    @Query("DELETE FROM project_workspaces WHERE id = :id")
    suspend fun deleteById(id: Long)
}
