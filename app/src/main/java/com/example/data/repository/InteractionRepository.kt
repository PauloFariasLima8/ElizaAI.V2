package com.example.data.repository

import com.example.data.local.InteractionDao
import com.example.data.local.InteractionEntity
import kotlinx.coroutines.flow.Flow

class InteractionRepository(private val dao: InteractionDao) {
    val interactions: Flow<List<InteractionEntity>> = dao.observeAll()

    suspend fun saveInteraction(interaction: InteractionEntity): Long {
        return dao.insert(interaction)
    }

    suspend fun deleteInteraction(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearHistory() {
        dao.clearAll()
    }
}
