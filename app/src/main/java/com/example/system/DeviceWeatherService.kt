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
import kotlin.math.roundToInt

private const val TAG = "DeviceWeatherService"
private const val HTTP_TIMEOUT_MS = 9_000

sealed interface WeatherOutcome {
    data class Success(
        val summaryText: String,
        val locationLabel: String,
        val sourceUrl: String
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
                append("&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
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

            val temp = current.optDouble("temperature_2m", Double.NaN)
            val feelsLike = current.optDouble("apparent_temperature", Double.NaN)
            val humidity = current.optInt("relative_humidity_2m", -1)
            val wind = current.optDouble("wind_speed_10m", Double.NaN)
            val weatherCode = current.optInt("weather_code", -1)
            val condition = describeWmoCode(weatherCode)

            val daily = root.optJSONObject("daily")
            val maxTemps = daily?.optJSONArray("temperature_2m_max")
            val minTemps = daily?.optJSONArray("temperature_2m_min")
            val rainProbs = daily?.optJSONArray("precipitation_probability_max")
            val dailyCodes = daily?.optJSONArray("weather_code")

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
                }
                if (details.isNotEmpty()) {
                    append(" ")
                    append(details.joinToString(" e ").replaceFirstChar { it.uppercase(ptBrLocale) })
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
            }

            val encodedCity = URLEncoder.encode("clima ${coords.displayLabel}", StandardCharsets.UTF_8.name())
            WeatherOutcome.Success(
                summaryText = summary.trim(),
                locationLabel = coords.displayLabel,
                sourceUrl = "https://www.google.com/search?q=$encodedCity"
            )
        } catch (e: Exception) {
            Log.e(TAG, "Weather lookup failed", e)
            WeatherOutcome.Failure(
                "Não foi possível consultar o clima agora: ${e.localizedMessage ?: "verifique sua internet"}."
            )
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
