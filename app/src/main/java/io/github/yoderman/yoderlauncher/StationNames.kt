package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.cos
import kotlin.math.hypot

/**
 * What to call a radio station: the call letters the FCC lists for that frequency around here, the
 * name the station sends itself (RDS), or one the driver typed. Used from the main thread only.
 */
object StationNames {
    enum class Kind { CALL_LETTERS, OWN, CUSTOM }

    private class Transmitter(val call: String, val latitude: Double, val longitude: Double, val reach: Int)

    private const val PREFS = "station_names"
    private const val OWN = "own"
    private const val CUSTOM = "custom:"
    private const val LOCATION_MILLIS = 30_000L

    /** How far past its reach, in reaches, a station is still worth guessing. */
    private const val FARTHEST = 2.0

    private var transmitters: Map<Int, List<Transmitter>>? = null
    private var loading = false
    private var here: Location? = null
    private var lookedAt = -LOCATION_MILLIS

    /** Reads the list, off the main thread, and then calls [ready]. */
    fun load(context: Context, ready: () -> Unit) {
        if (transmitters != null || loading) return
        loading = true
        val assets = context.applicationContext.assets
        Thread {
            val found = HashMap<Int, MutableList<Transmitter>>()
            assets.open("us_stations.csv").bufferedReader().useLines { lines ->
                for (line in lines) {
                    val (khz, call, latitude, longitude, reach) = line.split(',')
                    found.getOrPut(khz.toInt()) { mutableListOf() }
                        .add(Transmitter(call, latitude.toDouble(), longitude.toDouble(), reach.toInt()))
                }
            }
            Handler(Looper.getMainLooper()).post {
                transmitters = found
                ready()
            }
        }.start()
    }

    /** The name to show for the station on [khz]; [own] is what the radio calls it, or empty. */
    fun name(context: Context, am: Boolean, khz: Int, own: String): String {
        val chosen = preferences(context).getString(key(am, khz), null)
        return when {
            chosen == OWN -> own
            chosen?.startsWith(CUSTOM) == true -> chosen.removePrefix(CUSTOM)
            else -> callLetters(context, khz) ?: own
        }
    }

    fun kind(context: Context, am: Boolean, khz: Int): Kind {
        val chosen = preferences(context).getString(key(am, khz), null)
        return when {
            chosen == OWN -> Kind.OWN
            chosen?.startsWith(CUSTOM) == true -> Kind.CUSTOM
            else -> Kind.CALL_LETTERS
        }
    }

    fun useCallLetters(context: Context, am: Boolean, khz: Int) =
        preferences(context).edit().remove(key(am, khz)).apply()

    fun useOwn(context: Context, am: Boolean, khz: Int) =
        preferences(context).edit().putString(key(am, khz), OWN).apply()

    fun useCustom(context: Context, am: Boolean, khz: Int, name: String) =
        preferences(context).edit().putString(key(am, khz), CUSTOM + name).apply()

    /** The likeliest station heard here on [khz]. Null away from the US or before a position is known. */
    @SuppressLint("MissingPermission") // Refused access is caught.
    fun callLetters(context: Context, khz: Int): String? {
        val candidates = transmitters?.get(khz) ?: return null
        val now = SystemClock.elapsedRealtime()
        if (now - lookedAt >= LOCATION_MILLIS) {
            lookedAt = now
            val manager = context.getSystemService(LocationManager::class.java)
            here = try {
                manager.getProviders(true).mapNotNull(manager::getLastKnownLocation).maxByOrNull { it.time } ?: here
            } catch (e: SecurityException) {
                here
            }
        }
        val at = here ?: return null
        // Flat earth is close enough over the distance a station carries.
        val narrowing = cos(Math.toRadians(at.latitude))
        fun reaches(it: Transmitter) =
            hypot(it.latitude - at.latitude, (it.longitude - at.longitude) * narrowing) * KM_PER_DEGREE / it.reach
        return candidates.minByOrNull(::reaches)?.takeIf { reaches(it) <= FARTHEST }?.call
    }

    private fun key(am: Boolean, khz: Int) = "${if (am) "am" else "fm"}_$khz"

    private fun preferences(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val KM_PER_DEGREE = 111.2
}
