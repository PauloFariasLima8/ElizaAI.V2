package com.example.data.repository

import com.example.data.local.LearnedCommandDao
import com.example.data.local.LearnedCommandEntity
import kotlinx.coroutines.flow.Flow
import java.text.Normalizer
import java.util.Locale

class LearnedCommandRepository(private val dao: LearnedCommandDao) {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    val learnedCommands: Flow<List<LearnedCommandEntity>> = dao.observeAll()

    suspend fun getAllOnce(): List<LearnedCommandEntity> = dao.getAllOnce()

    suspend fun teachCommand(
        triggerPhrase: String,
        targetCommand: String,
        isExecutableCommand: Boolean
    ): LearnedCommandEntity {
        val cleanTrigger = triggerPhrase.trim()
        val norm = normalizePhrase(cleanTrigger)
        val entity = LearnedCommandEntity(
            triggerPhrase = cleanTrigger,
            normalizedTrigger = norm,
            targetCommand = targetCommand.trim(),
            isExecutableCommand = isExecutableCommand
        )
        val id = dao.upsertByTrigger(entity)
        return entity.copy(id = id)
    }

    suspend fun findMatchingCommand(userMessage: String): LearnedCommandEntity? {
        val normInput = normalizePhrase(userMessage)
        if (normInput.isBlank()) return null

        dao.findByNormalizedTrigger(normInput)?.let { return it }

        // Also match recall question wrappers like "qual e <trigger>", "qual <trigger>", "o que e <trigger>"
        val unwrapped = normInput
            .removePrefix("qual e o ")
            .removePrefix("qual e a ")
            .removePrefix("qual e ")
            .removePrefix("qual o ")
            .removePrefix("qual a ")
            .removePrefix("qual ")
            .removePrefix("o que e ")
            .removePrefix("o que eu disse sobre ")
            .removePrefix("me lembre ")
            .removePrefix("lembra ")
            .trim()
        if (unwrapped.isNotBlank() && unwrapped != normInput) {
            dao.findByNormalizedTrigger(unwrapped)?.let { return it }
        }

        val all = dao.getAllOnce()
        return all.firstOrNull { cmd ->
            cmd.normalizedTrigger == normInput ||
                (unwrapped.isNotBlank() && cmd.normalizedTrigger == unwrapped)
        }
    }

    suspend fun forgetByPhrase(phrase: String): Boolean {
        val norm = normalizePhrase(phrase)
        if (norm.isBlank()) return false
        return dao.deleteByNormalizedTrigger(norm) > 0
    }

    suspend fun deleteById(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }

    fun normalizePhrase(input: String): String {
        val decomposed = Normalizer.normalize(input.trim().lowercase(ptBrLocale), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[?!.,;:\"'()]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
