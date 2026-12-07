package com.example.system

import android.content.Context
import android.media.AudioManager
import kotlin.math.max
import kotlin.math.roundToInt

enum class VolumeStream(val labelPt: String) {
    MEDIA("mídia"),
    RING("toque"),
    ALARM("alarme"),
    NOTIFICATION("notificações")
}

sealed interface VolumeAction {
    data object Up : VolumeAction
    data object Down : VolumeAction
    data object Mute : VolumeAction
    data object Unmute : VolumeAction
    data object Max : VolumeAction
    data class SetPercent(val percent: Int) : VolumeAction
}

object DeviceVolumeController {

    fun applyVolumeChange(
        context: Context,
        stream: VolumeStream,
        action: VolumeAction
    ): String {
        val audioManager = context.getSystemService(AudioManager::class.java)
            ?: return "Não foi possível acessar o controle de áudio do dispositivo."

        val streamType = when (stream) {
            VolumeStream.MEDIA -> AudioManager.STREAM_MUSIC
            VolumeStream.RING -> AudioManager.STREAM_RING
            VolumeStream.ALARM -> AudioManager.STREAM_ALARM
            VolumeStream.NOTIFICATION -> AudioManager.STREAM_NOTIFICATION
        }

        val maxVolume = audioManager.getStreamMaxVolume(streamType).coerceAtLeast(1)
        val currentVolume = audioManager.getStreamVolume(streamType)
        val step = max(1, (maxVolume * 0.15f).roundToInt())

        val targetVolume = when (action) {
            VolumeAction.Up -> (currentVolume + step).coerceAtMost(maxVolume)
            VolumeAction.Down -> (currentVolume - step).coerceAtLeast(0)
            VolumeAction.Mute -> 0
            VolumeAction.Unmute -> if (currentVolume == 0) {
                (maxVolume * 0.45f).roundToInt().coerceAtLeast(1)
            } else {
                currentVolume
            }
            VolumeAction.Max -> maxVolume
            is VolumeAction.SetPercent -> {
                val clamped = action.percent.coerceIn(0, 100)
                ((clamped / 100f) * maxVolume).roundToInt().coerceIn(0, maxVolume)
            }
        }

        return try {
            audioManager.setStreamVolume(streamType, targetVolume, AudioManager.FLAG_SHOW_UI)
            val updatedVolume = audioManager.getStreamVolume(streamType)
            val percent = ((updatedVolume.toFloat() / maxVolume.toFloat()) * 100f)
                .roundToInt()
                .coerceIn(0, 100)
            if (updatedVolume == 0) {
                "Volume de ${stream.labelPt} silenciado (0%)."
            } else {
                "Volume de ${stream.labelPt} ajustado para $percent%."
            }
        } catch (_: SecurityException) {
            // Do Not Disturb restricts changing STREAM_RING/NOTIFICATION to 0 without DND policy access.
            try {
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    when (action) {
                        VolumeAction.Down, VolumeAction.Mute -> AudioManager.ADJUST_LOWER
                        else -> AudioManager.ADJUST_RAISE
                    },
                    AudioManager.FLAG_SHOW_UI
                )
            } catch (_: Exception) {
            }
            "O modo Não Perturbe impediu alterar o toque diretamente. Exibi o painel de volume do aparelho."
        } catch (e: Exception) {
            "Não consegui alterar o volume agora: ${e.localizedMessage ?: "erro de sistema"}."
        }
    }
}
