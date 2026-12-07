package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "learned_commands")
data class LearnedCommandEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val triggerPhrase: String,
    val normalizedTrigger: String,
    val targetCommand: String,
    val isExecutableCommand: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)
