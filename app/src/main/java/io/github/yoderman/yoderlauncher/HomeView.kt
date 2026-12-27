package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import kotlin.math.roundToInt

/** The places a Home widget can go: a quarter or a whole half of the space under the title bar. */
enum class Slot(val left: Float, val top: Float, val width: Float, val height: Float) {
    TOP_LEFT(0f, 0f, 0.5f, 0.5f),
    BOTTOM_LEFT(0f, 0.5f, 0.5f, 0.5f),
    TOP_RIGHT(0.5f, 0f, 0.5f, 0.5f),
    BOTTOM_RIGHT(0.5f, 0.5f, 0.5f, 0.5f),
    LEFT_HALF(0f, 0f, 0.5f, 1f),
    RIGHT_HALF(0.5f, 0f, 0.5f, 1f),
}

/** What can go on Home. [NAVIGATION] is the live map; the rest are cards. */
enum class Widget(val label: Int) {
    NAVIGATION(R.string.widget_navi),
    AUDIO(R.string.menu_audio),
    PHONE(R.string.menu_phone),
    WEATHER(R.string.widget_weather),
    CLOCK(R.string.row_clock),
}

private val LEFT_AND_RIGHT = listOf(Slot.LEFT_HALF, Slot.RIGHT_HALF)
private val HALF_ON_RIGHT = listOf(Slot.TOP_LEFT, Slot.BOTTOM_LEFT, Slot.RIGHT_HALF)
private val HALF_ON_LEFT = listOf(Slot.LEFT_HALF, Slot.TOP_RIGHT, Slot.BOTTOM_RIGHT)
private val QUARTERS = listOf(Slot.TOP_LEFT, Slot.BOTTOM_LEFT, Slot.TOP_RIGHT, Slot.BOTTOM_RIGHT)

/**
 * The ways the space can be split: in two, in three with the whole column on either side, or in four,
 * with even columns; and in two or three with one column 70% of the width, which in three is always
 * the undivided one. [leftShare] is the left column's part of the width.
 */
enum class Split(val slots: List<Slot>, val leftShare: Float = 0.5f) {
    TWO(LEFT_AND_RIGHT),
    THREE_HALF_RIGHT(HALF_ON_RIGHT),
    THREE_HALF_LEFT(HALF_ON_LEFT),
    FOUR(QUARTERS),
    TWO_30_70(LEFT_AND_RIGHT, 0.3f),
    TWO_70_30(LEFT_AND_RIGHT, 0.7f),
    THREE_30_70(HALF_ON_RIGHT, 0.3f),
    THREE_70_30(HALF_ON_LEFT, 0.7f);

    /** Where [slot] starts and how wide it is, as parts of the whole width. */
    fun left(slot: Slot) = if (slot.left == 0f) 0f else leftShare
    fun width(slot: Slot) = if (slot.left == 0f) leftShare else 1f - leftShare

    /** The map needs a whole column, and not the narrow one. */
    fun takesMap(slot: Slot) = slot.isHalf && width(slot) >= 0.5f

    /** The line between the columns, on a screen [total] pixels wide. */
    fun divider(total: Int) = (leftShare * total).roundToInt()
}

private val Slot.isHalf get() = height == 1f

/**
 * What is on Home: a split, and a different [Widget] in each of its places. Navigation is special:
 * it is the live map showing through, so it can only go where [Split.takesMap].
 */
data class HomeLayout(val split: Split, val widgets: Map<Slot, Widget>) {
    /** The column the map has, if it is on Home at all. */
    val navigation: Slot? get() = widgets.entries.firstOrNull { it.value == Widget.NAVIGATION }?.key

    /**
     * [widget] put in [slot]. If it was already on Home the two change places. Null where that would
     * give the map a quarter or the narrow column.
     */
    fun place(widget: Widget, slot: Slot): HomeLayout? {
        val next = widgets.toMutableMap()
        widgets.entries.firstOrNull { it.value == widget }?.let { next[it.key] = widgets.getValue(slot) }
        next[slot] = widget
        return HomeLayout(split, next).takeIf { it.mapFits }
    }

    private val mapFits get() = navigation?.let(split::takesMap) != false

    /** The same things split another way, staying where they are as far as they can. */
    fun split(next: Split): HomeLayout {
        val filled = mutableMapOf<Slot, Widget>()
        val map = navigation?.let { at ->
            val halves = next.slots.filter(next::takesMap)
            halves.firstOrNull { it == at } ?: halves.firstOrNull()
        }
        if (map != null) filled[map] = Widget.NAVIGATION
        for (slot in next.slots) {
            val kept = widgets[slot]
            if (slot !in filled && kept != null && kept != Widget.NAVIGATION) filled[slot] = kept
        }
        val spare = (widgets.values + listOf(Widget.AUDIO, Widget.WEATHER, Widget.CLOCK, Widget.PHONE))
            .distinct().filter { it != Widget.NAVIGATION && it !in filled.values }.iterator()
        for (slot in next.slots) if (slot !in filled) filled[slot] = spare.next()
        return HomeLayout(next, filled)
    }

    /** Keeps this as what is on Home, and as the last arrangement used with its split. */
    fun save(context: Context) {
        val saved = split.name + ":" + split.slots.joinToString(",") { widgets.getValue(it).name }
        preferences(context).edit().putString(KEY, saved).putString(keyFor(split), saved).apply()
    }

    /** Home changed to [next]: as that split was last left, or, the first time, [split] from this. */
    fun switch(context: Context, next: Split): HomeLayout {
        if (next == split) return this
        save(context) // Layouts saved before each split was remembered have only the current one.
        return parse(preferences(context).getString(keyFor(next), null))?.takeIf { it.split == next } ?: split(next)
    }

    companion object {
        private const val KEY = "layout"

        val DEFAULT = HomeLayout(
            Split.THREE_HALF_RIGHT,
            mapOf(Slot.TOP_LEFT to Widget.AUDIO, Slot.BOTTOM_LEFT to Widget.WEATHER, Slot.RIGHT_HALF to Widget.NAVIGATION),
        )

        private fun preferences(context: Context) = context.getSharedPreferences("home", Context.MODE_PRIVATE)

        private fun keyFor(split: Split) = KEY + "." + split.name

        fun load(context: Context) = parse(preferences(context).getString(KEY, null)) ?: DEFAULT

        /** A layout as [save] writes it, or null if there is none or it no longer makes sense. */
        private fun parse(text: String?): HomeLayout? {
            val saved = text?.split(":") ?: return null
            val split = Split.entries.firstOrNull { it.name == saved[0] } ?: return null
            val widgets = saved.getOrElse(1) { "" }.split(",").mapNotNull { name -> Widget.entries.firstOrNull { it.name == name } }
            if (widgets.size != split.slots.size || widgets.distinct().size != widgets.size) return null
            return HomeLayout(split, split.slots.zip(widgets).toMap()).takeIf { it.mapFits }
        }
    }
}

/** The cards of a [HomeLayout]. The map's half is left empty and untouched. */
@SuppressLint("ViewConstructor") // Only ever built in code.
class HomeView(context: Context, layout: HomeLayout) : FrameLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u

    init {
        val areaHeight = metrics.height - metrics.barHeight
        // Each half has the same gap all round its cards, so two halves of cards are two gaps apart,
        // with a line down the centre. Stacked cards share one gap. The map takes its half whole.
        val gap = (u * 1.5f).roundToInt()
        val half = gap / 2
        val cards = layout.widgets.filterValues { it != Widget.NAVIGATION }
        for ((slot, widget) in cards) {
            // Edges are rounded as positions, so neighbours never overlap into a darker line.
            val x = (layout.split.left(slot) * metrics.width).roundToInt()
            val y = (slot.top * areaHeight).roundToInt()
            val right = ((layout.split.left(slot) + layout.split.width(slot)) * metrics.width).roundToInt()
            val bottom = ((slot.top + slot.height) * areaHeight).roundToInt()

            val atLeft = slot.left == 0f
            val atRight = slot.left + slot.width == 1f
            val above = if (slot.top == 0f) gap else gap - half
            val below = if (slot.top + slot.height == 1f) gap else half

            // A darker backing, so the map behind the cards' half doesn't compete with them.
            val cell = FrameLayout(context).apply {
                setBackgroundColor(Color.argb(150, 4, 8, 13))
                isClickable = true
                setPadding(gap, above, gap, below)
                addView(card(widget, narrow = right - x < u * 70), LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }
            addView(cell, LayoutParams(right - x, bottom - y).apply {
                leftMargin = x
                topMargin = y
            })
            // Keeps a card at the screen's edge out from under a camera cutout.
            cell.setOnApplyWindowInsetsListener { view, insets ->
                val cutLeft = if (atLeft) insets.displayCutout?.safeInsetLeft ?: 0 else 0
                val cutRight = if (atRight) insets.displayCutout?.safeInsetRight ?: 0 else 0
                view.setPadding(gap + cutLeft, above, gap + cutRight, below)
                insets
            }
        }
        // The line between the columns. Beside the map it sits wholly on the cards' side, where the map's button
        // strip, which is drawn over Home, can't cover it.
        val line = View(context).apply { setBackgroundColor(Color.argb(97, 255, 255, 255)) }
        val thick = (u * 0.25f).roundToInt().coerceAtLeast(1)
        val centre = layout.split.divider(metrics.width)
        val start = when (layout.navigation) {
            Slot.RIGHT_HALF -> centre - thick
            Slot.LEFT_HALF -> centre
            else -> centre - thick / 2
        }
        addView(line, LayoutParams(thick, areaHeight).apply { leftMargin = start })
    }

    private fun card(widget: Widget, narrow: Boolean) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = CardDrawable(u)
        val pad = (u * if (narrow) 2.2f else 3f).roundToInt()
        setPadding(pad, pad, pad, pad)
        when (widget) {
            Widget.NAVIGATION -> {} // The map itself; no card.
            Widget.PHONE -> {
                addView(text(R.string.menu_phone, 5f))
                addView(centred(icon(R.drawable.ic_phone, 12f)), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(text(R.string.widget_weather_note, 3.9f))
            }
            Widget.CLOCK -> {
                val time = TextClock(context).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, u * if (narrow) 9 else 12)
                    setTextColor(Color.rgb(243, 242, 255))
                    includeFontPadding = false
                    typeface = resources.getFont(R.font.yoder_sans_regular)
                }
                addView(centred(time), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            }
            Widget.AUDIO -> {
                addView(text(R.string.menu_audio, 5f))
                addView(centred(text(R.string.widget_audio_idle, if (narrow) 4.6f else 6f)), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(centred(row(narrow, R.drawable.ic_previous, R.drawable.ic_play, R.drawable.ic_next)))
            }
            Widget.WEATHER -> {
                addView(text(R.string.widget_weather, 5f))
                val reading = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(icon(R.drawable.ic_sun, 12f))
                    addView(text(R.string.widget_weather_temperature, 8f).apply { setPadding(pad, 0, 0, 0) })
                }
                addView(reading, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(text(R.string.widget_weather_note, 3.9f))
            }
        }
    }

    private fun text(label: Int, size: Float) = AppText(context).apply {
        setText(label)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(Color.rgb(243, 242, 255))
        includeFontPadding = false
    }

    private fun icon(image: Int, size: Float) = ImageView(context).apply {
        setImageResource(image)
        layoutParams = LinearLayout.LayoutParams((u * size).roundToInt(), (u * size).roundToInt())
    }

    private fun centred(view: View) = FrameLayout(context).apply {
        addView(view, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
    }

    private fun row(narrow: Boolean, vararg images: Int) = LinearLayout(context).apply {
        val space = (u * if (narrow) 2f else 4f).roundToInt()
        for (image in images) {
            addView(icon(image, if (narrow) 7f else 8f).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = space
                (layoutParams as LinearLayout.LayoutParams).marginEnd = space
            })
        }
    }
}
