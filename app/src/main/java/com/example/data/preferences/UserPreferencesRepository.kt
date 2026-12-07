package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.security.ElizaCryptoManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "eliza_prefs")

data class UserPreferences(
    val autoSpeakEnabled: Boolean = true,
    val aiAssistantEnabled: Boolean = true,
    val backgroundListeningEnabled: Boolean = true,
    val localPrivacyMode: Boolean = false,
    val internetAccessAllowed: Boolean = true,
    val sensitiveAuthEnabled: Boolean = false,
    val biometricAuthEnabled: Boolean = true,
    val voiceAuthEnabled: Boolean = true,
    val hasCustomVoicePassphrase: Boolean = false,
    val voicePassphraseHash: String = "",
    val voicePassphraseSalt: String = ""
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak_enabled")
        val AI_ASSISTANT = booleanPreferencesKey("ai_assistant_enabled")
        val BACKGROUND_LISTENING = booleanPreferencesKey("background_listening_enabled")
        val LOCAL_PRIVACY_MODE = booleanPreferencesKey("local_privacy_mode")
        val INTERNET_ACCESS_ALLOWED = booleanPreferencesKey("internet_access_allowed")
        val SENSITIVE_AUTH_ENABLED = booleanPreferencesKey("sensitive_auth_enabled")
        val BIOMETRIC_AUTH_ENABLED = booleanPreferencesKey("biometric_auth_enabled")
        val VOICE_AUTH_ENABLED = booleanPreferencesKey("voice_auth_enabled")
        val VOICE_PASSPHRASE_HASH = stringPreferencesKey("voice_passphrase_hash")
        val VOICE_PASSPHRASE_SALT = stringPreferencesKey("voice_passphrase_salt")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val hash = prefs[Keys.VOICE_PASSPHRASE_HASH].orEmpty()
        UserPreferences(
            autoSpeakEnabled = prefs[Keys.AUTO_SPEAK] ?: true,
            aiAssistantEnabled = prefs[Keys.AI_ASSISTANT] ?: true,
            backgroundListeningEnabled = prefs[Keys.BACKGROUND_LISTENING] ?: true,
            localPrivacyMode = prefs[Keys.LOCAL_PRIVACY_MODE] ?: false,
            internetAccessAllowed = prefs[Keys.INTERNET_ACCESS_ALLOWED] ?: true,
            sensitiveAuthEnabled = prefs[Keys.SENSITIVE_AUTH_ENABLED] ?: false,
            biometricAuthEnabled = prefs[Keys.BIOMETRIC_AUTH_ENABLED] ?: true,
            voiceAuthEnabled = prefs[Keys.VOICE_AUTH_ENABLED] ?: true,
            hasCustomVoicePassphrase = hash.isNotBlank(),
            voicePassphraseHash = hash,
            voicePassphraseSalt = prefs[Keys.VOICE_PASSPHRASE_SALT].orEmpty()
        )
    }

    suspend fun setAutoSpeak(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SPEAK] = enabled }
    }

    suspend fun setAiAssistant(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AI_ASSISTANT] = enabled }
    }

    suspend fun setBackgroundListening(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BACKGROUND_LISTENING] = enabled }
    }

    suspend fun setLocalPrivacyMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LOCAL_PRIVACY_MODE] = enabled }
    }

    suspend fun setInternetAccessAllowed(enabled: Boolean) {
        context.dataStore.edit { it[Keys.INTERNET_ACCESS_ALLOWED] = enabled }
    }

    suspend fun setSensitiveAuthEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SENSITIVE_AUTH_ENABLED] = enabled }
    }

    suspend fun setBiometricAuthEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BIOMETRIC_AUTH_ENABLED] = enabled }
    }

    suspend fun setVoiceAuthEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VOICE_AUTH_ENABLED] = enabled }
    }

    suspend fun setVoicePassphrase(passphrase: String) {
        val clean = passphrase.trim()
        if (clean.isEmpty()) {
            context.dataStore.edit {
                it.remove(Keys.VOICE_PASSPHRASE_HASH)
                it.remove(Keys.VOICE_PASSPHRASE_SALT)
            }
        } else {
            val salt = ElizaCryptoManager.generateSaltBase64()
            val hash = ElizaCryptoManager.hashVoicePassphrase(clean, salt)
            context.dataStore.edit {
                it[Keys.VOICE_PASSPHRASE_SALT] = salt
                it[Keys.VOICE_PASSPHRASE_HASH] = hash
            }
        }
    }
}
