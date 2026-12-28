package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * The picture in one of the map strip's round buttons. Every ring and the signs inside are drawn with
 * the same stroke. Shapes are laid out in a square [BOX] units across.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class RailSymbol(context: Context, look: Look) : View(context) {
    /** What the button shows. The first four are the view button's: Toyota's compass, and re-center. */
    enum class Look { NORTH, FOLLOW, TILTED, RECENTER, PLUS, MINUS }

    var look = look
        set(value) {
            field = value
            invalidate()
        }

    /** White over a dark strip, dark over a light one. */
    var ink = Color.WHITE
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val regular = resources.getFont(R.font.yoder_sans_regular)
    private val medium = resources.getFont(R.font.yoder_sans_medium)
    private val recenter = context.getDrawable(R.drawable.ic_recenter)!!.mutate()

    private val chevron = Path().apply {
        moveTo(24f, 22.5f)
        lineTo(33f, 39f)
        lineTo(24f, 35.5f)
        lineTo(15f, 39f)
        close()
    }

    // The car's slice, as on the map: its tip in the middle and its curved foot on the ring.
    private val slice = Path().apply {
        val half = Math.toRadians(27.5)
        val x = (SLICE * sin(half)).toFloat()
        val y = (SLICE * cos(half)).toFloat()
        moveTo(MIDDLE, MIDDLE)
        lineTo(MIDDLE + x, MIDDLE + y)
        arcTo(MIDDLE - SLICE, MIDDLE - SLICE, MIDDLE + SLICE, MIDDLE + SLICE, 62.5f, 55f, false)
        close()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.scale(width / BOX, height / BOX)
        when (look) {
            // By night north up is a white disc, as Toyota's is.
            Look.NORTH -> {
                if (ink == Color.WHITE) disc(canvas) else ring(canvas)
                paint.style = Paint.Style.FILL
                paint.color = NORTH_RED
                canvas.drawPath(chevron, paint)
                words(canvas, "N", 20f, 18f, regular)
            }
            Look.FOLLOW -> {
                paint.style = Paint.Style.FILL
                paint.color = CAR_RED
                canvas.drawPath(slice, paint)
                ring(canvas)
            }
            Look.TILTED -> {
                ring(canvas)
                paint.style = Paint.Style.FILL_AND_STROKE
                paint.strokeWidth = 0.6f
                paint.color = ink
                words(canvas, "3D", 31f, 20f, medium)
            }
            Look.RECENTER -> {
                ring(canvas)
                recenter.setTint(ink)
                recenter.setBounds(12, 12, 36, 36)
                recenter.draw(canvas)
            }
            Look.PLUS, Look.MINUS -> {
                ring(canvas)
                canvas.drawLine(14f, MIDDLE, 34f, MIDDLE, paint)
                if (look == Look.PLUS) canvas.drawLine(MIDDLE, 14f, MIDDLE, 34f, paint)
            }
        }
    }

    private fun ring(canvas: Canvas) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = ink
        canvas.drawCircle(MIDDLE, MIDDLE, MIDDLE - STROKE / 2, paint)
    }

    private fun disc(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = ink
        canvas.drawCircle(MIDDLE, MIDDLE, MIDDLE, paint)
    }

    private fun words(canvas: Canvas, text: String, baseline: Float, size: Float, face: android.graphics.Typeface) {
        paint.textSize = size
        paint.typeface = face
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(text, MIDDLE, baseline, paint)
    }

    private companion object {
        const val BOX = 48f
        const val MIDDLE = BOX / 2
        const val STROKE = 4.4f
        const val SLICE = 20.4f // Reaches just under the ring, so that no gap shows.
        val NORTH_RED = Color.rgb(216, 16, 46)
        val CAR_RED = Color.rgb(255, 10, 54)
    }
}
