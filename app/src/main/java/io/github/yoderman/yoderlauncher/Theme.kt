package io.github.yoderman.yoderlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

/**
 * The launcher's colour themes, chosen in Setup. The map and the black bars look the same in all of
 * them. Views take their colours when built, so a change means building them again.
 */
enum class Theme(
    val label: Int,
    val title: Int, // The word in the title bar.
    val ink: Int,
    val accent: Int,
    val lit: Int, // The scrollbar's pill and a switch that is on.
    val panelTop: Int,
    val panelBottom: Int,
    val list: Int, // The category column.
    val selected: Int,
    private val line: Int,
    val cardTop: Int,
    val cardMiddle: Int,
    val cardBottom: Int,
    val glow: Int,
    val dot: Int,
    val border: Int,
    val hint: Int, // Text waiting to be typed over.
    val popup: Int,
    val glass: Int, // The map's button strip.
    val pill: Int, // The menu's Display button.
    val swatch: Int, // The theme's picture in Setup: a ground and three lines.
    val swatchLines: IntArray,
) {
    BLUE(
        R.string.value_blue,
        title = rgb(0xF4F4F6), ink = rgb(0xF3F2FF), accent = rgb(0x7E8ECB), lit = rgb(0xAAB8F0),
        panelTop = rgb(0x21274E), panelBottom = rgb(0x0B0D10), list = rgb(0x35343F), selected = rgb(0x63607A),
        line = rgb(0xA0A8D7), cardTop = rgb(0x0C0F11), cardMiddle = rgb(0x141A27), cardBottom = rgb(0x262B52),
        glow = argb(0x616074D6), dot = rgb(0x96A5EB), border = argb(0xE0D6DAEE), hint = rgb(0xC4C8E4),
        popup = rgb(0x090C14), glass = rgb(0x687086), pill = rgb(0x60687E),
        swatch = rgb(0x181E32), swatchLines = intArrayOf(rgb(0x7E8ECB), rgb(0xA9B8F2), rgb(0xD8D3F6)),
    ),
    AMBER(
        R.string.value_amber,
        title = rgb(0xEFB469), ink = rgb(0xF3F2FF), accent = rgb(0xDB8F3A), lit = rgb(0xEAB072),
        panelTop = rgb(0x2A2118), panelBottom = rgb(0x0D0A07), list = rgb(0x4A3520), selected = rgb(0x96602A),
        line = rgb(0xE0BE96), cardTop = rgb(0x0C0F11), cardMiddle = rgb(0x1D150E), cardBottom = rgb(0x4A2A0E),
        glow = argb(0x57D67D28), dot = rgb(0xFFBE7D), border = argb(0xE0D6DAEE), hint = rgb(0xE4D0B4),
        popup = rgb(0x120C07), glass = rgb(0x687086), pill = rgb(0x60687E),
        swatch = rgb(0x221C13), swatchLines = intArrayOf(rgb(0xD7A348), rgb(0xE9C184), rgb(0xF0DFBC)),
    ),
    GREEN(
        R.string.value_green,
        title = rgb(0x86FF70), ink = rgb(0xF3F2FF), accent = rgb(0x3FD62A), lit = rgb(0x62F54A),
        panelTop = rgb(0x162A17), panelBottom = rgb(0x080C08), list = rgb(0x1F4420), selected = rgb(0x2A8C1C),
        line = rgb(0xA0F096), cardTop = rgb(0x0C0F11), cardMiddle = rgb(0x0B1C0B), cardBottom = rgb(0x0F3F0C),
        glow = argb(0x5741DC28), dot = rgb(0x8CFF6E), border = argb(0xE0D6DAEE), hint = rgb(0xC8E8C4),
        popup = rgb(0x071007), glass = rgb(0x687086), pill = rgb(0x60687E),
        swatch = rgb(0x122414), swatchLines = intArrayOf(rgb(0x3FD62A), rgb(0x7DFF66), rgb(0xD2FFC9)),
    ),
    RED(
        R.string.value_red,
        title = rgb(0xC9566B), ink = rgb(0xF3F2FF), accent = rgb(0xB8344C), lit = rgb(0xCF6B84),
        panelTop = rgb(0x2D2730), panelBottom = rgb(0x0E0C0F), list = rgb(0x4F2433), selected = rgb(0x9C3450),
        line = rgb(0xE2AABA), cardTop = rgb(0x0C0F11), cardMiddle = rgb(0x1D1116), cardBottom = rgb(0x4A1524),
        glow = argb(0x57BE3250), dot = rgb(0xFF96AF), border = argb(0xE0D6DAEE), hint = rgb(0xE4C4CE),
        popup = rgb(0x12090C), glass = rgb(0x687086), pill = rgb(0x60687E),
        swatch = rgb(0x211418), swatchLines = intArrayOf(rgb(0xC95F5B), rgb(0xE79A96), rgb(0xF2CFCF)),
    ),
    MONOCHROME(
        R.string.value_monochrome,
        title = rgb(0xF4F4F4), ink = rgb(0xF4F4F4), accent = rgb(0xB4B4B4), lit = rgb(0xD6D6D6),
        panelTop = rgb(0x2A2A2A), panelBottom = rgb(0x0C0C0C), list = rgb(0x3A3A3A), selected = rgb(0x6A6A6A),
        line = rgb(0xDCDCDC), cardTop = rgb(0x0E0E0E), cardMiddle = rgb(0x171717), cardBottom = rgb(0x383838),
        glow = argb(0x4DAAAAAA), dot = rgb(0xE1E1E1), border = argb(0xE0E0E0E0), hint = rgb(0xC8C8C8),
        popup = rgb(0x0E0E0E), glass = rgb(0x707070), pill = rgb(0x686868),
        swatch = rgb(0x1C1C1C), swatchLines = intArrayOf(rgb(0x8A8A8A), rgb(0xBDBDBD), rgb(0xECECEC)),
    );

    fun accent(alpha: Int) = faded(accent, alpha)

    /** The thin rules between rows. */
    val rule get() = faded(line, 87)

    /** The background of a page that covers the map. */
    fun panel() = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(panelTop, panelBottom))

    companion object {
        var current = BLUE
            private set

        fun load(context: Context) {
            val saved = preferences(context).getString(KEY, null)
            current = entries.firstOrNull { it.name == saved } ?: BLUE
        }

        fun choose(context: Context, theme: Theme) {
            current = theme
            preferences(context).edit().putString(KEY, theme.name).apply()
        }

        private fun preferences(context: Context) = context.getSharedPreferences("theme", Context.MODE_PRIVATE)

        private const val KEY = "theme"
    }
}

private fun rgb(value: Int) = value or Color.BLACK

// Written as 0xAARRGGBB; those with a high alpha don't fit an Int as literals.
private fun argb(value: Long) = value.toInt()

/** [color] at the given opacity. */
fun faded(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

/** A theme's picture: three lines on its ground, the last one short. */
class SwatchDrawable(private val theme: Theme) : Drawable() {
    private val paint = Paint()

    override fun draw(canvas: Canvas) {
        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        paint.color = theme.swatch
        canvas.drawRect(bounds, paint)
        theme.swatchLines.forEachIndexed { index, color ->
            paint.color = color
            val y = top + h * (0.16f + 0.27f * index)
            val right = left + w * if (index == theme.swatchLines.lastIndex) 0.66f else 0.93f
            canvas.drawRect(left + w * 0.07f, y, right, y + h * 0.15f, paint)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Required by Drawable")
    override fun getOpacity() = PixelFormat.OPAQUE
}
