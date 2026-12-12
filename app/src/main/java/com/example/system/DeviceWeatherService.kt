package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "DeviceWeatherService"
private const val HTTP_TIMEOUT_MS = 9_000

enum class WeatherAlertType {
    RAIN_COMING,
    STRONG_SUN_UV,
    EXTREME_HEAT,
    STORM_FLOOD,
    HIGH_WIND,
    NATURAL_DISASTER
}

enum class WeatherAlertSeverity {
    ADVISORY,
    WARNING,
    CRITICAL
}

data class WeatherAlertItem(
    val type: WeatherAlertType,
    val severity: WeatherAlertSeverity,
    val title: String,
    val message: String
)

data class HourlyForecastPoint(
    val timeIso: String,
    val precipitationProbability: Int,
    val precipitationMm: Double,
    val uvIndex: Double,
    val weatherCode: Int,
    val windGustsKmh: Double,
    val apparentTempC: Double
)

data class WeatherSafetyReport(
    val locationLabel: String,
    val alerts: List<WeatherAlertItem>,
    val summaryText: String,
    val sourceUrl: String
)

sealed interface WeatherOutcome {
    data class Success(
        val summaryText: String,
        val locationLabel: String,
        val sourceUrl: String,
        val alerts: List<WeatherAlertItem> = emptyList()
    ) : WeatherOutcome

    data class Failure(val message: String) : WeatherOutcome
}

private data class GeoCoordinates(
    val latitude: Double,
    val longitude: Double,
    val displayLabel: String
)

object DeviceWeatherService {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    fun hasLocationPermission(context: Context): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    suspend fun fetchSafetyAlerts(
        context: Context,
        requestedCity: String? = null
    ): WeatherSafetyReport? = withContext(Dispatchers.IO) {
        try {
            when (val outcome = fetchWeather(context, requestedCity, includeForecast = false)) {
                is WeatherOutcome.Success -> WeatherSafetyReport(
                    locationLabel = outcome.locationLabel,
                    alerts = outcome.alerts,
                    summaryText = if (outcome.alerts.isEmpty()) {
                        "Nenhum alerta de chuva forte, sol extremo ou desastre natural previsto nas próximas horas para ${outcome.locationLabel}."
                    } else {
                        outcome.alerts.joinToString("\n\n") { "${it.title}: ${it.message}" }
                    },
                    sourceUrl = outcome.sourceUrl
                )
                is WeatherOutcome.Failure -> null
            }
        } catch (e: Exception) {
            Log.w(TAG, "fetchSafetyAlerts failed", e)
            null
        }
    }

    suspend fun fetchWeather(
        context: Context,
        requestedCity: String?,
        includeForecast: Boolean
    ): WeatherOutcome = withContext(Dispatchers.IO) {
        try {
            val coords = if (!requestedCity.isNullOrBlank()) {
                geocodeCity(requestedCity)
                    ?: return@withContext WeatherOutcome.Failure(
                        "Não encontrei a cidade \"$requestedCity\" para consultar o clima."
                    )
            } else {
                resolveDeviceOrIpLocation(context)
                    ?: return@withContext WeatherOutcome.Failure(
                        "Não consegui identificar sua localização atual. Tente perguntar informando a cidade, como \"clima em São Paulo\"."
                    )
            }

            val forecastUrl = buildString {
                append("https://api.open-meteo.com/v1/forecast")
                append("?latitude=${coords.latitude}")
                append("&longitude=${coords.longitude}")
                append("&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,wind_speed_10m")
                append("&hourly=precipitation_probability,precipitation,uv_index,weather_code,wind_gusts_10m,apparent_temperature")
                append("&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max,wind_gusts_10m_max")
                append("&timezone=auto")
                append("&forecast_days=3")
            }

            val jsonText = httpGet(forecastUrl)
                ?: return@withContext WeatherOutcome.Failure(
                    "Não consegui acessar o serviço de previsão do tempo agora. Verifique sua conexão."
                )

            val root = JSONObject(jsonText)
            val current = root.optJSONObject("current")
                ?: return@withContext WeatherOutcome.Failure(
                    "Os dados do clima vieram incompletos no momento."
                )

            val currentTimeIso = current.optString("time")
            val temp = current.optDouble("temperature_2m", Double.NaN)
            val feelsLike = current.optDouble("apparent_temperature", Double.NaN)
            val currentPrecip = current.optDouble("precipitation", 0.0)
            val humidity = current.optInt("relative_humidity_2m", -1)
            val wind = current.optDouble("wind_speed_10m", Double.NaN)
            val weatherCode = current.optInt("weather_code", -1)
            val condition = describeWmoCode(weatherCode)

            val daily = root.optJSONObject("daily")
            val maxTemps = daily?.optJSONArray("temperature_2m_max")
            val minTemps = daily?.optJSONArray("temperature_2m_min")
            val rainProbs = daily?.optJSONArray("precipitation_probability_max")
            val dailyCodes = daily?.optJSONArray("weather_code")
            val todayUvMax = daily?.optJSONArray("uv_index_max")?.optDouble(0, Double.NaN) ?: Double.NaN

            val upcomingHours = parseUpcomingHourlyPoints(root.optJSONObject("hourly"), currentTimeIso, limitHours = 6)
            val seismicAlert = checkNearbyEarthquakes(coords.latitude, coords.longitude)
            val alerts = evaluateProactiveSafetyAlerts(
                locationLabel = coords.displayLabel,
                currentTempC = temp,
                currentFeelsLikeC = feelsLike,
                currentPrecipMm = currentPrecip,
                currentWeatherCode = weatherCode,
                todayUvMax = todayUvMax,
                upcomingHours = upcomingHours,
                extraDisasterAlert = seismicAlert
            )

            val summary = buildString {
                append("Em ${coords.displayLabel}, ")
                if (!temp.isNaN()) {
                    append("agora faz ${temp.roundToInt()}°C")
                } else {
                    append("o tempo agora está")
                }
                if (!feelsLike.isNaN() && feelsLike.roundToInt() != temp.roundToInt()) {
                    append(" (sensação térmica de ${feelsLike.roundToInt()}°C)")
                }
                append(", com $condition.")

                val details = buildList {
                    if (humidity >= 0) add("umidade de $humidity%")
                    if (!wind.isNaN()) add("vento a ${wind.roundToInt()} km/h")
                    if (!todayUvMax.isNaN()) add("índice UV máximo de ${todayUvMax.roundToInt()}")
                }
                if (details.isNotEmpty()) {
                    append(" ")
                    append(details.joinToString(", ").replaceFirstChar { it.uppercase(ptBrLocale) })
                    append(".")
                }

                if (maxTemps != null && minTemps != null && maxTemps.length() > 0 && minTemps.length() > 0) {
                    val todayMax = maxTemps.optDouble(0, Double.NaN)
                    val todayMin = minTemps.optDouble(0, Double.NaN)
                    val todayRain = rainProbs?.optInt(0, -1) ?: -1
                    if (!todayMin.isNaN() && !todayMax.isNaN()) {
                        append(" Hoje a mínima é de ${todayMin.roundToInt()}°C e máxima de ${todayMax.roundToInt()}°C")
                        if (todayRain >= 0) {
                            append(", com $todayRain% de chance de chuva")
                        }
                        append(".")
                    }
                }

                if (includeForecast && maxTemps != null && minTemps != null && maxTemps.length() > 1) {
                    val tomMax = maxTemps.optDouble(1, Double.NaN)
                    val tomMin = minTemps.optDouble(1, Double.NaN)
                    val tomRain = rainProbs?.optInt(1, -1) ?: -1
                    val tomCond = describeWmoCode(dailyCodes?.optInt(1, -1) ?: -1)
                    if (!tomMin.isNaN() && !tomMax.isNaN()) {
                        append(" Amanhã: $tomCond, entre ${tomMin.roundToInt()}°C e ${tomMax.roundToInt()}°C")
                        if (tomRain >= 0) {
                            append(" ($tomRain% de chance de chuva)")
                        }
                        append(".")
                    }
                }

                if (alerts.isNotEmpty()) {
                    append("\n\nAlertas preventivos:")
                    alerts.forEach { alert ->
                        append("\n• ${alert.title}: ${alert.message}")
                    }
                }
            }

            val encodedCity = URLEncoder.encode("clima ${coords.displayLabel}", StandardCharsets.UTF_8.name())
            WeatherOutcome.Success(
                summaryText = summary.trim(),
                locationLabel = coords.displayLabel,
                sourceUrl = "https://www.google.com/search?q=$encodedCity",
                alerts = alerts
            )
        } catch (e: Exception) {
            Log.e(TAG, "Weather lookup failed", e)
            WeatherOutcome.Failure(
                "Não foi possível consultar o clima agora: ${e.localizedMessage ?: "verifique sua internet"}."
            )
        }
    }

    internal fun evaluateProactiveSafetyAlerts(
        locationLabel: String,
        currentTempC: Double,
        currentFeelsLikeC: Double,
        currentPrecipMm: Double,
        currentWeatherCode: Int,
        todayUvMax: Double,
        upcomingHours: List<HourlyForecastPoint>,
        extraDisasterAlert: WeatherAlertItem? = null
    ): List<WeatherAlertItem> {
        val alerts = mutableListOf<WeatherAlertItem>()

        if (extraDisasterAlert != null) {
            alerts += extraDisasterAlert
        }

        // 1. Severe storms / thunderstorms / hail / heavy flood rain (current or next 6h)
        val stormCodes = setOf(65, 67, 82, 95, 96, 99)
        val stormHour = upcomingHours.firstOrNull { it.weatherCode in stormCodes || it.precipitationMm >= 8.0 }
        if (currentWeatherCode in stormCodes || stormHour != null) {
            val whenLabel = stormHour?.let { "por volta das ${formatHourLabel(it.timeIso)}" } ?: "neste momento"
            val condDesc = describeWmoCode(stormHour?.weatherCode ?: currentWeatherCode)
            alerts += WeatherAlertItem(
                type = WeatherAlertType.STORM_FLOOD,
                severity = WeatherAlertSeverity.CRITICAL,
                title = "Alerta de tempestade severa",
                message = "Previsão de $condDesc em $locationLabel $whenLabel. Evite áreas abertas, locais com risco de alagamento e desconecte aparelhos se houver raios."
            )
        } else {
            // 2. Advance rain warning before it starts pouring
            val rainHour = upcomingHours.firstOrNull {
                it.precipitationProbability >= 55 || it.precipitationMm >= 0.4 || it.weatherCode in setOf(51, 53, 55, 61, 63, 80, 81)
            }
            if (currentPrecipMm < 0.2 && rainHour != null) {
                val hourLabel = formatHourLabel(rainHour.timeIso)
                val probText = if (rainHour.precipitationProbability > 0) " (${rainHour.precipitationProbability}% de chance)" else ""
                alerts += WeatherAlertItem(
                    type = WeatherAlertType.RAIN_COMING,
                    severity = WeatherAlertSeverity.WARNING,
                    title = "Aviso antecipado de chuva",
                    message = "Vai chover em $locationLabel por volta das $hourLabel$probText. Leve guarda-chuva e planeje seu trajeto."
                )
            }
        }

        // 3. Strong sun / UV radiation warning
        val peakUvNextHours = upcomingHours.take(4).maxOfOrNull { it.uvIndex } ?: 0.0
        val effectiveUv = maxOf(peakUvNextHours, if (todayUvMax.isNaN()) 0.0 else todayUvMax)
        if (effectiveUv >= 6.0) {
            val levelLabel = when {
                effectiveUv >= 11.0 -> "extremo"
                effectiveUv >= 8.0 -> "muito alto"
                else -> "alto"
            }
            alerts += WeatherAlertItem(
                type = WeatherAlertType.STRONG_SUN_UV,
                severity = if (effectiveUv >= 8.0) WeatherAlertSeverity.WARNING else WeatherAlertSeverity.ADVISORY,
                title = "Sol forte (Índice UV $levelLabel)",
                message = "O sol está ou ficará muito forte em $locationLabel (índice UV ${effectiveUv.roundToInt()}). Cuide-se: use protetor solar, óculos escuros, hidrate-se e evite exposição prolongada entre 10h e 16h."
            )
        }

        // 4. Extreme heat or freezing cold
        val maxFeels = maxOf(
            if (currentFeelsLikeC.isNaN()) -99.0 else currentFeelsLikeC,
            upcomingHours.take(4).maxOfOrNull { it.apparentTempC } ?: -99.0
        )
        val effectiveHeat = maxOf(if (currentTempC.isNaN()) -99.0 else currentTempC, maxFeels)
        if (effectiveHeat >= 35.0) {
            alerts += WeatherAlertItem(
                type = WeatherAlertType.EXTREME_HEAT,
                severity = WeatherAlertSeverity.WARNING,
                title = "Calor intenso",
                message = "Sensação térmica próxima de ${effectiveHeat.roundToInt()}°C em $locationLabel. Beba bastante água e evite esforço físico sob o sol."
            )
        } else if (!currentTempC.isNaN() && currentTempC <= 5.0) {
            alerts += WeatherAlertItem(
                type = WeatherAlertType.NATURAL_DISASTER,
                severity = WeatherAlertSeverity.WARNING,
                title = "Frio intenso / risco de geada",
                message = "Temperatura baixa (${currentTempC.roundToInt()}°C) em $locationLabel. Agasalhe-se bem e proteja-se."
            )
        }

        // 5. Dangerous wind gusts
        val peakGust = upcomingHours.take(6).maxOfOrNull { it.windGustsKmh } ?: 0.0
        if (peakGust >= 55.0) {
            alerts += WeatherAlertItem(
                type = WeatherAlertType.HIGH_WIND,
                severity = if (peakGust >= 75.0) WeatherAlertSeverity.CRITICAL else WeatherAlertSeverity.WARNING,
                title = "Rajadas de vento fortes",
                message = "Rajadas previstas de até ${peakGust.roundToInt()} km/h em $locationLabel. Mantenha distância de árvores e redes elétricas."
            )
        }

        return alerts
    }

    private fun parseUpcomingHourlyPoints(
        hourly: JSONObject?,
        currentTimeIso: String,
        limitHours: Int
    ): List<HourlyForecastPoint> {
        if (hourly == null) return emptyList()
        val times = hourly.optJSONArray("time") ?: return emptyList()
        val probs = hourly.optJSONArray("precipitation_probability")
        val precips = hourly.optJSONArray("precipitation")
        val uvs = hourly.optJSONArray("uv_index")
        val codes = hourly.optJSONArray("weather_code")
        val gusts = hourly.optJSONArray("wind_gusts_10m")
        val feels = hourly.optJSONArray("apparent_temperature")

        val currentHourPrefix = currentTimeIso.take(13) // YYYY-MM-DDTHH
        var startIndex = 0
        if (currentHourPrefix.length == 13) {
            for (i in 0 until times.length()) {
                if (times.optString(i).startsWith(currentHourPrefix)) {
                    startIndex = i + 1
                    break
                }
            }
        }
        val endIndex = (startIndex + limitHours).coerceAtMost(times.length())
        val result = mutableListOf<HourlyForecastPoint>()
        for (i in startIndex until endIndex) {
            result += HourlyForecastPoint(
                timeIso = times.optString(i),
                precipitationProbability = probs?.optInt(i, 0) ?: 0,
                precipitationMm = precips?.optDouble(i, 0.0) ?: 0.0,
                uvIndex = uvs?.optDouble(i, 0.0) ?: 0.0,
                weatherCode = codes?.optInt(i, -1) ?: -1,
                windGustsKmh = gusts?.optDouble(i, 0.0) ?: 0.0,
                apparentTempC = feels?.optDouble(i, Double.NaN) ?: Double.NaN
            )
        }
        return result
    }

    private fun checkNearbyEarthquakes(lat: Double, lon: Double): WeatherAlertItem? {
        return try {
            val body = httpGet("https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/4.5_day.geojson")
                ?: return null
            val features = JSONObject(body).optJSONArray("features") ?: return null
            var closestDistKm = Double.MAX_VALUE
            var closestMag = 0.0
            var closestPlace = ""
            for (i in 0 until features.length()) {
                val feat = features.optJSONObject(i) ?: continue
                val props = feat.optJSONObject("properties") ?: continue
                val geom = feat.optJSONObject("geometry") ?: continue
                val coords = geom.optJSONArray("coordinates") ?: continue
                if (coords.length() < 2) continue
                val eqLon = coords.optDouble(0, Double.NaN)
                val eqLat = coords.optDouble(1, Double.NaN)
                if (eqLat.isNaN() || eqLon.isNaN()) continue
                val distKm = haversineKm(lat, lon, eqLat, eqLon)
                if (distKm <= 500.0 && distKm < closestDistKm) {
                    closestDistKm = distKm
                    closestMag = props.optDouble("mag", 0.0)
                    closestPlace = props.optString("place").ifBlank { "sua região" }
                }
            }
            if (closestDistKm <= 500.0 && closestMag >= 4.5) {
                WeatherAlertItem(
                    type = WeatherAlertType.NATURAL_DISASTER,
                    severity = WeatherAlertSeverity.CRITICAL,
                    title = "Alerta sísmico próximo (USGS)",
                    message = "Terremoto de magnitude ${String.format(Locale.US, "%.1f", closestMag)} registrado a cerca de ${closestDistKm.roundToInt()} km ($closestPlace). Siga orientações da Defesa Civil."
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    private fun formatHourLabel(isoTime: String): String {
        val tIdx = isoTime.indexOf('T')
        return if (tIdx >= 0 && isoTime.length >= tIdx + 6) {
            isoTime.substring(tIdx + 1, tIdx + 6).replace(':', 'h')
        } else {
            isoTime
        }
    }

    private fun geocodeCity(city: String): GeoCoordinates? {
        val encoded = URLEncoder.encode(city.trim(), StandardCharsets.UTF_8.name())
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=pt&format=json"
        val body = httpGet(url) ?: return null
        val json = JSONObject(body)
        val results = json.optJSONArray("results") ?: return null
        if (results.length() == 0) return null
        val first = results.getJSONObject(0)
        val lat = first.optDouble("latitude", Double.NaN)
        val lon = first.optDouble("longitude", Double.NaN)
        if (lat.isNaN() || lon.isNaN()) return null
        val name = first.optString("name").ifBlank { city }
        val admin1 = first.optString("admin1").takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) }
        val country = first.optString("country").takeIf { it.isNotBlank() }
        val label = listOfNotNull(name, admin1 ?: country).joinToString(", ")
        return GeoCoordinates(lat, lon, label)
    }

    @SuppressLint("MissingPermission")
    private fun resolveDeviceOrIpLocation(context: Context): GeoCoordinates? {
        if (hasLocationPermission(context)) {
            val location = getBestLastKnownLocation(context)
            if (location != null) {
                val cityLabel = reverseGeocodeLabel(context, location.latitude, location.longitude)
                    ?: "sua localização atual"
                return GeoCoordinates(location.latitude, location.longitude, cityLabel)
            }
        }
        return resolveLocationByIp()
    }

    @SuppressLint("MissingPermission")
    private fun getBestLastKnownLocation(context: Context): Location? {
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val providers = listOf(
                LocationManager.NETWORK_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            providers.mapNotNull { provider ->
                try {
                    if (lm.isProviderEnabled(provider)) {
                        lm.getLastKnownLocation(provider)
                    } else {
                        null
                    }
                } catch (_: Exception) {
                    null
                }
            }.maxByOrNull { it.time }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read LocationManager", e)
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun reverseGeocodeLabel(context: Context, lat: Double, lon: Double): String? {
        try {
            val geocoder = Geocoder(context, ptBrLocale)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                val list = geocoder.getFromLocation(lat, lon, 1)
                val addr = list?.firstOrNull()
                val city = addr?.locality ?: addr?.subAdminArea ?: addr?.adminArea
                if (!city.isNullOrBlank()) {
                    val state = addr?.adminArea?.takeIf { !it.equals(city, ignoreCase = true) }
                    return listOfNotNull(city, state).joinToString(", ")
                }
            }
        } catch (_: Exception) {
        }

        // Network fallback for clean city name on API 33+ or when Android Geocoder is unavailable
        return try {
            val body = httpGet(
                "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=$lat&longitude=$lon&localityLanguage=pt"
            ) ?: return null
            val json = JSONObject(body)
            val city = json.optString("city").ifBlank { json.optString("locality") }
            val state = json.optString("principalSubdivision").takeIf {
                it.isNotBlank() && !it.equals(city, ignoreCase = true)
            }
            if (city.isNotBlank()) listOfNotNull(city, state).joinToString(", ") else null
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveLocationByIp(): GeoCoordinates? {
        return try {
            val body = httpGet("https://ipwho.is/") ?: return null
            val json = JSONObject(body)
            if (!json.optBoolean("success", true)) return null
            val lat = json.optDouble("latitude", Double.NaN)
            val lon = json.optDouble("longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) return null
            val city = json.optString("city").ifBlank { "sua região" }
            val region = json.optString("region").takeIf { it.isNotBlank() && !it.equals(city, ignoreCase = true) }
            val label = listOfNotNull(city, region).joinToString(", ")
            GeoCoordinates(lat, lon, label)
        } catch (e: Exception) {
            Log.w(TAG, "IP geolocation fallback failed", e)
            null
        }
    }

    internal fun describeWmoCode(code: Int): String = when (code) {
        0 -> "céu limpo"
        1 -> "predominantemente limpo"
        2 -> "parcialmente nublado"
        3 -> "céu nublado"
        45, 48 -> "neblina"
        51, 53, 55 -> "chuvisco"
        56, 57 -> "chuvisco gelado"
        61 -> "chuva leve"
        63 -> "chuva moderada"
        65 -> "chuva forte"
        66, 67 -> "chuva congelante"
        71, 73, 75, 77 -> "neve"
        80 -> "pancadas de chuva leves"
        81 -> "pancadas de chuva moderadas"
        82 -> "pancadas de chuva fortes"
        85, 86 -> "pancadas de neve"
        95 -> "trovoada"
        96, 99 -> "tempestade com granizo"
        else -> "condição variável"
    }

    private fun httpGet(urlString: String): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = HTTP_TIMEOUT_MS
            readTimeout = HTTP_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ElizaAI-Android/1.0")
        }
        return try {
            if (conn.responseCode in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use {
                    it.readText()
                }
            } else {
                Log.w(TAG, "HTTP ${conn.responseCode} for $urlString")
                null
            }
        } finally {
            conn.disconnect()
        }
    }
}
