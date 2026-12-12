package com.example.service

import android.app.Notification
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat

private const val TAG = "ElizaNotifListener"

class ElizaNotificationListenerService : NotificationListenerService() {

    private val messageAppPackages = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.thoughtcrime.securesms",
        "com.instagram.android",
        "com.facebook.orca",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.google.android.gm",
        "com.microsoft.teams",
        "com.discord",
        "com.Slack",
        "com.viber.voip",
        "com.snapchat.android"
    )

    private val dialerPackages = setOf(
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.incallui",
        "com.android.server.telecom",
        "com.android.incallui"
    )

    private val ignoredSystemPackages = setOf(
        "android",
        "com.android.systemui",
        "com.android.vending"
    )

    override fun onListenerConnected() {
        super.onListenerConnected()
        ElizaNotificationHub.setListenerConnected(true)
        try {
            activeNotifications?.forEach { sbn ->
                processStatusBarNotification(sbn)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read initial active notifications", e)
        }
    }

    override fun onListenerDisconnected() {
        ElizaNotificationHub.setListenerConnected(false)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        processStatusBarNotification(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        ElizaNotificationHub.onNotificationRemoved(sbn.key)
    }

    private fun processStatusBarNotification(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == applicationContext.packageName) return
        if (pkg in ignoredSystemPackages) return

        val notif = sbn.notification ?: return
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notif.extras
        val category = notif.category.orEmpty()
        val template = extras?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        val isCall = category == Notification.CATEGORY_CALL ||
            template.contains("CallStyle", ignoreCase = true) ||
            hasCallActions(notif) ||
            (pkg in dialerPackages && isDialerIncomingCall(extras))

        // Skip persistent non-call background service/media notifications
        if (!isCall && (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0) {
            return
        }
        if (category == Notification.CATEGORY_TRANSPORT || category == Notification.CATEGORY_PROGRESS) {
            return
        }

        var sender = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val textLines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.lastOrNull()?.toString()?.trim()
        var messageText = (
            extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras?.getCharSequence(Notification.EXTRA_TEXT)
                ?: textLines
                ?: extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)
            )?.toString()?.trim().orEmpty()

        // Extract latest message from MessagingStyle when available (WhatsApp, Telegram, Messages, etc.)
        try {
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notif)
            val latestMsg = style?.messages?.lastOrNull()
            if (latestMsg != null) {
                val msgSender = latestMsg.person?.name?.toString()?.trim().orEmpty()
                val msgBody = latestMsg.text?.toString()?.trim().orEmpty()
                if (msgSender.isNotBlank()) sender = msgSender
                if (msgBody.isNotBlank()) messageText = msgBody
            }
        } catch (_: Exception) {
        }

        if (sender.isBlank() && messageText.isBlank() && !isCall) return

        val appName = resolveAppLabel(pkg)

        var answerIntent: PendingIntent? = null
        var declineIntent: PendingIntent? = null
        var replyAction: Notification.Action? = null

        notif.actions?.forEach { action ->
            val titleLower = action.title?.toString()?.lowercase().orEmpty()
            if (action.remoteInputs?.isNotEmpty() == true && replyAction == null) {
                replyAction = action
            }
            if (isCall) {
                when {
                    titleLower.contains("atender") ||
                        titleLower.contains("answer") ||
                        titleLower.contains("aceitar") ||
                        titleLower.contains("accept") -> {
                        if (answerIntent == null) answerIntent = action.actionIntent
                    }

                    titleLower.contains("recusar") ||
                        titleLower.contains("rejeitar") ||
                        titleLower.contains("decline") ||
                        titleLower.contains("reject") ||
                        titleLower.contains("desligar") ||
                        titleLower.contains("hang") -> {
                        if (declineIntent == null) declineIntent = action.actionIntent
                    }
                }
            }
        }

        val isMessage = !isCall && (
            category == Notification.CATEGORY_MESSAGE ||
                category == Notification.CATEGORY_EMAIL ||
                category == Notification.CATEGORY_SOCIAL ||
                pkg in messageAppPackages ||
                replyAction != null
            )

        // Ignore generic empty updates with no actionable info
        if (!isCall && !isMessage && messageText.length < 3) return

        val captured = CapturedNotificationItem(
            key = sbn.key,
            packageName = pkg,
            appName = appName,
            sender = sender.ifBlank { appName },
            messageText = messageText,
            timestamp = sbn.postTime,
            isCall = isCall,
            isMessage = isMessage,
            contentIntent = notif.contentIntent,
            answerIntent = answerIntent,
            declineIntent = declineIntent,
            replyAction = replyAction
        )

        ElizaNotificationHub.onNotificationCaptured(captured)
    }

    private fun isDialerIncomingCall(extras: android.os.Bundle?): Boolean {
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.lowercase().orEmpty()
        return text.contains("chamada recebida") ||
            text.contains("ligação recebida") ||
            text.contains("ligacao recebida") ||
            text.contains("incoming call") ||
            text.contains("recebendo chamada")
    }

    private fun hasCallActions(notif: Notification): Boolean {
        val actions = notif.actions ?: return false
        var hasAnswer = false
        var hasDecline = false
        for (a in actions) {
            val t = a.title?.toString()?.lowercase().orEmpty()
            if (t.contains("atender") || t.contains("answer") || t.contains("aceitar") || t.contains("accept")) {
                hasAnswer = true
            }
            if (t.contains("recusar") || t.contains("rejeitar") || t.contains("decline") ||
                t.contains("reject") || t.contains("desligar") || t.contains("hang")
            ) {
                hasDecline = true
            }
        }
        return hasAnswer && hasDecline
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(pkg, 0)
            }
            packageManager.getApplicationLabel(appInfo).toString().ifBlank { pkg }
        } catch (_: Exception) {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }
}
