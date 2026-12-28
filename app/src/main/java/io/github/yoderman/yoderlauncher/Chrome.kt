package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.ColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// The pieces every page shares: sizes, the title bar and the tile look.

/** Sizes follow the reference design, where one unit is 1% of the screen's height in landscape. */
class ScreenMetrics(context: Context) {
    val u: Float
    val menuUnit: Float
    val barHeight: Int
    val rowHeight: Int // Of a list under the title bar.
    val headroom: Int // Between the title bar and the first row.
    val sidePadding: Int
    val width: Int // Of the area pages are laid out in, which is the screen less the skin's edges.
    val height: Int
    val edges: Rect

    init {
        val screen = DisplayMetrics()
        @Suppress("DEPRECATION") // The replacement needs Android 11.
        context.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(screen)
        val screenWidth = max(screen.widthPixels, screen.heightPixels)
        val screenHeight = min(screen.widthPixels, screen.heightPixels)
        u = screenHeight / 100f
        edges = skin.edges(u)
        width = screenWidth - edges.left - edges.right
        height = screenHeight - edges.top - edges.bottom
        // Capped by width too, so the four tiles always fit on a squarer screen.
        menuUnit = min(u, width * 0.00586f)
        barHeight = skin.barHeight(u)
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
class TitleBar(context: Context, title: Int, onTitle: () -> Unit) : PageBar(context) {
    private lateinit var label: TextView

    override fun setTitle(title: Int) = label.setText(title)

    override fun setTitle(title: CharSequence) {
        label.text = title
    }

    init {
        val metrics = ScreenMetrics(context)
        setBackgroundColor(palette.bar)
        // A white bar over white pages needs a line under it.
        if (palette.day) {
            addView(View(context).apply { setBackgroundColor(palette.border) }, LayoutParams(LayoutParams.MATCH_PARENT, 1, Gravity.BOTTOM))
        }
        padClearOfCutout(0, metrics.sidePadding)
        addView(AppText(context, medium = true).apply {
            label = this
            setText(title)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, metrics.u * 6.9f)
            setTextColor(palette.title)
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

/** A menu tile's face: a dark gradient in the theme's colour, a glow and a soft checkerboard rising from the bottom, a fine border. */
class CardDrawable(private val u: Float) : Drawable() {
    private val theme = palette
    private val fill = Paint()
    private val glow = Paint()
    private val shade = Paint().apply { color = 0x1E28325A }
    private val checkHeight = (u * 2 / 3).roundToInt().coerceAtLeast(1)
    private val check = Paint().apply {
        shader = BitmapShader(checks((u * 7 / 6).roundToInt().coerceAtLeast(1)), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val border = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = theme.border
    }

    override fun onBoundsChange(bounds: Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        // The checks start at the bottom edge.
        check.shader.setLocalMatrix(Matrix().apply { setTranslate(0f, h) })
        if (!Theme.gradient) {
            fill.color = theme.cardMiddle
            fill.shader = null
            return
        }
        fill.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(theme.cardTop, theme.cardMiddle, theme.cardBottom),
            floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP,
        )
        glow.shader = RadialGradient(
            w / 2, h * 1.22f, h * 0.8f, theme.glow, Color.TRANSPARENT, Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        canvas.drawRect(0f, 0f, w, h, fill)
        if (Theme.gradient) canvas.drawRect(0f, 0f, w, h, glow)
        // Day cards are flat white, so the checks are for the night only.
        if (Theme.texture && !theme.day) {
            // Fades in downwards, a row of checks at a time. It stops growing on tall cards, as Toyota's does.
            val band = min(h * 0.38f, u * 13)
            var y = h
            while (y > h - band) {
                check.alpha = (255 * (y - checkHeight / 2f - (h - band)) / band).roundToInt().coerceIn(0, 255)
                canvas.drawRect(0f, y - checkHeight, w, y, check)
                y -= checkHeight
            }
        }
        // A shade along the bottom lifts a white card off a pale page.
        if (theme.day) canvas.drawRect(0f, h - u * 0.5f, w, h, shade)
        canvas.drawRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, border)
    }

    /** Two checks by two, light and dark in turn, each soft towards its edges. */
    private fun checks(checkWidth: Int): Bitmap {
        val width = checkWidth * 2
        val height = checkHeight * 2
        // By day the cards are nearly white: only the theme's colour, and faintly.
        val light = if (theme.day) 0.18f else 0.24f
        val dark = if (theme.day) 0f else 0.28f
        val pixels = IntArray(width * height) { i ->
            val x = i % width + 0.5
            val fromBottom = height - i / width - 0.5
            val wave = sin(PI * x / checkWidth) * sin(PI * fromBottom / checkHeight)
            val strength = sqrt(abs(wave)).toFloat()
            val color = if (wave > 0) theme.dot else Color.BLACK
            val alpha = (255 * strength * if (wave > 0) light else dark).roundToInt()
            color and 0xFFFFFF or (alpha shl 24)
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Required by Drawable")
    override fun getOpacity() = PixelFormat.OPAQUE
}

/** As in the reference: a marker at the left edge, lit when on, and the word. [u] is [ScreenMetrics.u]. */
fun switchView(context: Context, u: Float, on: Boolean) = LinearLayout(context).apply {
    gravity = Gravity.CENTER_VERTICAL
    setBackgroundColor(palette.veil(30))
    val bar = View(context).apply { setBackgroundColor(if (on) palette.lit else palette.veil(70)) }
    addView(bar, LinearLayout.LayoutParams((u * 3f).roundToInt(), LinearLayout.LayoutParams.MATCH_PARENT))
    addView(AppText(context).apply {
        setText(if (on) R.string.value_on else R.string.value_off)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 5f)
        setTextColor(palette.ink)
        includeFontPadding = false
        gravity = Gravity.CENTER
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
}
