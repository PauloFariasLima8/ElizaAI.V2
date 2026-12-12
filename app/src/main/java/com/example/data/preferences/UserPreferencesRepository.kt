package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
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
    val voicePassphraseSalt: String = "",
    val weatherSafetyAlertsEnabled: Boolean = true,
    val readNotificationsAloudEnabled: Boolean = true,
    val lastWeatherAlertDigest: String = "",
    val lastWeatherAlertTimestamp: Long = 0L,
    val aiOrchestrationMode: String = "ELIZA_AUTO",
    val preserveMusicPlaybackEnabled: Boolean = true,
    val voiceSpeakerLockEnabled: Boolean = false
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
        val WEATHER_SAFETY_ALERTS = booleanPreferencesKey("weather_safety_alerts_enabled")
        val READ_NOTIFICATIONS_ALOUD = booleanPreferencesKey("read_notifications_aloud_enabled")
        val LAST_WEATHER_ALERT_DIGEST = stringPreferencesKey("last_weather_alert_digest")
        val LAST_WEATHER_ALERT_TIMESTAMP = longPreferencesKey("last_weather_alert_timestamp")
        val AI_ORCHESTRATION_MODE = stringPreferencesKey("ai_orchestration_mode")
        val PRESERVE_MUSIC_PLAYBACK = booleanPreferencesKey("preserve_music_playback_enabled")
        val VOICE_SPEAKER_LOCK = booleanPreferencesKey("voice_speaker_lock_enabled")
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
            voicePassphraseSalt = prefs[Keys.VOICE_PASSPHRASE_SALT].orEmpty(),
            weatherSafetyAlertsEnabled = prefs[Keys.WEATHER_SAFETY_ALERTS] ?: true,
            readNotificationsAloudEnabled = prefs[Keys.READ_NOTIFICATIONS_ALOUD] ?: true,
            lastWeatherAlertDigest = prefs[Keys.LAST_WEATHER_ALERT_DIGEST].orEmpty(),
            lastWeatherAlertTimestamp = prefs[Keys.LAST_WEATHER_ALERT_TIMESTAMP] ?: 0L,
            aiOrchestrationMode = prefs[Keys.AI_ORCHESTRATION_MODE] ?: "ELIZA_AUTO",
            preserveMusicPlaybackEnabled = prefs[Keys.PRESERVE_MUSIC_PLAYBACK] ?: true,
            voiceSpeakerLockEnabled = prefs[Keys.VOICE_SPEAKER_LOCK] ?: false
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

    suspend fun setWeatherSafetyAlertsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WEATHER_SAFETY_ALERTS] = enabled }
    }

    suspend fun setReadNotificationsAloudEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.READ_NOTIFICATIONS_ALOUD] = enabled }
    }

    suspend fun recordWeatherAlertSent(digest: String, timestamp: Long) {
        context.dataStore.edit {
            it[Keys.LAST_WEATHER_ALERT_DIGEST] = digest
            it[Keys.LAST_WEATHER_ALERT_TIMESTAMP] = timestamp
        }
    }

    suspend fun setAiOrchestrationMode(mode: String) {
        context.dataStore.edit { it[Keys.AI_ORCHESTRATION_MODE] = mode }
    }

    suspend fun setPreserveMusicPlayback(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PRESERVE_MUSIC_PLAYBACK] = enabled }
    }

    suspend fun setVoiceSpeakerLockEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VOICE_SPEAKER_LOCK] = enabled }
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
