package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/** An [inert] one is listed but does nothing yet. An [icon] of 0 is none. */
class Category(val label: Int, val icon: Int, val inert: Boolean = false)

/**
 * The left column of a [SplitView]. It shows whole rows only: when the categories don't all fit, an
 * arrow takes a row's place at the bottom and/or top, and a tap on it or a flick moves a screenful.
 * The arrows stay put while the rows slide beneath them.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class CategoryList(context: Context, private val categories: List<Category>, private val onSelect: (Int) -> Unit) :
    FrameLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    val rowHeight = metrics.rowHeight
    val headroom = metrics.headroom
    val slots = ((metrics.height - metrics.barHeight - headroom) / rowHeight).coerceAtLeast(3)
    private var first = 0
    private var selected = 0
    private var downAt = 0f

    private val strip = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val up = arrow(up = true)
    private val down = arrow(up = false)

    init {
        if (Era.modern) {
            background = ModernSkin.rounded(palette.list, u * ModernLayout.RADIUS)
            clipToOutline = true
        } else {
            setBackgroundColor(palette.list)
        }
        isClickable = true
        setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(insets.displayCutout?.safeInsetLeft ?: 0, 0, 0, 0)
            insets
        }
        for (index in categories.indices) strip.addView(row(index), LinearLayout.LayoutParams(MATCH_PARENT, rowHeight))
        // Rows outside this window are clipped away, including above the first slot.
        val window = FrameLayout(context)
        window.addView(strip, LayoutParams(MATCH_PARENT, categories.size * rowHeight))
        addView(window, LayoutParams(MATCH_PARENT, slots * rowHeight).apply { topMargin = headroom })
        addView(up, LayoutParams(MATCH_PARENT, rowHeight).apply { topMargin = headroom })
        addView(down, LayoutParams(MATCH_PARENT, rowHeight).apply { topMargin = headroom + (slots - 1) * rowHeight })
        place(animate = false)
    }

    fun select(index: Int) {
        mark(selected, false)
        selected = index
        mark(selected, true)
        onSelect(index)
    }

    /** Back to the first page. */
    fun rewind() {
        first = 0
        place(animate = false)
    }

    // How many categories the page starting at [start] holds, once arrows have taken their rows.
    private fun capacity(start: Int): Int {
        val room = if (start > 0) slots - 1 else slots
        return if (categories.size - start > room) room - 1 else room
    }

    private fun page(forward: Boolean) {
        val hasMore = first + capacity(first) < categories.size
        if (if (forward) !hasMore else first == 0) return
        // The last page stays a full column, so it may overlap the one before.
        val last = (categories.size - (slots - 1)).coerceAtLeast(0)
        first = if (forward) (first + capacity(first)).coerceAtMost(last) else (first - (slots - 2)).coerceAtLeast(0)
        place(animate = true)
    }

    // The arrows change at once, to suit the page being moved to; only the rows slide.
    private fun place(animate: Boolean) {
        up.visibility = if (first > 0) VISIBLE else GONE
        down.visibility = if (first + capacity(first) < categories.size) VISIBLE else GONE
        val y = (((if (first > 0) 1 else 0) - first) * rowHeight).toFloat()
        strip.animate().cancel()
        if (animate && General.animation(context)) strip.animate().translationY(y).setDuration(SLIDE_MILLIS) else strip.translationY = y
    }

    private fun row(index: Int) = LinearLayout(context).apply {
        val category = categories[index]
        gravity = Gravity.CENTER_VERTICAL
        setPadding((u * 3).roundToInt(), 0, (u * 2).roundToInt(), 0)
        val size = (u * 6).roundToInt()
        addView(ImageView(context).apply {
            setImageResource(category.icon)
            if (category.icon == 0) visibility = View.GONE
        }, LinearLayout.LayoutParams(size, size))
        addView(AppText(context).apply {
            setText(category.label)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 5)
            setSingleLine()
            setPadding(if (category.icon == 0) 0 else (u * 2.4f).roundToInt(), 0, 0, 0)
        })
        if (!category.inert) setOnClickListener { select(index) }
        mark(this, index == selected)
    }

    private fun mark(index: Int, on: Boolean) = mark(strip.getChildAt(index) as LinearLayout, on)

    private fun mark(row: LinearLayout, on: Boolean) {
        if (Era.modern) {
            // A rounded highlight inside the card.
            val inset = (u * 1.2f).roundToInt()
            row.background = if (on) InsetDrawable(ModernSkin.rounded(palette.selected, u * 2.7f), inset, 2, inset, 2) else null
            row.setPadding((u * 3).roundToInt(), 0, (u * 2).roundToInt(), 0) // A new background may bring its own.
        } else {
            row.setBackgroundColor(if (on) palette.selected else Color.TRANSPARENT)
        }
        (row.getChildAt(0) as ImageView).setColorFilter(if (on) palette.onSelected else palette.icon)
        (row.getChildAt(1) as TextView).setTextColor(if (on) palette.onSelected else palette.ink)
    }

    private fun arrow(up: Boolean) = ImageView(context).apply {
        setImageResource(R.drawable.ic_down)
        // Lit while held down, as the chosen category is. The solid colour hides the rows passing underneath.
        val pressed = intArrayOf(android.R.attr.state_pressed)
        imageTintList = ColorStateList(arrayOf(pressed, intArrayOf()), intArrayOf(palette.onSelected, palette.icon))
        background = StateListDrawable().apply {
            addState(pressed, ColorDrawable(palette.selected))
            addState(intArrayOf(), ColorDrawable(palette.list))
        }
        if (up) rotation = 180f
        val pad = (u * 3.8f).roundToInt()
        setPadding(0, pad, 0, pad)
        setOnClickListener { page(forward = !up) }
    }

    // A vertical flick is taken from the rows before it can count as a tap.
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) downAt = event.y
        return event.actionMasked == MotionEvent.ACTION_MOVE &&
            abs(event.y - downAt) > ViewConfiguration.get(context).scaledTouchSlop
    }

    @SuppressLint("ClickableViewAccessibility") // Taps are handled by the rows and arrows.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> downAt = event.y
            MotionEvent.ACTION_UP -> {
                val moved = event.y - downAt
                if (abs(moved) > ViewConfiguration.get(context).scaledTouchSlop) page(forward = moved < 0)
            }
        }
        return true
    }

    private companion object {
        const val SLIDE_MILLIS = 260L
    }
}
