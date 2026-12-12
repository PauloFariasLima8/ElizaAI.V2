package com.example.data.repository

import com.example.data.local.VoiceProfileDao
import com.example.data.local.VoiceProfileEntity
import com.example.security.ElizaCryptoManager
import com.example.voice.EnrolledVoiceCandidate
import com.example.voice.SpeakerRecognitionEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.Normalizer
import java.util.Locale

data class SpeakerVoiceProfile(
    val id: Long,
    val profileName: String,
    val isOwner: Boolean,
    val isAllowed: Boolean,
    val sampleCount: Int,
    val embedding: FloatArray,
    val createdAt: Long,
    val lastVerifiedAt: Long
) {
    fun toCandidate(): EnrolledVoiceCandidate? {
        if (embedding.size != SpeakerRecognitionEngine.EMBEDDING_SIZE) return null
        return EnrolledVoiceCandidate(
            id = id,
            profileName = profileName,
            isOwner = isOwner,
            isAllowed = isAllowed || isOwner,
            embedding = embedding
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpeakerVoiceProfile) return false
        return id == other.id &&
            profileName == other.profileName &&
            isOwner == other.isOwner &&
            isAllowed == other.isAllowed &&
            sampleCount == other.sampleCount &&
            createdAt == other.createdAt &&
            lastVerifiedAt == other.lastVerifiedAt &&
            embedding.contentEquals(other.embedding)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + profileName.hashCode()
        result = 31 * result + isOwner.hashCode()
        result = 31 * result + isAllowed.hashCode()
        result = 31 * result + sampleCount
        result = 31 * result + embedding.contentHashCode()
        return result
    }
}

class VoiceProfileRepository(private val dao: VoiceProfileDao) {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    val profiles: Flow<List<SpeakerVoiceProfile>> = dao.observeAll().map { entities ->
        entities.map { it.toDomain() }
    }

    suspend fun getAllOnce(): List<SpeakerVoiceProfile> {
        return dao.getAllOnce().map { it.toDomain() }
    }

    suspend fun enrollOrUpdateVoice(
        profileName: String,
        isOwner: Boolean,
        isAllowed: Boolean,
        embedding: FloatArray
    ): Long {
        val cleanName = profileName.trim().ifBlank { "Usuário" }
        val normName = normalizeName(cleanName)
        val existingAll = dao.getAllOnce()

        val existingMatch = if (isOwner) {
            existingAll.firstOrNull { it.isOwner }
                ?: existingAll.firstOrNull { it.normalizedName == normName }
        } else {
            existingAll.firstOrNull { !it.isOwner && it.normalizedName == normName }
        }

        if (isOwner) {
            dao.clearOwners()
        }

        return if (existingMatch != null) {
            val prevEmbedding = decodeEmbedding(existingMatch.encryptedEmbedding)
            val merged = if (prevEmbedding != null) {
                SpeakerRecognitionEngine.mergeEmbeddings(
                    existing = prevEmbedding,
                    existingWeight = existingMatch.sampleCount,
                    added = embedding
                )
            } else {
                embedding
            }
            val encrypted = ElizaCryptoManager.encrypt(
                SpeakerRecognitionEngine.serializeEmbedding(merged)
            )
            val updatedEntity = existingMatch.copy(
                profileName = cleanName,
                normalizedName = normName,
                isOwner = isOwner,
                isAllowed = isOwner || isAllowed,
                encryptedEmbedding = encrypted,
                sampleCount = existingMatch.sampleCount + 1,
                lastVerifiedAt = System.currentTimeMillis()
            )
            dao.insert(updatedEntity)
            existingMatch.id
        } else {
            val encrypted = ElizaCryptoManager.encrypt(
                SpeakerRecognitionEngine.serializeEmbedding(embedding)
            )
            dao.insert(
                VoiceProfileEntity(
                    profileName = cleanName,
                    normalizedName = normName,
                    isOwner = isOwner,
                    isAllowed = isOwner || isAllowed,
                    encryptedEmbedding = encrypted,
                    sampleCount = 1,
                    passphraseHash = "",
                    salt = "",
                    createdAt = System.currentTimeMillis(),
                    lastVerifiedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun reinforceVoiceSample(profileId: Long, newEmbedding: FloatArray): Boolean {
        val target = dao.getAllOnce().firstOrNull { it.id == profileId } ?: return false
        val existing = decodeEmbedding(target.encryptedEmbedding)
        val merged = if (existing != null) {
            SpeakerRecognitionEngine.mergeEmbeddings(existing, target.sampleCount, newEmbedding)
        } else {
            newEmbedding
        }
        val encrypted = ElizaCryptoManager.encrypt(SpeakerRecognitionEngine.serializeEmbedding(merged))
        dao.updateEmbedding(
            id = profileId,
            encryptedEmbedding = encrypted,
            sampleCount = target.sampleCount + 1,
            verifiedAt = System.currentTimeMillis()
        )
        return true
    }

    suspend fun setProfileAllowed(profileId: Long, allowed: Boolean) {
        dao.updateAllowed(profileId, allowed)
    }

    suspend fun setPermissionByName(personName: String, allowed: Boolean): SpeakerVoiceProfile? {
        val normTarget = normalizeName(personName)
        if (normTarget.isBlank()) return null
        val match = dao.getAllOnce().firstOrNull {
            !it.isOwner && (
                it.normalizedName == normTarget ||
                    it.normalizedName.contains(normTarget) ||
                    normTarget.contains(it.normalizedName)
                )
        } ?: return null
        dao.updateAllowed(match.id, allowed)
        return match.copy(isAllowed = allowed).toDomain()
    }

    suspend fun markVerified(profileId: Long) {
        dao.updateLastVerified(profileId, System.currentTimeMillis())
    }

    suspend fun deleteProfile(profileId: Long) {
        dao.deleteById(profileId)
    }

    suspend fun getEnrolledCandidates(): List<EnrolledVoiceCandidate> {
        return getAllOnce().mapNotNull { it.toCandidate() }
    }

    private fun VoiceProfileEntity.toDomain(): SpeakerVoiceProfile {
        val vec = decodeEmbedding(encryptedEmbedding) ?: FloatArray(0)
        return SpeakerVoiceProfile(
            id = id,
            profileName = profileName,
            isOwner = isOwner,
            isAllowed = isOwner || isAllowed,
            sampleCount = sampleCount,
            embedding = vec,
            createdAt = createdAt,
            lastVerifiedAt = lastVerifiedAt
        )
    }

    private fun decodeEmbedding(encrypted: String): FloatArray? {
        if (encrypted.isBlank()) return null
        val plain = ElizaCryptoManager.decrypt(encrypted)
        return SpeakerRecognitionEngine.deserializeEmbedding(plain)
    }

    private fun normalizeName(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(ptBrLocale), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("\\s+"), " ")
    }
}
