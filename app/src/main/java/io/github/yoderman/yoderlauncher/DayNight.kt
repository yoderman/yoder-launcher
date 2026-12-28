package io.github.yoderman.yoderlauncher

import android.content.Context
import android.content.res.Configuration
import android.location.Location
import android.provider.Settings
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Whether it is night, for Auto Day/Night. The unit's own day/night switch is followed once Android's
 * night mode has been seen both on and off, which shows that something drives it. Until then it is
 * worked out from sunset and sunrise where the car last was.
 */
object DayNight {
    /** Null when there is nothing to go by yet: no position has ever been found. */
    fun isNight(context: Context): Boolean? {
        val flag = androidNight(context)
        if (followsUnit(context)) return flag
        val preferences = preferences(context)
        if (!preferences.contains(LATITUDE)) return null
        return sunElevation(
            preferences.getFloat(LATITUDE, 0f).toDouble(),
            preferences.getFloat(LONGITUDE, 0f).toDouble(),
            System.currentTimeMillis(),
        ) < HORIZON
    }

    fun androidNight(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    fun followsUnit(context: Context) =
        preferences(context).run { getBoolean(SEEN_DAY, false) && getBoolean(SEEN_NIGHT, false) }

    /** Notes what Android's night mode is now. */
    fun observe(context: Context) {
        val key = if (androidNight(context)) SEEN_NIGHT else SEEN_DAY
        val preferences = preferences(context)
        if (!preferences.getBoolean(key, false)) preferences.edit().putBoolean(key, true).apply()
    }

    /** Keeps the position, roughly, for the next start before GPS has found one. */
    fun remember(context: Context, fix: Location) {
        val preferences = preferences(context)
        val latitude = fix.latitude.toFloat()
        val longitude = fix.longitude.toFloat()
        if (preferences.contains(LATITUDE) &&
            kotlin.math.abs(preferences.getFloat(LATITUDE, 0f) - latitude) < 0.2f &&
            kotlin.math.abs(preferences.getFloat(LONGITUDE, 0f) - longitude) < 0.2f
        ) {
            return
        }
        preferences.edit().putFloat(LATITUDE, latitude).putFloat(LONGITUDE, longitude).apply()
    }

    /** Where [remember] last put the car, as latitude and longitude. */
    fun lastPosition(context: Context): Pair<Double, Double>? {
        val preferences = preferences(context)
        if (!preferences.contains(LATITUDE)) return null
        return preferences.getFloat(LATITUDE, 0f).toDouble() to preferences.getFloat(LONGITUDE, 0f).toDouble()
    }

    /** The sun's height above the horizon in degrees, to within a fraction of a degree. */
    private fun sunElevation(latitude: Double, longitude: Double, millis: Long): Double {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
        val hours = utc.get(Calendar.HOUR_OF_DAY) + utc.get(Calendar.MINUTE) / 60.0
        val year = 2 * PI / 365 * (utc.get(Calendar.DAY_OF_YEAR) - 1 + (hours - 12) / 24)
        val declination = 0.006918 - 0.399912 * cos(year) + 0.070257 * sin(year) -
            0.006758 * cos(2 * year) + 0.000907 * sin(2 * year)
        // Minutes by which the sundial is ahead of the clock.
        val equation = 229.18 * (0.000075 + 0.001868 * cos(year) - 0.032077 * sin(year) -
            0.014615 * cos(2 * year) - 0.040849 * sin(2 * year))
        val hourAngle = Math.toRadians((hours * 60 + equation + 4 * longitude) / 4 - 180)
        val at = Math.toRadians(latitude)
        val zenith = acos(sin(at) * sin(declination) + cos(at) * cos(declination) * cos(hourAngle))
        return Math.toDegrees(PI / 2 - zenith)
    }

    private fun preferences(context: Context) = context.getSharedPreferences("day_night", Context.MODE_PRIVATE)

    // Sunrise and sunset are when the sun's upper edge crosses the horizon.
    private const val HORIZON = -0.833
    private const val SEEN_DAY = "seen_day"
    private const val SEEN_NIGHT = "seen_night"
    private const val LATITUDE = "latitude"
    private const val LONGITUDE = "longitude"
}

/** The screen's brightness, in [STEPS] steps. Changing it needs the Modify system settings permission. */
object Brightness {
    const val STEPS = 10
    private const val FULL = 255

    fun allowed(context: Context) = Settings.System.canWrite(context)

    fun level(context: Context) =
        (Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, FULL) * STEPS / FULL.toFloat())
            .roundToInt().coerceIn(0, STEPS)

    /** False if it isn't allowed. */
    fun set(context: Context, level: Int): Boolean {
        if (!allowed(context)) return false
        val resolver = context.contentResolver
        // Android's own automatic brightness would undo the change.
        Settings.System.putInt(
            resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        )
        return Settings.System.putInt(
            resolver, Settings.System.SCREEN_BRIGHTNESS, level.coerceIn(0, STEPS) * FULL / STEPS,
        )
    }
}
