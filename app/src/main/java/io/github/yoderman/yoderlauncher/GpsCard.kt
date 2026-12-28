package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The Home GPS widget, which Toyota has no counterpart of: speed, height above sea level, and the
 * car's pitch and roll. Holding it down while parked on level ground sets what level is.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class GpsCard(context: Context, u: Float, private val message: (String) -> Unit) :
    WidgetCard(context, u, TICK_MILLIS), SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val accelerometer = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val preferences = context.getSharedPreferences("gps", Context.MODE_PRIVATE)
    private val felt = FloatArray(3) // Smoothed, in the screen's directions.
    private var feltAt = 0L
    private var level = preferences.getString(LEVEL, null)?.split(',')?.mapNotNull { it.toFloatOrNull() }
        ?.takeIf { it.size == 3 }?.toFloatArray()
    private var angles: Attitude.Angles? = null
    private val shape = Path()

    init {
        isLongClickable = true
    }

    override fun seen(visible: Boolean) {
        if (!visible) {
            sensors?.unregisterListener(this)
            feltAt = 0
        } else if (accelerometer != null) {
            sensors?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    @Suppress("DEPRECATION") // The replacement for defaultDisplay needs Android 11.
    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = event.values
        // The sensor's directions are those of the device held its natural way up.
        val turned = context.getSystemService(WindowManager::class.java).defaultDisplay.rotation
        val next = when (turned) {
            Surface.ROTATION_90 -> floatArrayOf(-y, x, z)
            Surface.ROTATION_180 -> floatArrayOf(-x, -y, z)
            Surface.ROTATION_270 -> floatArrayOf(y, -x, z)
            else -> floatArrayOf(x, y, z)
        }
        // Bumps are smoothed away, over about as long as GPS takes to notice a change of speed.
        val now = SystemClock.elapsedRealtime()
        val share = if (feltAt == 0L) 1f else ((now - feltAt) / (SMOOTHING_MILLIS + (now - feltAt)))
        for (i in 0..2) felt[i] += (next[i] - felt[i]) * share
        feltAt = now
    }

    override fun tick() {
        val reference = level
        val speedingUp = Drive.speedingUp()
        val turning = Drive.turning()
        // In hard braking or a sharp corner GPS is too far behind to correct for, so the angles hold.
        if (reference != null && feltAt != 0L && abs(speedingUp) < HARD && abs(turning) < HARD) {
            angles = Attitude.angles(felt, reference, speedingUp, turning)
        }
        invalidate()
    }

    override fun performLongClick(): Boolean {
        super.performLongClick()
        if ((Drive.speed() ?: 0f) > STILL) {
            message(context.getString(R.string.gps_level_moving))
        } else if (feltAt == 0L) {
            message(context.getString(R.string.gps_no_accelerometer))
        } else {
            level = felt.copyOf()
            preferences.edit().putString(LEVEL, felt.joinToString(",")).apply()
            tick()
            message(context.getString(R.string.gps_level_set))
        }
        return true
    }

    override fun content(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val imperial = General.units(context) >= 2
        val speed = Drive.speed()?.let { (it * if (imperial) MPH else KMH).roundToInt().toString() } ?: DASH
        val altitude = Drive.altitude()?.let { String.format(Locale.US, "%,d", (it * if (imperial) FEET else 1.0).roundToInt()) } ?: DASH
        val speedUnit = if (imperial) "mph" else "km/h"
        val heightUnit = if (imperial) "ft" else "m"

        if (!tall && !narrow) {
            reading(canvas, R.string.gps_speed, speed, speedUnit, u * 3.3f, u * 1.6f, u * 10f)
            reading(canvas, R.string.gps_altitude, altitude, heightUnit, w / 2 + u * 1.7f, u * 1.6f, u * 10f)
            rule(canvas, u * 3f, u * 17.3f, w - u * 3f)
            for (side in 0..1) {
                val x = w / 2 * side
                car(canvas, side, x + u * 3f, u * 20.5f, u * 19f)
                line(canvas, angle(side), x + u * 24f, u * 21f, u * 6.7f, w / 2 - u * 24f)
                line(canvas, name(side), x + u * 24f, u * 29f, u * 3.3f, w / 2 - u * 24f, theme.hint)
            }
        } else if (!tall) {
            reading(canvas, R.string.gps_speed, speed, speedUnit, u * 2.7f, u * 1.3f, u * 7.7f)
            line(canvas, "$altitude $heightUnit", u * 2.7f, u * 14f, u * 4.3f)
            for (side in 0..1) figure(canvas, side, w / 4 + w / 2 * side, u * 20f, u * 14f, u * 5f)
        } else {
            val large = u * if (narrow) 12f else 16f
            reading(canvas, R.string.gps_speed, speed, speedUnit, u * 3.3f, u * 2.7f, large)
            reading(canvas, R.string.gps_altitude, altitude, heightUnit, u * 3.3f, u * if (narrow) 22f else 26f, u * if (narrow) 7.3f else 9.3f)
            val top = u * if (narrow) 40f else 45f
            rule(canvas, u * 3f, top - u * 2f, w - u * 3f)
            val wide = u * if (narrow) 20f else 30f
            for (side in 0..1) figure(canvas, side, w / 4 + w / 2 * side, top, wide, u * 6.7f)
        }
        if (level == null && accelerometer != null) {
            line(canvas, context.getString(R.string.gps_hold_level), w / 2, h - u * 4.5f, u * 3.2f, w - u * 2f, theme.hint, Paint.Align.CENTER)
        }
    }

    private fun reading(canvas: Canvas, label: Int, value: String, unit: String, x: Float, y: Float, size: Float) {
        line(canvas, context.getString(label), x, y, u * 3.3f, color = theme.hint)
        val taken = line(canvas, value, x, y + u * 3.6f, size)
        // Both on one baseline, near enough.
        line(canvas, unit, x + taken + u, y + u * 3.6f + size * 0.54f, size * 0.42f)
    }

    /** A car with its angle and the angle's name under it, centred on [x]. */
    private fun figure(canvas: Canvas, side: Int, x: Float, y: Float, wide: Float, size: Float) {
        car(canvas, side, x - wide / 2, y, wide)
        line(canvas, angle(side), x, y + wide * 0.62f, size, align = Paint.Align.CENTER)
        line(canvas, name(side), x, y + wide * 0.62f + size * 1.2f, u * 3.1f, color = theme.hint, align = Paint.Align.CENTER)
    }

    private fun name(side: Int) = context.getString(if (side == 0) R.string.gps_pitch else R.string.gps_roll)

    /** Pitch is signed, uphill positive; roll says which side is low. */
    private fun angle(side: Int): String {
        val now = angles ?: return DASH
        val degrees = (if (side == 0) now.pitch else now.roll).roundToInt()
        if (degrees == 0) return "0°"
        if (side == 0) return if (degrees > 0) "+$degrees°" else "−${-degrees}°"
        val which = context.getString(if (degrees > 0) R.string.gps_left else R.string.gps_right)
        return "${abs(degrees)}° $which"
    }

    /** The car from the side (0, front to the right) or from behind (1), tipped as it is. */
    private fun car(canvas: Canvas, side: Int, x: Float, y: Float, wide: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(wide / 100f, wide / 100f) // Drawn 100 wide and 62 high.
        paint.color = theme.veil(110)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        paint.pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
        val ground = if (side == 0) 51f else 55f
        canvas.drawLine(4f, ground, 96f, ground, paint)
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
        val tip = if (side == 0) angles?.pitch else angles?.roll
        canvas.rotate(-(tip ?: 0f), 50f, 36f)
        if (side == 0) {
            paint.color = theme.ink
            polygon(canvas, 12f, 44f, 12f, 31f, 24f, 28f, 36f, 15f, 66f, 15f, 80f, 29f, 89f, 32f, 89f, 44f)
            canvas.drawCircle(29f, 45f, 7.5f, paint)
            canvas.drawCircle(70f, 45f, 7.5f, paint)
            paint.color = theme.cardBottom
            polygon(canvas, 38f, 19f, 49f, 19f, 49f, 29f, 29f, 29f)
            polygon(canvas, 53f, 19f, 64f, 19f, 74f, 29f, 53f, 29f)
        } else {
            paint.color = theme.ink
            polygon(canvas, 24f, 48f, 24f, 32f, 31f, 14f, 36f, 11f, 64f, 11f, 69f, 14f, 76f, 32f, 76f, 48f)
            canvas.drawRect(25f, 46f, 37f, 57f, paint)
            canvas.drawRect(63f, 46f, 75f, 57f, paint)
            paint.color = theme.cardBottom
            polygon(canvas, 33f, 17f, 67f, 17f, 72f, 30f, 28f, 30f)
            paint.color = TAIL_LIGHT
            canvas.drawRect(28f, 36f, 38f, 41f, paint)
            canvas.drawRect(62f, 36f, 72f, 41f, paint)
        }
        canvas.restore()
    }

    private fun polygon(canvas: Canvas, vararg points: Float) {
        shape.rewind()
        shape.moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) shape.lineTo(points[i], points[i + 1])
        shape.close()
        canvas.drawPath(shape, paint)
    }

    private companion object {
        const val LEVEL = "level"
        const val DASH = "--"
        const val TICK_MILLIS = 250L
        const val SMOOTHING_MILLIS = 700f
        const val HARD = 2.5f // m/s²
        const val STILL = 1f // m/s
        const val MPH = 2.23694f
        const val KMH = 3.6f
        const val FEET = 3.28084
        val TAIL_LIGHT = 0xFFC95F5B.toInt()
    }
}
