package io.github.yoderman.yoderlauncher

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService

/**
 * Only here so that the app can be given notification access, which is what Android asks of an app
 * that wants to see other apps' media sessions. No notification is read.
 */
class MediaListener : NotificationListenerService()

/**
 * What is playing on the unit, as Android's media sessions tell it: whatever is playing now, or else
 * what was last shown. It can be told to play, pause and skip; it never opens the player.
 * Used from the main thread only.
 */
object NowPlaying {
    class Track(
        val packageName: String,
        val app: String,
        val icon: Drawable?,
        val artist: String,
        val title: String,
        val album: String,
        val art: Bitmap?,
        val playing: Boolean,
        val canSkipBack: Boolean,
        val canSkipOn: Boolean,
        val canSeek: Boolean,
        val canSeekStations: Boolean, // The radio can search for the next station.
        val radio: Boolean, // A station rather than a track: it has no length or position.
        val duration: Long, // In milliseconds; 0 where the player doesn't say.
        private val state: PlaybackState,
    ) {
        /** How far through the track, from 0 to 1. Stays 0 where the player doesn't say. */
        fun progress() = if (duration <= 0) 0f else (position() / duration.toFloat()).coerceIn(0f, 1f)

        /** Milliseconds into the track. */
        fun position(): Long {
            if (state.position < 0) return 0L
            // The player reports a position only now and then; in between it moves on at its speed.
            val since = if (playing) SystemClock.elapsedRealtime() - state.lastPositionUpdateTime else 0L
            val now = state.position + (since * state.playbackSpeed).toLong()
            return if (duration > 0) now.coerceIn(0L, duration) else now.coerceAtLeast(0L)
        }
    }

    private class Session(val controller: MediaController) {
        var metadata = controller.metadata
        var state = controller.playbackState
        lateinit var callback: MediaController.Callback
    }

    var hasAccess = false
        private set

    /** Null when nothing is playing or paused. */
    var track: Track? = null
        private set

    private val watchers = mutableSetOf<() -> Unit>()
    private var sessions = emptyList<Session>()
    private var shown: Session? = null
    private var context: Context? = null
    private var manager: MediaSessionManager? = null
    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }
    private val apps = mutableMapOf<String, Pair<String, Drawable?>>()

    fun allowed(context: Context) = context.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(context, MediaListener::class.java))

    /** Starts listening, or starts again: access may have been given or taken away meanwhile. */
    fun start(context: Context) {
        stop()
        this.context = context.applicationContext
        hasAccess = allowed(context)
        Projection.start(context.applicationContext, ::choose)
        StationNames.load(context.applicationContext, ::choose)
        if (hasAccess) {
            val component = ComponentName(context, MediaListener::class.java)
            val manager = context.getSystemService(MediaSessionManager::class.java)
            try {
                manager.addOnActiveSessionsChangedListener(sessionsChanged, component, Handler(Looper.getMainLooper()))
                this.manager = manager
                follow(manager.getActiveSessions(component))
                return
            } catch (e: SecurityException) {
                hasAccess = false
            }
        }
        changed()
    }

    fun stop() {
        Projection.stop()
        manager?.removeOnActiveSessionsChangedListener(sessionsChanged)
        manager = null
        for (session in sessions) session.controller.unregisterCallback(session.callback)
        sessions = emptyList()
    }

    /** Calls [watcher] whenever [track] or [hasAccess] may have changed. */
    fun watch(watcher: () -> Unit) {
        watchers += watcher
    }

    fun unwatch(watcher: () -> Unit) {
        watchers -= watcher
    }

    fun skipBack() {
        shown?.controller?.transportControls?.skipToPrevious()
    }

    fun skipOn() {
        shown?.controller?.transportControls?.skipToNext()
    }

    fun playOrPause() {
        val controls = shown?.controller?.transportControls ?: return
        if (track?.playing == true) controls.pause() else controls.play()
    }

    /** Searches the radio for the next station up or down, where what is playing is Radio+. */
    fun seekStation(up: Boolean) {
        val action = "fi.radioplus.app.action." + if (up) "SEEK_UP" else "SEEK_DOWN"
        shown?.controller?.transportControls?.sendCustomAction(action, null)
    }

    /** Reads the names again, after one was changed. */
    fun refresh() = choose()

    fun seekTo(milliseconds: Long) {
        shown?.controller?.transportControls?.seekTo(milliseconds)
    }

    private fun follow(controllers: List<MediaController>) {
        for (session in sessions) session.controller.unregisterCallback(session.callback)
        val handler = Handler(Looper.getMainLooper())
        sessions = controllers.map { controller ->
            Session(controller).also { session ->
                session.callback = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        session.state = state
                        choose()
                    }

                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        session.metadata = metadata
                        choose()
                    }

                    override fun onSessionDestroyed() {
                        session.state = null
                        choose()
                    }
                }
                controller.registerCallback(session.callback, handler)
            }
        }
        choose()
    }

    /**
     * Android lists the sessions with the one that matters most first. Android Auto is the exception:
     * the phone is usually joined by Bluetooth too, whose session then says it is playing what is
     * really coming through Open Headunit, so that one is passed over.
     */
    private fun choose() {
        var live = sessions.filter { it.state?.state !in IDLE || (Projection.connected && isProjection(it)) }
        if (live.any(::isProjection)) live = live.filterNot(::isBluetooth)
        val next = live.firstOrNull { isPlaying(it.state) }
            ?: live.firstOrNull { it.controller.sessionToken == shown?.controller?.sessionToken }
            ?: live.firstOrNull(::isProjection)
            ?: live.firstOrNull()
        shown = next
        track = next?.let(::describe)
        changed()
    }

    private fun isProjection(session: Session) = Projection.isPlayer(session.controller.packageName)

    private fun isBluetooth(session: Session) = session.controller.packageName.let { name ->
        name.contains("bluetooth", ignoreCase = true) || app(name).first.contains("bluetooth", ignoreCase = true)
    }

    private fun isPlaying(state: PlaybackState?) =
        state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING

    private fun describe(session: Session): Track? {
        val state = session.state ?: return null
        val metadata = session.metadata
        fun words(vararg keys: String) =
            keys.firstNotNullOfOrNull { key -> metadata?.getText(key)?.toString()?.takeIf { it.isNotBlank() } }.orEmpty()
        val (label, icon) = app(session.controller.packageName)
        // What matters is what is on the phone, not the name of the app that carries it.
        val name = if (isProjection(session)) context?.let { General.localized(it).getString(R.string.source_android_auto) } ?: label else label
        // A player that lists no actions at all is taken to have them all.
        fun can(action: Long) = state.actions == 0L || state.actions and action != 0L
        val title = words(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist = words(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
            MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        val station = if (Radio.isPlayer(session.controller.packageName)) {
            Radio.fromId(metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
        } else {
            null
        }
        val here = context
        // For a station: the band and frequency at the top, then its call letters and name, then
        // whatever song it sends. Radio+'s own name appears nowhere.
        var source = name
        var who = artist
        var song = title
        var picture: Bitmap? = null
        if (station != null && here != null) {
            val band = here.getString(if (station.am) R.string.source_am else R.string.source_fm)
            source = "$band ${station.frequency}"
            val own = title.takeUnless { station.frequency in it }.orEmpty()
            val letters = StationNames.callLetters(here, station.khz).orEmpty()
            val chosen = StationNames.name(here, station.am, station.khz, own)
            who = listOf(letters, chosen).filter { it.isNotEmpty() }.distinct().joinToString("  ")
            song = artist.takeUnless { it == "Radio+" }.orEmpty()
            picture = StationArt.find(here, station.am, station.khz)
        }
        return Track(
            packageName = session.controller.packageName,
            app = source,
            icon = if (station == null) icon else null,
            artist = who,
            title = song,
            album = if (station == null) words(MediaMetadata.METADATA_KEY_ALBUM) else "",
            // A station picture from the folder comes before what Radio+ sends.
            art = picture
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            playing = isPlaying(state),
            canSkipBack = can(PlaybackState.ACTION_SKIP_TO_PREVIOUS),
            canSkipOn = can(PlaybackState.ACTION_SKIP_TO_NEXT),
            canSeek = station == null && can(PlaybackState.ACTION_SEEK_TO),
            radio = station != null,
            canSeekStations = state.customActions.any { it.action == "fi.radioplus.app.action.SEEK_UP" },
            duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            state = state,
        )
    }

    /** The app's name and picture. */
    private fun app(packageName: String) = apps.getOrPut(packageName) {
        val packages = context?.packageManager
        try {
            val info = packages!!.getApplicationInfo(packageName, 0)
            packages.getApplicationLabel(info).toString() to packages.getApplicationIcon(info)
        } catch (e: PackageManager.NameNotFoundException) {
            packageName to null
        }
    }

    private fun changed() = watchers.toList().forEach { it() }

    private val IDLE = setOf(null, PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR)
}
