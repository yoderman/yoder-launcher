package io.github.yoderman.yoderlauncher

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** Modern's sizes, in the unit of which the screen's height is 100, and the places it puts things. */
class ModernLayout(val u: Float, val width: Int, val height: Int) {
    val margin = px(MARGIN)
    val top = px(TOP) // Below the status pill.
    val gap = px(MARGIN)
    val dock = px(DOCK)
    private val column = (width - margin - 2 * gap) / 3f

    fun px(units: Float) = (u * units).roundToInt()

    /** A Home widget [span] columns wide, starting at [start] of the three. */
    fun columns(start: Int, span: Int): Rect {
        val left = (start * (column + gap)).roundToInt()
        return Rect(left, top, left + (column * span + gap * (span - 1)).roundToInt(), height - margin)
    }

    /** The full screen map. */
    fun whole() = Rect(0, margin, width - margin, height - margin)

    companion object {
        const val MARGIN = 1.333f
        const val TOP = 10.667f
        const val RADIUS = 3.333f
        const val DOCK = 14.667f
    }
}

/** The page's colour everywhere but a rounded window at [hole], through which the map shows. */
private fun drawAround(canvas: Canvas, view: View, hole: RectF, radius: Float, paint: Paint, path: Path) {
    path.reset()
    path.fillType = Path.FillType.EVEN_ODD
    path.addRect(0f, 0f, view.width.toFloat(), view.height.toFloat(), Path.Direction.CW)
    if (!hole.isEmpty) path.addRoundRect(hole, radius, radius, Path.Direction.CW)
    paint.style = Paint.Style.FILL
    paint.color = palette.bar
    canvas.drawPath(path, paint)
}

/** Rounds off the full screen map's corners. */
@SuppressLint("ViewConstructor") // Only ever built in code.
class ModernMapFrame(context: Context, private val u: Float) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val hole = RectF(ModernLayout(u, width, height).whole())
        drawAround(canvas, this, hole, u * ModernLayout.RADIUS, paint, path)
    }
}

/**
 * Modern's Home: up to three columns of widgets to a page, of which the map takes two, with more pages a
 * swipe to the side. Holding a widget down lets them be dragged into another order. The map itself is
 * behind this view and doesn't move; its place here is a window that does.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class ModernHome(
    context: Context,
    startPage: Int,
    private val face: (Widget) -> View,
    private val moved: () -> Unit, // The map's window has moved.
    private val reordered: () -> Unit,
    private val tips: () -> Unit,
) : FrameLayout(context) {
    private val u = ScreenMetrics(context).u
    private val track = FrameLayout(context)
    private var order = load(context)
    private val cards = mutableMapOf<Widget, View>()
    private val places = mutableMapOf<Widget, Pair<Int, Int>>() // The page and first column of each.
    private var pages = 1
    var page = startPage
        private set
    var editing = false
        private set

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var swiping = false
    private var dragged: View? = null
    private var sliding: ValueAnimator? = null
    private val hold = Runnable {
        // What was touched is told to forget it, and the rest of the touch comes here.
        val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        edit(true)
        dragged = cardAt(downX, downY)?.also { lift(it) }
    }

    init {
        setWillNotDraw(false)
        arrange()
        addView(track, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** Puts the widgets on their pages, in order. */
    private fun arrange() {
        places.clear()
        var at = 0
        var used = 0
        for (widget in order) {
            if (used + span(widget) > COLUMNS) {
                at++
                used = 0
            }
            places[widget] = at to used
            used += span(widget)
        }
        pages = at + 1
    }

    /** Where a widget is when its own page is shown. */
    private fun box(widget: Widget, layout: ModernLayout = layout()) =
        layout.columns(places.getValue(widget).second, span(widget))

    private fun layout() = ModernLayout(u, width, height)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Not during this layout, which the new views would miss.
        post { build() }
    }

    private fun build() {
        if (width == 0) return
        val layout = layout()
        track.removeAllViews()
        cards.clear()
        // As wide as all its pages, so that none of them is cut off.
        track.layoutParams = LayoutParams(pages * width, MATCH_PARENT)
        for (widget in order) {
            val box = box(widget, layout)
            val card = if (widget == Widget.NAVIGATION) View(context) else face(widget)
            card.clipToOutline = true
            cards[widget] = card
            place(card, box.left + places.getValue(widget).first * width, box.top, box.width(), box.height())
        }
        val at = pages - 1
        val used = order.filter { places.getValue(it).first == at }.sumOf { span(it) }
        if (used < COLUMNS) {
            val box = layout.columns(used, 1)
            val wide = layout.px(30f)
            val tall = layout.px(10f)
            val x = box.left + at * width + (box.width() - wide) / 2
            place(button(R.string.modern_tips) { tips() }, x, layout.px(31.7f), wide, tall)
            place(button(R.string.modern_customize) { edit(true) }, x, layout.px(45f), wide, tall)
        }
        page = page.coerceIn(0, pages - 1)
        removeViews(1, childCount - 1)
        if (editing) {
            cards.values.forEach { it.foreground = outline() }
            addView(
                button(R.string.modern_done, palette.accent) { edit(false) },
                LayoutParams(layout.px(21.7f), layout.px(8f)).apply {
                    leftMargin = layout.px(12.7f)
                    topMargin = layout.margin
                },
            )
            addView(
                AppText(context).apply {
                    setText(R.string.modern_reorder)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 3)
                    setTextColor(palette.hint)
                },
                LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    leftMargin = layout.px(37f)
                    topMargin = layout.px(3f)
                },
            )
        }
        shift(-page * width.toFloat())
    }

    private fun place(view: View, x: Int, y: Int, w: Int, h: Int) =
        track.addView(view, LayoutParams(w, h).apply {
            leftMargin = x
            topMargin = y
        })

    private fun button(label: Int, fill: Int = palette.pill, action: () -> Unit) = AppText(context).apply {
        setText(label)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 3.7f)
        setTextColor(if (fill == palette.pill) palette.ink else android.graphics.Color.WHITE)
        gravity = Gravity.CENTER
        background = ModernSkin.rounded(fill, u * 2.7f)
        setOnClickListener { action() }
    }

    private fun outline() = GradientDrawable().apply {
        cornerRadius = u * ModernLayout.RADIUS
        setStroke((u * 0.5f).roundToInt(), palette.accent, u * 1.6f, u)
    }

    fun edit(on: Boolean) {
        if (editing == on) return
        editing = on
        build()
        invalidate()
    }

    /** The map's place on its own page, the page being shown or not. */
    fun mapPlace(layout: ModernLayout): Rect = box(Widget.NAVIGATION, layout)

    /** How far the map's window is from [mapPlace] now. */
    fun mapShift(): Pair<Float, Float> {
        val card = cards[Widget.NAVIGATION]
        val away = (places.getValue(Widget.NAVIGATION).first * width).toFloat()
        return away + track.translationX + (card?.translationX ?: 0f) to (card?.translationY ?: 0f)
    }

    private fun shift(x: Float) {
        track.translationX = x
        invalidate()
        moved()
    }

    private fun hole(): RectF {
        if (width == 0) return RectF()
        val (x, y) = mapShift()
        return RectF(box(Widget.NAVIGATION)).apply { offset(x, y) }
    }

    override fun onDraw(canvas: Canvas) {
        val hole = RectF(ModernLayout(u, width, height).whole())
        drawAround(canvas, this, hole, u * ModernLayout.RADIUS, paint, path)
    }
}

/**
 * Modern's Home: up to three columns of widgets to a page, of which the map takes two, with more pages a
 * swipe to the side. Holding a widget down lets them be dragged into another order. The map itself is
 * behind this view and doesn't move; its place here is a window that does.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class ModernHome(
    context: Context,
    startPage: Int,
    private val face: (Widget) -> View,
    private val moved: () -> Unit, // The map's window has moved.
    private val reordered: () -> Unit,
    private val tips: () -> Unit,
) : FrameLayout(context) {
    private val u = ScreenMetrics(context).u
    private val track = FrameLayout(context)
    private var order = load(context)
    private val cards = mutableMapOf<Widget, View>()
    private val places = mutableMapOf<Widget, Pair<Int, Int>>() // The page and first column of each.
    private var pages = 1
    var page = startPage
        private set
    var editing = false
        private set

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var swiping = false
    private var dragged: View? = null
    private var sliding: ValueAnimator? = null
    private val hold = Runnable {
        // What was touched is told to forget it, and the rest of the touch comes here.
        val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        edit(true)
        dragged = cardAt(downX, downY)?.also { lift(it) }
    }

    init {
        setWillNotDraw(false)
        arrange()
        addView(track, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** Puts the widgets on their pages, in order. */
    private fun arrange() {
        places.clear()
        var at = 0
        var used = 0
        for (widget in order) {
            if (used + span(widget) > COLUMNS) {
                at++
                used = 0
            }
            places[widget] = at to used
            used += span(widget)
        }
        pages = at + 1
    }

    /** Where a widget is when its own page is shown. */
    private fun box(widget: Widget, layout: ModernLayout = layout()) =
        layout.columns(places.getValue(widget).second, span(widget))

    private fun layout() = ModernLayout(u, width, height)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Not during this layout, which the new views would miss.
        post { build() }
    }

    private fun build() {
        if (width == 0) return
        val layout = layout()
        track.removeAllViews()
        cards.clear()
        // As wide as all its pages, so that none of them is cut off.
        track.layoutParams = LayoutParams(pages * width, MATCH_PARENT)
        for (widget in order) {
            val box = box(widget, layout)
            val card = if (widget == Widget.NAVIGATION) View(context) else face(widget)
            card.clipToOutline = true
            cards[widget] = card
            place(card, box.left + places.getValue(widget).first * width, box.top, box.width(), box.height())
        }
        val at = pages - 1
        val used = order.filter { places.getValue(it).first == at }.sumOf { span(it) }
        if (used < COLUMNS) {
            val box = layout.columns(used, 1)
            val wide = layout.px(30f)
            val tall = layout.px(10f)
            val x = box.left + at * width + (box.width() - wide) / 2
            place(button(R.string.modern_tips) { tips() }, x, layout.px(31.7f), wide, tall)
            place(button(R.string.modern_customize) { edit(true) }, x, layout.px(45f), wide, tall)
        }
        page = page.coerceIn(0, pages - 1)
        removeViews(1, childCount - 1)
        if (editing) {
            cards.values.forEach { it.foreground = outline() }
            addView(
                button(R.string.modern_done, palette.accent) { edit(false) },
                LayoutParams(layout.px(21.7f), layout.px(8f)).apply {
                    leftMargin = layout.px(12.7f)
                    topMargin = layout.margin
                },
            )
            addView(
                AppText(context).apply {
                    setText(R.string.modern_reorder)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 3)
                    setTextColor(palette.hint)
                },
                LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    leftMargin = layout.px(37f)
                    topMargin = layout.px(3f)
                },
            )
        }
        shift(-page * width.toFloat())
    }

    private fun place(view: View, x: Int, y: Int, w: Int, h: Int) =
        track.addView(view, LayoutParams(w, h).apply {
            leftMargin = x
            topMargin = y
        })

    private fun button(label: Int, fill: Int = palette.pill, action: () -> Unit) = AppText(context).apply {
        setText(label)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 3.7f)
        setTextColor(if (fill == palette.pill) palette.ink else android.graphics.Color.WHITE)
        gravity = Gravity.CENTER
        background = ModernSkin.rounded(fill, u * 2.7f)
        setOnClickListener { action() }
    }

    private fun outline() = GradientDrawable().apply {
        cornerRadius = u * ModernLayout.RADIUS
        setStroke((u * 0.5f).roundToInt(), palette.accent, u * 1.6f, u)
    }

    fun edit(on: Boolean) {
        if (editing == on) return
        editing = on
        build()
        invalidate()
    }

    /** The map's place on its own page, the page being shown or not. */
    fun mapPlace(layout: ModernLayout): Rect = box(Widget.NAVIGATION, layout)

    /** How far the map's window is from [mapPlace] now. */
    fun mapShift(): Pair<Float, Float> {
        val card = cards[Widget.NAVIGATION]
        val away = (places.getValue(Widget.NAVIGATION).first * width).toFloat()
        return away + track.translationX + (card?.translationX ?: 0f) to (card?.translationY ?: 0f)
    }

    private fun shift(x: Float) {
        track.translationX = x
        invalidate()
        moved()
    }

    private fun hole(): RectF {
        val card = cards[Widget.NAVIGATION] ?: return RectF()
        val x = track.translationX + card.translationX
        val y = card.translationY
        return RectF(card.left + x, card.top + y, card.right + x, card.bottom + y)
    }

    override fun onDraw(canvas: Canvas) {
        drawAround(canvas, this, hole(), u * ModernLayout.RADIUS, paint, path)
        if (editing || pages < 2) return
        // The page marks, at the top left.
        var x = u * 2
        val y = u * 4.83f
        for (i in 0 until pages) {
            val wide = u * if (i == page) 3.3f else 1.2f
            paint.color = faded(palette.hint, if (i == page) 255 else 100)
            canvas.drawRoundRect(x, y, x + wide, y + u, u / 2, u / 2, paint)
            x += wide + u * 1.3f
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // Touches in the map's window go to the map and its buttons beneath.
        if (!editing && event.actionMasked == MotionEvent.ACTION_DOWN && hole().contains(event.x, event.y)) return false
        return super.dispatchTouchEvent(event)
    }

    /** The widget's box as seen now, with the page's slide but no drag. */
    private fun seen(widget: Widget) = RectF(box(widget)).apply {
        offset(places.getValue(widget).first * width + track.translationX, 0f)
    }

    private fun widgetAt(x: Float, y: Float) = order.firstOrNull { seen(it).contains(x, y) }

    private fun cardAt(x: Float, y: Float): View? = widgetAt(x, y)?.let { cards[it] }

    private fun down(event: MotionEvent) {
        sliding?.cancel()
        downX = event.x
        downY = event.y
        swiping = false
        dragged = null
        if (editing) return
        val widget = widgetAt(downX, downY) ?: return
        // The player's buttons seek when held.
        val card = cards[widget]
        val at = seen(widget)
        if (card is AudioCard && card.onButton(downX - at.left, downY - at.top)) return
        postDelayed(hold, ViewConfiguration.getLongPressTimeout() + HOLD_EXTRA)
    }

    private fun lift(card: View) {
        card.elevation = u * 2
        card.alpha = 0.9f
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down(event)
                // While editing, only the Done button still works as itself.
                return editing && !(event.y < u * ModernLayout.TOP && event.x < u * 36)
            }
            MotionEvent.ACTION_MOVE -> if (far(event)) {
                removeCallbacks(hold)
                if (abs(event.x - downX) > abs(event.y - downY)) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        return false
    }

    private fun far(event: MotionEvent) = abs(event.x - downX) > slop || abs(event.y - downY) > slop

    @SuppressLint("ClickableViewAccessibility") // Swipes and drags; the widgets take the taps.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            // Also reached when nothing under the finger wanted it; then down has been seen already.
            MotionEvent.ACTION_DOWN -> if (editing) {
                dragged = cardAt(event.x, event.y)?.also { lift(it) }
            }
            MotionEvent.ACTION_MOVE -> {
                val card = dragged
                if (card != null) {
                    card.translationX = event.x - downX
                    card.translationY = event.y - downY
                    invalidate()
                    moved()
                } else if (swiping || far(event)) {
                    swiping = true
                    removeCallbacks(hold)
                    var by = event.x - downX
                    // Stiff past either end.
                    if ((page == 0 && by > 0) || (page == pages - 1 && by < 0)) by /= 3
                    shift(-page * width + by)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                val card = dragged
                if (card != null) {
                    dragged = null
                    drop(card, event.x)
                } else if (swiping) {
                    swiping = false
                    val by = event.x - downX
                    if (event.actionMasked == MotionEvent.ACTION_UP && abs(by) > u * 12) {
                        page = (page + if (by < 0) 1 else -1).coerceIn(0, pages - 1)
                    }
                    settle()
                }
            }
        }
        return true
    }

    private fun settle() {
        sliding = ValueAnimator.ofFloat(track.translationX, -page * width.toFloat()).apply {
            duration = if (General.animation(context)) SLIDE else 0
            interpolator = DecelerateInterpolator()
            addUpdateListener { shift(it.animatedValue as Float) }
            start()
        }
    }

    /** Takes the order the widgets are now in from left to right. Dropped at a side edge, one goes a page over. */
    private fun drop(dragged: View, x: Float) {
        val over = when {
            x > width - u * 6 -> width
            x < u * 6 -> -width
            else -> 0
        }
        order = order.sortedBy {
            val card = cards.getValue(it)
            val middle = places.getValue(it).first * width + box(it).exactCenterX()
            if (card === dragged) middle + card.translationX + over else middle
        }
        save(context, order)
        arrange()
        build()
        reordered()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        sliding?.cancel()
        super.onDetachedFromWindow()
    }

    private fun span(widget: Widget) = if (widget == Widget.NAVIGATION) 2 else 1

    private companion object {
        const val COLUMNS = 3
        const val SLIDE = 250L
        const val HOLD_EXTRA = 250 // So that a slow tap isn't taken for a hold.

        val DEFAULT = listOf(Widget.NAVIGATION, Widget.AUDIO, Widget.WEATHER, Widget.PHONE)

        fun load(context: Context): List<Widget> {
            val saved = context.getSharedPreferences("home_modern", Context.MODE_PRIVATE).getString("order", null)
            val order = saved?.split(',')?.mapNotNull { name -> Widget.entries.firstOrNull { it.name == name } }
            return order?.takeIf { it.size == DEFAULT.size && it.containsAll(DEFAULT) } ?: DEFAULT
        }

        fun save(context: Context, order: List<Widget>) =
            context.getSharedPreferences("home_modern", Context.MODE_PRIVATE).edit()
                .putString("order", order.joinToString(",") { it.name }).apply()
    }
}
