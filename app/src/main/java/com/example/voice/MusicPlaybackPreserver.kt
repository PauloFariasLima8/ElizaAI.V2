package com.example.voice

import android.content.ComponentName
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.example.service.ElizaNotificationHub
import com.example.service.ElizaNotificationListenerService

private const val TAG = "MusicPlaybackPreserver"

enum class MediaControlAction {
    PLAY,
    PAUSE,
    NEXT,
    PREVIOUS
}

data class ActiveMediaSnapshot(
    val wasPlaying: Boolean = false,
    val sessionToken: MediaSession.Token? = null,
    val packageName: String? = null
)

class TtsDuckFocusHandle {
    private var focusRequest: AudioFocusRequest? = null
    private val legacyListener = AudioManager.OnAudioFocusChangeListener { }

    fun request(context: Context) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val existing = focusRequest
                if (existing != null) {
                    audioManager.requestAudioFocus(existing)
                    return
                }
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(legacyListener)
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    legacyListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to request ducking audio focus", e)
        }
    }

    fun abandon(context: Context) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { req ->
                    audioManager.abandonAudioFocusRequest(req)
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(legacyListener)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to abandon ducking audio focus", e)
        }
    }
}

object MusicPlaybackPreserver {

    fun isMusicPlaying(context: Context): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager != null) {
            if (audioManager.isMusicActive) {
                return true
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val hasMediaPlayback = runCatching {
                    audioManager.activePlaybackConfigurations.any { cfg ->
                        val usage = cfg.audioAttributes.usage
                        usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
                    }
                }.getOrDefault(false)
                if (hasMediaPlayback) {
                    return true
                }
            }
        }

        return findPlayingController(context) != null
    }

    fun captureSnapshot(context: Context): ActiveMediaSnapshot {
        val playingController = findPlayingController(context)
        val playing = playingController != null || isMusicPlaying(context)
        return ActiveMediaSnapshot(
            wasPlaying = playing,
            sessionToken = playingController?.sessionToken,
            packageName = playingController?.packageName
        )
    }

    fun restorePlaybackIfNeeded(context: Context, snapshot: ActiveMediaSnapshot) {
        if (!snapshot.wasPlaying) return
        if (isMusicPlaying(context)) return

        val resumedViaSession = tryResumeWithMediaSession(context, snapshot)
        if (!resumedViaSession) {
            dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY)
        }
    }

    fun dispatchMediaControl(context: Context, action: MediaControlAction): String {
        val controller = findPrimaryMediaController(context)
        if (controller != null) {
            val handled = runCatching {
                when (action) {
                    MediaControlAction.PLAY -> controller.transportControls.play()
                    MediaControlAction.PAUSE -> controller.transportControls.pause()
                    MediaControlAction.NEXT -> controller.transportControls.skipToNext()
                    MediaControlAction.PREVIOUS -> controller.transportControls.skipToPrevious()
                }
                true
            }.getOrDefault(false)
            if (handled) {
                return formatActionMessage(action)
            }
        }

        val keyCode = when (action) {
            MediaControlAction.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaControlAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaControlAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaControlAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        dispatchMediaKey(context, keyCode)
        return formatActionMessage(action)
    }

    private fun formatActionMessage(action: MediaControlAction): String = when (action) {
        MediaControlAction.PLAY -> "Retomando a reprodução de música."
        MediaControlAction.PAUSE -> "Música pausada."
        MediaControlAction.NEXT -> "Avançando para a próxima música."
        MediaControlAction.PREVIOUS -> "Voltando para a música anterior."
    }

    private fun tryResumeWithMediaSession(
        context: Context,
        snapshot: ActiveMediaSnapshot
    ): Boolean {
        val controllers = getActiveMediaControllers(context)
        if (controllers.isEmpty()) return false

        val target = controllers.firstOrNull { ctrl ->
            (snapshot.sessionToken != null && ctrl.sessionToken == snapshot.sessionToken) ||
                (snapshot.packageName != null && ctrl.packageName == snapshot.packageName)
        } ?: controllers.firstOrNull { ctrl ->
            val state = ctrl.playbackState?.state
            state == PlaybackState.STATE_PAUSED || state == PlaybackState.STATE_STOPPED
        } ?: return false

        val state = target.playbackState?.state
        if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) {
            return true
        }

        return runCatching {
            target.transportControls.play()
            true
        }.getOrDefault(false)
    }

    private fun findPlayingController(context: Context): MediaController? {
        return getActiveMediaControllers(context).firstOrNull { controller ->
            val state = controller.playbackState?.state
            state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        }
    }

    private fun findPrimaryMediaController(context: Context): MediaController? {
        val controllers = getActiveMediaControllers(context)
        return controllers.firstOrNull {
            val state = it.playbackState?.state
            state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_PAUSED
        } ?: controllers.firstOrNull()
    }

    private fun getActiveMediaControllers(context: Context): List<MediaController> {
        if (!ElizaNotificationHub.isNotificationAccessEnabled(context)) {
            return emptyList()
        }
        return runCatching {
            val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                ?: return emptyList()
            val component = ComponentName(context, ElizaNotificationListenerService::class.java)
            manager.getActiveSessions(component)
                .filter { it.packageName != context.packageName }
        }.getOrDefault(emptyList())
    }

    private fun dispatchMediaKey(context: Context, keyCode: Int) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val now = SystemClock.uptimeMillis()
        runCatching {
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now + 15L, KeyEvent.ACTION_UP, keyCode, 0))
        }.onFailure { err ->
            Log.w(TAG, "Unable to dispatch media key event keyCode=$keyCode", err)
        }
    }
}
