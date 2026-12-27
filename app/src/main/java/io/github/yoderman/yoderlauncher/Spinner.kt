package io.github.yoderman.yoderlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View

/** The mockup's spinner: a ring of twelve spokes fading one into the next, turning once a second. */
class Spinner(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.ink
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        val unit = width / 24f
        paint.strokeWidth = unit * 1.8f
        val step = (SystemClock.uptimeMillis() % 1000 * 12 / 1000).toInt()
        for (spoke in 0 until 12) {
            paint.alpha = ((0.18f + spoke * 0.068f) * 255).toInt()
            canvas.save()
            canvas.rotate((spoke + step) * 30f, width / 2f, height / 2f)
            canvas.drawLine(width / 2f, unit * 3.4f, width / 2f, unit * 7.6f, paint)
            canvas.restore()
        }
        postInvalidateDelayed(1000L / 12)
    }
}
