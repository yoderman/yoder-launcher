package io.github.yoderman.yoderlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

/** The standard United States speed limit sign: black on white, "SPEED LIMIT" over the number. */
class SpeedSign(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    /** In miles per hour; the sign is away while there is none to show. */
    var limit: Int? = null
        set(value) {
            field = value
            visibility = if (value == null) GONE else VISIBLE
            invalidate()
        }

    init {
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        val speed = limit ?: return
        val unit = width / 24f // A sign is 24 by 30 inches.
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), unit * 2, unit * 2, paint)
        paint.color = Color.BLACK
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit * 0.9f
        val edge = unit * 1.1f
        canvas.drawRoundRect(edge, edge, width - edge, height - edge, unit * 1.4f, unit * 1.4f, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = unit * 6f
        canvas.drawText("SPEED", width / 2f, unit * 8f, paint)
        canvas.drawText("LIMIT", width / 2f, unit * 14f, paint)
        paint.textSize = unit * 15f
        canvas.drawText(speed.toString(), width / 2f, unit * 27f, paint)
    }
}
