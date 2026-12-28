package io.github.yoderman.yoderlauncher

import android.location.Location
import android.location.LocationManager
import android.os.SystemClock

/** How the car is moving, from the GPS fixes the screen is already getting. */
object Drive {
    private var speed = 0f // m/s
    private var bearing: Float? = null
    private var heardAt = 0L
    private var fixAltitude: Double? = null
    private var seaAltitude: Double? = null
    private var seaAt = 0L
    private var speedingUp = 0f
    private var turning = 0f

    fun onFix(fix: Location) {
        if (fix.provider != LocationManager.GPS_PROVIDER) return
        val now = SystemClock.elapsedRealtime()
        val since = (now - heardAt) / 1000f
        val next = if (fix.hasSpeed()) fix.speed else 0f
        val heading = if (fix.hasBearing() && next >= MOVING) fix.bearing else null
        val last = bearing
        if (since > 0.2f && since < STALE_MILLIS / 1000f) {
            speedingUp = (next - speed) / since
            turning = if (heading != null && last != null) {
                val turned = (heading - last + 540f) % 360f - 180f
                next * Math.toRadians(turned.toDouble()).toFloat() / since
            } else {
                0f
            }
        } else {
            speedingUp = 0f
            turning = 0f
        }
        speed = next
        bearing = heading
        heardAt = now
        fixAltitude = if (fix.hasAltitude()) fix.altitude else null
    }

    /**
     * A sentence from the GPS itself. Its GGA one gives the height above sea level, where Android 9's
     * fixes give it above the ellipsoid, which in Colorado is some 17 m off.
     */
    fun onNmea(sentence: String) {
        val fields = sentence.split(',')
        if (fields.size < 10 || !fields[0].endsWith("GGA") || fields[6] == "0") return
        seaAltitude = fields[9].toDoubleOrNull() ?: return
        seaAt = SystemClock.elapsedRealtime()
    }

    private fun fresh(at: Long, now: Long) = at != 0L && now - at < STALE_MILLIS

    /** m/s, or null without GPS. */
    fun speed() = speed.takeIf { fresh(heardAt, SystemClock.elapsedRealtime()) }

    /** Metres above sea level. */
    fun altitude(): Double? {
        val now = SystemClock.elapsedRealtime()
        if (fresh(seaAt, now)) return seaAltitude
        return fixAltitude.takeIf { fresh(heardAt, now) }
    }

    fun speedingUp() = if (speed() == null) 0f else speedingUp

    fun turning() = if (speed() == null) 0f else turning

    private const val MOVING = 2f
    private const val STALE_MILLIS = 4_000L
}
