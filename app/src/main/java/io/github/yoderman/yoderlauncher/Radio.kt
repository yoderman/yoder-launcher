package io.github.yoderman.yoderlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState

/**
 * The car's radio, by way of the Radio+ app. Radio+ does the tuning and plays the sound; this reads
 * its station list and what it is tuned to through Android's media interfaces, and tells it which
 * station to play. It never opens Radio+. Used from the main thread only.
 */
object Radio {
    /** [band] is Radio+'s: 0 to 2 are FM banks, 3 and up AM. [khz] is the frequency. */
    data class Station(val band: Int, val khz: Int, val name: String = "") {
        val am get() = band >= 3
        val frequency get() = if (am) khz.toString() else "%.1f".format(java.util.Locale.US, khz / 1000f)
        val id get() = "station:$band:$khz" // Radio+'s name for it.
    }

    enum class State { CONNECTING, CONNECTED, MISSING, FAILED }

    var state = State.CONNECTING
        private set

    /** Every station Radio+ has found, AM and FM. Null until it has said. */
    var stations: List<Station>? = null
        private set

    var tuned: Station? = null
        private set

    /** The song or other words the station sends along. */
    var text = ""
        private set

    var playing = false
        private set

    private const val PACKAGE = "fi.radioplus.app" // A build of one's own may add a suffix.
    private const val STATIONS = "radio_plus:stations"

    // The seek and scan commands of the fork of Radio+ for this car, and where it says it is searching.
    private const val ACTION = "fi.radioplus.app.action."
    private const val TUNING = "fi.radioplus.app.extra.TUNING"

    /** Whether this Radio+ takes [seek] and [scan]. */
    var canSearch = false
        private set

    var scanning = false
        private set

    private var app: Context? = null

    private var browser: MediaBrowser? = null
    private var controller: MediaController? = null
    private val watchers = mutableSetOf<() -> Unit>()
    private var waiting: ((State) -> Unit)? = null

    fun isPlayer(packageName: String) = packageName == PACKAGE || packageName.startsWith("$PACKAGE.")

    /** Calls [watcher] whenever anything here may have changed. */
    fun watch(watcher: () -> Unit) {
        watchers += watcher
    }

    fun unwatch(watcher: () -> Unit) {
        watchers -= watcher
    }

    /** Connects, unless that is done or under way. [then] hears how it went. */
    fun connect(context: Context, then: (State) -> Unit = {}) {
        if (state == State.CONNECTED) return then(state)
        waiting = then
        if (browser != null) return
        val app = context.applicationContext
        this.app = app
        StationNames.load(app, ::changed)
        val service = app.packageManager
            .queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0)
            .map { it.serviceInfo }
            .firstOrNull { isPlayer(it.packageName) }
        if (service == null) return settle(State.MISSING)
        state = State.CONNECTING
        browser = MediaBrowser(
            app, ComponentName(service.packageName, service.name),
            object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() = connected(app)
                override fun onConnectionSuspended() = drop()
                override fun onConnectionFailed() = drop()
            },
            null,
        ).also { it.connect() }
    }

    fun seek(up: Boolean) = send(if (up) "SEEK_UP" else "SEEK_DOWN")

    /** Has the radio search the whole band and save what it finds. */
    fun scan(am: Boolean) = send(if (am) "SCAN_AM" else "SCAN_FM")

    fun stopScan() = send("SCAN_STOP")

    private fun send(command: String) {
        controller?.transportControls?.sendCustomAction(ACTION + command, null)
    }

    /** What to show for [station], as [StationNames] has it. */
    fun nameOf(station: Station) =
        app?.let { StationNames.name(it, station.am, station.khz, station.name) } ?: station.name

    /** Redraws after a station's name was changed. */
    fun renamed() = changed()

    /** The station a media ID of Radio+'s stands for. */
    fun fromId(id: String?) = station(id)

    fun tune(station: Station) {
        controller?.transportControls?.playFromMediaId(station.id, null)
    }

    fun play() {
        controller?.transportControls?.play()
    }

    fun pause() {
        controller?.transportControls?.pause()
    }

    private fun connected(context: Context) {
        val browser = browser ?: return
        val controller = MediaController(context, browser.sessionToken)
        this.controller = controller
        controller.registerCallback(object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) = read(metadata)
            override fun onPlaybackStateChanged(state: PlaybackState?) = read(state)
            override fun onSessionDestroyed() = drop()
        })
        read(controller.metadata)
        read(controller.playbackState)
        browser.subscribe(STATIONS, object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) {
                stations = children.mapNotNull { item ->
                    val title = item.description.title?.toString().orEmpty()
                    station(item.mediaId)?.let { found ->
                        // A station with no name is listed under its frequency, which shows anyway.
                        found.copy(name = title.takeUnless { found.frequency in it }.orEmpty())
                    }
                }.sortedWith(compareBy({ it.am }, { it.khz }))
                changed()
            }
        })
        settle(State.CONNECTED)
    }

    private fun drop() {
        browser?.disconnect()
        browser = null
        controller = null
        stations = null
        playing = false
        canSearch = false
        scanning = false
        settle(State.FAILED)
    }

    private fun settle(next: State) {
        state = next
        val then = waiting
        waiting = null
        then?.invoke(next)
        changed()
    }

    private fun station(id: String?): Station? {
        val parts = id?.split(':') ?: return null
        if (parts.size != 3 || parts[0] != "station") return null
        return Station(parts[1].toIntOrNull() ?: return null, parts[2].toIntOrNull() ?: return null)
    }

    private fun read(metadata: MediaMetadata?) {
        val found = station(metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)) ?: return
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        tuned = found.copy(name = title.takeUnless { found.frequency in it }.orEmpty())
        // Radio+ puts its own name where a station sends no words.
        text = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty().takeUnless { it == "Radio+" }.orEmpty()
        changed()
    }

    private fun read(state: PlaybackState?) {
        playing = state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING
        canSearch = state?.customActions?.any { it.action == ACTION + "SCAN_AM" } == true
        scanning = state?.extras?.getString(TUNING) == "scan"
        changed()
    }

    private fun changed() = watchers.toList().forEach { it() }
}
