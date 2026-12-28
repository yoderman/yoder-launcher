package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The Home weather widget, after Toyota's: the town, the sky in a box, the temperature and how old
 * that is. It shows what the Weather page shows, and a tap opens that page.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class WeatherCard(
    context: Context,
    u: Float,
    private val position: () -> Pair<Double, Double>?,
    private val open: () -> Unit,
) : WidgetCard(context, u, TICK_MILLIS) {
    private val changed: () -> Unit = { invalidate() }
    private val corner = image(R.drawable.ic_wx_partly)

    override fun seen(visible: Boolean) {
        if (visible) Weather.watch(changed) else Weather.unwatch(changed)
    }

    override fun tick() {
        position()?.let { Weather.refresh(context, it.first, it.second) }
        invalidate()
    }

    override fun tapped() = open()

    override fun content(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val edge = u * 3f
        val report = Weather.report
        if (!narrow) draw(canvas, corner, w - u * 7f, u * 2f, u * 4.5f)
        val title = report?.place ?: context.getString(if (report == null) R.string.widget_weather else R.string.weather_here)
        line(canvas, title, edge, u * 1.8f, u * if (narrow) 3.9f else 5f, w - edge - u * if (narrow) 2f else 8f)
        if (report == null) {
            val message = when {
                position() == null -> R.string.weather_no_position
                Weather.failed -> R.string.weather_failed
                else -> R.string.weather_loading
            }
            line(canvas, context.getString(message), w / 2, h / 2 - u * 2f, u * 4f, w - edge * 2, align = Paint.Align.CENTER)
            return
        }

        val now = report.current
        val unit = if (report.fahrenheit) "°F" else "°C"
        val box = min(min(u * 21f, h * 0.5f), w * 0.42f)
        val top = u * if (narrow) 7.7f else 11f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = theme.veil(66)
        canvas.drawRect(edge, top, edge + box, top + box, paint)
        paint.style = Paint.Style.FILL
        draw(canvas, image(skyIcon(now.sky)), edge + box * 0.125f, top + box * 0.125f, box * 0.75f)

        val x = edge + box + u * if (narrow) 2.3f else 4.7f
        val sky = context.getString(skyName(now.sky))
        line(canvas, "${now.temperature}$unit", x, top + u * if (narrow) 2.5f else 0f, u * if (narrow) 7f else 10f)
        if (narrow) {
            line(canvas, sky, edge, top + box + u * 0.5f, u * 4f, w - edge * 2)
        } else {
            line(canvas, sky, x, top + u * 11.5f, u * 4.7f)
            report.days.firstOrNull()?.let {
                line(canvas, "${it.high}° / ${it.low}°", x, top + u * 17.5f, u * 4f, color = theme.hint)
            }
        }

        if (tall) {
            val facts = mutableListOf(context.getString(R.string.weather_feels) to "${now.feelsLike}$unit")
            if (!narrow) {
                val compass = resources.getStringArray(R.array.compass)
                val from = compass[(now.windFrom / 45f).roundToInt().mod(compass.size)]
                val speed = if (report.fahrenheit) "mph" else "km/h"
                facts += context.getString(R.string.weather_wind) to "$from ${now.wind} $speed"
            }
            for (hour in report.hours) {
                facts += context.getString(R.string.weather_in_hours, hour.ahead) to "${hour.temperature}$unit"
            }
            var y = u * if (narrow) 40f else 36f
            for ((label, value) in facts) {
                val taken = line(canvas, value, w - edge, y, u * 4.3f, align = Paint.Align.RIGHT)
                line(canvas, label, edge, y, u * 4.3f, w - edge * 2 - taken - u * 2f)
                rule(canvas, edge, y + u * 7f, w - edge)
                y += u * 9f
            }
        }

        val minutes = ((SystemClock.elapsedRealtime() - report.taken) / 60_000).toInt()
        val age = if (minutes < 5) context.getString(R.string.weather_as_now) else context.getString(R.string.weather_as_of, minutes)
        line(canvas, age, w - edge, h - u * 5f, u * 3.3f, w - edge * 2, theme.hint, Paint.Align.RIGHT)
    }

    private companion object {
        const val TICK_MILLIS = 30_000L
    }
}
