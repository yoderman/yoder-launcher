package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

class Category(val label: Int, val icon: Int)

/**
 * The left column of a [SplitView]. It shows whole rows only: when the categories don't all fit, an
 * arrow takes a row's place at the bottom and/or top, and a tap on it or a flick moves a screenful.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class CategoryList(context: Context, private val categories: List<Category>, private val onSelect: (Int) -> Unit) :
    LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val rowHeight = (u * 12.6f).roundToInt()
    private val headroom = (u * 3.5f).roundToInt()
    private val slots = ((metrics.height - metrics.barHeight - headroom) / rowHeight).coerceAtLeast(3)
    private var first = 0
    private var selected = 0
    private var downAt = 0f

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.rgb(53, 52, 63))
        isClickable = true
        setPadding(0, headroom, 0, 0)
        setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(insets.displayCutout?.safeInsetLeft ?: 0, headroom, 0, 0)
            insets
        }
        build()
    }

    fun select(index: Int) {
        selected = index
        build()
        onSelect(index)
    }

    /** Back to the first page. */
    fun rewind() {
        first = 0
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
        build()
        translationY = 0f
        for (index in 0 until childCount) {
            getChildAt(index).apply {
                translationY = (if (forward) 1 else -1) * slots * rowHeight.toFloat()
                animate().translationY(0f).setDuration(SLIDE_MILLIS)
            }
        }
    }

    private fun build() {
        removeAllViews()
        if (first > 0) addView(arrow(up = true), LayoutParams(MATCH_PARENT, rowHeight))
        val end = (first + capacity(first)).coerceAtMost(categories.size)
        for (index in first until end) addView(row(index), LayoutParams(MATCH_PARENT, rowHeight))
        if (end < categories.size) addView(arrow(up = false), LayoutParams(MATCH_PARENT, rowHeight))
    }

    private fun row(index: Int) = LinearLayout(context).apply {
        val category = categories[index]
        gravity = Gravity.CENTER_VERTICAL
        setPadding((u * 3).roundToInt(), 0, (u * 2).roundToInt(), 0)
        if (index == selected) setBackgroundColor(Color.rgb(99, 96, 122))
        val size = (u * 6).roundToInt()
        addView(ImageView(context).apply {
            setImageResource(category.icon)
            setColorFilter(Color.WHITE)
        }, LayoutParams(size, size))
        addView(TextView(context).apply {
            setText(category.label)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 5)
            setTextColor(Color.rgb(243, 242, 255))
            setSingleLine()
            setPadding((u * 2.4f).roundToInt(), 0, 0, 0)
        })
        setOnClickListener { select(index) }
    }

    private fun arrow(up: Boolean) = ImageView(context).apply {
        setImageResource(R.drawable.ic_down)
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
