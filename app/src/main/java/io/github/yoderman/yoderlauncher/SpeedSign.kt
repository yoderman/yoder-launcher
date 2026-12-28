package io.github.yoderman.yoderlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** The United States speed limit sign as Toyota's map screen draws it: light lettering inside a fine border. */
class SpeedSign(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = context.resources.getFont(R.font.yoder_sans_regular)
    }

    /** In miles per hour; the sign is away while there is none to show. */
    var limit: Int? = null
        set(value) {
            field = value
            visibility = if (value == null || !shown(context)) GONE else VISIBLE
            invalidate()
        }

    init {
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        val speed = limit ?: return
        val unit = width / 24f // The sign is 24 units wide and 28 tall.
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), unit * 1.6f, unit * 1.6f, paint)
        paint.color = BORDER
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit * 0.45f
        val edge = unit * 1.1f
        canvas.drawRoundRect(edge, edge, width - edge, height - edge, unit, unit, paint)
        paint.style = Paint.Style.FILL
        paint.color = INK
        paint.textSize = unit * 6.2f
        canvas.drawText("SPEED", width / 2f, unit * 7.7f, paint)
        canvas.drawText("LIMIT", width / 2f, unit * 13.6f, paint)
        paint.textSize = unit * 13f
        canvas.drawText(speed.toString(), width / 2f, unit * 24.8f, paint)
    }

    /** Follows the Setup switch again. */
    fun refresh() {
        limit = limit
    }

    companion object {
        private const val SHOWN = "speed_limit"

        private fun preferences(context: Context) = context.getSharedPreferences("navigation", Context.MODE_PRIVATE)

        /** Setup > Navigation's switch for the sign; on until turned off. */
        fun shown(context: Context) = preferences(context).getBoolean(SHOWN, true)

        fun setShown(context: Context, on: Boolean) = preferences(context).edit().putBoolean(SHOWN, on).apply()

        private val INK = Color.rgb(38, 40, 44)
        private val BORDER = Color.rgb(184, 186, 192)
    }
}
