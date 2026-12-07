package com.example.system

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale

sealed interface WhatsAppOutcome {
    data class Opened(val message: String) : WhatsAppOutcome
    data class NeedsContactsPermission(
        val recipientQuery: String,
        val messageBody: String?
    ) : WhatsAppOutcome

    data class NotInstalled(val fallbackUrl: String) : WhatsAppOutcome
    data class Failed(val message: String) : WhatsAppOutcome
}

private data class ContactPhoneMatch(
    val displayName: String,
    val phoneNumber: String
)

object DeviceMessagingHelper {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    fun sendWhatsAppMessage(
        context: Context,
        recipientQuery: String?,
        messageBody: String?,
        allowPermissionPrompt: Boolean = true
    ): WhatsAppOutcome {
        val pm = context.packageManager
        val whatsAppPkg = listOf("com.whatsapp", "com.whatsapp.w4b")
            .firstOrNull { pkg -> pm.getLaunchIntentForPackage(pkg) != null }

        if (whatsAppPkg == null) {
            return WhatsAppOutcome.NotInstalled(
                "https://play.google.com/store/apps/details?id=com.whatsapp"
            )
        }

        val cleanRecipient = recipientQuery?.trim()?.takeIf { it.isNotEmpty() }
        val cleanBody = messageBody?.trim()?.takeIf { it.isNotEmpty() }

        // 1. No specific recipient provided -> open WhatsApp chooser (with message prefilled if given)
        if (cleanRecipient == null) {
            return openWhatsAppChooserOrHome(context, whatsAppPkg, cleanBody)
        }

        // 2. Direct phone number provided
        val digitsOnly = cleanRecipient.replace(Regex("[^\\d]"), "")
        if (digitsOnly.length >= 8 && cleanRecipient.count { it.isLetter() } <= 1) {
            val formattedPhone = normalizeBrazilOrIntlPhone(digitsOnly)
            return openWhatsAppChatByPhone(
                context = context,
                whatsAppPkg = whatsAppPkg,
                displayTarget = cleanRecipient,
                phoneDigits = formattedPhone,
                messageBody = cleanBody
            )
        }

        // 3. Named contact lookup via ContactsContract
        val hasContactsPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasContactsPerm) {
            return if (allowPermissionPrompt) {
                WhatsAppOutcome.NeedsContactsPermission(
                    recipientQuery = cleanRecipient,
                    messageBody = cleanBody
                )
            } else {
                openWhatsAppChooserOrHome(
                    context = context,
                    whatsAppPkg = whatsAppPkg,
                    messageBody = cleanBody,
                    customNotice = "Sem permissão de contatos no momento. Abri o WhatsApp para você selecionar $cleanRecipient."
                )
            }
        }

        val match = findContactByName(context, cleanRecipient)
        if (match != null) {
            val formattedPhone = normalizeBrazilOrIntlPhone(
                match.phoneNumber.replace(Regex("[^\\d]"), "")
            )
            if (formattedPhone.length >= 8) {
                return openWhatsAppChatByPhone(
                    context = context,
                    whatsAppPkg = whatsAppPkg,
                    displayTarget = match.displayName,
                    phoneDigits = formattedPhone,
                    messageBody = cleanBody
                )
            }
        }

        return openWhatsAppChooserOrHome(
            context = context,
            whatsAppPkg = whatsAppPkg,
            messageBody = cleanBody,
            customNotice = "Não encontrei \"$cleanRecipient\" na agenda com número válido. Abri o WhatsApp para você escolher o contato."
        )
    }

    private fun openWhatsAppChatByPhone(
        context: Context,
        whatsAppPkg: String,
        displayTarget: String,
        phoneDigits: String,
        messageBody: String?
    ): WhatsAppOutcome {
        val urlBuilder = StringBuilder("https://api.whatsapp.com/send?phone=").append(phoneDigits)
        if (!messageBody.isNullOrBlank()) {
            val encoded = URLEncoder.encode(messageBody, StandardCharsets.UTF_8.name())
            urlBuilder.append("&text=").append(encoded)
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(urlBuilder.toString())).apply {
            setPackage(whatsAppPkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            if (!messageBody.isNullOrBlank()) {
                WhatsAppOutcome.Opened(
                    "Abrindo conversa no WhatsApp com $displayTarget com a mensagem pronta. Basta confirmar o envio."
                )
            } else {
                WhatsAppOutcome.Opened("Abrindo conversa no WhatsApp com $displayTarget.")
            }
        } catch (_: ActivityNotFoundException) {
            // Fallback without package constraint
            try {
                val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(urlBuilder.toString()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(fallback)
                WhatsAppOutcome.Opened("Abrindo o WhatsApp para $displayTarget.")
            } catch (_: Exception) {
                WhatsAppOutcome.Failed("Não foi possível abrir a conversa no WhatsApp.")
            }
        }
    }

    private fun openWhatsAppChooserOrHome(
        context: Context,
        whatsAppPkg: String,
        messageBody: String?,
        customNotice: String? = null
    ): WhatsAppOutcome {
        if (!messageBody.isNullOrBlank()) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, messageBody)
                setPackage(whatsAppPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(sendIntent)
                return WhatsAppOutcome.Opened(
                    customNotice ?: "Abri o WhatsApp com sua mensagem pronta. Escolha o contato para enviar."
                )
            } catch (_: Exception) {
            }
        }

        val launch = context.packageManager.getLaunchIntentForPackage(whatsAppPkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (launch != null) {
            try {
                context.startActivity(launch)
                WhatsAppOutcome.Opened(
                    customNotice ?: "Abri o WhatsApp. Diga também o nome do contato e a mensagem se quiser que eu já preencha."
                )
            } catch (_: Exception) {
                WhatsAppOutcome.Failed("Não foi possível abrir o WhatsApp.")
            }
        } else {
            WhatsAppOutcome.Failed("WhatsApp não encontrado neste dispositivo.")
        }
    }

    private fun findContactByName(context: Context, query: String): ContactPhoneMatch? {
        val normQuery = normalize(query)
        if (normQuery.isBlank()) return null

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )

        var bestMatch: ContactPhoneMatch? = null
        var bestScore = Int.MAX_VALUE

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameIdx < 0 || numIdx < 0) return null

                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    if (name.isBlank() || number.isBlank()) continue

                    val normName = normalize(name)
                    val score = when {
                        normName == normQuery -> 0
                        normName.startsWith(normQuery) -> 1
                        normName.split(" ").any { it == normQuery } -> 2
                        normName.contains(normQuery) -> 3
                        else -> Int.MAX_VALUE
                    }
                    if (score < bestScore) {
                        bestScore = score
                        bestMatch = ContactPhoneMatch(name, number)
                        if (score == 0) break
                    }
                }
            }
        } catch (_: SecurityException) {
            return null
        }

        return bestMatch
    }

    private fun normalizeBrazilOrIntlPhone(digits: String): String {
        // If local Brazilian number (10 or 11 digits with DDD, not already starting with 55), prepend 55
        return if ((digits.length == 10 || digits.length == 11) && !digits.startsWith("55")) {
            "55$digits"
        } else {
            digits
        }
    }

    private fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.trim().lowercase(ptBrLocale), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
