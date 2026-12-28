package io.github.yoderman.yoderlauncher

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.text.format.DateFormat
import android.widget.TextClock
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** The choices on Setup's General and Clock pages, kept between runs. */
object General {
    /** In the order Setup lists them. */
    val languages = listOf("en", "fr", "es")

    /** The Clock page's time zones. The first, null, follows the unit's own: its Auto Adjust switch. */
    val zones = listOf(
        R.string.value_auto to null,
        R.string.zone_eastern to "America/New_York",
        R.string.zone_central to "America/Chicago",
        R.string.zone_mountain to "America/Denver",
        R.string.zone_arizona to "America/Phoenix",
        R.string.zone_pacific to "America/Los_Angeles",
        R.string.zone_alaska to "America/Anchorage",
        R.string.zone_hawaii to "Pacific/Honolulu",
        R.string.zone_atlantic to "America/Halifax",
    )

    private fun preferences(context: Context) = context.getSharedPreferences("general", Context.MODE_PRIVATE)

    private fun put(context: Context, key: String, value: Int) = preferences(context).edit().putInt(key, value).apply()

    private fun put(context: Context, key: String, value: Boolean) =
        preferences(context).edit().putBoolean(key, value).apply()

    /** The chosen language, or before one is chosen the unit's, if it is one of ours. */
    fun language(context: Context): Int {
        val chosen = preferences(context).getString(LANGUAGE, null)
            ?: Resources.getSystem().configuration.locales[0].language
        return languages.indexOf(chosen).coerceAtLeast(0)
    }

    fun setLanguage(context: Context, index: Int) =
        preferences(context).edit().putString(LANGUAGE, languages[index]).apply()

    /** [context] with its words in the chosen language. */
    fun localized(context: Context): Context {
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(Locale(languages[language(context)]))
        return context.createConfigurationContext(configuration)
    }

    fun units(context: Context) = preferences(context).getInt(UNITS, 2) // MPG (US).

    fun setUnits(context: Context, index: Int) = put(context, UNITS, index)

    fun temperature(context: Context) = preferences(context).getInt(TEMPERATURE, 1) // Fahrenheit.

    fun setTemperature(context: Context, index: Int) = put(context, TEMPERATURE, index)

    fun keyboard(context: Context) = preferences(context).getInt(KEYBOARD, 0)

    fun setKeyboard(context: Context, index: Int) = put(context, KEYBOARD, index)

    fun beep(context: Context) = preferences(context).getBoolean(BEEP, false)

    fun setBeep(context: Context, on: Boolean) = put(context, BEEP, on)

    /** Whether menus slide and the map glides from one view to another. */
    fun animation(context: Context) = preferences(context).getBoolean(ANIMATION, true)

    fun setAnimation(context: Context, on: Boolean) = put(context, ANIMATION, on)

    /** Whether the map is blurred behind Home's cards and the map's buttons. */
    fun blur(context: Context) = preferences(context).getBoolean(BLUR, true)

    fun setBlur(context: Context, on: Boolean) = put(context, BLUR, on)

    fun hour24(context: Context) = preferences(context).getBoolean(HOUR_24, DateFormat.is24HourFormat(context))

    fun setHour24(context: Context, on: Boolean) = put(context, HOUR_24, on)

    /** What the title bar shows: 0 the time, 1 the date, 2 both. */
    fun titleBar(context: Context) = preferences(context).getInt(TITLE_BAR, 0)

    fun setTitleBar(context: Context, index: Int) = put(context, TITLE_BAR, index)

    fun zone(context: Context): Int {
        val chosen = preferences(context).getString(ZONE, null)
        return zones.indexOfFirst { it.second == chosen }.coerceAtLeast(0)
    }

    fun setZone(context: Context, index: Int) =
        preferences(context).edit().putString(ZONE, zones[index].second).apply()

    /** Whether a chosen zone moves its clocks for daylight saving. With the zone on Auto it always does. */
    fun daylight(context: Context) = preferences(context).getBoolean(DAYLIGHT, true)

    fun setDaylight(context: Context, on: Boolean) = put(context, DAYLIGHT, on)

    /** The zone for Yoder's clocks by name, or null to follow the unit's. */
    private fun zoneId(context: Context): String? {
        val id = zones[zone(context)].second ?: return null
        if (daylight(context)) return id
        // Standard time all year: the zone's offset on its own.
        val minutes = TimeZone.getTimeZone(id).rawOffset / 60_000
        val sign = if (minutes < 0) '-' else '+'
        return String.format(Locale.US, "GMT%c%02d:%02d", sign, abs(minutes) / 60, abs(minutes) % 60)
    }

    /** The zone Yoder's clocks show. */
    fun timeZone(context: Context): TimeZone =
        zoneId(context)?.let(TimeZone::getTimeZone) ?: TimeZone.getDefault()

    /** Makes [clock] show the chosen zone, as [format12] or [format24] according to the 24-hour switch. */
    fun apply(clock: TextClock, format12: String, format24: String) {
        val format = if (hour24(clock.context)) format24 else format12
        // The same both ways, so that the unit's own 24-hour setting doesn't decide.
        clock.format12Hour = format
        clock.format24Hour = format
        clock.timeZone = zoneId(clock.context) // Null follows the unit, as it changes.
    }

    private const val LANGUAGE = "language"
    private const val UNITS = "units"
    private const val TEMPERATURE = "temperature"
    private const val KEYBOARD = "keyboard"
    private const val BEEP = "beep"
    private const val ANIMATION = "animation"
    private const val BLUR = "map_blur"
    private const val HOUR_24 = "hour_24"
    private const val ZONE = "zone"
    private const val DAYLIGHT = "daylight"
    private const val TITLE_BAR = "title_bar"
}
