package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.min

/**
 * The Home phone widget, after Toyota's: a button for each favourite, which calls it, and one for
 * Android Auto when it can be brought up. [openPhone] is given a contact to show, or whether to show
 * the contacts, from which favourites are chosen.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class PhoneCard(
    context: Context,
    u: Float,
    private val openPhone: (name: String?, contacts: Boolean) -> Unit,
    private val message: (String) -> Unit,
) : WidgetCard(context, u, TICK_MILLIS) {
    private val bluetooth = Bluetooth(context).apply { onReady = { tick() } }
    private val handset = image(R.drawable.ic_phone)
    private val projection = image(R.drawable.ic_now_playing)
    private var favorites = emptyList<Pair<String, List<String>>>()
    private var connected = false
    private var android = false

    override fun seen(visible: Boolean) {
        if (visible) {
            bluetooth.open()
            PhoneLink.bind(context)
        } else {
            bluetooth.close()
        }
    }

    override fun tick() {
        favorites = PhoneData.favorites(context).groupBy({ it.first }, { it.second }).toList()
        connected = bluetooth.phones().any { bluetooth.connected(it, Link.PHONE) }
        android = Projection.available(context)
        invalidate()
    }

    override fun tapped() = openPhone(null, false)

    private fun call(name: String, numbers: List<String>) {
        if (numbers.size > 1) return openPhone(name, false)
        val clean = numbers.first().filter { it.isDigit() || it in "+*#,;" }
        val sent = clean.isNotEmpty() && PhoneLink.dial(clean)
        message(context.getString(if (sent) R.string.phone_dialing else R.string.phone_no_phone))
    }

    override fun content(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = u * 1.7f
        val gap = u * 1.3f
        var bottom = h - pad
        if (android) {
            val high = u * if (tall) 14f else 11f
            val bounds = RectF(pad, bottom - high, w - pad, bottom)
            button(canvas, bounds, theme.primary) { Projection.open(context) }
            label(canvas, bounds, context.getString(R.string.phone_android_auto), u * if (narrow) 4f else 4.7f, projection)
            bottom -= high + gap
        }
        if (!connected) {
            line(canvas, context.getString(R.string.menu_phone), u * 3f, u * 1.8f, u * 5f)
            line(
                canvas, context.getString(R.string.phone_not_connected), w / 2, (u * 6f + bottom) / 2 - u * 2.5f,
                u * if (narrow) 3.9f else 4.7f, w - pad * 2, align = Paint.Align.CENTER,
            )
            return
        }
        val columns = if (narrow) 1 else 2
        val rows = if (narrow) { if (tall) 5 else 2 } else { if (tall) 3 else 2 }
        val wide = (w - pad * 2 - gap * (columns - 1)) / columns
        val high = (bottom - pad - gap * (rows - 1)) / rows
        for (i in 0 until columns * rows) {
            val left = pad + (i % columns) * (wide + gap)
            val top = pad + (i / columns) * (high + gap)
            val bounds = RectF(left, top, left + wide, top + high)
            val favorite = favorites.getOrNull(i)
            if (favorite == null) {
                button(canvas, bounds, Color.TRANSPARENT) { openPhone(null, true) }
                val size = min(u * 3.7f, high * 0.3f)
                val lines = context.getString(R.string.phone_add_tile).split('\n')
                lines.forEachIndexed { index, words ->
                    val y = bounds.centerY() + (index - lines.size / 2f) * size * 1.2f
                    line(canvas, words, bounds.centerX(), y, size, wide - u * 2f, theme.hint, Paint.Align.CENTER)
                }
            } else {
                button(canvas, bounds, theme.veil(20)) { call(favorite.first, favorite.second) }
                label(canvas, bounds, favorite.first, u * if (narrow) 4.3f else 5f, handset)
            }
        }
    }

    /** A picture and words, together in the middle of [bounds]. */
    private fun label(canvas: Canvas, bounds: RectF, words: String, size: Float, picture: android.graphics.drawable.Drawable) {
        val side = size * 0.85f
        val space = u * 1.7f
        val room = bounds.width() - side - space - u * 3f
        val taken = min(measure(words, size), room)
        val left = bounds.centerX() - (side + space + taken) / 2
        draw(canvas, picture, left, bounds.centerY() - side / 2, side)
        line(canvas, words, left + side + space, bounds.centerY() - size * 0.6f, size, room)
    }

    private companion object {
        const val TICK_MILLIS = 2_000L
    }
}
