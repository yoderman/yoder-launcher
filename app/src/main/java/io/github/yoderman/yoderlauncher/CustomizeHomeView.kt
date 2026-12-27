package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

private const val TILES = 4 // Items on show at once; the arrow brings the rest.
private const val ARROW_WIDTH = 15f // Of each page arrow's touch area, in units.

/** The pages of splits, in the order they are offered, two to a row: even columns, then 70/30 ones. */
private val SPLIT_PAGES = listOf(
    listOf(Split.FOUR, Split.TWO, Split.THREE_HALF_RIGHT, Split.THREE_HALF_LEFT),
    listOf(Split.TWO_30_70, Split.TWO_70_30, Split.THREE_30_70, Split.THREE_70_30),
)

/**
 * Setup's Customize Home Screen page, in three steps: the items, with a small picture of Home as it
 * is; after choosing one, a large picture to choose its place in; and, from Change Layout, the ways
 * Home can be split. Every choice is saved as it is made.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class CustomizeHomeView(context: Context, onBack: () -> Unit) : LinearLayout(context) {
    private enum class Step { ITEMS, PLACE, SPLITS }

    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private var home = HomeLayout.DEFAULT
    private var step = Step.ITEMS
    private var chosen = Widget.NAVIGATION // The item being placed.
    private var itemPage = 0
    private var splitPage = 0
    private val body = LinearLayout(context).apply { orientation = VERTICAL }

    init {
        orientation = HORIZONTAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(33, 39, 78), Color.rgb(11, 13, 16)),
        )
        isClickable = true // Touches must not fall through to the map.
        addView(body, LayoutParams(0, MATCH_PARENT, 1f))
        // The back button's column, the same one the rest of Setup has.
        val edge = EdgeColumn(context, onBack)
        addView(edge, LayoutParams(edge.baseWidth, MATCH_PARENT))
        setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(px(3f) + (insets.displayCutout?.safeInsetLeft ?: 0), 0, 0, 0)
            insets
        }
    }

    fun open() {
        home = HomeLayout.load(context)
        itemPage = 0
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
        body.removeAllViews()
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
        heading(R.string.customize_question)
        paged(Widget.entries.chunked(TILES).map(::tiles), itemPage, px(21f)) { itemPage = it }
        val bottom = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        bottom.addView(preview(), LayoutParams(px(58f), px(34f)).apply { marginStart = px(10f) })
        val change = button(context.getString(R.string.customize_change_layout)) {
            // Opens on the page that has the split in use.
            splitPage = SPLIT_PAGES.indexOfFirst { home.split in it }.coerceAtLeast(0)
            show(Step.SPLITS)
        }
        bottom.addView(change, LayoutParams(0, px(12f), 1f).apply {
            marginStart = px(12f)
            marginEnd = px(10f)
        })
        body.addView(bottom, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    // The words for the step, level with the back button.
    private fun heading(words: Int) {
        val view = text(context.getString(words), 5f).apply { gravity = Gravity.CENTER_VERTICAL }
        body.addView(view, LayoutParams(MATCH_PARENT, metrics.rowHeight).apply {
            topMargin = metrics.headroom
            marginStart = px(7f)
        })
    }

    /** Pages to flick between, with an arrow to the next on the side it is and dots underneath. */
    private fun paged(pages: List<View>, start: Int, height: Int, onPage: (Int) -> Unit) {
        val dots = pages.indices.map { dot() }
        lateinit var pager: Pager
        var page = start
        val previous = arrow(forward = false) { pager.turnTo(page - 1) }
        val next = arrow(forward = true) { pager.turnTo(page + 1) }
        fun mark() {
            previous.visibility = if (page > 0) VISIBLE else INVISIBLE
            next.visibility = if (page < pages.lastIndex) VISIBLE else INVISIBLE
            dots.forEachIndexed { index, dot -> dot.alpha = if (index == page) 1f else 0.35f }
        }
        pager = Pager(context, pages, start) {
            page = it
            onPage(it)
            mark()
        }
        mark()
        val row = LinearLayout(context)
        row.addView(previous, LayoutParams(px(ARROW_WIDTH), MATCH_PARENT))
        row.addView(pager, LayoutParams(0, MATCH_PARENT, 1f))
        row.addView(next, LayoutParams(px(ARROW_WIDTH), MATCH_PARENT))
        body.addView(row, LayoutParams(MATCH_PARENT, height))
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER }
        for (dot in dots) {
            line.addView(dot, LayoutParams(px(1.4f), px(1.4f)).apply {
                marginStart = px(1f)
                marginEnd = px(1f)
            })
        }
        body.addView(line, LayoutParams(MATCH_PARENT, px(8f)))
    }

    // One page of item tiles.
    private fun tiles(items: List<Widget>) = LinearLayout(context).apply {
        repeat(TILES) { index ->
            val item = items.getOrNull(index)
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
    }

    private fun arrow(forward: Boolean, action: () -> Unit) = ImageView(context).apply {
        setImageResource(R.drawable.ic_down)
        rotation = if (forward) -90f else 90f
        val side = px((ARROW_WIDTH - 6f) / 2) // Leaves a chevron six units wide.
        setPadding(side, px(2f), side, px(2f))
        setOnClickListener { action() }
    }

    private fun dot() = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
    }

    /** Home as it is, drawn small with each area's item named. */
    private fun preview() = drawing(home.split) { slot ->
        text(context.getString(home.widgets.getValue(slot).label), if (home.split.width(slot) < 0.5f) 3.4f else 4.2f).apply {
            gravity = Gravity.CENTER
            background = outline()
        }
    }

    /** The large picture of Home: tapping an area puts the chosen item there. */
    private fun place() {
        heading(R.string.customize_area)
        val name = context.getString(R.string.customize_chosen, context.getString(chosen.label))
        val banner = text(name, 4.8f).apply {
            setTextColor(Color.rgb(20, 24, 40))
            setBackgroundColor(Color.rgb(214, 217, 230))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(1.5f), 0, px(1.5f), 0)
        }
        // A tab on the frame: its left edge is the frame's, half as wide, with nothing between.
        val top = LinearLayout(context)
        top.addView(banner, LayoutParams(0, MATCH_PARENT, 1f))
        top.addView(View(context), LayoutParams(0, MATCH_PARENT, 1f))
        body.addView(top, LayoutParams(MATCH_PARENT, px(8f)).apply {
            marginStart = px(5f)
            marginEnd = px(2f)
        })

        // Takes whatever room is left, so cutouts can't push it off the screen.
        val large = drawing(home.split) { slot ->
            // Null where the change would give the map a quarter or the narrow column; that area is dimmed.
            val result = home.place(chosen, slot)
            val label = button(context.getString(home.widgets.getValue(slot).label))
            label.alpha = if (result != null) 1f else 0.3f
            Area(context, label, px(42f), px(26f)).apply {
                background = outline()
                if (result != null) setOnClickListener { choose(result) }
            }
        }
        body.addView(large, LayoutParams(MATCH_PARENT, 0, 1f).apply {
            marginStart = px(5f)
            marginEnd = px(2f)
            bottomMargin = px(3f)
        })
    }

    private fun splits() {
        heading(R.string.customize_layout_question)
        paged(SPLIT_PAGES.map(::grid), splitPage, 2 * px(28f) + px(2f)) { splitPage = it }
    }

    // One page of splits.
    private fun grid(splits: List<Split>) = LinearLayout(context).apply {
        orientation = VERTICAL
        splits.chunked(2).forEachIndexed { index, row ->
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER_HORIZONTAL }
            for (split in row) {
                val tile = FrameLayout(context).apply {
                    setBackgroundColor(TILE_COLOR)
                    val picture = drawing(split) { View(context).apply { background = outline() } }
                    addView(picture, FrameLayout.LayoutParams(px(40f), px(23f), Gravity.CENTER))
                    setOnClickListener { choose(if (split == home.split) home else home.split(split)) }
                }
                line.addView(tile, LayoutParams(px(46f), px(28f)).apply {
                    marginStart = px(1f)
                    marginEnd = px(1f)
                })
            }
            addView(line, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (index > 0) topMargin = px(2f) })
        }
    }

    /** A picture of Home split as [split], with [area] drawing each part. */
    private fun drawing(split: Split, area: (Slot) -> View) = SlotsLayout(context, split).apply {
        for (slot in split.slots) addView(area(slot))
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

/** Lays its children out as the areas of a [split] of Home, the first child in the first and so on. */
@SuppressLint("ViewConstructor") // Only ever built in code.
private class SlotsLayout(context: Context, private val split: Split) : ViewGroup(context) {
    private fun across(fraction: Float, size: Int) = (fraction * size).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        split.slots.forEachIndexed { index, slot ->
            getChildAt(index).measure(
                MeasureSpec.makeMeasureSpec(across(split.width(slot), width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(across(slot.height, height), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        split.slots.forEachIndexed { index, slot ->
            val child = getChildAt(index)
            val x = across(split.left(slot), right - left)
            val y = across(slot.top, bottom - top)
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
    }
}

/** An area of the large picture: its button in the middle, shrunk if the area is small. */
@SuppressLint("ViewConstructor") // Only ever built in code.
private class Area(context: Context, private val button: View, private val widest: Int, private val tallest: Int) :
    FrameLayout(context) {
    init {
        addView(button, LayoutParams(widest, tallest, Gravity.CENTER))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        button.layoutParams.width = min(widest, (MeasureSpec.getSize(widthMeasureSpec) * 0.7f).roundToInt())
        button.layoutParams.height = min(tallest, (MeasureSpec.getSize(heightMeasureSpec) * 0.8f).roundToInt())
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
