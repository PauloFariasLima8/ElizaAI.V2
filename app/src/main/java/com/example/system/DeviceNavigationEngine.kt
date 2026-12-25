package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private const val TAG = "DeviceNavigationEngine"
private const val NAV_TIMEOUT_MS = 9_500

data class NavigationStep(
    val instructionPt: String,
    val streetName: String,
    val distanceMeters: Double,
    val durationSeconds: Double
) {
    val formattedDistance: String
        get() = DeviceNavigationEngine.formatDistancePt(distanceMeters)

    val formattedDuration: String
        get() = DeviceNavigationEngine.formatDurationPt(durationSeconds)
}

data class NavigationRoutePlan(
    val destinationName: String,
    val originLabel: String,
    val travelMode: String,
    val totalDistanceText: String,
    val totalDurationText: String,
    val steps: List<NavigationStep>,
    val currentStepIndex: Int = 0,
    val externalMapsUrl: String
) {
    val currentStep: NavigationStep?
        get() = steps.getOrNull(currentStepIndex)

    val isFoot: Boolean
        get() = travelMode == "foot"
}

sealed interface NavigationOutcome {
    data class Success(val route: NavigationRoutePlan) : NavigationOutcome
    data class Failure(
        val message: String,
        val fallbackMapsUrl: String? = null
    ) : NavigationOutcome
}

private data class NavGeoPoint(
    val latitude: Double,
    val longitude: Double,
    val label: String
)

object DeviceNavigationEngine {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    fun hasFineOrCoarseLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    suspend fun calculateRoute(
        context: Context,
        destinationQuery: String,
        travelMode: String = "driving"
    ): NavigationOutcome = withContext(Dispatchers.IO) {
        val cleanDest = destinationQuery.trim()
        if (cleanDest.isEmpty()) {
            return@withContext NavigationOutcome.Failure("Informe o destino para calcular a rota.")
        }

        val fallbackUrl = buildGoogleMapsDirectionUrl(cleanDest, travelMode)
        val origin = resolveCurrentOrigin(context)
            ?: return@withContext NavigationOutcome.Failure(
                message = "Não consegui obter sua localização atual pelo GPS ou rede. Ative o GPS ou abra no Google Maps.",
                fallbackMapsUrl = fallbackUrl
            )

        val destPoint = geocodeDestination(cleanDest, origin)
            ?: return@withContext NavigationOutcome.Failure(
                message = "Não encontrei o endereço \"$cleanDest\" no mapa. Posso tentar abrir diretamente no Google Maps.",
                fallbackMapsUrl = fallbackUrl
            )

        val profile = if (travelMode == "foot") "foot" else "driving"
        val osrmUrl = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/%s/%.6f,%.6f;%.6f,%.6f?overview=false&steps=true",
            profile,
            origin.longitude,
            origin.latitude,
            destPoint.longitude,
            destPoint.latitude
        )

        val rawOsrm = try {
            httpGet(osrmUrl)
        } catch (e: Exception) {
            Log.w(TAG, "OSRM route request failed", e)
            null
        }

        if (rawOsrm.isNullOrBlank()) {
            return@withContext NavigationOutcome.Failure(
                message = "O serviço de rotas está indisponível no momento. Você pode abrir a navegação direto no Google Maps.",
                fallbackMapsUrl = fallbackUrl
            )
        }

        val route = parseOsrmRouteJson(
            json = rawOsrm,
            destinationName = destPoint.label,
            originLabel = origin.label,
            travelMode = profile,
            externalMapsUrl = fallbackUrl
        ) ?: return@withContext NavigationOutcome.Failure(
            message = "Não foi possível traçar o trajeto passo a passo para \"$cleanDest\". Tente abrir no Google Maps.",
            fallbackMapsUrl = fallbackUrl
        )

        NavigationOutcome.Success(route)
    }

    fun buildGoogleMapsDirectionUrl(destination: String, travelMode: String = "driving"): String {
        val encoded = Uri.encode(destination.trim())
        val mode = if (travelMode == "foot") "walking" else "driving"
        return "https://www.google.com/maps/dir/?api=1&destination=$encoded&travelmode=$mode"
    }

    internal fun parseOsrmRouteJson(
        json: String,
        destinationName: String,
        originLabel: String,
        travelMode: String,
        externalMapsUrl: String = buildGoogleMapsDirectionUrl(destinationName, travelMode)
    ): NavigationRoutePlan? {
        return try {
            val root = JSONObject(json)
            if (root.optString("code") != "Ok") return null
            val routes = root.optJSONArray("routes") ?: return null
            if (routes.length() == 0) return null
            val firstRoute = routes.getJSONObject(0)
            val totalDistMeters = firstRoute.optDouble("distance", 0.0)
            val totalDurSeconds = firstRoute.optDouble("duration", 0.0)
            val legs = firstRoute.optJSONArray("legs") ?: return null

            val parsedSteps = mutableListOf<NavigationStep>()
            for (l in 0 until legs.length()) {
                val leg = legs.optJSONObject(l) ?: continue
                val stepsArr = leg.optJSONArray("steps") ?: continue
                for (s in 0 until stepsArr.length()) {
                    val stepObj = stepsArr.optJSONObject(s) ?: continue
                    val dist = stepObj.optDouble("distance", 0.0)
                    val dur = stepObj.optDouble("duration", 0.0)
                    val street = stepObj.optString("name").trim()
                    val maneuver = stepObj.optJSONObject("maneuver")
                    val type = maneuver?.optString("type").orEmpty()
                    val modifier = maneuver?.optString("modifier").orEmpty()
                    val exitNum = maneuver?.optInt("exit", 0) ?: 0
                    val instruction = formatManeuverPt(
                        type = type,
                        modifier = modifier,
                        streetName = street,
                        distanceMeters = dist,
                        exitNumber = exitNum
                    )
                    parsedSteps += NavigationStep(
                        instructionPt = instruction,
                        streetName = street,
                        distanceMeters = dist,
                        durationSeconds = dur
                    )
                }
            }

            if (parsedSteps.isEmpty()) return null

            NavigationRoutePlan(
                destinationName = destinationName,
                originLabel = originLabel,
                travelMode = travelMode,
                totalDistanceText = formatDistancePt(totalDistMeters),
                totalDurationText = formatDurationPt(totalDurSeconds),
                steps = parsedSteps,
                currentStepIndex = 0,
                externalMapsUrl = externalMapsUrl
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse OSRM JSON", e)
            null
        }
    }

    internal fun formatManeuverPt(
        type: String,
        modifier: String,
        streetName: String,
        distanceMeters: Double,
        exitNumber: Int = 0
    ): String {
        val streetPhrase = if (streetName.isNotBlank()) " na $streetName" else ""
        val intoStreetPhrase = if (streetName.isNotBlank()) " em direção a $streetName" else ""
        val modPt = when (modifier.lowercase(Locale.US)) {
            "left" -> "à esquerda"
            "slight left" -> "levemente à esquerda"
            "sharp left" -> "fechado à esquerda"
            "right" -> "à direita"
            "slight right" -> "levemente à direita"
            "sharp right" -> "fechado à direita"
            "uturn" -> "fazendo o retorno"
            "straight" -> "em frente"
            else -> ""
        }

        val actionText = when (type.lowercase(Locale.US)) {
            "depart" -> {
                if (streetName.isNotBlank()) "Siga pela $streetName" else "Inicie o trajeto"
            }
            "arrive" -> "Você chegou ao seu destino"
            "turn", "end of road" -> {
                if (modPt == "em frente") {
                    "Siga em frente$streetPhrase"
                } else if (modPt == "fazendo o retorno") {
                    "Faça o retorno$streetPhrase"
                } else if (modPt.isNotBlank()) {
                    "Vire $modPt$streetPhrase"
                } else {
                    "Continue$streetPhrase"
                }
            }
            "fork" -> {
                if (modPt.isNotBlank()) "Na bifurcação, mantenha-se $modPt$streetPhrase" else "Siga na bifurcação$streetPhrase"
            }
            "merge" -> "Entre na via$streetPhrase"
            "on ramp", "off ramp" -> {
                if (modPt.isNotBlank()) "Pegue a saída $modPt$intoStreetPhrase" else "Pegue o acesso$intoStreetPhrase"
            }
            "roundabout", "rotary" -> {
                val exitTxt = if (exitNumber > 0) " pela ${exitNumber}ª saída" else ""
                "Na rotatória, entre$exitTxt$streetPhrase"
            }
            "new name", "continue" -> {
                if (modPt == "em frente" || modPt.isBlank()) {
                    "Continue$streetPhrase"
                } else {
                    "Continue $modPt$streetPhrase"
                }
            }
            else -> {
                if (modPt.isNotBlank()) "Siga $modPt$streetPhrase" else "Siga$streetPhrase"
            }
        }

        return if (type.equals("arrive", ignoreCase = true) || distanceMeters < 5.0) {
            actionText
        } else {
            "$actionText (${formatDistancePt(distanceMeters)})"
        }
    }

    fun formatDistancePt(meters: Double): String {
        return if (meters >= 1000.0) {
            val km = meters / 1000.0
            if (km >= 10.0) {
                "${km.roundToInt()} km"
            } else {
                String.format(ptBrLocale, "%.1f km", km)
            }
        } else {
            val rounded = ((meters / 10.0).roundToInt() * 10).coerceAtLeast(10)
            "$rounded m"
        }
    }

    fun formatDurationPt(seconds: Double): String {
        val totalMinutes = (seconds / 60.0).roundToInt().coerceAtLeast(1)
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return when {
            hours > 0 && mins > 0 -> "${hours}h ${mins}min"
            hours > 0 -> "${hours}h"
            else -> "$mins min"
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun resolveCurrentOrigin(context: Context): NavGeoPoint? {
        if (hasFineOrCoarseLocationPermission(context)) {
            val bestLast = getBestLastKnownLocation(context)
            val nowMs = System.currentTimeMillis()
            val freshEnough = bestLast != null && (nowMs - bestLast.time) <= 10 * 60_000L
            val resolvedLoc = if (freshEnough) {
                bestLast
            } else {
                requestSingleLocationUpdate(context) ?: bestLast
            }
            if (resolvedLoc != null) {
                val label = reverseGeocodeLabel(context, resolvedLoc.latitude, resolvedLoc.longitude)
                    ?: "Sua localização atual (GPS)"
                return NavGeoPoint(resolvedLoc.latitude, resolvedLoc.longitude, label)
            }
        }
        return resolveIpOrigin()
    }

    @SuppressLint("MissingPermission")
    private fun getBestLastKnownLocation(context: Context): Location? {
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            providers.mapNotNull { provider ->
                try {
                    if (lm.isProviderEnabled(provider)) lm.getLastKnownLocation(provider) else null
                } catch (_: Exception) {
                    null
                }
            }.maxByOrNull { it.time }
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleLocationUpdate(context: Context): Location? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> return null
        }

        return withTimeoutOrNull(3_200L) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                suspendCancellableCoroutine { cont ->
                    val cancellationSignal = android.os.CancellationSignal()
                    cont.invokeOnCancellation { cancellationSignal.cancel() }
                    try {
                        lm.getCurrentLocation(
                            provider,
                            cancellationSignal,
                            ContextCompat.getMainExecutor(context)
                        ) { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            } else {
                suspendCancellableCoroutine { cont ->
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            runCatching { lm.removeUpdates(this) }
                            if (cont.isActive) cont.resume(location)
                        }
                        @Deprecated("Deprecated in Android API 29")
                        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                    }
                    cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
                    try {
                        @Suppress("DEPRECATION")
                        lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun reverseGeocodeLabel(context: Context, lat: Double, lon: Double): String? {
        return try {
            if (!Geocoder.isPresent()) return null
            val geocoder = Geocoder(context, ptBrLocale)
            val list = geocoder.getFromLocation(lat, lon, 1)
            val addr = list?.firstOrNull() ?: return null
            val street = addr.thoroughfare?.takeIf { it.isNotBlank() }
            val city = addr.locality ?: addr.subAdminArea ?: addr.adminArea
            listOfNotNull(street, city).joinToString(", ").ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveIpOrigin(): NavGeoPoint? {
        return try {
            val body = httpGet("https://ipwho.is/") ?: return null
            val json = JSONObject(body)
            if (!json.optBoolean("success", false)) return null
            val lat = json.optDouble("latitude", Double.NaN)
            val lon = json.optDouble("longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) return null
            val city = json.optString("city").ifBlank { "Localização aproximada" }
            NavGeoPoint(lat, lon, "$city (aproximada)")
        } catch (_: Exception) {
            null
        }
    }

    private fun geocodeDestination(query: String, biasOrigin: NavGeoPoint?): NavGeoPoint? {
        return try {
            val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
            val viewBox = if (biasOrigin != null) {
                val minLon = biasOrigin.longitude - 1.2
                val maxLon = biasOrigin.longitude + 1.2
                val minLat = biasOrigin.latitude - 1.2
                val maxLat = biasOrigin.latitude + 1.2
                String.format(Locale.US, "&viewbox=%.4f,%.4f,%.4f,%.4f", minLon, maxLat, maxLon, minLat)
            } else {
                ""
            }
            val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=3&accept-language=pt-BR$viewBox&q=$encoded"
            val raw = httpGet(url) ?: return null
            val arr = JSONArray(raw)
            if (arr.length() == 0) return null
            val first = arr.getJSONObject(0)
            val lat = first.optString("lat").toDoubleOrNull() ?: return null
            val lon = first.optString("lon").toDoubleOrNull() ?: return null
            val shortName = first.optString("name").ifBlank {
                first.optString("display_name").substringBefore(',').ifBlank { query }
            }
            NavGeoPoint(lat, lon, shortName)
        } catch (e: Exception) {
            Log.w(TAG, "Nominatim geocode failed for $query", e)
            null
        }
    }

    private fun httpGet(urlString: String): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = NAV_TIMEOUT_MS
            readTimeout = NAV_TIMEOUT_MS
            setRequestProperty("User-Agent", "ElizaAI-Android/1.0")
        }
        return try {
            if (conn.responseCode in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }
}
