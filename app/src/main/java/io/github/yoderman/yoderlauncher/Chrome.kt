package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.ColorFilter
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.MotionEvent
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The pieces every page shares: sizes, the title bar and the tile look.

/** Sizes follow the reference design, where one unit is 1% of the screen's height in landscape. */
class ScreenMetrics(context: Context) {
    val u: Float
    val menuUnit: Float
    val barHeight: Int
    val rowHeight: Int // Of a list under the title bar.
    val headroom: Int // Between the title bar and the first row.
    val sidePadding: Int
    val width: Int
    val height: Int

    init {
        val screen = DisplayMetrics()
        @Suppress("DEPRECATION") // The replacement needs Android 11.
        context.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(screen)
        width = max(screen.widthPixels, screen.heightPixels)
        height = min(screen.widthPixels, screen.heightPixels)
        u = height / 100f
        // Capped by width too, so the four tiles always fit on a squarer screen.
        menuUnit = min(u, width * 0.00586f)
        barHeight = (u * 14).roundToInt()
        rowHeight = (u * 12.6f).roundToInt()
        headroom = (u * 3.5f).roundToInt()
        sidePadding = max(u * 2.4f, 16 * screen.density).roundToInt() // Clear of rounded corners.
    }
}

/** Sets left and right padding, adding the room a display cutout on that side takes. */
fun android.view.View.padClearOfCutout(left: Int, right: Int) {
    setPadding(left, 0, right, 0)
    setOnApplyWindowInsetsListener { view, insets: WindowInsets ->
        val cutout = insets.displayCutout
        view.setPadding(left + (cutout?.safeInsetLeft ?: 0), 0, right + (cutout?.safeInsetRight ?: 0), 0)
        insets
    }
}

/**
 * The black bar with the page's title, which is also a button. The clock and status icons are drawn
 * over the bar's right end.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility") // Built in code; the touch listener only dims.
class TitleBar(context: Context, title: Int, onTitle: () -> Unit) : FrameLayout(context) {
    private lateinit var label: TextView

    fun setTitle(title: Int) = label.setText(title)

    init {
        val metrics = ScreenMetrics(context)
        setBackgroundColor(Color.BLACK)
        padClearOfCutout(0, metrics.sidePadding)
        addView(TextView(context).apply {
            label = this
            setText(title)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, metrics.u * 6.9f)
            setTextColor(Color.rgb(244, 244, 246))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            // The touch target is the bar's full height and a little wider than the word.
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                max((metrics.u * 2).roundToInt(), metrics.sidePadding), 0, (metrics.u * 4).roundToInt(), 0,
            )
            isClickable = true
            setOnClickListener { onTitle() }
            setOnTouchListener { view, event ->
                // Dims while held.
                view.alpha = when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> 0.55f
                    else -> 1f
                }
                false
            }
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, Gravity.START))
    }
}

/** A menu tile's face: a dark blue gradient, a glow and halftone dots rising from the bottom, a fine border. */
class CardDrawable(private val u: Float) : Drawable() {
    private val fill = Paint()
    private val glow = Paint()
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(150, 165, 235) }
    private val border = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = Color.argb(224, 214, 218, 238)
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        fill.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.rgb(12, 15, 17), Color.rgb(20, 26, 39), Color.rgb(38, 43, 82)),
            floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP,
        )
        glow.shader = RadialGradient(
            w / 2, h * 1.22f, h * 0.8f, Color.argb(97, 96, 116, 214), Color.TRANSPARENT, Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        canvas.drawRect(0f, 0f, w, h, fill)
        canvas.drawRect(0f, 0f, w, h, glow)
        val step = u * 1.5f
        val band = h * 0.38f
        var y = h - step / 2
        while (y > h - band) {
            dot.alpha = (115 * (y - (h - band)) / band).roundToInt()
            var x = step / 2
            while (x < w) {
                canvas.drawCircle(x, y, u * 0.15f, dot)
                x += step
            }
            y -= step
        }
        canvas.drawRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, border)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Required by Drawable")
    override fun getOpacity() = PixelFormat.OPAQUE
}
