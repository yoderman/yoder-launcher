package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Modern's radio, after Toyota's: the favorite stations in a column, and beside it what is on, with
 * Browse, and along the bottom the heart, Seek, play, Scan and the sound settings.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class ModernRadioView(
    context: Context,
    private val am: Boolean,
    private val presets: () -> List<Radio.Station?>,
    private val save: (Int, Radio.Station?) -> Unit, // Null empties the place.
    browse: () -> Unit,
    tune: () -> Unit,
    sound: () -> Unit,
) : LinearLayout(context) {
    private val u = ScreenMetrics(context).u
    private val list = LinearLayout(context).apply { orientation = VERTICAL }
    private val art = ImageView(context)
    private val frequency = label(7f)
    private val name = label(4.8f)
    private val words = label(3.8f).apply { setTextColor(palette.hint) }
    private val heart = picture(R.drawable.ic_modern_heart) { favorite() }
    private val play = picture(R.drawable.ic_play) { if (Radio.playing) Radio.pause() else Radio.play() }
    private val scan = word(R.string.modern_scan) { if (Radio.scanning) Radio.stopScan() else Radio.scan(am) }
    private var shown: Any? = null

    private val tuned get() = Radio.tuned?.takeIf { it.am == am }

    init {
        val margin = px(ModernLayout.MARGIN)
        setPadding(0, 0, margin, margin)
        val radius = u * ModernLayout.RADIUS

        val column = ScrollView(context).apply {
            background = ModernSkin.rounded(palette.list, radius)
            clipToOutline = true
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(list)
        }
        addView(column, LayoutParams(px(45f), MATCH_PARENT).apply { marginEnd = margin })

        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = ModernSkin.rounded(palette.cardMiddle, radius)
            setPadding(px(6f), px(6f), px(6f), px(2f))
        }
        val top = LinearLayout(context)
        art.background = ModernSkin.rounded(palette.accent, px(3f) * 1f)
        art.clipToOutline = true
        top.addView(art, LayoutParams(px(36f), px(36f)))
        val lines = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(frequency)
            addView(name, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(3f) })
            addView(words, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(3f) })
        }
        top.addView(lines, LayoutParams(0, WRAP_CONTENT, 1f).apply {
            marginStart = px(5f)
            topMargin = px(4f)
        })
        card.addView(top)
        card.addView(View(context), LayoutParams(0, 0, 1f))
        val wide = LinearLayout(context)
        for ((words, action) in listOf(R.string.modern_browse to browse, R.string.modern_tune to tune)) {
            wide.addView(word(words, action).apply {
                background = ModernSkin.rounded(palette.pill, u * 5.5f)
            }, LayoutParams(0, MATCH_PARENT, 1f).apply { if (words != R.string.modern_browse) marginStart = px(2f) })
        }
        card.addView(wide, LayoutParams(MATCH_PARENT, px(11f)).apply { bottomMargin = px(3f) })
        val keys = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val back = word(R.string.modern_seek_back) { seek(false) }
        val on = word(R.string.modern_seek_on) { seek(true) }
        val options = picture(R.drawable.ic_options, sound)
        for (key in listOf(heart, back, play, on, scan, options)) {
            keys.addView(key, LayoutParams(0, px(12f), 1f))
        }
        card.addView(keys)
        addView(card, LayoutParams(0, MATCH_PARENT, 1f))
    }

    /** Brings the screen up to date with the radio. */
    fun fill() {
        val station = tuned
        val saved = presets()
        val band = context.getString(if (am) R.string.source_am else R.string.source_fm)
        frequency.text = if (station == null) band else "$band ${station.frequency}"
        name.text = station?.let(Radio::nameOf).orEmpty()
        words.text = when (Radio.state) {
            Radio.State.MISSING -> context.getString(R.string.radio_missing)
            Radio.State.FAILED -> context.getString(R.string.radio_failed)
            else -> if (station == null) "" else Radio.text
        }
        play.setImageResource(if (Radio.playing) R.drawable.ic_pause else R.drawable.ic_play)
        val favored = station != null && saved.any { it?.khz == station.khz }
        heart.setImageResource(if (favored) R.drawable.ic_modern_heart_on else R.drawable.ic_modern_heart)
        scan.visibility = if (Radio.canSearch) VISIBLE else INVISIBLE
        scan.setText(if (Radio.scanning) R.string.modern_stop else R.string.modern_scan)

        // The list and picture only when they change; the station's words change often.
        val now = listOf(saved, station?.khz, saved.map { it?.let(Radio::nameOf) }, station?.let(Radio::nameOf))
        if (now == shown) return
        shown = now
        val picture = station?.let { StationArt.find(context, it.am, it.khz) }
        if (picture != null) {
            art.setImageBitmap(picture)
            art.clearColorFilter()
            art.setPadding(0, 0, 0, 0)
        } else {
            art.setImageResource(R.drawable.ic_radio)
            art.setColorFilter(android.graphics.Color.WHITE)
            art.setPadding(px(9f), px(9f), px(9f), px(9f))
        }
        list.removeAllViews()
        list.setPadding(px(1.2f), px(1.2f), px(1.2f), px(1.2f))
        saved.forEachIndexed { index, preset ->
            if (preset != null) list.addView(row(index, preset, preset.khz == station?.khz))
        }
        if (saved.all { it == null }) {
            list.addView(label(3.8f).apply {
                setText(R.string.modern_favorite_hint)
                setSingleLine(false)
                setTextColor(palette.hint)
                setPadding(px(2f), px(2f), px(2f), 0)
            })
        }
    }

    private fun row(index: Int, station: Radio.Station, on: Boolean) = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(2.5f), 0, px(2f), 0)
        if (on) background = ModernSkin.rounded(palette.selected, u * 2.7f)
        val name = Radio.nameOf(station)
        val ink = if (on) android.graphics.Color.WHITE else palette.ink
        addView(label(4.8f).apply {
            text = name.ifEmpty { station.frequency }
            setTextColor(ink)
        })
        addView(label(3.2f).apply {
            text = station.frequency
            setTextColor(if (on) ink else palette.hint)
        })
        setOnClickListener { Radio.tune(station) }
        // Held down, it takes the station that is on now, as a preset does.
        setOnLongClickListener {
            tuned?.let { save(index, it) }
            fill()
            true
        }
        layoutParams = LayoutParams(MATCH_PARENT, px(13f))
    }

    /** The heart puts the station in the first free place, or takes it out again. */
    private fun favorite() {
        val station = tuned ?: return
        val saved = presets()
        val places = saved.indices.filter { saved[it]?.khz == station.khz }
        if (places.isEmpty()) {
            val free = saved.indexOfFirst { it == null }
            if (free >= 0) save(free, station)
        } else {
            places.forEach { save(it, null) }
        }
        fill()
    }

    // A Radio+ without the car's seek only steps between the stations it knows.
    private fun seek(up: Boolean) {
        if (Radio.canSearch) Radio.seek(up) else if (up) NowPlaying.skipOn() else NowPlaying.skipBack()
    }

    private fun picture(icon: Int, action: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        setColorFilter(palette.ink)
        setPadding(0, px(2.7f), 0, px(2.7f))
        setOnClickListener { action() }
    }

    private fun word(words: Int, action: () -> Unit): TextView = label(4.4f).apply {
        setText(words)
        gravity = Gravity.CENTER
        setOnClickListener { action() }
    }

    private fun label(size: Float) = AppText(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(palette.ink)
        includeFontPadding = false
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun px(units: Float) = (u * units).roundToInt()
}
