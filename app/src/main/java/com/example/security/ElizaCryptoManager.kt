package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

private const val TAG = "ElizaCryptoManager"
private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val KEY_ALIAS = "eliza_master_aes_gcm_key"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val CIPHER_PREFIX = "enc_v1:"
private const val GCM_TAG_BITS = 128

object ElizaCryptoManager {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val dataB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            "$CIPHER_PREFIX$ivB64:$dataB64"
        } catch (e: Exception) {
            Log.e(TAG, "Encryption failed cleanly without leaking key", e)
            throw IllegalStateException("Falha ao criptografar dados no Keystore.", e)
        }
    }

    fun decrypt(storedValue: String): String {
        if (storedValue.isEmpty()) return ""
        if (!storedValue.startsWith(CIPHER_PREFIX)) {
            return storedValue
        }
        return try {
            val payload = storedValue.removePrefix(CIPHER_PREFIX)
            val parts = payload.split(':', limit = 2)
            if (parts.size != 2) return ""
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Decryption failed", e)
            ""
        }
    }

    fun generateSaltBase64(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun normalizePassphrase(phrase: String): String {
        val trimmed = phrase.trim().lowercase(ptBrLocale)
        val decomposed = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("\\s+"), " ")
    }

    fun hashVoicePassphrase(phrase: String, saltBase64: String): String {
        val normalized = normalizePassphrase(phrase)
        val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
        val digestBytes = try {
            val spec = PBEKeySpec(normalized.toCharArray(), salt, 12_000, 256)
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } catch (_: Exception) {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(salt)
            md.digest(normalized.toByteArray(StandardCharsets.UTF_8))
        }
        return Base64.encodeToString(digestBytes, Base64.NO_WRAP)
    }

    fun verifyVoicePassphrase(candidate: String, storedHashBase64: String, saltBase64: String): Boolean {
        val normCandidate = normalizePassphrase(candidate)
        if (storedHashBase64.isBlank() || saltBase64.isBlank()) {
            return normCandidate in setOf("confirmar", "confirmo", "sim confirmar", "autorizar", "confirmar acao")
        }
        val candidateHash = hashVoicePassphrase(normCandidate, saltBase64)
        return MessageDigest.isEqual(
            candidateHash.toByteArray(StandardCharsets.UTF_8),
            storedHashBase64.toByteArray(StandardCharsets.UTF_8)
        )
    }
}
