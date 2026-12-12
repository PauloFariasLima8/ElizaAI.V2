package com.example.system

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.example.service.ElizaAccessibilityService
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale

sealed interface AppLaunchOutcome {
    data class Launched(val appLabel: String) : AppLaunchOutcome
    data class NotInstalled(val requestedName: String, val fallbackUrl: String) : AppLaunchOutcome
    data class Failed(val message: String) : AppLaunchOutcome
}

sealed interface AppCloseOutcome {
    data class ClosedAutomatically(val appLabel: String) : AppCloseOutcome
    data class OpenedAppInfoFallback(val appLabel: String) : AppCloseOutcome
    data class ClosedAllRecents(val usedAccessibility: Boolean) : AppCloseOutcome
    data class NotInstalled(val requestedName: String) : AppCloseOutcome
    data class Failed(val message: String) : AppCloseOutcome
}

object DeviceAppLauncher {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private val knownPackages = mapOf(
        "whatsapp" to "com.whatsapp",
        "zap" to "com.whatsapp",
        "youtube" to "com.google.android.youtube",
        "spotify" to "com.spotify.music",
        "instagram" to "com.instagram.android",
        "facebook" to "com.facebook.katana",
        "telegram" to "org.telegram.messenger",
        "tiktok" to "com.zhiliaoapp.musically",
        "netflix" to "com.netflix.mediaclient",
        "uber" to "com.ubercab",
        "chrome" to "com.android.chrome",
        "gmail" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "mapas" to "com.google.android.apps.maps",
        "google maps" to "com.google.android.apps.maps",
        "drive" to "com.google.android.apps.docs",
        "google drive" to "com.google.android.apps.docs",
        "arquivos" to "com.google.android.documentsui",
        "play store" to "com.android.vending",
        "nubank" to "com.nu.production",
        "ifood" to "br.com.brainweb.ifood",
        "discord" to "com.discord",
        "prime video" to "com.amazon.avod.thirdpartyclient",
        "mercado livre" to "com.mercadolibre"
    )

    fun launchApp(context: Context, rawAppName: String): AppLaunchOutcome {
        val query = normalize(rawAppName)
        if (query.isBlank()) {
            return AppLaunchOutcome.Failed("Informe o nome do aplicativo que deseja abrir.")
        }

        // 1. System intents & built-in device categories first
        resolveSystemIntent(query)?.let { (label, intent) ->
            if (tryStartActivity(context, intent)) {
                return AppLaunchOutcome.Launched(label)
            }
        }

        val pm = context.packageManager

        // 2. Direct known package lookup
        knownPackages.entries.firstOrNull { (alias, _) ->
            query == alias || query.contains(alias)
        }?.let { (alias, pkg) ->
            pm.getLaunchIntentForPackage(pkg)?.let { launchIntent ->
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (tryStartActivity(context, launchIntent)) {
                    return AppLaunchOutcome.Launched(alias.replaceFirstChar { it.uppercase() })
                }
            }
        }

        // 3. Search all visible launcher activities via PackageManager (<queries> MAIN/LAUNCHER)
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolvedApps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val exactOrContainsMatch = resolvedApps
            .map { info ->
                val label = info.loadLabel(pm).toString()
                Triple(info, label, normalize(label))
            }
            .sortedBy { (_, _, normLabel) ->
                when {
                    normLabel == query -> 0
                    normLabel.startsWith(query) -> 1
                    normLabel.contains(query) -> 2
                    query.contains(normLabel) && normLabel.length >= 3 -> 3
                    else -> 4
                }
            }
            .firstOrNull { (_, _, normLabel) ->
                normLabel == query ||
                    normLabel.startsWith(query) ||
                    normLabel.contains(query) ||
                    (query.contains(normLabel) && normLabel.length >= 3)
            }

        if (exactOrContainsMatch != null) {
            val (info, label, _) = exactOrContainsMatch
            val launchIntent = pm.getLaunchIntentForPackage(info.activityInfo.packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launchIntent != null && tryStartActivity(context, launchIntent)) {
                return AppLaunchOutcome.Launched(label)
            }
        }

        // 4. Web / Play Store fallback for well-known web apps or uninstalled apps
        val webFallback = when {
            query.contains("youtube") -> "https://www.youtube.com"
            query.contains("google") -> "https://www.google.com"
            query.contains("facebook") -> "https://www.facebook.com"
            query.contains("instagram") -> "https://www.instagram.com"
            else -> {
                val encoded = URLEncoder.encode(rawAppName.trim(), StandardCharsets.UTF_8.name())
                "https://play.google.com/store/search?q=$encoded&c=apps"
            }
        }
        return AppLaunchOutcome.NotInstalled(
            requestedName = rawAppName.trim(),
            fallbackUrl = webFallback
        )
    }

    fun closeApp(context: Context, rawAppName: String): AppCloseOutcome {
        val query = normalize(rawAppName)
        if (query.isBlank()) {
            return AppCloseOutcome.Failed("Informe qual aplicativo deseja fechar.")
        }

        val resolved = resolveInstalledPackage(context, query)
            ?: return AppCloseOutcome.NotInstalled(rawAppName.trim())

        val (pkg, label) = resolved
        killBackgroundProcessQuietly(context, pkg)

        if (ElizaAccessibilityService.isServiceRunning() &&
            ElizaAccessibilityService.requestForceStop(pkg, label)
        ) {
            return AppCloseOutcome.ClosedAutomatically(label)
        }

        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$pkg")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (tryStartActivity(context, settingsIntent)) {
            AppCloseOutcome.OpenedAppInfoFallback(label)
        } else {
            AppCloseOutcome.Failed("Não consegui abrir as informações de $label.")
        }
    }

    fun closeAllApps(context: Context): AppCloseOutcome {
        if (ElizaAccessibilityService.isServiceRunning() &&
            ElizaAccessibilityService.requestCloseAllRecents()
        ) {
            return AppCloseOutcome.ClosedAllRecents(usedAccessibility = true)
        }
        goToHomeScreen(context)
        return AppCloseOutcome.ClosedAllRecents(usedAccessibility = false)
    }

    fun closeCurrentApp(context: Context): AppCloseOutcome {
        if (ElizaAccessibilityService.isServiceRunning()) {
            val recent = ElizaAccessibilityService.getRecentForegroundPackage(context)
            if (recent != null) {
                val (pkg, label) = recent
                killBackgroundProcessQuietly(context, pkg)
                if (ElizaAccessibilityService.requestForceStop(pkg, label)) {
                    return AppCloseOutcome.ClosedAutomatically(label)
                }
            }
        }
        goToHomeScreen(context)
        return AppCloseOutcome.Failed(
            if (ElizaAccessibilityService.isServiceRunning()) {
                "Voltei para a tela inicial. Diga o nome do app (ex: \"fechar YouTube\") para encerrar em definitivo."
            } else {
                "Voltei para a tela inicial. Para fechar aplicativos automaticamente por voz, ative \"Fechamento Automático de Apps ElizaAI\" na Acessibilidade."
            }
        )
    }

    fun openAppInfoForForceStop(context: Context, rawAppName: String): AppLaunchOutcome {
        val query = normalize(rawAppName)
        if (query.isBlank()) {
            return AppLaunchOutcome.Failed("Informe qual aplicativo deseja fechar.")
        }

        val resolved = resolveInstalledPackage(context, query)
            ?: return AppLaunchOutcome.NotInstalled(
                requestedName = rawAppName.trim(),
                fallbackUrl = "https://play.google.com/store/search?q=${
                    URLEncoder.encode(rawAppName.trim(), StandardCharsets.UTF_8.name())
                }&c=apps"
            )

        val (pkg, label) = resolved
        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$pkg")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (tryStartActivity(context, settingsIntent)) {
            AppLaunchOutcome.Launched(label)
        } else {
            AppLaunchOutcome.Failed("Não consegui abrir as informações de $label.")
        }
    }

    fun goToHomeScreen(context: Context): Boolean {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return tryStartActivity(context, homeIntent)
    }

    private fun killBackgroundProcessQuietly(context: Context, packageName: String) {
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.killBackgroundProcesses(packageName)
        }
    }

    private fun resolveInstalledPackage(context: Context, query: String): Pair<String, String>? {
        val pm = context.packageManager

        knownPackages.entries.firstOrNull { (alias, _) ->
            query == alias || query.contains(alias)
        }?.let { (alias, pkg) ->
            if (pm.getLaunchIntentForPackage(pkg) != null) {
                return pkg to alias.replaceFirstChar { it.uppercase() }
            }
        }

        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolvedApps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val match = resolvedApps
            .map { info ->
                val label = info.loadLabel(pm).toString()
                Triple(info, label, normalize(label))
            }
            .sortedBy { (_, _, normLabel) ->
                when {
                    normLabel == query -> 0
                    normLabel.startsWith(query) -> 1
                    normLabel.contains(query) -> 2
                    query.contains(normLabel) && normLabel.length >= 3 -> 3
                    else -> 4
                }
            }
            .firstOrNull { (_, _, normLabel) ->
                normLabel == query ||
                    normLabel.startsWith(query) ||
                    normLabel.contains(query) ||
                    (query.contains(normLabel) && normLabel.length >= 3)
            } ?: return null

        return match.first.activityInfo.packageName to match.second
    }

    private fun resolveSystemIntent(query: String): Pair<String, Intent>? {
        return when {
            query.contains("calculadora") -> "Calculadora" to Intent.makeMainSelectorActivity(
                Intent.ACTION_MAIN,
                Intent.CATEGORY_APP_CALCULATOR
            )

            query.contains("camera") || query.contains("foto") ->
                "Câmera" to Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)

            query.contains("wifi") || query.contains("wi-fi") ->
                "Configurações de Wi-Fi" to Intent(Settings.ACTION_WIFI_SETTINGS)

            query.contains("bluetooth") ->
                "Configurações de Bluetooth" to Intent(Settings.ACTION_BLUETOOTH_SETTINGS)

            query.contains("configura") || query.contains("ajustes") || query.contains("sistema") ->
                "Configurações" to Intent(Settings.ACTION_SETTINGS)

            query.contains("alarme") || query.contains("relogio") || query.contains("despertador") ->
                "Relógio e Alarmes" to Intent(AlarmClock.ACTION_SHOW_ALARMS)

            query.contains("calendario") || query.contains("agenda") ->
                "Calendário" to Intent.makeMainSelectorActivity(
                    Intent.ACTION_MAIN,
                    Intent.CATEGORY_APP_CALENDAR
                )

            query.contains("galeria") ->
                "Galeria" to Intent.makeMainSelectorActivity(
                    Intent.ACTION_MAIN,
                    Intent.CATEGORY_APP_GALLERY
                )

            query.contains("contatos") ->
                "Contatos" to Intent.makeMainSelectorActivity(
                    Intent.ACTION_MAIN,
                    Intent.CATEGORY_APP_CONTACTS
                )

            query.contains("telefone") || query.contains("discador") || query.contains("ligar") ->
                "Telefone" to Intent(Intent.ACTION_DIAL)

            query.contains("mensagem") || query.contains("sms") ->
                "Mensagens" to Intent.makeMainSelectorActivity(
                    Intent.ACTION_MAIN,
                    Intent.CATEGORY_APP_MESSAGING
                )

            query.contains("email") || query.contains("e-mail") ->
                "E-mail" to Intent.makeMainSelectorActivity(
                    Intent.ACTION_MAIN,
                    Intent.CATEGORY_APP_EMAIL
                )

            query.contains("musica") ->
                "Música" to Intent.makeMainSelectorActivity(
                    Intent.ACTION_MAIN,
                    Intent.CATEGORY_APP_MUSIC
                )

            query.contains("navegador") || query.contains("browser") ->
                "Navegador" to Intent.makeMainSelectorActivity(
                    Intent.ACTION_MAIN,
                    Intent.CATEGORY_APP_BROWSER
                )

            else -> null
        }?.let { (label, intent) ->
            label to intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun tryStartActivity(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.trim().lowercase(ptBrLocale), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("^(o|a|os|as|app|aplicativo)\\s+"), "")
            .trim()
    }
}
