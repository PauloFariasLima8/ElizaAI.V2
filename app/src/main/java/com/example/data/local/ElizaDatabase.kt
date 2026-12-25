package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        InteractionEntity::class,
        LearnedCommandEntity::class,
        LongTermMemoryEntity::class,
        SmartDeviceEntity::class,
        AutonomousAgentEntity::class,
        TaskEntity::class,
        HealthLogEntity::class,
        VoiceProfileEntity::class,
        AiProviderEntity::class,
        ProjectWorkspaceEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class ElizaDatabase : RoomDatabase() {
    abstract fun interactionDao(): InteractionDao
    abstract fun learnedCommandDao(): LearnedCommandDao
    abstract fun longTermMemoryDao(): LongTermMemoryDao
    abstract fun smartDeviceDao(): SmartDeviceDao
    abstract fun autonomousAgentDao(): AutonomousAgentDao
    abstract fun taskDao(): TaskDao
    abstract fun healthLogDao(): HealthLogDao
    abstract fun voiceProfileDao(): VoiceProfileDao
    abstract fun aiProviderDao(): AiProviderDao
    abstract fun projectWorkspaceDao(): ProjectWorkspaceDao

    companion object {
        @Volatile
        private var INSTANCE: ElizaDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `learned_commands` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `triggerPhrase` TEXT NOT NULL,
                        `normalizedTrigger` TEXT NOT NULL,
                        `targetCommand` TEXT NOT NULL,
                        `isExecutableCommand` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `long_term_memories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `category` TEXT NOT NULL,
                        `memoryKey` TEXT NOT NULL,
                        `normalizedKey` TEXT NOT NULL,
                        `encryptedValue` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `smart_devices` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `normalizedName` TEXT NOT NULL,
                        `deviceType` TEXT NOT NULL,
                        `endpointUrl` TEXT NOT NULL,
                        `httpMethod` TEXT NOT NULL,
                        `encryptedAuthToken` TEXT NOT NULL,
                        `payloadOn` TEXT NOT NULL,
                        `payloadOff` TEXT NOT NULL,
                        `isOn` INTEGER NOT NULL,
                        `lastTriggeredAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `autonomous_agents` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `taskType` TEXT NOT NULL,
                        `payload` TEXT NOT NULL,
                        `intervalMinutes` INTEGER NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `lastRunAt` INTEGER NOT NULL,
                        `lastResultSummary` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `eliza_tasks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `isCompleted` INTEGER NOT NULL,
                        `dueDate` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `health_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `logType` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `numericValue` REAL NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `voice_profiles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `profileName` TEXT NOT NULL,
                        `passphraseHash` TEXT NOT NULL,
                        `salt` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_providers` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `normalizedName` TEXT NOT NULL,
                        `providerType` TEXT NOT NULL,
                        `baseUrl` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `encryptedApiKey` TEXT NOT NULL,
                        `specialty` TEXT NOT NULL,
                        `priority` INTEGER NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `lastUsedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `voice_profiles` ADD COLUMN `normalizedName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `voice_profiles` ADD COLUMN `isOwner` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `voice_profiles` ADD COLUMN `isAllowed` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `voice_profiles` ADD COLUMN `encryptedEmbedding` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `voice_profiles` ADD COLUMN `sampleCount` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `voice_profiles` ADD COLUMN `lastVerifiedAt` INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_workspaces` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `normalizedName` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `treeUriString` TEXT NOT NULL,
                        `githubRepo` TEXT NOT NULL,
                        `detectedStack` TEXT NOT NULL,
                        `webhookUrl` TEXT NOT NULL,
                        `encryptedWebhookToken` TEXT NOT NULL,
                        `lastReviewSummary` TEXT NOT NULL,
                        `lastAuditedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): ElizaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ElizaDatabase::class.java,
                    "eliza_local_db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
