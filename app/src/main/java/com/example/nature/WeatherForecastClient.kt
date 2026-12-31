package com.example.nature

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.example.location.LocationTrailStore
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class HourlyWeatherPoint(
    val isoTime: String,
    val hourLabel: String,
    val tempC: Double,
    val rainProbability: Int,
    val rainMm: Double,
    val weatherCode: Int,
)

data class DailyWeatherPoint(
    val isoDate: String,
    val dayLabel: String,
    val tempMaxC: Double,
    val tempMinC: Double,
    val rainProbabilityMax: Int,
    val rainSumMm: Double,
    val windMaxKmh: Double,
    val weatherCode: Int,
    val conditionKirundi: String,
)

data class WeatherForecastSnapshot(
    val locationName: String,
    val latitude: Double,
    val longitude: Double,
    val fetchedAtMs: Long,
    val currentTempC: Double,
    val apparentTempC: Double,
    val humidityPercent: Int,
    val windSpeedKmh: Double,
    val currentRainMm: Double,
    val currentWeatherCode: Int,
    val currentConditionKirundi: String,
    val hourly: List<HourlyWeatherPoint>,
    val daily: List<DailyWeatherPoint>,
    val rawJson: String = "",
)

data class WeatherCityResult(
    val name: String,
    val country: String,
    val admin1: String,
    val latitude: Double,
    val longitude: Double,
) {
    fun displayLabel(): String = buildString {
        append(name)
        if (admin1.isNotBlank() && !admin1.equals(name, ignoreCase = true)) {
            append(", $admin1")
        }
        if (country.isNotBlank()) {
            append(" ($country)")
        }
    }
}

data class WeatherChangeAlert(
    val signature: String,
    val title: String,
    val body: String,
    val isUrgentRainOrStorm: Boolean,
)

data class WeatherRainSummary(
    val headline: String,
    val detail: String,
    val isRainExpectedSoon: Boolean,
    val isStormRisk: Boolean,
    val nextRainDayLabel: String = "",
    val nextRainChance: Int = 0,
)

object WeatherForecastClient {

    private const val PREFS_NAME = "dolphin_weather_prefs"
    private const val KEY_CACHE_JSON = "last_weather_json"
    private const val KEY_CACHE_LOC_NAME = "last_weather_loc_name"
    private const val KEY_CACHE_LAT = "last_weather_lat"
    private const val KEY_CACHE_LNG = "last_weather_lng"
    private const val KEY_CACHE_AT_MS = "last_weather_fetched_ms"
    private const val KEY_ALERTS_ENABLED = "weather_alerts_enabled"
    private const val KEY_LAST_ALERT_SIG = "weather_last_alert_sig"
    private const val KEY_LAST_ALERT_MS = "weather_last_alert_ms"

    const val DEFAULT_CITY_NAME = "Bujumbura, Burundi"
    const val DEFAULT_LAT = -3.3822
    const val DEFAULT_LNG = 29.3644

    private const val ALERT_COOLDOWN_MS = 3L * 60L * 60L * 1000L

    fun isAlertsEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ALERTS_ENABLED, true)

    fun setAlertsEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALERTS_ENABLED, enabled)
            .apply()
    }

    fun saveSelectedLocation(context: Context, name: String, lat: Double, lng: Double) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CACHE_LOC_NAME, name.trim().ifBlank { DEFAULT_CITY_NAME })
            .putString(KEY_CACHE_LAT, lat.toString())
            .putString(KEY_CACHE_LNG, lng.toString())
            .apply()
    }

    fun loadSavedLocation(context: Context): Triple<String, Double, Double> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val name = prefs.getString(KEY_CACHE_LOC_NAME, DEFAULT_CITY_NAME).orEmpty().ifBlank { DEFAULT_CITY_NAME }
        val lat = prefs.getString(KEY_CACHE_LAT, null)?.toDoubleOrNull() ?: DEFAULT_LAT
        val lng = prefs.getString(KEY_CACHE_LNG, null)?.toDoubleOrNull() ?: DEFAULT_LNG
        return Triple(name, lat, lng)
    }

    fun loadCachedForecast(context: Context): WeatherForecastSnapshot? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CACHE_JSON, null).orEmpty()
        if (raw.isBlank()) return null
        val (name, lat, lng) = loadSavedLocation(context)
        val fetchedMs = prefs.getLong(KEY_CACHE_AT_MS, 0L)
        return runCatching {
            parseOpenMeteoJson(raw, name, lat, lng, fetchedMs)
        }.getOrNull()
    }

    private fun saveCachedForecast(context: Context, snapshot: WeatherForecastSnapshot) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CACHE_JSON, snapshot.rawJson)
            .putString(KEY_CACHE_LOC_NAME, snapshot.locationName)
            .putString(KEY_CACHE_LAT, snapshot.latitude.toString())
            .putString(KEY_CACHE_LNG, snapshot.longitude.toString())
            .putLong(KEY_CACHE_AT_MS, snapshot.fetchedAtMs)
            .apply()
    }

    fun shouldSendAlert(context: Context, signature: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastSig = prefs.getString(KEY_LAST_ALERT_SIG, "").orEmpty()
        val lastMs = prefs.getLong(KEY_LAST_ALERT_MS, 0L)
        if (signature == lastSig && (nowMs - lastMs) < ALERT_COOLDOWN_MS * 2) return false
        if ((nowMs - lastMs) < 45L * 60L * 1000L && signature.startsWith("shift:")) return false
        return true
    }

    fun markAlertSent(context: Context, signature: String, nowMs: Long = System.currentTimeMillis()) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_ALERT_SIG, signature)
            .putLong(KEY_LAST_ALERT_MS, nowMs)
            .apply()
    }

    @SuppressLint("MissingPermission")
    fun readBestDeviceGps(context: Context): Pair<Double, Double>? {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            val lm = context.getSystemService(LocationManager::class.java)
            if (lm != null) {
                val providers = listOfNotNull(
                    if (hasFine) LocationManager.GPS_PROVIDER else null,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER,
                )
                var best: Location? = null
                for (provider in providers) {
                    val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
                    if (best == null || loc.time > best.time) {
                        best = loc
                    }
                }
                if (best != null) {
                    return best.latitude to best.longitude
                }
            }
        }
        // Reuse last saved trail fix if user tracked GPS earlier
        LocationTrailStore.hydrate(context)
        val lastFix = LocationTrailStore.points.value.lastOrNull()
        if (lastFix != null) {
            return lastFix.lat to lastFix.lng
        }
        return null
    }

    suspend fun searchCities(query: String): Result<List<WeatherCityResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = query.trim()
            require(clean.length >= 2) { "Andika nibura indome 2 z'izina ry'igisagara." }
            val enc = URLEncoder.encode(clean, "UTF-8")
            val url = "https://geocoding-api.open-meteo.com/v1/search?name=$enc&count=8&language=fr&format=json"
            val body = httpGet(url)
            val root = JSONObject(body)
            val arr = root.optJSONArray("results") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isBlank()) continue
                    add(
                        WeatherCityResult(
                            name = name,
                            country = o.optString("country").trim(),
                            admin1 = o.optString("admin1").trim(),
                            latitude = o.optDouble("latitude", DEFAULT_LAT),
                            longitude = o.optDouble("longitude", DEFAULT_LNG),
                        )
                    )
                }
            }
        }
    }

    suspend fun fetchForecast(
        context: Context,
        latitude: Double,
        longitude: Double,
        locationName: String,
    ): Result<WeatherForecastSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val latStr = String.format(Locale.US, "%.4f", latitude)
            val lngStr = String.format(Locale.US, "%.4f", longitude)
            val url = "https://api.open-meteo.com/v1/forecast" +
                "?latitude=$latStr&longitude=$lngStr" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,rain,weather_code,wind_speed_10m" +
                "&hourly=temperature_2m,precipitation_probability,precipitation,weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,wind_speed_10m_max" +
                "&forecast_days=7&timezone=auto"
            val raw = httpGet(url)
            val nowMs = System.currentTimeMillis()
            val snapshot = parseOpenMeteoJson(
                rawJson = raw,
                locationName = locationName.trim().ifBlank { DEFAULT_CITY_NAME },
                latitude = latitude,
                longitude = longitude,
                fetchedAtMs = nowMs,
            )
            saveCachedForecast(context, snapshot)
            snapshot
        }
    }

    suspend fun refreshSavedOrGps(
        context: Context,
        preferGps: Boolean = false,
    ): Result<Pair<WeatherForecastSnapshot, WeatherForecastSnapshot?>> {
        val previous = loadCachedForecast(context)
        val (savedName, savedLat, savedLng) = loadSavedLocation(context)
        val gps = if (preferGps) readBestDeviceGps(context) else null
        val lat = gps?.first ?: savedLat
        val lng = gps?.second ?: savedLng
        val locName = if (gps != null) {
            if (abs(gps.first - savedLat) < 0.08 && abs(gps.second - savedLng) < 0.08) {
                savedName
            } else {
                String.format(Locale.US, "GPS (%.3f, %.3f)", gps.first, gps.second)
            }
        } else {
            savedName
        }
        return fetchForecast(context, lat, lng, locName).map { latest -> latest to previous }
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "DolphinAI/1.0 (Android Weather)")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Ikirere nticabonetse (HTTP $code).")
            }
            return body
        } finally {
            conn.disconnect()
        }
    }

    fun parseOpenMeteoJson(
        rawJson: String,
        locationName: String,
        latitude: Double,
        longitude: Double,
        fetchedAtMs: Long = System.currentTimeMillis(),
    ): WeatherForecastSnapshot {
        val root = JSONObject(rawJson)
        val current = root.optJSONObject("current") ?: JSONObject()
        val currentCode = current.optInt("weather_code", 0)
        val currentTimeIso = current.optString("time", "")

        val hourlyObj = root.optJSONObject("hourly")
        val hourlyTimes = hourlyObj?.optJSONArray("time")
        val hourlyTemps = hourlyObj?.optJSONArray("temperature_2m")
        val hourlyProbs = hourlyObj?.optJSONArray("precipitation_probability")
        val hourlyRain = hourlyObj?.optJSONArray("precipitation")
        val hourlyCodes = hourlyObj?.optJSONArray("weather_code")

        val allHours = mutableListOf<HourlyWeatherPoint>()
        if (hourlyTimes != null) {
            val startPrefix = currentTimeIso.take(13) // e.g. "2026-12-31T10"
            var startIdx = 0
            if (startPrefix.length == 13) {
                for (i in 0 until hourlyTimes.length()) {
                    if (hourlyTimes.optString(i).startsWith(startPrefix)) {
                        startIdx = i
                        break
                    }
                }
            }
            val endIdx = minOf(hourlyTimes.length(), startIdx + 24)
            for (i in startIdx until endIdx) {
                val iso = hourlyTimes.optString(i)
                val hhmm = iso.substringAfter('T', iso).take(5)
                allHours.add(
                    HourlyWeatherPoint(
                        isoTime = iso,
                        hourLabel = hhmm,
                        tempC = hourlyTemps?.optDouble(i, 0.0) ?: 0.0,
                        rainProbability = (hourlyProbs?.optInt(i, 0) ?: 0).coerceIn(0, 100),
                        rainMm = (hourlyRain?.optDouble(i, 0.0) ?: 0.0).coerceAtLeast(0.0),
                        weatherCode = hourlyCodes?.optInt(i, 0) ?: 0,
                    )
                )
            }
        }

        val dailyObj = root.optJSONObject("daily")
        val dailyDates = dailyObj?.optJSONArray("time")
        val dailyCodes = dailyObj?.optJSONArray("weather_code")
        val dailyMax = dailyObj?.optJSONArray("temperature_2m_max")
        val dailyMin = dailyObj?.optJSONArray("temperature_2m_min")
        val dailySum = dailyObj?.optJSONArray("precipitation_sum")
        val dailyProb = dailyObj?.optJSONArray("precipitation_probability_max")
        val dailyWind = dailyObj?.optJSONArray("wind_speed_10m_max")

        val days = mutableListOf<DailyWeatherPoint>()
        if (dailyDates != null) {
            for (i in 0 until dailyDates.length()) {
                val isoDate = dailyDates.optString(i)
                val code = dailyCodes?.optInt(i, 0) ?: 0
                days.add(
                    DailyWeatherPoint(
                        isoDate = isoDate,
                        dayLabel = formatDayLabelKirundi(isoDate, i),
                        tempMaxC = dailyMax?.optDouble(i, 0.0) ?: 0.0,
                        tempMinC = dailyMin?.optDouble(i, 0.0) ?: 0.0,
                        rainProbabilityMax = (dailyProb?.optInt(i, 0) ?: 0).coerceIn(0, 100),
                        rainSumMm = (dailySum?.optDouble(i, 0.0) ?: 0.0).coerceAtLeast(0.0),
                        windMaxKmh = (dailyWind?.optDouble(i, 0.0) ?: 0.0).coerceAtLeast(0.0),
                        weatherCode = code,
                        conditionKirundi = wmoCodeToKirundi(code),
                    )
                )
            }
        }

        return WeatherForecastSnapshot(
            locationName = locationName,
            latitude = latitude,
            longitude = longitude,
            fetchedAtMs = fetchedAtMs,
            currentTempC = current.optDouble("temperature_2m", 0.0),
            apparentTempC = current.optDouble("apparent_temperature", current.optDouble("temperature_2m", 0.0)),
            humidityPercent = current.optInt("relative_humidity_2m", 0).coerceIn(0, 100),
            windSpeedKmh = current.optDouble("wind_speed_10m", 0.0).coerceAtLeast(0.0),
            currentRainMm = current.optDouble("rain", current.optDouble("precipitation", 0.0)).coerceAtLeast(0.0),
            currentWeatherCode = currentCode,
            currentConditionKirundi = wmoCodeToKirundi(currentCode),
            hourly = allHours,
            daily = days,
            rawJson = rawJson,
        )
    }

    fun buildRainSummary(snapshot: WeatherForecastSnapshot): WeatherRainSummary {
        val next6h = snapshot.hourly.take(6)
        val stormSoon = next6h.any { it.weatherCode in 95..99 } || snapshot.currentWeatherCode in 95..99
        val rainingNow = snapshot.currentRainMm >= 0.2 || isRainCode(snapshot.currentWeatherCode)
        val firstRainHour = next6h.firstOrNull { it.rainProbability >= 50 || it.rainMm >= 0.3 || isRainCode(it.weatherCode) }
        val peak6hProb = next6h.maxOfOrNull { it.rainProbability } ?: 0

        if (rainingNow) {
            return WeatherRainSummary(
                headline = if (stormSoon) "Imvura n'inkuba iriko iragwa!" else "Imvura iriko iragwa ubu",
                detail = String.format(
                    Locale.US,
                    "Muri %s haragwa %.1f mm · Amahirwe yo gukomeza mu masaha 6: %d%%.",
                    snapshot.locationName,
                    snapshot.currentRainMm,
                    peak6hProb,
                ),
                isRainExpectedSoon = true,
                isStormRisk = stormSoon,
                nextRainDayLabel = "Ubu",
                nextRainChance = peak6hProb.coerceAtLeast(80),
            )
        }

        if (firstRainHour != null) {
            val idx = next6h.indexOf(firstRainHour)
            val whenText = if (idx == 0) "isaha ya ${firstRainHour.hourLabel}" else "isaha ya ${firstRainHour.hourLabel} (mu masaha ~$idx)"
            return WeatherRainSummary(
                headline = if (stormSoon) "Iburira: Inkuba n'imvura mu masaha make!" else "Imvura igomba kurwa vuba!",
                detail = String.format(
                    Locale.US,
                    "Byitezwe kuri %s (%d%%, ~%.1f mm) muri %s. Tegura umutaka!",
                    whenText,
                    firstRainHour.rainProbability,
                    firstRainHour.rainMm,
                    snapshot.locationName,
                ),
                isRainExpectedSoon = true,
                isStormRisk = stormSoon,
                nextRainDayLabel = firstRainHour.hourLabel,
                nextRainChance = firstRainHour.rainProbability,
            )
        }

        // Check upcoming days (including tomorrow and rest of the week)
        val upcomingRainDay = snapshot.daily.drop(1).firstOrNull {
            it.rainProbabilityMax >= 45 || it.rainSumMm >= 0.5 || isRainCode(it.weatherCode)
        }
        val todayRainDay = snapshot.daily.firstOrNull()
        if (todayRainDay != null && (todayRainDay.rainProbabilityMax >= 45 || todayRainDay.rainSumMm >= 0.5)) {
            return WeatherRainSummary(
                headline = "Imvura ishobora kurwa uyu musi",
                detail = String.format(
                    Locale.US,
                    "Amahirwe y'imvura uyu musi: %d%% (%.1f mm) · %s.",
                    todayRainDay.rainProbabilityMax,
                    todayRainDay.rainSumMm,
                    todayRainDay.conditionKirundi,
                ),
                isRainExpectedSoon = todayRainDay.rainProbabilityMax >= 60,
                isStormRisk = todayRainDay.weatherCode in 95..99,
                nextRainDayLabel = "Uyu musi",
                nextRainChance = todayRainDay.rainProbabilityMax,
            )
        }

        if (upcomingRainDay != null) {
            return WeatherRainSummary(
                headline = "Imvura izorwa ${upcomingRainDay.dayLabel}",
                detail = String.format(
                    Locale.US,
                    "Uyu musi hatekanye, ariko %s hitezwe imvura (%d%%, %.1f mm) — %s.",
                    upcomingRainDay.dayLabel,
                    upcomingRainDay.rainProbabilityMax,
                    upcomingRainDay.rainSumMm,
                    upcomingRainDay.conditionKirundi,
                ),
                isRainExpectedSoon = false,
                isStormRisk = upcomingRainDay.weatherCode in 95..99,
                nextRainDayLabel = upcomingRainDay.dayLabel,
                nextRainChance = upcomingRainDay.rainProbabilityMax,
            )
        }

        return WeatherRainSummary(
            headline = "Nta mvura yitezwe mu misi 7",
            detail = "Ikirere ciza kandi gifise umutekano muri ${snapshot.locationName}. Dolphin izoguma iraba ihinduka.",
            isRainExpectedSoon = false,
            isStormRisk = false,
        )
    }

    /**
     * Compares latest live weather with the previous snapshot to generate deduplicated alerts
     * for incoming rain, storms, significant temperature swings, or next-day forecast shifts.
     */
    fun detectWeatherChangeAlert(
        latest: WeatherForecastSnapshot,
        previous: WeatherForecastSnapshot?,
    ): WeatherChangeAlert? {
        val next3h = latest.hourly.take(3)
        val stormHour = next3h.firstOrNull { it.weatherCode in 95..99 }
        val rainHour = next3h.firstOrNull { it.rainProbability >= 55 || it.rainMm >= 0.4 }
        val dayKey = latest.daily.firstOrNull()?.isoDate.orEmpty()

        // 1. Storm alert (highest priority)
        if (stormHour != null || latest.currentWeatherCode in 95..99) {
            val h = stormHour?.hourLabel ?: "ubu"
            return WeatherChangeAlert(
                signature = "storm:$dayKey:$h",
                title = "Iburira ry'inkuba n'imvura · ${latest.locationName}",
                body = "Inkuba n'imvura nyinshi biteganyijwe $h (${stormHour?.rainProbability ?: 80}%). Ba maso kandi ugume ahantu hakingiye.",
                isUrgentRainOrStorm = true,
            )
        }

        // 2. Incoming rain in the next 3 hours
        if (rainHour != null) {
            return WeatherChangeAlert(
                signature = "rain_soon:$dayKey:${rainHour.hourLabel}",
                title = "Imvura igomba kurwa vuba · ${latest.locationName}",
                body = String.format(
                    Locale.US,
                    "Isaha ya %s hari amahirwe ya %d%% y'imvura (~%.1f mm). Kura ibintu hanze canke utegure umutaka!",
                    rainHour.hourLabel,
                    rainHour.rainProbability,
                    rainHour.rainMm,
                ),
                isUrgentRainOrStorm = true,
            )
        }

        // 3. Compare against previous cached snapshot for weather shifts
        if (previous != null) {
            val tempDelta = latest.currentTempC - previous.currentTempC
            if (abs(tempDelta) >= 4.0) {
                val direction = if (tempDelta > 0) "hashushe kurusha" else "hakonje kurusha"
                return WeatherChangeAlert(
                    signature = "shift:temp:$dayKey:${latest.currentTempC.toInt()}",
                    title = "Ihinduka ry'ibihe · ${latest.locationName}",
                    body = String.format(
                        Locale.US,
                        "Ubushyuhe bwahindutse (%+.1f°C): ubu ni %.0f°C ($direction mbere). %s.",
                        tempDelta,
                        latest.currentTempC,
                        latest.currentConditionKirundi,
                    ),
                    isUrgentRainOrStorm = false,
                )
            }

            val prevTomorrow = previous.daily.getOrNull(1)
            val newTomorrow = latest.daily.getOrNull(1)
            if (prevTomorrow != null && newTomorrow != null &&
                prevTomorrow.rainProbabilityMax < 45 &&
                newTomorrow.rainProbabilityMax >= 55
            ) {
                return WeatherChangeAlert(
                    signature = "shift:tomorrow_rain:${newTomorrow.isoDate}",
                    title = "Ejo hitezwe imvura! · ${latest.locationName}",
                    body = String.format(
                        Locale.US,
                        "Iteganyagihe rya ejo ryahindutse: amahirwe y'imvura ubu ni %d%% (%.1f mm) — %s.",
                        newTomorrow.rainProbabilityMax,
                        newTomorrow.rainSumMm,
                        newTomorrow.conditionKirundi,
                    ),
                    isUrgentRainOrStorm = false,
                )
            }
        }

        // 4. First-time alert for upcoming rain tomorrow when no previous snapshot existed
        val tomorrow = latest.daily.getOrNull(1)
        if (previous == null && tomorrow != null && tomorrow.rainProbabilityMax >= 60) {
            return WeatherChangeAlert(
                signature = "tomorrow_rain:${tomorrow.isoDate}",
                title = "Imvura ejo · ${latest.locationName}",
                body = String.format(
                    Locale.US,
                    "%s hitezwe imvura (%d%%, %.1f mm) — %s.",
                    tomorrow.dayLabel,
                    tomorrow.rainProbabilityMax,
                    tomorrow.rainSumMm,
                    tomorrow.conditionKirundi,
                ),
                isUrgentRainOrStorm = false,
            )
        }

        return null
    }

    fun isRainCode(code: Int): Boolean =
        code in 51..67 || code in 80..82 || code in 95..99

    fun wmoCodeToKirundi(code: Int): String = when (code) {
        0 -> "Izuba ryinshi (ikirere gikeye)"
        1 -> "Izuba n'ibicu bike cane"
        2 -> "Ibicu bike"
        3 -> "Ibicu vyinshi"
        45, 48 -> "Igihu / urume"
        51, 53, 55 -> "Umuvumba / akavura gake"
        56, 57 -> "Akavura gakanye"
        61 -> "Imvura nke"
        63 -> "Imvura yo hagati"
        65 -> "Imvura nyinshi"
        66, 67 -> "Imvura ikanye cane"
        71, 73, 75, 77, 85, 86 -> "Urubura / snow"
        80 -> "Imvura ihita vuba (nke)"
        81 -> "Imvura ihita vuba (yo hagati)"
        82 -> "Imvura nyinshi ihita vuba"
        95 -> "Imvura iriko iragwa n'inkuba"
        96, 99 -> "Inkuba n'urubura rukomeye!"
        else -> "Ihinduka ry'ikirere ($code)"
    }

    private fun formatDayLabelKirundi(isoDate: String, index: Int): String {
        if (index == 0) return "Uyu musi"
        if (index == 1) return "Ejo"
        return runCatching {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getDefault()
            }
            val d: Date = parser.parse(isoDate) ?: return@runCatching isoDate
            val dayCode = SimpleDateFormat("EEE", Locale.US).format(d)
            val dateNum = SimpleDateFormat("d/M", Locale.US).format(d)
            val krDay = when (dayCode.lowercase(Locale.US)) {
                "mon" -> "Kuwa 1"
                "tue" -> "Kuwa 2"
                "wed" -> "Kuwa 3"
                "thu" -> "Kuwa 4"
                "fri" -> "Kuwa 5"
                "sat" -> "Kuwa 6"
                "sun" -> "Ku Mungu"
                else -> dayCode
            }
            "$krDay $dateNum"
        }.getOrDefault(isoDate)
    }
}
