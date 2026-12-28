package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.roundToInt

/**
 * A Home card that is drawn: words and pictures placed in [u], of which the screen is 100 tall, and
 * looked at again every [every] milliseconds while it can be seen. A tap goes to whichever of the
 * [targets] laid down in the last drawing it lands on, and otherwise to the card itself.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
abstract class WidgetCard(context: Context, protected val u: Float, private val every: Long) : View(context) {
    protected val theme = palette
    private val regular = resources.getFont(R.font.yoder_sans_regular)
    private val narrowFont = resources.getFont(R.font.yoder_sans_narrow_regular)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val targets = mutableListOf<Pair<RectF, () -> Unit>>()
    private var held = NONE
    private var ticking = false

    protected val narrow get() = width < u * 70
    protected val tall get() = height > u * 60

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            postDelayed(this, every)
        }
    }

    // Held down on a card that does something for that; letting go then does nothing more.
    private val longPress = Runnable {
        if (held != NONE && performLongClick()) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            held = NONE
            invalidate()
        }
    }

    init {
        background = CardDrawable(u)
        isClickable = true
    }

    /** Called when the card comes into view, and every [every] after. */
    protected open fun tick() = invalidate()

    protected open fun tapped() {}

    /** The card has come into view, or gone. */
    protected open fun seen(visible: Boolean) {}

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        watch(isVisible && isAttachedToWindow)
    }

    override fun onDetachedFromWindow() {
        watch(false)
        super.onDetachedFromWindow()
    }

    private fun watch(on: Boolean) {
        if (on == ticking) return
        ticking = on
        seen(on)
        removeCallbacks(ticker)
        if (on) post(ticker)
    }

    override fun onDraw(canvas: Canvas) {
        targets.clear()
        paint.style = Paint.Style.FILL
        content(canvas)
    }

    protected abstract fun content(canvas: Canvas)

    /** A button: [bounds] is filled, lit while held, and does [action]. */
    protected fun button(canvas: Canvas, bounds: RectF, fill: Int, action: () -> Unit) {
        paint.color = fill
        canvas.drawRect(bounds, paint)
        if (held == targets.size) {
            paint.color = theme.veil(40)
            canvas.drawRect(bounds, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = theme.veil(66)
        canvas.drawRect(bounds, paint)
        paint.style = Paint.Style.FILL
        targets += bounds to action
    }

    protected fun measure(words: String, size: Float): Float {
        text.textSize = size
        text.typeface = regular
        return text.measureText(words)
    }

    /**
     * One line with its top at [y] starting at [x], or centred or ending there, by [align]. Narrow if
     * regular is too wide for [room], and cut short if Narrow is too. Returns the width it took.
     */
    protected fun line(
        canvas: Canvas, words: String, x: Float, y: Float, size: Float,
        room: Float = width - x, color: Int = theme.ink, align: Paint.Align = Paint.Align.LEFT,
    ): Float {
        text.textSize = size
        text.color = color
        text.typeface = regular
        text.textAlign = Paint.Align.LEFT
        if (text.measureText(words) > room) text.typeface = narrowFont
        val fitted = TextUtils.ellipsize(words, text, room, TextUtils.TruncateAt.END).toString()
        val wide = text.measureText(fitted)
        val start = when (align) {
            Paint.Align.LEFT -> x
            Paint.Align.CENTER -> x - wide / 2
            Paint.Align.RIGHT -> x - wide
        }
        canvas.drawText(fitted, start, y - text.fontMetrics.ascent, text)
        return wide
    }

    protected fun rule(canvas: Canvas, left: Float, y: Float, right: Float) {
        paint.color = theme.veil(66)
        canvas.drawRect(left, y, right, y + 1f, paint)
    }

    protected fun image(id: Int): Drawable = context.getDrawable(id)!!.mutate().apply { setTint(theme.icon) }

    protected fun draw(canvas: Canvas, picture: Drawable, x: Float, y: Float, side: Float) {
        picture.setBounds(x.roundToInt(), y.roundToInt(), (x + side).roundToInt(), (y + side).roundToInt())
        picture.draw(canvas)
    }

    private fun targetAt(event: MotionEvent): Int {
        val target = targets.indexOfFirst { it.first.contains(event.x, event.y) }
        if (target >= 0) return target
        return if (event.x in 0f..width.toFloat() && event.y in 0f..height.toFloat()) CARD else NONE
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = targetAt(event)
                if (isLongClickable) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (targetAt(event) != held) held = NONE
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                held = NONE
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val at = targetAt(event)
                if (at != NONE && at == held) {
                    playSoundEffect(SoundEffectConstants.CLICK)
                    if (at == CARD) tapped() else targets.getOrNull(at)?.second?.invoke()
                }
                held = NONE
            }
        }
        invalidate()
        return true
    }

    private companion object {
        const val NONE = -1
        const val CARD = -2
    }
}
