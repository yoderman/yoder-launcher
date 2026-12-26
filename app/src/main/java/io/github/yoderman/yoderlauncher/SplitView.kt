package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The two-pane page under a title bar: categories on the left (30% of the width), the chosen one's
 * content on the right, and a column down the right edge that is always kept free for the back
 * button, at its top, and a scrollbar when the content is taller than the screen.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class SplitView(
    context: Context,
    categories: List<Category>,
    private val onSelect: (Int) -> Unit,
    onBack: () -> Unit,
) : LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val scroll = ScrollView(context)
    private val list: CategoryList
    private val column: ScrollColumn

    /** Holds the content and anything laid over it, such as a dialog. */
    val panel = FrameLayout(context)

    init {
        orientation = HORIZONTAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(33, 39, 78), Color.rgb(11, 13, 16)),
        )
        isClickable = true // Touches must not fall through to the map.

        list = CategoryList(context, categories, onSelect)
        addView(list, LayoutParams((metrics.width * 0.3f).roundToInt(), MATCH_PARENT))
        column = ScrollColumn(context, scroll, u, list.rowHeight)

        scroll.isFillViewport = true // Lets a short page pin its buttons to the bottom.
        scroll.isVerticalScrollBarEnabled = false
        panel.addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(panel, LayoutParams(0, MATCH_PARENT, 1f))

        val edge = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val back = FrameLayout(context).apply {
                val size = (u * 8).roundToInt()
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_back)
                    background = GradientDrawable().apply {
                        setColor(Color.argb(40, 255, 255, 255))
                        setStroke(1, Color.argb(90, 255, 255, 255))
                    }
                    val pad = (u * 1.4f).roundToInt()
                    setPadding(pad, pad, pad, pad)
                }, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                setOnClickListener { onBack() }
            }
            addView(back, LayoutParams(MATCH_PARENT, (u * 12.6f).roundToInt()))
            addView(column, LayoutParams(MATCH_PARENT, 0, 1f))
        }
        val edgeWidth = max((u * 12).roundToInt(), metrics.sidePadding)
        addView(edge, LayoutParams(edgeWidth, MATCH_PARENT))
        // Only a cutout on the right is in this column's way, and it widens the column rather than
        // eating into it. (The left one, applied here, left no width to draw the scrollbar in.)
        edge.setOnApplyWindowInsetsListener { view, insets ->
            val inset = insets.displayCutout?.safeInsetRight ?: 0
            view.setPadding(0, 0, inset, 0)
            if (view.layoutParams.width != edgeWidth + inset) {
                view.layoutParams = view.layoutParams.apply { width = edgeWidth + inset }
            }
            insets
        }
    }

    fun select(index: Int) = list.select(index)

    /** Back to the first page of categories, with the first one chosen. */
    fun reset() {
        list.rewind()
        list.select(0)
    }

    val scrolledTo get() = scroll.scrollY

    /**
     * Replaces the right-hand content, scrolled to [at]. A list of rows ([rows]) starts level with
     * the categories and ends where their last whole row does.
     */
    fun show(content: View, at: Int = 0, rows: Boolean = false) {
        // One pixel more at each end than the categories take, for the rule above the first row.
        scroll.layoutParams = FrameLayout.LayoutParams(
            MATCH_PARENT, if (rows) list.slots * list.rowHeight + 1 else MATCH_PARENT,
        ).apply { topMargin = if (rows) list.headroom - 1 else 0 }
        content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> column.invalidate() }
        scroll.removeAllViews()
        scroll.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        scroll.post {
            scroll.scrollTo(0, at)
            column.invalidate()
        }
    }

    /**
     * Round up and down buttons with a track and thumb between them, as in the reference. Draws
     * nothing when everything fits.
     */
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private class ScrollColumn(context: Context, val scroll: ScrollView, val u: Float, val rowHeight: Int) :
        View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

        init {
            scroll.setOnScrollChangeListener { _, _, _, _, _ -> invalidate() }
            scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> invalidate() }
            setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_UP && overflow() > 0) {
                    // A screenful, in whole rows.
                    val page = (scroll.height / rowHeight).coerceAtLeast(1) * rowHeight
                    if (event.y < u * 10) scroll.smoothScrollBy(0, -page)
                    if (event.y > height - u * 10) scroll.smoothScrollBy(0, page)
                }
                true
            }
        }

        private fun overflow() = (scroll.getChildAt(0)?.height ?: 0) - scroll.height

        override fun onDraw(canvas: Canvas) {
            val overflow = overflow()
            if (overflow <= 0) return
            val x = width / 2f
            button(canvas, x, u * 5, up = true, enabled = scroll.scrollY > 0)
            button(canvas, x, height - u * 5, up = false, enabled = scroll.scrollY < overflow)
            val start = u * 10
            val track = height - u * 20
            paint.color = Color.argb(70, 126, 142, 203)
            canvas.drawRect(x - u * 0.5f, start, x + u * 0.5f, start + track, paint)
            val thumb = track * scroll.height / (scroll.height + overflow)
            val top = start + (track - thumb) * scroll.scrollY.coerceIn(0, overflow) / overflow
            paint.color = Color.rgb(170, 184, 240)
            canvas.drawRect(x - u * 0.5f, top, x + u * 0.5f, top + thumb, paint)
        }

        // A circle holding a double chevron.
        private fun button(canvas: Canvas, x: Float, y: Float, up: Boolean, enabled: Boolean) {
            paint.color = Color.argb(if (enabled) 130 else 50, 126, 142, 203)
            canvas.drawCircle(x, y, u * 4, paint)
            paint.color = Color.argb(if (enabled) 255 else 90, 255, 255, 255)
            paint.strokeWidth = u * 0.6f
            val half = u * 1.6f
            val rise = if (up) u * 1.3f else -u * 1.3f
            for (tip in listOf(y - u * 0.9f, y + u * 0.9f)) {
                val point = tip - rise / 2
                canvas.drawLine(x - half, point + rise, x, point, paint)
                canvas.drawLine(x, point, x + half, point + rise, paint)
            }
        }
    }
}
