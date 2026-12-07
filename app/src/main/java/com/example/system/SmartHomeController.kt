package com.example.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.example.data.local.SmartDeviceDao
import com.example.data.local.SmartDeviceEntity
import com.example.security.ElizaCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale

private const val TAG = "SmartHomeController"
private const val IOT_TIMEOUT_MS = 8_000

sealed interface SmartHomeOutcome {
    data class Triggered(val message: String) : SmartHomeOutcome
    data class CompanionAppLaunched(val appName: String) : SmartHomeOutcome
    data class NotConfigured(val message: String) : SmartHomeOutcome
    data class Failed(val message: String) : SmartHomeOutcome
}

class SmartHomeController(private val dao: SmartDeviceDao) {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    fun observeDevices() = dao.observeAll()

    suspend fun addDevice(
        name: String,
        deviceType: String,
        endpointUrl: String,
        httpMethod: String,
        authToken: String,
        payloadOn: String = "{\"state\":\"on\"}",
        payloadOff: String = "{\"state\":\"off\"}"
    ): Result<Unit> = runCatching {
        val cleanName = name.trim()
        val cleanUrl = endpointUrl.trim()
        require(cleanName.isNotEmpty()) { "Informe o nome do dispositivo." }
        val parsed = Uri.parse(cleanUrl)
        val scheme = parsed.scheme?.lowercase(Locale.ROOT)
        require(scheme == "https" || scheme == "http") {
            "Use uma URL válida iniciando com https:// (ou http:// na rede local)."
        }
        val encryptedToken = if (authToken.isBlank()) "" else ElizaCryptoManager.encrypt(authToken.trim())
        dao.insert(
            SmartDeviceEntity(
                name = cleanName,
                normalizedName = normalize(cleanName),
                deviceType = deviceType.trim().ifBlank { "Dispositivo" },
                endpointUrl = cleanUrl,
                httpMethod = if (httpMethod.equals("GET", ignoreCase = true)) "GET" else "POST",
                encryptedAuthToken = encryptedToken,
                payloadOn = payloadOn.trim().ifBlank { "{\"state\":\"on\"}" },
                payloadOff = payloadOff.trim().ifBlank { "{\"state\":\"off\"}" }
            )
        )
    }

    suspend fun deleteDevice(id: Long) {
        dao.deleteById(id)
    }

    suspend fun executeCommand(
        context: Context,
        deviceQuery: String,
        turnOn: Boolean,
        internetAllowed: Boolean
    ): SmartHomeOutcome {
        val normQuery = normalize(deviceQuery)
        val devices = dao.getAllOnce()
        val matched = devices.firstOrNull { dev ->
            dev.normalizedName == normQuery ||
                normQuery.contains(dev.normalizedName) ||
                dev.normalizedName.contains(normQuery)
        }

        if (matched == null) {
            // Try companion smart home apps if installed on the device
            val companionPackages = listOf(
                "com.google.android.apps.chromecast.app" to "Google Home",
                "com.samsung.android.oneconnect" to "SmartThings",
                "com.tuya.smartlife" to "Smart Life"
            )
            val installedApp = companionPackages.firstOrNull { (pkg, _) ->
                context.packageManager.getLaunchIntentForPackage(pkg) != null
            }
            if (installedApp != null && (normQuery.contains("casa") || normQuery.contains("home") || devices.isEmpty())) {
                val launch = context.packageManager.getLaunchIntentForPackage(installedApp.first)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launch)
                    return SmartHomeOutcome.CompanionAppLaunched(installedApp.second)
                }
            }
            return SmartHomeOutcome.NotConfigured(
                "Não encontrei o dispositivo inteligente \"$deviceQuery\" cadastrado. Cadastre o webhook/endpoint dele em Central Eliza → IoT & Agentes."
            )
        }

        if (!internetAllowed) {
            return SmartHomeOutcome.Failed(
                "O Modo Privacidade Local ou controle de rede bloqueou o envio para \"${matched.name}\"."
            )
        }

        return triggerDevice(matched, turnOn)
    }

    suspend fun triggerDevice(device: SmartDeviceEntity, turnOn: Boolean): SmartHomeOutcome =
        withContext(Dispatchers.IO) {
            try {
                val parsed = Uri.parse(device.endpointUrl)
                val scheme = parsed.scheme?.lowercase(Locale.ROOT)
                if (scheme != "https" && scheme != "http") {
                    return@withContext SmartHomeOutcome.Failed("Endpoint inválido para ${device.name}.")
                }

                val conn = (URL(device.endpointUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = device.httpMethod
                    connectTimeout = IOT_TIMEOUT_MS
                    readTimeout = IOT_TIMEOUT_MS
                    setRequestProperty("User-Agent", "ElizaAI-SmartHome/1.0")
                    if (device.encryptedAuthToken.isNotBlank()) {
                        val token = ElizaCryptoManager.decrypt(device.encryptedAuthToken)
                        if (token.isNotBlank()) {
                            val headerVal = if (token.startsWith("Bearer ", ignoreCase = true)) token else "Bearer $token"
                            setRequestProperty("Authorization", headerVal)
                        }
                    }
                    if (device.httpMethod == "POST") {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                }

                try {
                    if (device.httpMethod == "POST") {
                        val body = if (turnOn) device.payloadOn else device.payloadOff
                        OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use {
                            it.write(body)
                            it.flush()
                        }
                    }
                    val code = conn.responseCode
                    if (code in 200..299) {
                        dao.updateState(device.id, turnOn, System.currentTimeMillis())
                        val stateWord = if (turnOn) "ligado" else "desligado"
                        SmartHomeOutcome.Triggered("Dispositivo \"${device.name}\" $stateWord com sucesso.")
                    } else {
                        SmartHomeOutcome.Failed("O dispositivo \"${device.name}\" respondeu com código HTTP $code.")
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                Log.e(TAG, "IoT trigger failed for ${device.name}", e)
                SmartHomeOutcome.Failed(
                    "Não foi possível acionar \"${device.name}\": ${e.localizedMessage ?: "verifique a URL HTTPS e a rede"}."
                )
            }
        }

    private fun normalize(raw: String): String {
        val lower = raw.trim().lowercase(ptBrLocale)
        val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("\\s+"), " ")
    }
}
