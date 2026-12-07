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
        VoiceProfileEntity::class
    ],
    version = 4,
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

        fun getInstance(context: Context): ElizaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ElizaDatabase::class.java,
                    "eliza_local_db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
