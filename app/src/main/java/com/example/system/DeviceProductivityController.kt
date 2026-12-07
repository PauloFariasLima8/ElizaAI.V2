package com.example.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.util.Log

private const val TAG = "DeviceProductivityController"

object DeviceProductivityController {

    fun openCalendarEvent(context: Context, title: String, location: String? = null): String {
        return try {
            val intent = Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, title.ifBlank { "Compromisso ElizaAI" })
                if (!location.isNullOrBlank()) {
                    putExtra(CalendarContract.Events.EVENT_LOCATION, location)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Abrindo calendário para agendar \"$title\"."
        } catch (e: Exception) {
            Log.e(TAG, "Unable to open calendar", e)
            "Nenhum aplicativo de calendário encontrado neste dispositivo."
        }
    }

    fun launchNavigation(context: Context, destination: String): String {
        return try {
            val encoded = Uri.encode(destination)
            val uri = Uri.parse("google.navigation:q=$encoded")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.google.android.apps.maps")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(webIntent)
            }
            "Iniciando rota GPS para \"$destination\"."
        } catch (e: Exception) {
            Log.e(TAG, "Unable to launch navigation", e)
            "Não foi possível iniciar a navegação para \"$destination\"."
        }
    }

    fun playMusic(context: Context, query: String): String {
        return try {
            val clean = query.trim().ifBlank { "músicas populares" }
            val encoded = Uri.encode(clean)
            val spotifyIntent = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:$encoded"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(spotifyIntent)
                "Buscando \"$clean\" no Spotify."
            } catch (_: Exception) {
                val youtubeMusicIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/search?q=$encoded"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(youtubeMusicIntent)
                "Buscando \"$clean\" no YouTube Music."
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to play music", e)
            "Não foi possível abrir o serviço de música."
        }
    }
}
