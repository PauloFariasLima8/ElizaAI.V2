package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.data.local.AutonomousAgentDao
import com.example.data.local.AutonomousAgentEntity
import com.example.data.local.ElizaDatabase
import com.example.data.local.InteractionEntity
import com.example.data.local.InteractionSource
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.InteractionRepository
import com.example.data.repository.LongTermMemoryRepository
import com.example.domain.ElizaCommandEngine
import com.example.system.DeviceDiagnostics
import com.example.system.DeviceWeatherService
import com.example.system.InternetLookupService
import com.example.system.WeatherOutcome
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

private const val TAG = "ElizaAutonomousWorker"
private const val UNIQUE_PERIODIC_NAME = "eliza_autonomous_agents_periodic"
private const val AGENT_CHANNEL_ID = "eliza_agents_channel"

class ElizaAutonomousWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = ElizaDatabase.getInstance(applicationContext)
        val agentDao = db.autonomousAgentDao()
        val prefsRepo = UserPreferencesRepository(applicationContext)
        val prefs = prefsRepo.preferences.first()
        val interactionRepo = InteractionRepository(db.interactionDao())
        val memoryRepo = LongTermMemoryRepository(db.longTermMemoryDao())

        val now = System.currentTimeMillis()
        val canUseInternet = !prefs.localPrivacyMode &&
            prefs.internetAccessAllowed &&
            DeviceDiagnostics.isCurrentlyOnline(applicationContext)

        if (prefs.weatherSafetyAlertsEnabled && canUseInternet) {
            runProactiveWeatherSafetyCheck(
                prefsRepo = prefsRepo,
                prefs = prefs,
                memoryRepo = memoryRepo,
                interactionRepo = interactionRepo,
                now = now
            )
        }

        val targetAgentId = inputData.getLong(KEY_AGENT_ID, -1L)
        val agents = if (targetAgentId > 0L) {
            agentDao.getAllOnce().filter { it.id == targetAgentId }
        } else {
            agentDao.getEnabledOnce()
        }

        if (agents.isEmpty()) {
            return Result.success()
        }

        for (agent in agents) {
            val due = targetAgentId > 0L ||
                agent.lastRunAt == 0L ||
                (now - agent.lastRunAt) >= TimeUnit.MINUTES.toMillis(agent.intervalMinutes.coerceAtLeast(15L))

            if (!due) continue

            val summary = executeAgent(
                agent = agent,
                canUseInternet = canUseInternet,
                memoryRepo = memoryRepo
            )

            agentDao.updateLastRun(agent.id, now, summary)
            interactionRepo.saveInteraction(
                InteractionEntity(
                    userMessage = "🤖 Agente: ${agent.name}",
                    assistantResponse = summary,
                    source = InteractionSource.COMMAND.name
                )
            )
            postAgentNotification(agent.name, summary)
        }

        return Result.success()
    }

    private suspend fun runProactiveWeatherSafetyCheck(
        prefsRepo: UserPreferencesRepository,
        prefs: com.example.data.preferences.UserPreferences,
        memoryRepo: LongTermMemoryRepository,
        interactionRepo: InteractionRepository,
        now: Long
    ) {
        try {
            val city = memoryRepo.getHomeCityPreference()
            val userName = memoryRepo.getUserNamePreference()
            val report = DeviceWeatherService.fetchSafetyAlerts(applicationContext, city) ?: return
            if (report.alerts.isEmpty()) return

            val digest = report.alerts.joinToString("|") { "${it.type.name}:${it.title}" }
            val twoHoursMs = TimeUnit.HOURS.toMillis(2)
            val alreadyNotifiedRecently = digest == prefs.lastWeatherAlertDigest &&
                (now - prefs.lastWeatherAlertTimestamp) < twoHoursMs
            if (alreadyNotifiedRecently) return

            prefsRepo.recordWeatherAlertSent(digest, now)

            val greetingPrefix = if (!userName.isNullOrBlank()) "$userName, atenção: " else ""
            val primaryAlert = report.alerts.first()
            val alertBody = greetingPrefix + report.alerts.joinToString("\n\n") { "• ${it.title}: ${it.message}" }

            interactionRepo.saveInteraction(
                InteractionEntity(
                    userMessage = "⛈️ Monitoramento Preventivo (${report.locationLabel})",
                    assistantResponse = alertBody,
                    source = InteractionSource.COMMAND.name,
                    actionUrl = report.sourceUrl,
                    actionLabel = "Ver previsão"
                )
            )
            postWeatherSafetyNotification(primaryAlert.title, alertBody)
        } catch (e: Exception) {
            Log.w(TAG, "Proactive weather safety check failed", e)
        }
    }

    private suspend fun executeAgent(
        agent: AutonomousAgentEntity,
        canUseInternet: Boolean,
        memoryRepo: LongTermMemoryRepository
    ): String {
        return try {
            when (agent.taskType) {
                TYPE_WEATHER -> {
                    if (!canUseInternet) {
                        "Modo Privacidade Local ou sem rede: resumo do clima adiado."
                    } else {
                        val city = agent.payload.trim().ifBlank { memoryRepo.getHomeCityPreference() }
                        when (val outcome = DeviceWeatherService.fetchWeather(applicationContext, city, true)) {
                            is WeatherOutcome.Success -> outcome.summaryText
                            is WeatherOutcome.Failure -> outcome.message
                        }
                    }
                }

                TYPE_NEWS -> {
                    if (!canUseInternet) {
                        "Modo Privacidade Local ou sem rede: busca de notícias adiada."
                    } else {
                        val topic = agent.payload.trim().ifBlank { "notícias do Brasil hoje" }
                        val ctx = InternetLookupService.gatherContextIfNeeded("notícias $topic")
                        ctx?.summaryText?.take(500)?.ifBlank { "Sem novidades recentes para \"$topic\"." }
                            ?: "Sem novidades recentes para \"$topic\"."
                    }
                }

                TYPE_DIAGNOSTICS -> {
                    DeviceDiagnostics.buildJarvisStatusReport(applicationContext)
                }

                else -> {
                    val cmd = agent.payload.trim()
                    val result = ElizaCommandEngine.tryHandleCommand(
                        rawMessage = cmd,
                        aiEnabled = false,
                        isOnline = canUseInternet
                    )
                    result?.responseText ?: "Lembrete autônomo: $cmd"
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Agent execution failed for ${agent.name}", e)
            "Falha ao executar agente ${agent.name}: ${e.localizedMessage ?: "erro interno"}"
        }
    }

    private fun postAgentNotification(title: String, body: String) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                AGENT_CHANNEL_ID,
                applicationContext.getString(R.string.agent_notif_channel),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            manager.createNotificationChannel(channel)
        }

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            204,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, AGENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_eliza_logo)
            .setContentTitle("Agente Eliza · $title")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify((System.currentTimeMillis() % 10_000).toInt() + 5000, notification)
    }

    private fun postWeatherSafetyNotification(title: String, body: String) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                WEATHER_ALERT_CHANNEL_ID,
                applicationContext.getString(R.string.weather_alert_channel),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            205,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, WEATHER_ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_eliza_logo)
            .setContentTitle("Eliza · $title")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(WEATHER_ALERT_NOTIFICATION_ID, notification)
    }

    companion object {
        const val KEY_AGENT_ID = "agent_id"
        const val TYPE_WEATHER = "WEATHER_BRIEFING"
        const val TYPE_NEWS = "NEWS_BRIEFING"
        const val TYPE_DIAGNOSTICS = "SYSTEM_DIAGNOSTICS"
        const val TYPE_REMINDER = "CUSTOM_REMINDER"
        private const val WEATHER_ALERT_CHANNEL_ID = "eliza_weather_alerts_channel"
        private const val WEATHER_ALERT_NOTIFICATION_ID = 4901
        private const val UNIQUE_WEATHER_MONITOR_NAME = "eliza_weather_safety_monitor"

        suspend fun syncSchedule(context: Context, dao: AutonomousAgentDao) {
            val enabled = dao.getEnabledOnce()
            val workManager = WorkManager.getInstance(context.applicationContext)
            if (enabled.isEmpty()) {
                workManager.cancelUniqueWork(UNIQUE_PERIODIC_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<ElizaAutonomousWorker>(15, TimeUnit.MINUTES)
                .build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun syncWeatherSafetyMonitor(context: Context, enabled: Boolean) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            if (!enabled) {
                workManager.cancelUniqueWork(UNIQUE_WEATHER_MONITOR_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<ElizaAutonomousWorker>(30, TimeUnit.MINUTES)
                .build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_WEATHER_MONITOR_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun runAgentNow(context: Context, agentId: Long) {
            val input = androidx.work.workDataOf(KEY_AGENT_ID to agentId)
            val req = OneTimeWorkRequestBuilder<ElizaAutonomousWorker>()
                .setInputData(input)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueue(req)
        }
    }
}
