package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

private const val TILES = 4 // Items on show at once; the arrow brings the rest.

/** The order the splits are offered in, two to a row. */
private val SPLIT_GRID = listOf(Split.FOUR, Split.TWO, Split.THREE_HALF_RIGHT, Split.THREE_HALF_LEFT)

/**
 * Setup's Customize Home Screen page, in three steps: the items, with a small picture of Home as it
 * is; after choosing one, a large picture to choose its place in; and, from Change Layout, the ways
 * Home can be split. Every choice is saved as it is made.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class CustomizeHomeView(context: Context, private val onBack: () -> Unit) : LinearLayout(context) {
    private enum class Step { ITEMS, PLACE, SPLITS }

    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private var home = HomeLayout.DEFAULT
    private var step = Step.ITEMS
    private var chosen = Widget.NAVIGATION // The item being placed.
    private var page = 0 // Of the items.

    init {
        orientation = VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(33, 39, 78), Color.rgb(11, 13, 16)),
        )
        isClickable = true // Touches must not fall through to the map.
        padClearOfCutout(px(3f), px(3f))
    }

    fun open() {
        home = HomeLayout.load(context)
        page = 0
        show(Step.ITEMS)
    }

    /** Goes back to the items from either of the other steps, if one is showing. */
    fun stepBack(): Boolean {
        if (step == Step.ITEMS) return false
        show(Step.ITEMS)
        return true
    }

    private fun show(next: Step) {
        step = next
        removeAllViews()
        when (next) {
            Step.ITEMS -> items()
            Step.PLACE -> place()
            Step.SPLITS -> splits()
        }
    }

    private fun choose(layout: HomeLayout) {
        home = layout
        home.save(context)
        show(Step.ITEMS)
    }

    private fun items() {
        addView(heading(R.string.customize_question, 5.4f), LayoutParams(MATCH_PARENT, px(18f)))
        addView(tiles(), LayoutParams(MATCH_PARENT, px(21f)))
        addView(dots(), LayoutParams(MATCH_PARENT, px(8f)))
        val bottom = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        bottom.addView(preview(px(58f), px(34f)), LayoutParams(px(58f), px(34f)).apply { marginStart = px(10f) })
        val change = button(context.getString(R.string.customize_change_layout)) { show(Step.SPLITS) }
        bottom.addView(change, LayoutParams(0, px(12f), 1f).apply {
            marginStart = px(12f)
            marginEnd = px(10f)
        })
        addView(bottom, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    // The words for the step, and the back button.
    private fun heading(words: Int, size: Float) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(text(context.getString(words), size), LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(10f) })
        val back = ImageView(context).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundColor(Color.argb(158, 126, 142, 203))
            val pad = px(0.5f)
            setPadding(pad, pad, pad, pad)
            setOnClickListener { onBack() }
        }
        addView(back, LayoutParams(px(15f), px(11f)).apply { marginEnd = px(10f) })
    }

    // A page of items, with the arrow to the other page on the side that page is.
    private fun tiles() = LinearLayout(context).apply {
        val pages = Widget.entries.chunked(TILES)
        addView(arrow(forward = false, shown = page > 0), LayoutParams(px(10f), MATCH_PARENT))
        repeat(TILES) { index ->
            val item = pages[page].getOrNull(index)
            val tile = if (item == null) {
                View(context)
            } else {
                button(context.getString(item.label)) {
                    chosen = item
                    show(Step.PLACE)
                }
            }
            addView(tile, LayoutParams(0, MATCH_PARENT, 1f).apply {
                marginStart = px(1.5f)
                marginEnd = px(1.5f)
            })
        }
        addView(arrow(forward = true, shown = page < pages.lastIndex), LayoutParams(px(10f), MATCH_PARENT))
    }

    private fun arrow(forward: Boolean, shown: Boolean) = ImageView(context).apply {
        setImageResource(R.drawable.ic_down)
        rotation = if (forward) -90f else 90f
        val pad = px(2f)
        setPadding(pad, pad, pad, pad)
        visibility = if (shown) VISIBLE else INVISIBLE
        setOnClickListener {
            page += if (forward) 1 else -1
            show(Step.ITEMS)
        }
    }

    private fun dots() = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        repeat(Widget.entries.chunked(TILES).size) { index ->
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (index == page) Color.WHITE else Color.argb(90, 255, 255, 255))
                }
            }
            addView(dot, LayoutParams(px(1.4f), px(1.4f)).apply {
                marginStart = px(1f)
                marginEnd = px(1f)
            })
        }
    }

    /** Home as it is, drawn small with each area's item named. */
    private fun preview(width: Int, height: Int) = drawing(home.split, width, height) { slot ->
        text(context.getString(home.widgets.getValue(slot).label), 4.2f).apply {
            gravity = Gravity.CENTER
            background = outline()
        }
    }

    /** The large picture of Home: tapping an area puts the chosen item there. */
    private fun place() {
        addView(heading(R.string.customize_area, 4.8f), LayoutParams(MATCH_PARENT, px(13f)))
        val name = context.getString(R.string.customize_chosen, context.getString(chosen.label))
        val banner = text(name, 4.8f).apply {
            setTextColor(Color.rgb(20, 24, 40))
            setBackgroundColor(Color.rgb(214, 217, 230))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(1.5f), 0, px(1.5f), 0)
        }
        addView(banner, LayoutParams(px(82f), px(8f)).apply { marginStart = px(4f) })

        val width = metrics.width - px(14f)
        val height = metrics.height - metrics.barHeight - px(27f)
        val large = drawing(home.split, width, height) { slot ->
            // Null where the change would give the map a quarter; that area is dimmed.
            val result = home.place(chosen, slot)
            FrameLayout(context).apply {
                background = outline()
                val label = button(context.getString(home.widgets.getValue(slot).label))
                label.alpha = if (result != null) 1f else 0.3f
                val w = min(px(42f), (slot.width * width * 0.7f).roundToInt())
                val h = min(px(26f), (slot.height * height * 0.8f).roundToInt())
                addView(label, FrameLayout.LayoutParams(w, h, Gravity.CENTER))
                if (result != null) setOnClickListener { choose(result) }
            }
        }
        addView(large, LayoutParams(width, height).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = px(2f)
        })
    }

    private fun splits() {
        addView(heading(R.string.customize_layout_question, 5.4f), LayoutParams(MATCH_PARENT, px(18f)))
        for (row in SPLIT_GRID.chunked(2)) {
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER_HORIZONTAL }
            for (split in row) {
                val tile = FrameLayout(context).apply {
                    setBackgroundColor(TILE_COLOR)
                    val picture = drawing(split, px(40f), px(23f)) { View(context).apply { background = outline() } }
                    addView(picture, FrameLayout.LayoutParams(px(40f), px(23f), Gravity.CENTER))
                    setOnClickListener { choose(if (split == home.split) home else home.split(split)) }
                }
                line.addView(tile, LayoutParams(px(46f), px(28f)).apply {
                    marginStart = px(1f)
                    marginEnd = px(1f)
                })
            }
            addView(line, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(2f) })
        }
    }

    /** A picture of Home split as [split], with [area] drawing each part. */
    private fun drawing(split: Split, width: Int, height: Int, area: (Slot) -> View) = FrameLayout(context).apply {
        for (slot in split.slots) {
            addView(area(slot), FrameLayout.LayoutParams((slot.width * width).roundToInt(), (slot.height * height).roundToInt()).apply {
                leftMargin = (slot.left * width).roundToInt()
                topMargin = (slot.top * height).roundToInt()
            })
        }
    }

    private fun outline() = GradientDrawable().apply {
        setStroke(px(0.3f).coerceAtLeast(1), Color.argb(224, 214, 218, 238))
    }

    private fun button(label: String, action: (() -> Unit)? = null) = text(label, 5.4f).apply {
        gravity = Gravity.CENTER
        setBackgroundColor(TILE_COLOR)
        if (action != null) setOnClickListener { action() }
    }

    private fun text(label: String, size: Float) = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(Color.rgb(243, 242, 255))
        includeFontPadding = false
    }

    private fun px(units: Float) = (u * units).roundToInt()

    private companion object {
        val TILE_COLOR = Color.argb(70, 126, 142, 203)
    }
}
