package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "ElizaNotificationHub"

data class CapturedNotificationItem(
    val key: String,
    val packageName: String,
    val appName: String,
    val sender: String,
    val messageText: String,
    val timestamp: Long,
    val isCall: Boolean,
    val isMessage: Boolean,
    val contentIntent: PendingIntent?,
    val answerIntent: PendingIntent?,
    val declineIntent: PendingIntent?,
    val replyAction: Notification.Action?
)

data class NotificationAnnouncementEvent(
    val item: CapturedNotificationItem,
    val spokenPrompt: String
)

object ElizaNotificationHub {

    private val _isListenerConnected = MutableStateFlow(false)
    val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

    private val _notifications = MutableStateFlow<List<CapturedNotificationItem>>(emptyList())
    val notifications: StateFlow<List<CapturedNotificationItem>> = _notifications.asStateFlow()

    private val _activeIncomingCall = MutableStateFlow<CapturedNotificationItem?>(null)
    val activeIncomingCall: StateFlow<CapturedNotificationItem?> = _activeIncomingCall.asStateFlow()

    private val _latestPendingPrompt = MutableStateFlow<CapturedNotificationItem?>(null)
    val latestPendingPrompt: StateFlow<CapturedNotificationItem?> = _latestPendingPrompt.asStateFlow()

    private val _announcementEvents = MutableSharedFlow<NotificationAnnouncementEvent>(extraBufferCapacity = 16)
    val announcementEvents: SharedFlow<NotificationAnnouncementEvent> = _announcementEvents.asSharedFlow()

    private val announcedSignatures = LinkedHashMap<String, Long>()

    fun isNotificationAccessEnabled(context: Context): Boolean {
        return try {
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to inspect enabled notification listeners", e)
            false
        }
    }

    fun hasCallControlPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ANSWER_PHONE_CALLS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun setListenerConnected(connected: Boolean) {
        _isListenerConnected.value = connected
        if (!connected) {
            _activeIncomingCall.value = null
        }
    }

    enum class NotificationFollowUpDecision {
        ACCEPT,
        DECLINE
    }

    private val ptBrLocale = java.util.Locale.forLanguageTag("pt-BR")

    fun parseFollowUpDecision(spokenOrTyped: String): NotificationFollowUpDecision? {
        val norm = java.text.Normalizer.normalize(
            spokenOrTyped.lowercase(ptBrLocale).trim(),
            java.text.Normalizer.Form.NFD
        )
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[!?.,;:]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        return when (norm) {
            "sim", "sim por favor", "sim obrigado", "sim obrigada",
            "pode ler", "leia", "leia por favor", "le", "leia sim",
            "sim leia", "sim pode ler", "quero", "quero sim", "quero ouvir",
            "sim quero ouvir", "ouvir", "desejo", "sim desejo", "ok", "pode",
            "pode sim", "sim pode", "claro", "claro que sim", "com certeza",
            "atender", "atenda", "atenda por favor", "atende", "pode atender",
            "sim atenda", "sim pode atender", "sim atender" -> NotificationFollowUpDecision.ACCEPT

            "nao", "nao obrigado", "nao obrigada", "agora nao", "deixa", "deixe",
            "dispensar", "ignorar", "recusar", "recuse", "rejeitar", "rejeite",
            "nao quero", "nao precisa", "cancela", "cancelar" -> NotificationFollowUpDecision.DECLINE

            else -> null
        }
    }

    fun onNotificationCaptured(item: CapturedNotificationItem, userName: String? = null) {
        val updated = (_notifications.value.filterNot { it.key == item.key } + item)
            .sortedByDescending { it.timestamp }
            .take(25)
        _notifications.value = updated

        if (item.isCall) {
            _activeIncomingCall.value = item
        }

        val sig = "${item.key}|${item.sender}|${item.messageText}|${item.isCall}"
        val now = System.currentTimeMillis()
        val isDuplicate = synchronized(announcedSignatures) {
            val prev = announcedSignatures[sig]
            if (prev != null && (now - prev) < 12_000L) {
                true
            } else {
                announcedSignatures[sig] = now
                if (announcedSignatures.size > 60) {
                    val oldestKey = announcedSignatures.entries.firstOrNull()?.key
                    if (oldestKey != null) announcedSignatures.remove(oldestKey)
                }
                false
            }
        }
        if (isDuplicate) return

        _latestPendingPrompt.value = item
        val prompt = buildAnnouncementPrompt(item, userName)
        _announcementEvents.tryEmit(NotificationAnnouncementEvent(item = item, spokenPrompt = prompt))
    }

    fun onNotificationRemoved(key: String) {
        _notifications.value = _notifications.value.filterNot { it.key == key }
        if (_activeIncomingCall.value?.key == key) {
            _activeIncomingCall.value = null
        }
        if (_latestPendingPrompt.value?.key == key) {
            _latestPendingPrompt.value = null
        }
    }

    fun dismissPrompt() {
        _latestPendingPrompt.value = null
    }

    fun clearAllCaptured() {
        _notifications.value = emptyList()
        _activeIncomingCall.value = null
        _latestPendingPrompt.value = null
    }

    private fun formatHonorificPrefix(userName: String?): String {
        val clean = userName?.trim()?.takeIf { it.isNotBlank() } ?: return ""
        val lower = clean.lowercase(ptBrLocale)
        val alreadyHasHonorific = lower.startsWith("senhor ") ||
            lower.startsWith("senhora ") ||
            lower.startsWith("sr.") ||
            lower.startsWith("sr ") ||
            lower.startsWith("sra.") ||
            lower.startsWith("sra ") ||
            lower == "senhor" ||
            lower == "senhora"
        return if (alreadyHasHonorific) "$clean, " else "Senhor $clean, "
    }

    fun buildAnnouncementPrompt(item: CapturedNotificationItem, userName: String? = null): String {
        val prefix = formatHonorificPrefix(userName)
        return if (item.isCall) {
            val caller = item.sender.ifBlank { "alguém" }
            if (prefix.isNotEmpty()) {
                "${prefix}você está recebendo uma ligação de $caller pelo ${item.appName}. Deseja que eu atenda?"
            } else {
                "Você está recebendo uma ligação de $caller pelo ${item.appName}. Deseja que eu atenda?"
            }
        } else if (item.isMessage) {
            val sender = item.sender.ifBlank { "alguém" }
            if (prefix.isNotEmpty()) {
                "${prefix}você recebeu uma mensagem de $sender no ${item.appName}. Deseja que eu a leia?"
            } else {
                "Você recebeu uma mensagem de $sender no ${item.appName}. Deseja que eu a leia?"
            }
        } else {
            val title = item.sender.ifBlank { item.appName }
            if (prefix.isNotEmpty()) {
                "${prefix}você recebeu uma notificação de $title no ${item.appName}. Deseja que eu a leia?"
            } else {
                "Você recebeu uma notificação de $title no ${item.appName}. Deseja que eu a leia?"
            }
        }
    }

    fun readLatestMessageText(markDismissed: Boolean = true): String {
        val target = _latestPendingPrompt.value
            ?: _notifications.value.firstOrNull { !it.isCall }
            ?: _notifications.value.firstOrNull()
            ?: return "Não há nenhuma notificação ou mensagem recente para ler no momento."

        if (markDismissed) {
            _latestPendingPrompt.value = null
        }

        val sender = target.sender.ifBlank { target.appName }
        val body = target.messageText.ifBlank { "(sem texto detalhado)" }
        return if (target.isCall) {
            "Ligação de $sender no ${target.appName}: $body"
        } else {
            "Mensagem de $sender no ${target.appName}: \"$body\". Você pode dizer \"responder dizendo...\" para responder."
        }
    }

    fun buildUnreadSummary(limit: Int = 5): String {
        val items = _notifications.value
        if (items.isEmpty()) {
            return "Sua central de notificações está limpa no momento."
        }
        _latestPendingPrompt.value = null
        val picked = items.take(limit)
        return buildString {
            append("Você tem ${items.size} notificação(ões) recente(s):")
            picked.forEachIndexed { idx, item ->
                val sender = item.sender.ifBlank { item.appName }
                val text = item.messageText.ifBlank { "(sem conteúdo)" }.take(140)
                append("\n${idx + 1}. [${item.appName}] $sender: $text")
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun answerActiveCall(context: Context): String {
        val call = _activeIncomingCall.value ?: _notifications.value.firstOrNull { it.isCall }
        if (call?.answerIntent != null) {
            return try {
                call.answerIntent.send()
                _activeIncomingCall.value = null
                _latestPendingPrompt.value = null
                "Atendendo a ligação de ${call.sender.ifBlank { call.appName }}."
            } catch (e: Exception) {
                Log.w(TAG, "Failed to fire call answer PendingIntent", e)
                tryTelecomAnswer(context)
            }
        }
        return tryTelecomAnswer(context)
    }

    @SuppressLint("MissingPermission")
    private fun tryTelecomAnswer(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasCallControlPermission(context)) {
            return try {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                @Suppress("DEPRECATION")
                tm?.acceptRingingCall()
                _activeIncomingCall.value = null
                _latestPendingPrompt.value = null
                "Atendendo a chamada."
            } catch (e: Exception) {
                Log.w(TAG, "TelecomManager.acceptRingingCall failed", e)
                "Não foi possível atender a chamada automaticamente neste aparelho."
            }
        }
        val call = _activeIncomingCall.value
        if (call?.contentIntent != null) {
            return try {
                call.contentIntent.send()
                "Abri a tela da ligação para você atender."
            } catch (_: Exception) {
                "Conceda a permissão de atender ligações na Central Eliza para atender por voz."
            }
        }
        return "Não há nenhuma chamada ativa detectada no momento ou falta permissão de telefone."
    }

    @SuppressLint("MissingPermission")
    fun declineActiveCall(context: Context): String {
        val call = _activeIncomingCall.value ?: _notifications.value.firstOrNull { it.isCall }
        if (call?.declineIntent != null) {
            return try {
                call.declineIntent.send()
                _activeIncomingCall.value = null
                _latestPendingPrompt.value = null
                "Ligação de ${call.sender.ifBlank { call.appName }} recusada."
            } catch (e: Exception) {
                Log.w(TAG, "Failed to fire call decline PendingIntent", e)
                tryTelecomDecline(context)
            }
        }
        return tryTelecomDecline(context)
    }

    @SuppressLint("MissingPermission")
    private fun tryTelecomDecline(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && hasCallControlPermission(context)) {
            return try {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                @Suppress("DEPRECATION")
                val ended = tm?.endCall() ?: false
                _activeIncomingCall.value = null
                _latestPendingPrompt.value = null
                if (ended) "Chamada recusada." else "Não foi possível encerrar a chamada."
            } catch (e: Exception) {
                Log.w(TAG, "TelecomManager.endCall failed", e)
                "Não foi possível recusar a chamada automaticamente."
            }
        }
        return "Não há nenhuma ligação recebida ativa para recusar no momento."
    }

    fun replyToLatestNotification(context: Context, replyText: String): String {
        val cleanReply = replyText.trim()
        if (cleanReply.isEmpty()) {
            return "Diga o texto que você deseja enviar na resposta."
        }
        val target = _latestPendingPrompt.value
            ?: _notifications.value.firstOrNull { it.replyAction != null }
            ?: _notifications.value.firstOrNull { !it.isCall }
            ?: return "Não encontrei nenhuma mensagem recente para responder."

        val action = target.replyAction
        val remoteInputs = action?.remoteInputs
        if (action != null && !remoteInputs.isNullOrEmpty()) {
            return try {
                val fillIntent = Intent()
                val bundle = Bundle()
                for (ri in remoteInputs) {
                    bundle.putCharSequence(ri.resultKey, cleanReply)
                }
                RemoteInput.addResultsToIntent(remoteInputs, fillIntent, bundle)
                action.actionIntent.send(context, 0, fillIntent)
                _latestPendingPrompt.value = null
                "Resposta enviada para ${target.sender.ifBlank { target.appName }} no ${target.appName}: \"$cleanReply\"."
            } catch (e: Exception) {
                Log.w(TAG, "Inline RemoteInput reply failed", e)
                "Não foi possível enviar a resposta direta; abrindo o aplicativo."
            }
        }

        return if (target.contentIntent != null) {
            try {
                target.contentIntent.send()
                "Este app não suporta resposta rápida em segundo plano. Abri a conversa com ${target.sender.ifBlank { target.appName }}."
            } catch (_: Exception) {
                "Este aplicativo não aceitou resposta direta pela notificação."
            }
        } else {
            "Este aplicativo não disponibilizou ação de resposta rápida."
        }
    }
}
