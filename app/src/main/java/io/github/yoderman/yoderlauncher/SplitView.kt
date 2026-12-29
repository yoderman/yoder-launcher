package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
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
 * content on the right, and a column down the right edge that is always kept free. It holds a
 * scrollbar when the content is taller than the screen and, below the first level, the back button
 * above it.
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
    private var list: CategoryList
    private val column: ScrollColumn
    private val back: View
    private val edge: EdgeColumn
    private var footer: View? = null
    private var floating: View? = null

    /** Holds the content and anything laid over it, such as a dialog. */
    val panel = FrameLayout(context)

    init {
        orientation = HORIZONTAL
        background = palette.panel()
        isClickable = true // Touches must not fall through to the map.

        // Modern's two panes are rounded cards, clear of the edges and of each other.
        if (Era.modern) {
            val margin = (u * ModernLayout.MARGIN).roundToInt()
            setPadding(0, 0, margin, margin)
            setWillNotDraw(false)
        }
        list = CategoryList(context, categories, onSelect)
        addView(list, listParams())
        column = ScrollColumn(context, scroll, u, list.rowHeight)

        scroll.isFillViewport = true // Lets a short page pin its buttons to the bottom.
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = OVER_SCROLL_NEVER // No stretch or glow at the ends.
        panel.addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(panel, LayoutParams(0, MATCH_PARENT, 1f))

        edge = EdgeColumn(context, onBack)
        back = edge.back
        edge.addView(column, LayoutParams(MATCH_PARENT, 0))
        addView(edge, LayoutParams(edge.baseWidth, MATCH_PARENT))
    }

    fun select(index: Int) = list.select(index)

    /** Puts other categories in the left column, for a page whose list depends on what it shows. */
    fun categories(categories: List<Category>, onSelect: (Int) -> Unit) {
        removeView(list)
        list = CategoryList(context, categories, onSelect)
        addView(list, 0, listParams())
        // What is added after the screen was laid out has to be told where the camera cutout is.
        list.requestApplyInsets()
    }

    private fun listParams() = LayoutParams((metrics.width * 0.3f).roundToInt(), MATCH_PARENT).apply {
        if (Era.modern) marginEnd = (u * ModernLayout.MARGIN).roundToInt()
    }

    private val card = Paint(Paint.ANTI_ALIAS_FLAG)

    // Modern only: the card under the content and the column beside it.
    override fun onDraw(canvas: Canvas) {
        if (!Era.modern) return
        card.color = palette.cardMiddle
        val right = if (edge.visibility == VISIBLE) edge.right else panel.right
        val radius = u * ModernLayout.RADIUS
        canvas.drawRoundRect(panel.left.toFloat(), 0f, right.toFloat(), panel.bottom.toFloat(), radius, radius, card)
    }

    /** False for a page that takes the column down the right edge as well. */
    var edgeShown: Boolean
        get() = edge.visibility == VISIBLE
        set(value) {
            edge.visibility = if (value) VISIBLE else GONE
        }

    /** Back to the first page of categories, with the first one chosen. */
    fun reset() {
        list.rewind()
        list.select(0)
    }

    val scrolledTo get() = scroll.scrollY

    fun scrollContentTo(y: Int) = scroll.scrollTo(0, y)

    /**
     * Replaces the right-hand content, scrolled to [at]. A list of rows ([rows]) starts level with
     * the categories and ends where their last whole row does. The first page of a category has no
     * back button ([canGoBack]); a list opened from it keeps one. A [footer] stays put in the last
     * row, under a list of rows that is then one shorter. A [floating] view instead lies over the
     * bottom right corner, and a list long enough to run under it can be scrolled clear.
     */
    fun show(
        content: View,
        at: Int = 0,
        rows: Boolean = false,
        canGoBack: Boolean = !rows,
        footer: View? = null,
        floating: View? = null,
    ) {
        // One pixel more at each end than the categories take, for the rule above the first row.
        scroll.layoutParams = FrameLayout.LayoutParams(
            MATCH_PARENT,
            if (rows) (list.slots - if (footer != null) 1 else 0) * list.rowHeight + 1 else MATCH_PARENT,
        ).apply { topMargin = if (rows) list.headroom - 1 else 0 }
        this.footer?.let(panel::removeView)
        this.footer = footer
        if (footer != null) {
            panel.addView(footer, FrameLayout.LayoutParams(MATCH_PARENT, list.rowHeight - 1).apply {
                topMargin = list.headroom + (list.slots - 1) * list.rowHeight
                marginStart = (u * 2.7f).roundToInt()
            })
        }
        this.floating?.let(panel::removeView)
        this.floating = floating
        if (floating != null) {
            panel.addView(floating, FrameLayout.LayoutParams(floating.layoutParams).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                bottomMargin = (u * 1.5f).roundToInt()
                marginEnd = (u * 1.5f).roundToInt()
            })
        }
        // The scrollbar takes the rows the back button leaves it.
        back.visibility = if (canGoBack) VISIBLE else GONE
        column.layoutParams = LayoutParams(MATCH_PARENT, (list.slots - if (canGoBack) 1 else 0) * list.rowHeight).apply {
            topMargin = if (canGoBack) 0 else list.headroom
        }
        content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (floating != null) {
                val spare = content.height - content.paddingBottom
                val wanted = if (spare > scroll.height) list.rowHeight else 0
                if (content.paddingBottom != wanted) content.post { content.setPadding(0, 0, 0, wanted) }
            }
            column.invalidate()
        }
        scroll.removeAllViews()
        scroll.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        scroll.post {
            scroll.scrollTo(0, at)
            column.invalidate()
        }
    }

    /**
     * Round up and down buttons, level with its first and last rows, and a track between them with a
     * pill that can be dragged. Draws nothing when everything fits.
     */
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    internal class ScrollColumn(context: Context, val scroll: ScrollView, val u: Float, val rowHeight: Int) :
        View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        private var grab: Float? = null // Where the finger holds the pill, from its top.

        private val trackTop get() = rowHeight.toFloat()
        private val trackLength get() = height - 2f * rowHeight

        init {
            scroll.setOnScrollChangeListener { _, _, _, _, _ -> invalidate() }
            scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> invalidate() }
            setOnTouchListener { _, event -> touch(event) }
        }

        private fun overflow() = (scroll.getChildAt(0)?.height ?: 0) - scroll.height

        private fun thumbLength(overflow: Int) =
            (trackLength * scroll.height / (scroll.height + overflow)).coerceAtLeast(u * 8).coerceAtMost(trackLength)

        private fun thumbTop(overflow: Int) =
            trackTop + (trackLength - thumbLength(overflow)) * scroll.scrollY.coerceIn(0, overflow) / overflow

        private fun touch(event: MotionEvent): Boolean {
            val overflow = overflow()
            if (overflow <= 0) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val held = event.y - thumbTop(overflow)
                    val slack = u * 2
                    grab = held.takeIf {
                        event.y in trackTop..(trackTop + trackLength) && it in -slack..(thumbLength(overflow) + slack)
                    }
                    if (grab != null) scroll.fling(0) // Stops a scroll still in motion.
                }
                MotionEvent.ACTION_MOVE -> grab?.let {
                    val travel = trackLength - thumbLength(overflow)
                    if (travel > 0) {
                        val part = ((event.y - it - trackTop) / travel).coerceIn(0f, 1f)
                        scroll.scrollTo(0, (part * overflow).roundToInt())
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (grab == null) {
                        // A screenful, in whole rows.
                        val page = (scroll.height / rowHeight).coerceAtLeast(1) * rowHeight
                        // At one end already, the button goes to the other.
                        val to = when {
                            event.y < trackTop -> if (scroll.scrollY <= 0) overflow else scroll.scrollY - page
                            event.y > height - rowHeight -> if (scroll.scrollY >= overflow) 0 else scroll.scrollY + page
                            else -> scroll.scrollY
                        }.coerceIn(0, overflow)
                        if (General.animation(context)) scroll.smoothScrollTo(0, to) else scroll.scrollTo(0, to)
                    }
                    grab = null
                }
                MotionEvent.ACTION_CANCEL -> grab = null
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            val overflow = overflow()
            if (overflow <= 0) return
            val x = width / 2f
            button(canvas, x, rowHeight / 2f, up = true)
            button(canvas, x, height - rowHeight / 2f, up = false)
            paint.color = palette.accent(110)
            canvas.drawRect(x - u * 0.2f, trackTop, x + u * 0.2f, trackTop + trackLength, paint)
            paint.color = palette.lit
            val top = thumbTop(overflow)
            canvas.drawRoundRect(x - u, top, x + u, top + thumbLength(overflow), u, u, paint)
        }

        // A circle holding a double chevron.
        private fun button(canvas: Canvas, x: Float, y: Float, up: Boolean) {
            paint.color = palette.accent(if (palette.day) 255 else 130)
            canvas.drawCircle(x, y, u * 4.4f, paint)
            paint.color = Color.WHITE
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

/**
 * The column down the right edge of a page under a title bar, with the back button level with the
 * first row. Every page puts it here, so the button never moves. Give it [baseWidth] to start with.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class EdgeColumn(context: Context, onBack: () -> Unit) : LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    val baseWidth = max((u * 17).roundToInt(), metrics.sidePadding)
    val back = FrameLayout(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val button = ImageView(context).apply {
            setImageResource(R.drawable.ic_back)
            background = skin.pictureButton()
            val pad = (u * 0.5f).roundToInt()
            setPadding(pad, pad, pad, pad)
        }
        back.addView(button, FrameLayout.LayoutParams(MATCH_PARENT, (u * 10.8f).roundToInt(), Gravity.CENTER).apply {
            leftMargin = (u * 0.6f).roundToInt()
            rightMargin = leftMargin
        })
        back.setOnClickListener { onBack() }
        addView(back, LayoutParams(MATCH_PARENT, metrics.rowHeight).apply { topMargin = metrics.headroom })
        // Only a cutout on the right is in this column's way, and it widens the column rather than
        // eating into it. (The left one, applied here, left no width to draw the scrollbar in.)
        setOnApplyWindowInsetsListener { view, insets ->
            val inset = insets.displayCutout?.safeInsetRight ?: 0
            view.setPadding(0, 0, inset, 0)
            if (view.layoutParams.width != baseWidth + inset) {
                view.layoutParams = view.layoutParams.apply { width = baseWidth + inset }
            }
            insets
        }
    }
}
