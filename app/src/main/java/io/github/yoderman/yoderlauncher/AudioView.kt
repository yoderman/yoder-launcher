package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RotateDrawable
import android.hardware.usb.UsbManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

private const val PREFS = "audio"
private const val SOURCE = "source" // "am" or "fm": the radio band last chosen.
private const val PRESET_PAGES = 2
private const val PRESETS_PER_PAGE = 6

/**
 * The Audio page. Its source page is laid out like the Apps page; AM and FM then show the radio's
 * presets or its station list, and other players what is playing, as chosen in the left column, which
 * follows the source. The Bluetooth and USB sources don't do anything yet.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class AudioView(context: Context, private val leave: () -> Unit) : LinearLayout(context) {
    private enum class Screen { SOURCE, PRESETS, STATIONS, NOW_PLAYING, SOUND }

    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    // In Modern the radio's title is its source button.
    private val bar = skin.titleBar(context, R.string.audio_source_title) {
        if (Era.modern && screen == Screen.PRESETS) {
            returnTo = screen
            show(Screen.SOURCE)
        } else {
            leave()
        }
    }
    private val modernHolder = FrameLayout(context) // Modern's own radio screen, in place of the two panes.
    private val split = SplitView(context, emptyList(), onSelect = {}, onBack = { if (!stepBack()) leave() })
    private var screen = Screen.SOURCE
    private var returnTo: Screen? = null // From the sources.
    private var soundFrom = Screen.PRESETS // Sound keeps the left column of where it was opened.
    private var choosingLevel = false
    private var shownConnected = false // As the sources were last drawn.
    private var am = false
    private var presetPage = 0
    private var update: () -> Unit = {} // Brings the screen on show up to date with the radio.

    private val radioChanged: () -> Unit = {
        Radio.tuned?.let { preferences.edit().putString(lastKey(it.am), "${it.band}:${it.khz}").apply() }
        update()
    }

    private val playingChanged: () -> Unit = {
        if (screen == Screen.NOW_PLAYING) update()
        // A phone connecting or leaving changes whether Android Auto is among the sources.
        if (screen == Screen.SOURCE && Projection.connected != shownConnected) show(Screen.SOURCE)
    }

    // A phone was plugged in or pulled out.
    private val usbChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (screen == Screen.SOURCE) show(Screen.SOURCE)
        }
    }

    init {
        orientation = VERTICAL
        background = palette.panel()
        isClickable = true // Touches must not fall through to the map.
        addView(bar, LayoutParams(MATCH_PARENT, metrics.barHeight))
        addView(split, LayoutParams(MATCH_PARENT, 0, 1f))
        modernHolder.visibility = GONE
        addView(modernHolder, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Radio.watch(radioChanged)
        NowPlaying.watch(playingChanged)
        context.registerReceiver(usbChanged, IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        })
    }

    override fun onDetachedFromWindow() {
        context.unregisterReceiver(usbChanged)
        Radio.unwatch(radioChanged)
        NowPlaying.unwatch(playingChanged)
        super.onDetachedFromWindow()
    }

    /** Shows the radio if that was the last source chosen, and otherwise the sources. */
    fun open() {
        if (preferences.getString(SOURCE, null) == null) openSources() else openRadio()
    }

    fun openSources() {
        returnTo = null
        show(Screen.SOURCE)
    }

    /** The presets of the band the radio is on, or of the one last chosen. */
    fun openRadio() {
        am = preferences.getString(SOURCE, null) == "am"
        show(Screen.PRESETS)
        Radio.connect(context) {
            val tuned = Radio.tuned ?: return@connect
            preferences.edit().putString(SOURCE, if (tuned.am) "am" else "fm").apply()
            if (tuned.am != am && screen == Screen.PRESETS) {
                am = tuned.am
                show(Screen.PRESETS)
            }
        }
    }

    fun openNowPlaying() = show(Screen.NOW_PLAYING)

    /** Goes from the sources back to where they were opened from. */
    fun stepBack(): Boolean {
        if (keypad != null) {
            closeKeypad()
            return true
        }
        val back = returnTo ?: return false
        if (screen != Screen.SOURCE) return false
        show(back)
        return true
    }

    private fun show(next: Screen) {
        if (next == Screen.SOUND && screen != Screen.SOUND) {
            // From the sources it is the screen they came from that counts.
            soundFrom = if (screen == Screen.SOURCE) returnTo?.takeIf { it != Screen.SOUND } ?: soundFrom else screen
            choosingLevel = false
        }
        screen = next
        update = {}
        val source = next == Screen.SOURCE
        val playing = next == Screen.NOW_PLAYING
        val playerPage = playing || (next == Screen.SOUND && soundFrom == Screen.NOW_PLAYING)
        bar.setTitle(when {
            source -> R.string.audio_source_title
            playerPage -> R.string.menu_audio
            else -> R.string.radio_title
        })
        split.edgeShown = !playing // What is playing takes the whole width.
        val modernRadio = Era.modern && next == Screen.PRESETS
        split.visibility = if (modernRadio) GONE else VISIBLE
        modernHolder.visibility = if (modernRadio) VISIBLE else GONE
        modernHolder.removeAllViews()
        keypad = null
        if (modernRadio) return showModernRadio()
        showCategories(next)
        when (next) {
            Screen.SOURCE -> showSources()
            Screen.PRESETS -> showPresets()
            Screen.STATIONS -> showStations()
            Screen.NOW_PLAYING -> showNowPlaying()
            Screen.SOUND -> showSound(0)
        }
    }

    private fun showCategories(next: Screen) {
        // Each row, and the screen it opens; none for those that don't do anything yet.
        val rows = mutableListOf<Pair<Category, Screen?>>(
            Category(R.string.audio_source, R.drawable.ic_source) to Screen.SOURCE,
        )
        fun inert(label: Int, icon: Int) = rows.add(Category(label, icon, inert = true) to null)
        when (if (next == Screen.SOUND) soundFrom else next) {
            Screen.SOURCE, Screen.SOUND -> {}
            Screen.NOW_PLAYING -> {
                rows += Category(R.string.audio_now_playing, R.drawable.ic_now_playing) to Screen.NOW_PLAYING
                inert(R.string.audio_songs, R.drawable.ic_station_list)
                rows += Category(R.string.audio_sound, R.drawable.ic_sound) to Screen.SOUND
            }
            Screen.PRESETS, Screen.STATIONS -> {
                rows += Category(R.string.radio_presets, R.drawable.ic_presets) to Screen.PRESETS
                rows += Category(R.string.radio_stations, R.drawable.ic_station_list) to Screen.STATIONS
                inert(R.string.radio_options, R.drawable.ic_options)
                rows += Category(R.string.audio_sound, R.drawable.ic_sound) to Screen.SOUND
            }
        }
        split.categories(rows.map { it.first }) { index ->
            val chosen = rows[index].second
            // Not while the list is still handling the tap.
            if (chosen != null && chosen != screen) post {
                if (chosen == Screen.SOURCE) returnTo = screen
                show(chosen)
            }
        }
        val here = rows.indexOfFirst { it.second == next }
        if (here > 0) split.select(here)
    }

    private fun showNowPlaying() {
        val view = NowPlayingView(context, u)
        split.show(view, canGoBack = false)
        update = view::invalidate
    }

    // The sources.

    private fun showSources() {
        shownConnected = Projection.connected
        val chosen = preferences.getString(SOURCE, null)
        val tiles = mutableListOf(
            sourceTile(R.drawable.ic_radio, R.string.source_am, chosen == "am") { chooseRadio(true) },
            sourceTile(R.drawable.ic_radio, R.string.source_fm, chosen == "fm") { chooseRadio(false) },
            sourceTile(R.drawable.ic_bluetooth, R.string.source_bluetooth, false, null),
            sourceTile(R.drawable.ic_usb, R.string.source_usb, false, null),
        )
        if (Projection.available(context)) {
            tiles += sourceTile(R.drawable.ic_phone, R.string.source_android_auto, false) { Projection.open(context) }
        }
        val pages = tiles.chunked(TILES_PER_PAGE).map { tileGrid(context, u, it) }
        val column = LinearLayout(context).apply { orientation = VERTICAL }
        column.addView(label(context.getString(R.string.widget_audio_idle), 4.6f).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(2.5f), 0, px(4f), 0)
            setOnClickListener { audioOff() }
        }, LayoutParams(WRAP_CONTENT, px(8f)))
        column.addView(PagedView(context, pages, 0, tilePageHeight(u)) {}, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        split.show(column, canGoBack = false)
    }

    private fun sourceTile(icon: Int, name: Int, picked: Boolean, choose: (() -> Unit)?): View {
        val picture = context.getDrawable(icon)!!.mutate().apply { setTint(palette.icon) }
        return pictureTile(context, u, picture, context.getString(name)).apply {
            background = tileFace(picked)
            if (choose != null) setOnClickListener { choose() }
        }
    }

    private fun audioOff() {
        Radio.pause()
        if (NowPlaying.track?.playing == true) NowPlaying.playOrPause()
    }

    /** Shows the band's presets and puts it on: the station last heard on it, or else its first. */
    private fun chooseRadio(am: Boolean) {
        this.am = am
        presetPage = 0
        preferences.edit().putString(SOURCE, if (am) "am" else "fm").apply()
        show(Screen.PRESETS)
        Radio.connect(context) { state ->
            if (state != Radio.State.CONNECTED || this.am != am) return@connect
            if (Radio.tuned?.am == am) {
                Radio.play()
            } else {
                val station = saved(lastKey(am))
                    ?: (0 until PRESET_PAGES * PRESETS_PER_PAGE).firstNotNullOfOrNull { saved(presetKey(am, it)) }
                    ?: Radio.stations?.firstOrNull { it.am == am }
                station?.let(Radio::tune)
            }
        }
    }

    private fun lastKey(am: Boolean) = if (am) "last_am" else "last_fm"

    private fun presetKey(am: Boolean, index: Int) = "preset_${if (am) "am" else "fm"}_$index"

    private fun saved(key: String): Radio.Station? {
        val (band, khz) = preferences.getString(key, null)?.split(':') ?: return null
        return Radio.Station(band.toIntOrNull() ?: return null, khz.toIntOrNull() ?: return null)
    }

    private fun showModernRadio() {
        val band = context.getString(if (am) R.string.source_am else R.string.source_fm)
        bar.setTitle("$band  ›")
        val view = ModernRadioView(
            context,
            am,
            presets = { List(PRESET_PAGES * PRESETS_PER_PAGE) { saved(presetKey(am, it)) } },
            save = { index, station ->
                preferences.edit().apply {
                    if (station == null) remove(presetKey(am, index))
                    else putString(presetKey(am, index), "${station.band}:${station.khz}")
                }.apply()
            },
            browse = { show(Screen.STATIONS) },
            tune = ::showKeypad,
            sound = { show(Screen.SOUND) },
        )
        modernHolder.addView(view)
        update = view::fill
        view.fill()
    }

    private var keypad: View? = null

    private fun showKeypad() {
        val tuned = Radio.tuned?.takeIf { it.am == am }
        val view = TuneKeypad(
            context,
            am,
            tune = { Radio.tune(Radio.Station(tuned?.band ?: if (am) 3 else 0, it)) },
            close = ::closeKeypad,
        )
        keypad = view
        modernHolder.addView(view)
    }

    private fun closeKeypad() {
        modernHolder.removeView(keypad ?: return)
        keypad = null
    }

    // The presets.

    private fun showPresets() {
        val frequency = label("", 6f)
        val name = label("", 6f)
        val words = label("", 4.6f)
        val tiles = List(PRESETS_PER_PAGE) { presetTile() }
        val antenna = ImageView(context).apply { setBackgroundColor(palette.accent(70)) }
        lateinit var previous: ImageView
        lateinit var next: ImageView

        val fill = {
            val tuned = Radio.tuned?.takeIf { it.am == am }
            val band = context.getString(if (am) R.string.source_am else R.string.source_fm)
            frequency.text = if (tuned == null) band else "$band   ${tuned.frequency}"
            name.text = tuned?.let(Radio::nameOf).orEmpty()
            val picture = tuned?.let { StationArt.find(context, it.am, it.khz) }
            if (picture != null) {
                antenna.setImageBitmap(picture)
                antenna.clearColorFilter()
                antenna.setPadding(0, 0, 0, 0)
            } else {
                antenna.setImageResource(R.drawable.ic_radio)
                antenna.setColorFilter(palette.icon)
                antenna.setPadding(px(4f), px(4f), px(4f), px(4f))
            }
            words.text = when (Radio.state) {
                Radio.State.MISSING -> context.getString(R.string.radio_missing)
                Radio.State.FAILED -> context.getString(R.string.radio_failed)
                else -> if (tuned == null) "" else Radio.text
            }
            tiles.forEachIndexed { place, tile ->
                val index = presetPage * PRESETS_PER_PAGE + place
                val preset = saved(presetKey(am, index))
                tile.number.text = (index + 1).toString()
                tile.station.text = preset?.frequency ?: context.getString(R.string.radio_hold)
                tile.station.setTextSize(TypedValue.COMPLEX_UNIT_PX, u * if (preset == null) 4.2f else 5.5f)
                tile.view.background = tileFace(preset != null && preset.khz == tuned?.khz)
                tile.view.setOnClickListener { preset?.let(Radio::tune) }
            }
            previous.alpha = if (presetPage > 0) 1f else 0.35f
            next.alpha = if (presetPage < PRESET_PAGES - 1) 1f else 0.35f
        }
        fun turn(by: Int) {
            presetPage = (presetPage + by).coerceIn(0, PRESET_PAGES - 1)
            fill()
        }
        previous = pageArrow(90f) { turn(-1) }
        next = pageArrow(-90f) { turn(1) }
        tiles.forEachIndexed { place, tile ->
            tile.view.setOnLongClickListener {
                val index = presetPage * PRESETS_PER_PAGE + place
                Radio.tuned?.takeIf { it.am == am }?.let {
                    preferences.edit().putString(presetKey(am, index), "${it.band}:${it.khz}").apply()
                    fill()
                }
                true
            }
        }

        val column = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(px(2.7f), px(3f), 0, px(4f))
        }
        val top = LinearLayout(context)
        val lines = LinearLayout(context).apply {
            orientation = VERTICAL
            val first = LinearLayout(context)
            first.addView(frequency)
            first.addView(name, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(5f) })
            addView(first)
            addView(words, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(3f) })
        }
        top.addView(lines, LayoutParams(0, WRAP_CONTENT, 1f))
        top.addView(antenna, LayoutParams(px(23f), px(23f)))
        column.addView(top, LayoutParams(MATCH_PARENT, 0, 1f))
        val arrows = LinearLayout(context)
        arrows.addView(previous, LayoutParams(px(13f), px(8f)))
        arrows.addView(View(context), LayoutParams(0, 0, 1f))
        arrows.addView(next, LayoutParams(px(13f), px(8f)))
        column.addView(arrows, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        for (row in 0 until 2) {
            val line = LinearLayout(context)
            for (place in 0 until 3) {
                line.addView(tiles[row * 3 + place].view, LayoutParams(0, MATCH_PARENT, 1f).apply {
                    if (place > 0) marginStart = px(1f)
                })
            }
            column.addView(line, LayoutParams(MATCH_PARENT, px(13f)).apply { topMargin = px(if (row == 0) 2.5f else 1f) })
        }
        split.show(column, canGoBack = false)
        update = fill
        fill()
    }

    private class Preset(val view: LinearLayout, val number: TextView, val station: TextView)

    private fun presetTile(): Preset {
        val number = label("", 4.6f).apply { setTextColor(palette.hint) }
        val station = label("", 5.5f)
        val view = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(2.5f), 0, px(1f), 0)
            addView(number)
            addView(station, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = px(2.5f) })
        }
        return Preset(view, number, station)
    }

    /** A wide button with a chevron pointing to the side. */
    private fun pageArrow(turned: Float, action: () -> Unit) = ImageView(context).apply {
        val chevron = context.getDrawable(R.drawable.ic_down)!!.mutate().apply { setTint(palette.icon) }
        setImageDrawable(RotateDrawable().apply {
            drawable = chevron
            fromDegrees = turned
            toDegrees = turned
            level = 1
        })
        setBackgroundColor(palette.accent(70))
        setPadding(0, px(1f), 0, px(1f))
        setOnClickListener { action() }
    }

    // Sound. Only the levelizer does anything yet.

    private fun showSound(at: Int) {
        val row = metrics.rowHeight
        val list = LinearLayout(context).apply { orientation = VERTICAL }
        fun rule() = list.addView(View(context).apply { setBackgroundColor(palette.rule) }, LayoutParams(MATCH_PARENT, 1))
        fun add(view: View) {
            list.addView(view, LayoutParams(MATCH_PARENT, row - 1))
            rule()
        }
        fun redraw() = showSound(split.scrolledTo)
        rule()
        add(soundRow(R.string.sound_tone).apply { addView(chevron(false)) })
        add(soundRow(R.string.sound_balance))
        val level = SpeedVolumeService.level(context)
        add(soundRow(R.string.sound_levelizer).apply {
            if (choosingLevel) setBackgroundColor(palette.accent(90))
            addView(label(context.getString(levelName(level)), 5f))
            addView(chevron(choosingLevel))
            setOnClickListener {
                choosingLevel = !choosingLevel
                // Not while this row is still handling its tap.
                post { redraw() }
            }
        })
        if (choosingLevel) {
            for (choice in Leveler.Level.entries) {
                add(levelRow(choice, choice == level).apply {
                    setOnClickListener {
                        SpeedVolumeService.choose(context, choice)
                        choosingLevel = false
                        post { redraw() }
                    }
                })
            }
        }
        split.show(list, at, rows = true, canGoBack = false)
    }

    private fun soundRow(name: Int) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(3.7f), 0, px(2.7f), 0)
        addView(label(context.getString(name), 5f), LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun chevron(open: Boolean) = ImageView(context).apply {
        setImageResource(R.drawable.ic_down)
        setColorFilter(palette.icon)
        if (open) rotation = 180f
        layoutParams = LayoutParams(px(5f), px(5f)).apply { marginStart = px(3f) }
    }

    /** A choice under the levelizer, drawn as Setup draws its choices. */
    private fun levelRow(level: Leveler.Level, on: Boolean) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(6f), 0, px(2.7f), 0)
        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(px(0.5f).coerceAtLeast(1), palette.icon)
                if (on) setColor(palette.accent)
            }
        }
        addView(dot, LayoutParams(px(4.4f), px(4.4f)).apply { marginEnd = px(3f) })
        addView(label(context.getString(levelName(level)), 5f))
    }

    private fun levelName(level: Leveler.Level) = when (level) {
        Leveler.Level.HIGH -> R.string.level_high
        Leveler.Level.MID -> R.string.level_mid
        Leveler.Level.LOW -> R.string.level_low
        Leveler.Level.OFF -> R.string.level_off
    }

    // The station list.

    private fun showStations() {
        val row = metrics.rowHeight
        val holder = FrameLayout(context) // Filled again as stations come in.
        // The scan button stays put under the list.
        val button = label("", 5.5f).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(palette.accent(70))
            setOnClickListener { if (Radio.scanning) Radio.stopScan() else Radio.scan(am) }
        }
        split.show(holder, rows = true, canGoBack = false, footer = button)

        var shown: List<Any?>? = null
        val fill: () -> Unit = fill@{
            val stations = Radio.stations?.filter { it.am == am }.orEmpty()
            val tuned = Radio.tuned?.takeIf { it.am == am }
            button.visibility = if (Radio.canSearch) VISIBLE else GONE
            button.text = if (Radio.scanning) {
                context.getString(R.string.radio_stop_scan, Radio.tuned?.frequency.orEmpty())
            } else {
                context.getString(R.string.radio_scan)
            }
            val now = listOf(Radio.state, stations, tuned?.khz, stations.map(Radio::nameOf))
            if (now == shown) return@fill // Station words change often; the rows don't.
            shown = now
            val list = LinearLayout(context).apply { orientation = VERTICAL }
            if (stations.isEmpty()) {
                list.addView(label(context.getString(when (Radio.state) {
                    Radio.State.MISSING -> R.string.radio_missing
                    Radio.State.FAILED -> R.string.radio_failed
                    Radio.State.CONNECTING -> R.string.radio_connecting
                    Radio.State.CONNECTED ->
                        if (Radio.canSearch) R.string.radio_none_yet else R.string.radio_no_stations
                }), 4.8f).apply { setPadding(px(2.7f), px(3f), 0, 0) })
            }
            for (station in stations) {
                list.addView(stationRow(station, station.khz == tuned?.khz), LayoutParams(MATCH_PARENT, row - 1))
                list.addView(
                    View(context).apply { setBackgroundColor(palette.rule) },
                    LayoutParams(MATCH_PARENT, 1),
                )
            }
            val at = split.scrolledTo
            holder.removeAllViews()
            holder.addView(list)
            holder.post { split.scrollContentTo(at) }
        }
        update = fill
        fill()
    }

    private fun stationRow(station: Radio.Station, tuned: Boolean) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(3.5f), 0, px(2f), 0)
        if (tuned) setBackgroundColor(palette.accent(170))
        val band = context.getString(if (station.am) R.string.source_am else R.string.source_fm)
        addView(label("$band ${station.frequency}", 5.5f), LayoutParams(px(32f), WRAP_CONTENT))
        addView(label(Radio.nameOf(station), 5f), LayoutParams(0, WRAP_CONTENT, 1f))
        setOnClickListener { Radio.tune(station) }
        setOnLongClickListener {
            chooseName(station)
            true
        }
    }

    // Holding a station in the list chooses what it is called.

    private fun chooseName(station: Radio.Station) {
        val letters = StationNames.callLetters(context, station.khz)
        val choices = arrayOf(
            context.getString(R.string.radio_name_letters, letters ?: context.getString(R.string.radio_name_none)),
            context.getString(R.string.radio_name_own, station.name.ifEmpty { context.getString(R.string.radio_name_none) }),
            context.getString(R.string.radio_name_custom),
        )
        val band = context.getString(if (station.am) R.string.source_am else R.string.source_fm)
        AlertDialog.Builder(context)
            .setTitle("$band ${station.frequency}")
            .setSingleChoiceItems(choices, StationNames.kind(context, station.am, station.khz).ordinal) { dialog, chosen ->
                dialog.dismiss()
                when (StationNames.Kind.values()[chosen]) {
                    StationNames.Kind.CALL_LETTERS -> StationNames.useCallLetters(context, station.am, station.khz)
                    StationNames.Kind.OWN -> StationNames.useOwn(context, station.am, station.khz)
                    StationNames.Kind.CUSTOM -> return@setSingleChoiceItems typeName(station)
                }
                renamed()
            }
            .setNeutralButton(R.string.radio_picture) { _, _ ->
                (context as? Activity)?.let { StationArt.choose(it, station.am, station.khz) }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun typeName(station: Radio.Station) {
        val field = EditText(context).apply {
            setSingleLine()
            setText(Radio.nameOf(station))
            selectAll()
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.radio_name_custom)
            .setView(field)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = field.text.toString().trim()
                if (name.isEmpty()) {
                    StationNames.useCallLetters(context, station.am, station.khz)
                } else {
                    StationNames.useCustom(context, station.am, station.khz, name)
                }
                renamed()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        field.requestFocus()
    }

    /** Draws the station's name and picture again, after either was changed. */
    fun renamed() {
        Radio.renamed()
        NowPlaying.refresh()
    }

    private fun label(words: String, size: Float) = AppText(context).apply {
        text = words
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(palette.ink)
        includeFontPadding = false
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun px(units: Float) = (u * units).roundToInt()
}
