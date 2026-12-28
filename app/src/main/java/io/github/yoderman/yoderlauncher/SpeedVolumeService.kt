package io.github.yoderman.yoderlauncher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log

private const val PREFS = "speed_volume"
private const val LEVEL = "level"
private const val ADDED = "added" // Kept, so a boost cut off by a restart is still taken back.

/**
 * Turns the media volume up with GPS speed, as chosen under Audio > Sound. It is a service of its
 * own so that it carries on while another app is on the screen. Where the Yoder Volume app is
 * installed, that does this instead: it is only told what was chosen.
 */
class SpeedVolumeService : Service() {
    private lateinit var audio: AudioManager
    private lateinit var locations: LocationManager
    private lateinit var boost: Boost
    private val leveler = Leveler()
    private val handler = Handler(Looper.getMainLooper())
    private var listening = false

    // No speed for a long while: GPS is off or lost, and the car may well have stopped.
    private val lost = Runnable {
        leveler.forget()
        apply(0)
    }

    // Android 9 calls all of these, so none can be left to the newer SDK's default versions.
    private val listener = object : LocationListener {
        override fun onLocationChanged(fix: Location) = onFix(fix)
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}

        @Deprecated("Never called from Android 10 on")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        locations = getSystemService(LocationManager::class.java)
        boost = Boost(preferences(this).getInt(ADDED, 0))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android wants this within seconds of the start, even when stopping again straight after.
        startForeground(1, notification())
        if (ownLevel(this) == Leveler.Level.OFF || !mayLocate(this)) {
            apply(0)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!listening) {
            apply(0) // Takes back what an earlier run left behind.
            listen()
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission") // Checked by the caller.
    private fun listen() {
        if (LocationManager.GPS_PROVIDER !in locations.allProviders) return
        locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener)
        listening = true
    }

    private fun onFix(fix: Location) {
        if (!fix.hasSpeed()) return
        leveler.update(ownLevel(this), fix.speed * MPH, SystemClock.elapsedRealtime())
        apply(leveler.step)
        handler.removeCallbacks(lost)
        handler.postDelayed(lost, LOST_MILLIS)
    }

    private fun apply(step: Int) {
        try {
            val stream = AudioManager.STREAM_MUSIC
            val before = boost.added
            boost.volumeFor(step, audio.getStreamVolume(stream), audio.getStreamMaxVolume(stream))
                ?.let { audio.setStreamVolume(stream, it, 0) }
            if (boost.added != before) preferences(this).edit().putInt(ADDED, boost.added).apply()
        } catch (e: SecurityException) {
            Log.e("SpeedVolume", "Volume refused", e) // Do Not Disturb can do this.
        }
    }

    private fun notification(): Notification {
        val name = General.localized(this).getString(R.string.sound_levelizer)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(PREFS, name, NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MapActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, PREFS)
            .setSmallIcon(R.drawable.ic_sound)
            .setContentTitle(name)
            .setContentIntent(open)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(lost)
        locations.removeUpdates(listener)
        super.onDestroy()
    }

    companion object {
        private const val MPH = 2.23694f // From metres a second.
        private const val LOST_MILLIS = 120_000L
        private const val VOLUME_APP = "io.github.yoderman.yodervolume"

        private fun preferences(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        private fun mayLocate(context: Context) =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun level(context: Context): Leveler.Level {
            val name = preferences(context).getString(LEVEL, null)
            return Leveler.Level.entries.firstOrNull { it.name == name } ?: Leveler.Level.OFF
        }

        /** Tells Yoder Volume what is chosen. False when it isn't there to do the job. */
        private fun handOver(context: Context): Boolean {
            val message = Intent("$VOLUME_APP.SPEED_LEVEL")
                .setPackage(VOLUME_APP)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                .putExtra("level", level(context).name)
            if (context.packageManager.queryBroadcastReceivers(message, 0).isEmpty()) return false
            context.sendBroadcast(message)
            return true
        }

        /** The level for this app's own service, which stays off while Yoder Volume has the job. */
        private fun ownLevel(context: Context): Leveler.Level {
            val there = Intent("$VOLUME_APP.SPEED_LEVEL").setPackage(VOLUME_APP)
            val handled = context.packageManager.queryBroadcastReceivers(there, 0).isNotEmpty()
            return if (handled) Leveler.Level.OFF else level(context)
        }

        fun choose(context: Context, level: Leveler.Level) {
            preferences(context).edit().putString(LEVEL, level.name).apply()
            sync(context)
        }

        /** Starts or stops the service to match the setting. Call only while the app is on the screen. */
        fun sync(context: Context) {
            handOver(context)
            val on = ownLevel(context) != Leveler.Level.OFF && mayLocate(context)
            // When off, it still has to run once if some of the volume is its own.
            val service = Intent(context, SpeedVolumeService::class.java)
            if (on || preferences(context).getInt(ADDED, 0) > 0) {
                context.startForegroundService(service)
            } else {
                context.stopService(service)
            }
        }
    }
}
