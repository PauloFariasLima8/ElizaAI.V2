package com.example.data.repository

import com.example.data.local.LongTermMemoryDao
import com.example.data.local.LongTermMemoryEntity
import com.example.security.ElizaCryptoManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.Normalizer
import java.util.Locale

data class DecryptedMemoryItem(
    val id: Long,
    val category: String,
    val memoryKey: String,
    val value: String,
    val updatedAt: Long
)

class LongTermMemoryRepository(private val dao: LongTermMemoryDao) {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    val memories: Flow<List<DecryptedMemoryItem>> = dao.observeAll().map { entities ->
        entities.map { entity ->
            DecryptedMemoryItem(
                id = entity.id,
                category = entity.category,
                memoryKey = entity.memoryKey,
                value = ElizaCryptoManager.decrypt(entity.encryptedValue),
                updatedAt = entity.updatedAt
            )
        }
    }

    suspend fun getAllDecrypted(): List<DecryptedMemoryItem> {
        return dao.getAllOnce().map { entity ->
            DecryptedMemoryItem(
                id = entity.id,
                category = entity.category,
                memoryKey = entity.memoryKey,
                value = ElizaCryptoManager.decrypt(entity.encryptedValue),
                updatedAt = entity.updatedAt
            )
        }
    }

    suspend fun savePreference(category: String, key: String, value: String) {
        val cleanKey = key.trim()
        val cleanVal = value.trim()
        if (cleanKey.isEmpty() || cleanVal.isEmpty()) return
        val normKey = normalizeKey(cleanKey)
        val encrypted = ElizaCryptoManager.encrypt(cleanVal)
        dao.upsertByKey(
            LongTermMemoryEntity(
                category = category,
                memoryKey = cleanKey,
                normalizedKey = normKey,
                encryptedValue = encrypted,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    val userName: Flow<String?> = memories.map { list ->
        val nameKeys = setOf("nome do usuario", "meu nome", "nome", "apelido")
        list.firstOrNull { normalizeKey(it.memoryKey) in nameKeys }?.value?.ifBlank { null }
    }

    suspend fun getUserNamePreference(): String? {
        val nameKeys = setOf("nome do usuario", "meu nome", "nome", "apelido")
        return getAllDecrypted().firstOrNull { normalizeKey(it.memoryKey) in nameKeys }?.value?.ifBlank { null }
    }

    suspend fun getHomeCityPreference(): String? {
        val cityKeys = setOf("cidade", "minha cidade", "moro em", "cidade natal")
        return getAllDecrypted().firstOrNull { normalizeKey(it.memoryKey) in cityKeys }?.value?.ifBlank { null }
    }

    suspend fun deleteMemory(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }

    private fun normalizeKey(raw: String): String {
        val lower = raw.trim().lowercase(ptBrLocale)
        val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("\\s+"), " ")
    }
}
