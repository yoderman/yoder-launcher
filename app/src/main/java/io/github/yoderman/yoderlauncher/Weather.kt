package io.github.yoderman.yoderlauncher

import android.content.Context
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * The weather where the car is, from Open-Meteo (free for non-commercial use, data under CC BY 4.0).
 * The position is sent rounded to about a kilometre.
 */
object Weather {
    class Sky(val code: Int, val day: Boolean)

    class Current(
        val sky: Sky,
        val temperature: Int,
        val humidity: Int,
        val wind: Int,
        val windFrom: Int, // Degrees from north.
        val feelsLike: Int,
    )

    class Day(val date: String, val sky: Sky, val high: Int, val low: Int) // The date as yyyy-mm-dd.

    class Hour(val ahead: Int, val sky: Sky, val temperature: Int)

    class Report(
        val place: String?,
        val current: Current,
        val days: List<Day>,
        val hours: List<Hour>,
        val latitude: Double,
        val longitude: Double,
        val fahrenheit: Boolean,
        val language: String,
        val taken: Long, // SystemClock.elapsedRealtime when it arrived.
    )

    var report: Report? = null
        private set
    var failed = false
        private set

    private val watchers = mutableSetOf<() -> Unit>()

    /** [changed] is told on the main thread when [report] or [failed] changes. */
    fun watch(changed: () -> Unit) {
        watchers += changed
    }

    fun unwatch(changed: () -> Unit) {
        watchers -= changed
    }

    /** Brings back the last answer, so there is something to show before there is a network. */
    fun restore(context: Context) {
        if (report != null) return
        val saved = preferences(context)
        val answer = saved.getString(ANSWER, null) ?: return
        // How old it is by the wall clock, put on the clock that only goes forward.
        val age = (System.currentTimeMillis() - saved.getLong(SAVED_AT, 0)).coerceAtLeast(0)
        if (age > KEEP_MILLIS) return
        report = try {
            parse(
                JSONObject(answer), saved.getString(PLACE, null),
                saved.getFloat(LATITUDE, 0f).toDouble(), saved.getFloat(LONGITUDE, 0f).toDouble(),
                saved.getBoolean(FAHRENHEIT, true), saved.getString(LANGUAGE, null).orEmpty(),
                SystemClock.elapsedRealtime() - age,
            )
        } catch (e: JSONException) {
            null
        }
    }

    private fun preferences(context: Context) = context.getSharedPreferences("weather", Context.MODE_PRIVATE)

    private var loading = false
    private var triedAt = 0L
    private val main = Handler(Looper.getMainLooper())

    /** Fetches again if what there is has gone stale, or is for somewhere else or in other units. */
    fun refresh(context: Context, latitude: Double, longitude: Double) {
        val app = context.applicationContext
        val fahrenheit = General.temperature(app) == 1
        val language = General.languages[General.language(app)]
        val now = SystemClock.elapsedRealtime()
        val old = report
        val fresh = old != null && now - old.taken < STALE_MILLIS && old.fahrenheit == fahrenheit &&
            old.language == language && kotlin.math.abs(old.latitude - latitude) < MOVED &&
            kotlin.math.abs(old.longitude - longitude) < MOVED
        if (fresh || loading || (failed && now - triedAt < RETRY_MILLIS)) return
        loading = true
        triedAt = now
        thread(name = "weather") {
            val next = try {
                fetch(app, latitude, longitude, fahrenheit, language)
            } catch (e: Exception) { // No network, or an answer that isn't what was asked for.
                Log.i(TAG, "No weather: ${e.message}")
                null
            }
            main.post {
                loading = false
                failed = next == null
                if (next != null) report = next
                watchers.toList().forEach { it() }
            }
        }
    }

    private fun fetch(context: Context, latitude: Double, longitude: Double, fahrenheit: Boolean, language: String): Report {
        val at = String.format(Locale.US, "latitude=%.2f&longitude=%.2f", latitude, longitude)
        val url = "https://api.open-meteo.com/v1/forecast?$at" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,is_day," +
            "wind_speed_10m,wind_direction_10m" +
            "&hourly=temperature_2m,weather_code,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&temperature_unit=${if (fahrenheit) "fahrenheit" else "celsius"}" +
            "&wind_speed_unit=${if (fahrenheit) "mph" else "kmh"}" +
            "&timezone=auto&forecast_days=3&forecast_hours=13"
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        val json = try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }

        val place = placeName(context, latitude, longitude, language)
        val report = parse(json, place, latitude, longitude, fahrenheit, language, SystemClock.elapsedRealtime())
        preferences(context).edit()
            .putString(ANSWER, json.toString()).putString(PLACE, place)
            .putFloat(LATITUDE, latitude.toFloat()).putFloat(LONGITUDE, longitude.toFloat())
            .putBoolean(FAHRENHEIT, fahrenheit).putString(LANGUAGE, language)
            .putLong(SAVED_AT, System.currentTimeMillis())
            .apply()
        return report
    }

    private fun parse(
        json: JSONObject, place: String?, latitude: Double, longitude: Double,
        fahrenheit: Boolean, language: String, taken: Long,
    ): Report {
        val now = json.getJSONObject("current")
        val current = Current(
            Sky(now.getInt("weather_code"), now.getInt("is_day") == 1),
            now.getDouble("temperature_2m").roundToInt(),
            now.getDouble("relative_humidity_2m").roundToInt(),
            now.getDouble("wind_speed_10m").roundToInt(),
            now.getDouble("wind_direction_10m").roundToInt(),
            now.getDouble("apparent_temperature").roundToInt(),
        )
        val daily = json.getJSONObject("daily")
        val days = (0 until daily.getJSONArray("time").length()).map {
            Day(
                daily.getJSONArray("time").getString(it),
                Sky(daily.getJSONArray("weather_code").getInt(it), true),
                daily.getJSONArray("temperature_2m_max").getDouble(it).roundToInt(),
                daily.getJSONArray("temperature_2m_min").getDouble(it).roundToInt(),
            )
        }
        val hourly = json.getJSONObject("hourly")
        val hours = listOf(6, 12).filter { it < hourly.getJSONArray("time").length() }.map {
            Hour(
                it,
                Sky(hourly.getJSONArray("weather_code").getInt(it), hourly.getJSONArray("is_day").getInt(it) == 1),
                hourly.getJSONArray("temperature_2m").getDouble(it).roundToInt(),
            )
        }
        return Report(place, current, days, hours, latitude, longitude, fahrenheit, language, taken)
    }

    /** The town's name, where the unit has a service that knows it. */
    private fun placeName(context: Context, latitude: Double, longitude: Double, language: String): String? = try {
        if (!Geocoder.isPresent()) {
            null
        } else {
            @Suppress("DEPRECATION") // The replacement needs Android 13.
            val found = Geocoder(context, Locale(language)).getFromLocation(latitude, longitude, 1)?.firstOrNull()
            val town = found?.locality ?: found?.subAdminArea
            listOfNotNull(town, found?.adminArea).joinToString(", ").ifEmpty { null }
        }
    } catch (e: IOException) {
        null
    }

    private const val TAG = "Weather"
    private const val ANSWER = "answer"
    private const val PLACE = "place"
    private const val LATITUDE = "latitude"
    private const val LONGITUDE = "longitude"
    private const val FAHRENHEIT = "fahrenheit"
    private const val LANGUAGE = "language"
    private const val SAVED_AT = "saved_at"
    private const val KEEP_MILLIS = 12 * 60 * 60_000L // Older than this says nothing about now.
    private const val STALE_MILLIS = 15 * 60_000L
    private const val RETRY_MILLIS = 30_000L
    private const val TIMEOUT_MILLIS = 10_000
    private const val MOVED = 0.1 // Degrees, about ten kilometres.
}
