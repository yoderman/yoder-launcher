package io.github.yoderman.yoderlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

/** The colours of one theme by night or by day. */
class Palette(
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
    val day: Boolean = false,
    bar: Int? = null,
) {
    val bar = bar ?: if (day) Color.WHITE else Color.BLACK
    val barInk = if (day) rgb(0x2B2D33) else rgb(0xF4F4F6)
    val icon = if (day) accent else Color.WHITE
    val onSelected = if (day) Color.WHITE else ink // On the chosen category.
    val scrim = if (day) argb(0xB0E9EBEF) else argb(0xB804080E) // Over the map behind the menu.
    val backing = if (day) argb(0xB4DFE3EC) else argb(0x9604080D) // Behind Home's cards.
    val blurredBacking = if (day) argb(0x8CDFE3EC) else argb(0x6604080D) // The same over a blurred map.
    val dim = if (day) argb(0x783C404A) else argb(0x9403050A) // Behind a popup.
    val field = if (day) Color.WHITE else argb(0x8C000000) // Where text is typed.

    fun accent(alpha: Int) = faded(accent, alpha)

    /** A faint wash that stands out from the page: white by night, dark by day. */
    fun veil(alpha: Int) = faded(if (day) rgb(0x1C1E24) else Color.WHITE, alpha)

    /** A button holding a white picture. */
    val button get() = if (day) accent else accent(158)

    /** A button holding words. */
    val primary get() = accent(if (day) 110 else 158)

    /** The thin rules between rows. */
    val rule get() = faded(line, 87)

    /** The background of a page that covers the map. */
    fun panel(): GradientDrawable {
        val ends = if (Theme.gradient) intArrayOf(panelTop, panelBottom) else IntArray(2) { halfway(panelTop, panelBottom) }
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, ends)
    }
}

/** By day: flat white cards and pages, with the theme's colour for titles, icons and what is chosen. */
private fun dayPalette(accent: Int, list: Int) = Palette(
    title = accent, ink = rgb(0x22252C), accent = accent, lit = accent,
    panelTop = Color.WHITE, panelBottom = Color.WHITE, list = list, selected = accent,
    line = rgb(0x5A6484), cardTop = Color.WHITE, cardMiddle = Color.WHITE, cardBottom = Color.WHITE,
    glow = Color.TRANSPARENT, dot = accent, border = rgb(0xC9CEDA), hint = rgb(0x6B6F7C),
    popup = Color.WHITE, glass = rgb(0xF8F9FB), pill = Color.WHITE, day = true,
)

/** The colours to build views with: the chosen theme's, by night or by day. */
val palette get() = skin.colors(Theme.dayMode) ?: if (Theme.dayMode) Theme.current.day else Theme.current.night

/** The Modern era's colours. It has no colour themes: just night and day. */
val MODERN_NIGHT by lazy {
    Palette(
        title = rgb(0xFFFFFF), ink = rgb(0xFFFFFF), accent = rgb(0x2F6BFF), lit = rgb(0x6B98FF),
        panelTop = rgb(0x0D1026), panelBottom = rgb(0x0D1026), list = rgb(0x262C55), selected = rgb(0x2F6BFF),
        line = rgb(0xAAB1DD), cardTop = rgb(0x232950), cardMiddle = rgb(0x232950), cardBottom = rgb(0x232950),
        glow = Color.TRANSPARENT, dot = rgb(0x2F6BFF), border = rgb(0x333A66), hint = rgb(0xAAB1DD),
        popup = rgb(0x232950), glass = rgb(0x262C55), pill = rgb(0x2F3666), bar = rgb(0x0D1026),
    )
}

val MODERN_DAY by lazy {
    Palette(
        title = rgb(0x1F2334), ink = rgb(0x1F2334), accent = rgb(0x2F6BFF), lit = rgb(0x2F6BFF),
        panelTop = rgb(0xE9EBF3), panelBottom = rgb(0xE9EBF3), list = Color.WHITE, selected = rgb(0x2F6BFF),
        line = rgb(0x6A7088), cardTop = Color.WHITE, cardMiddle = Color.WHITE, cardBottom = Color.WHITE,
        glow = Color.TRANSPARENT, dot = rgb(0x2F6BFF), border = rgb(0xD5D9E6), hint = rgb(0x6A7088),
        popup = Color.WHITE, glass = Color.WHITE, pill = Color.WHITE, day = true, bar = rgb(0xE9EBF3),
    )
}

/**
 * The launcher's colour themes and the day mode, chosen in Setup. The map looks the same in all of
 * them. Views take their colours when built, so a change means building them again.
 */
enum class Theme(
    val label: Int,
    val swatch: Int, // The theme's picture in Setup: a ground and three lines.
    val swatchLines: IntArray,
    val night: Palette,
    val day: Palette,
) {
    BLUE(
        R.string.value_blue,
        swatch = rgb(0x181E32), swatchLines = intArrayOf(rgb(0x7E8ECB), rgb(0xA9B8F2), rgb(0xD8D3F6)),
        night = Palette(
            title = rgb(0xF4F4F6), ink = rgb(0xF3F2FF), accent = rgb(0x7E8ECB), lit = rgb(0xAAB8F0),
            panelTop = rgb(0x21274E), panelBottom = rgb(0x0B0D10), list = rgb(0x35343F), selected = rgb(0x63607A),
            line = rgb(0xA0A8D7), cardTop = rgb(0x0C0F11), cardMiddle = rgb(0x141A27), cardBottom = rgb(0x262B52),
            glow = argb(0x616074D6), dot = rgb(0x96A5EB), border = argb(0xE0D6DAEE), hint = rgb(0xC4C8E4),
            popup = rgb(0x090C14), glass = rgb(0x687086), pill = rgb(0x60687E),
        ),
        day = dayPalette(accent = rgb(0x2F5BD0), list = rgb(0xE8EBF3)),
    ),
    AMBER(
        R.string.value_amber,
        swatch = rgb(0x221C13), swatchLines = intArrayOf(rgb(0xD7A348), rgb(0xE9C184), rgb(0xF0DFBC)),
        night = Palette(
            title = rgb(0xEFB469), ink = rgb(0xF3F2FF), accent = rgb(0xDB8F3A), lit = rgb(0xEAB072),
            panelTop = rgb(0x2A2118), panelBottom = rgb(0x0D0A07), list = rgb(0x4A3520), selected = rgb(0x96602A),
            line = rgb(0xE0BE96), cardTop = rgb(0x0C0F11), cardMiddle = rgb(0x1D150E), cardBottom = rgb(0x4A2A0E),
            glow = argb(0x57D67D28), dot = rgb(0xFFBE7D), border = argb(0xE0D6DAEE), hint = rgb(0xE4D0B4),
            popup = rgb(0x120C07), glass = rgb(0x687086), pill = rgb(0x60687E),
        ),
        day = dayPalette(accent = rgb(0xBC7412), list = rgb(0xF4EDE2)),
    ),
    GREEN(
        R.string.value_green,
        swatch = rgb(0x122414), swatchLines = intArrayOf(rgb(0x3FD62A), rgb(0x7DFF66), rgb(0xD2FFC9)),
        night = Palette(
            title = rgb(0x86FF70), ink = rgb(0xF3F2FF), accent = rgb(0x3FD62A), lit = rgb(0x62F54A),
            panelTop = rgb(0x162A17), panelBottom = rgb(0x080C08), list = rgb(0x1F4420), selected = rgb(0x2A8C1C),
            line = rgb(0xA0F096), cardTop = rgb(0x0C0F11), cardMiddle = rgb(0x0B1C0B), cardBottom = rgb(0x0F3F0C),
            glow = argb(0x5741DC28), dot = rgb(0x8CFF6E), border = argb(0xE0D6DAEE), hint = rgb(0xC8E8C4),
            popup = rgb(0x071007), glass = rgb(0x687086), pill = rgb(0x60687E),
        ),
        day = dayPalette(accent = rgb(0x23931A), list = rgb(0xE6F1E4)),
    ),
    RED(
        R.string.value_red,
        swatch = rgb(0x211418), swatchLines = intArrayOf(rgb(0xC95F5B), rgb(0xE79A96), rgb(0xF2CFCF)),
        night = Palette(
            title = rgb(0xC9566B), ink = rgb(0xF3F2FF), accent = rgb(0xB8344C), lit = rgb(0xCF6B84),
            panelTop = rgb(0x2D2730), panelBottom = rgb(0x0E0C0F), list = rgb(0x4F2433), selected = rgb(0x9C3450),
            line = rgb(0xE2AABA), cardTop = rgb(0x0C0F11), cardMiddle = rgb(0x1D1116), cardBottom = rgb(0x4A1524),
            glow = argb(0x57BE3250), dot = rgb(0xFF96AF), border = argb(0xE0D6DAEE), hint = rgb(0xE4C4CE),
            popup = rgb(0x12090C), glass = rgb(0x687086), pill = rgb(0x60687E),
        ),
        day = dayPalette(accent = rgb(0xA92C45), list = rgb(0xF3E8EA)),
    ),
    MONOCHROME(
        R.string.value_monochrome,
        swatch = rgb(0x1C1C1C), swatchLines = intArrayOf(rgb(0x8A8A8A), rgb(0xBDBDBD), rgb(0xECECEC)),
        night = Palette(
            title = rgb(0xF4F4F4), ink = rgb(0xF4F4F4), accent = rgb(0xB4B4B4), lit = rgb(0xD6D6D6),
            panelTop = rgb(0x2A2A2A), panelBottom = rgb(0x0C0C0C), list = rgb(0x3A3A3A), selected = rgb(0x6A6A6A),
            line = rgb(0xDCDCDC), cardTop = rgb(0x0E0E0E), cardMiddle = rgb(0x171717), cardBottom = rgb(0x383838),
            glow = argb(0x4DAAAAAA), dot = rgb(0xE1E1E1), border = argb(0xE0E0E0E0), hint = rgb(0xC8C8C8),
            popup = rgb(0x0E0E0E), glass = rgb(0x707070), pill = rgb(0x686868),
        ),
        day = dayPalette(accent = rgb(0x555555), list = rgb(0xECECEC)),
    );

    companion object {
        var dayColor = BLUE
            private set
        var nightColor = BLUE
            private set

        /** The theme in use now. */
        val current get() = if (dayMode) dayColor else nightColor

        /** The dots on the cards. */
        var texture = true
            private set

        /** The fade on the cards and pages. */
        var gradient = true
            private set
        var dayMode = false
            private set

        /** Day Mode switches by itself, and the screen's brightness with it. */
        var auto = false
            private set

        fun load(context: Context) {
            fun saved(key: String) =
                preferences(context).getString(key, null).let { name -> entries.firstOrNull { it.name == name } }
            // Before day and night had their own, there was one theme for both.
            val both = saved(KEY) ?: BLUE
            dayColor = saved(DAY_COLOR) ?: both
            nightColor = saved(NIGHT_COLOR) ?: both
            texture = preferences(context).getBoolean(TEXTURE, true)
            gradient = preferences(context).getBoolean(GRADIENT, true)
            dayMode = preferences(context).getBoolean(DAY, false)
            Era.load(context)
            auto = preferences(context).getBoolean(AUTO, false)
        }

        fun chooseAuto(context: Context, on: Boolean) {
            auto = on
            preferences(context).edit().putBoolean(AUTO, on).remove(APPLIED).apply()
        }

        /**
         * Puts Auto's day or night into effect. Brightness goes to full by day and to nothing by night,
         * once at each change, so that a level set by hand holds until the next one. Returns true if
         * the colours changed.
         */
        fun follow(context: Context, night: Boolean): Boolean {
            val preferences = preferences(context)
            if (!preferences.contains(APPLIED) || preferences.getBoolean(APPLIED, false) != night) {
                // Without the permission it stays unapplied, and is done once the permission is given.
                if (Brightness.set(context, if (night) 0 else Brightness.STEPS)) {
                    preferences.edit().putBoolean(APPLIED, night).apply()
                }
            }
            if (dayMode == !night) return false
            chooseDay(context, !night)
            return true
        }

        /** One theme for both day and night. */
        fun choose(context: Context, theme: Theme) {
            chooseColor(context, true, theme)
            chooseColor(context, false, theme)
        }

        fun chooseColor(context: Context, day: Boolean, theme: Theme) {
            if (day) dayColor = theme else nightColor = theme
            preferences(context).edit().putString(if (day) DAY_COLOR else NIGHT_COLOR, theme.name).apply()
        }

        fun chooseTexture(context: Context, on: Boolean) {
            texture = on
            preferences(context).edit().putBoolean(TEXTURE, on).apply()
        }

        fun chooseGradient(context: Context, on: Boolean) {
            gradient = on
            preferences(context).edit().putBoolean(GRADIENT, on).apply()
        }

        fun chooseDay(context: Context, on: Boolean) {
            dayMode = on
            preferences(context).edit().putBoolean(DAY, on).apply()
        }

        private fun preferences(context: Context) = context.getSharedPreferences("theme", Context.MODE_PRIVATE)

        private const val KEY = "theme"
        private const val DAY_COLOR = "day_theme"
        private const val NIGHT_COLOR = "night_theme"
        private const val TEXTURE = "texture"
        private const val GRADIENT = "gradient"
        private const val DAY = "day"
        private const val AUTO = "auto_day"
        private const val APPLIED = "auto_night_applied"
    }
}

private fun rgb(value: Int) = value or Color.BLACK

// Written as 0xAARRGGBB; those with a high alpha don't fit an Int as literals.
private fun argb(value: Long) = value.toInt()

/** The colour midway between two. */
fun halfway(a: Int, b: Int) =
    Color.rgb((Color.red(a) + Color.red(b)) / 2, (Color.green(a) + Color.green(b)) / 2, (Color.blue(a) + Color.blue(b)) / 2)

/** [color] at the given opacity. */
fun faded(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

/** A theme's picture, by day or by night: three lines on its ground, the last one short. */
class SwatchDrawable(private val theme: Theme, private val day: Boolean = Theme.dayMode) : Drawable() {
    private val paint = Paint()
    private val ground = if (day) theme.day.panelTop else theme.swatch
    private val lines =
        if (day) intArrayOf(theme.day.selected, theme.day.accent, theme.day.lit) else theme.swatchLines

    override fun draw(canvas: Canvas) {
        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        paint.color = ground
        canvas.drawRect(bounds, paint)
        lines.forEachIndexed { index, color ->
            paint.color = color
            val y = top + h * (0.16f + 0.27f * index)
            val right = left + w * if (index == lines.lastIndex) 0.66f else 0.93f
            canvas.drawRect(left + w * 0.07f, y, right, y + h * 0.15f, paint)
        }
        if (day) { // A pale picture needs an edge to stand out from a pale page.
            paint.color = theme.day.border
            paint.style = Paint.Style.STROKE
            canvas.drawRect(left + 0.5f, top + 0.5f, left + w - 0.5f, top + h - 0.5f, paint)
            paint.style = Paint.Style.FILL
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Required by Drawable")
    override fun getOpacity() = PixelFormat.OPAQUE
}
