package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

/**
 * A line with a tick at each step and a dot at the chosen one. Touching the line or dragging along it
 * moves the dot to the nearest step and tells [choose]. [u] is [ScreenMetrics.u].
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility") // Only ever built in code.
class LevelSlider(context: Context, private val u: Float, level: Int, private val choose: (Int) -> Unit) :
    View(context) {
    var level = level
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var chosen = -1 // Told last in this touch.
    private val margin get() = u * 2 // Room for the dot at either end.

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) chosen = -1
                val along = ((event.x - margin) / (width - 2 * margin)).coerceIn(0f, 1f)
                val next = (along * Brightness.STEPS).roundToInt()
                if (next != chosen) {
                    chosen = next
                    // Only moves the dot if the brightness can follow.
                    if (Brightness.allowed(context)) {
                        level = next
                        choose(next)
                    }
                }
            }
            // Asks for the permission once, when the finger lifts.
            MotionEvent.ACTION_UP -> if (!Brightness.allowed(context)) choose(chosen)
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val y = height / 2f
        val thick = (u * 0.35f).coerceAtLeast(1f)
        val span = width - 2 * margin
        paint.color = palette.veil(130)
        canvas.drawRect(margin, y - thick / 2, width - margin, y + thick / 2, paint)
        for (index in 0..Brightness.STEPS) {
            val x = margin + span * index / Brightness.STEPS
            val half = u * if (index == 0 || index == Brightness.STEPS) 2.2f else 1.5f
            canvas.drawRect(x - thick / 2, y - half, x + thick / 2, y + half, paint)
        }
        paint.color = palette.lit
        canvas.drawCircle(margin + span * level / Brightness.STEPS, y, u * 1.9f, paint)
    }
}

/** Two rows of colour squares over a run of greys, to judge the screen by. */
class TestPattern(context: Context) : View(context) {
    private val paint = Paint()

    override fun onDraw(canvas: Canvas) {
        // Laid out on a 620 by 364 grid.
        canvas.save()
        canvas.scale(width / 620f, height / 364f)
        fill(canvas, 0f, 0f, 620f, 364f, rgb(0x8C8A98))
        fill(canvas, 38f, 52f, 544f, 260f, rgb(0x111111))
        for (index in BRIGHT.indices) {
            fill(canvas, 47f + index * 76, 61f, 66f, 75f, rgb(BRIGHT[index]))
            fill(canvas, 47f + index * 76, 146f, 66f, 75f, rgb(DIM[index]))
        }
        for (index in 0 until GREYS) {
            val value = 245 - index * 29 / 2
            fill(canvas, 47f + index * 32.875f, 231f, 33f, 72f, Color.rgb(value, value, value))
        }
        canvas.restore()
    }

    private fun fill(canvas: Canvas, x: Float, y: Float, width: Float, height: Float, color: Int) {
        paint.color = color
        canvas.drawRect(x, y, x + width, y + height, paint)
    }

    private fun rgb(value: Int) = value or Color.BLACK

    private companion object {
        val BRIGHT = intArrayOf(0xFFFFFF, 0xFFFF00, 0x00FFFF, 0x00FF00, 0xFF00FF, 0xFF3300, 0x0033FF)
        val DIM = intArrayOf(0x999999, 0x999900, 0x009999, 0x009900, 0x990099, 0xBB1111, 0x000099)
        const val GREYS = 16
    }
}
