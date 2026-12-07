package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class InteractionSource {
    COMMAND,
    AI
}

@Entity(tableName = "interactions")
data class InteractionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val userMessage: String,
    val assistantResponse: String,
    val source: String = InteractionSource.AI.name,
    val actionUrl: String? = null,
    val actionLabel: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
