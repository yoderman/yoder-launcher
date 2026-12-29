package io.github.yoderman.yoderlauncher

import android.content.Context
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How the app is laid out and drawn, apart from its colours ([palette]): the room it leaves the pages,
 * their title bar, cards and buttons. What isn't overridden is the original look.
 */
abstract class Skin {
    /** This skin's own colours, by day or night, or null to use the chosen theme's. */
    open fun colors(day: Boolean): Palette? = null

    /** The room taken along each edge of the screen by the skin itself. Pages are laid out in the rest. */
    open fun edges(u: Float) = Rect()

    open fun barHeight(u: Float) = (u * 14).roundToInt()

    open fun titleBar(context: Context, title: Int, onTitle: () -> Unit): PageBar = TitleBar(context, title, onTitle)

    /** The background of a tile or a Home card. */
    open fun card(u: Float): Drawable = CardDrawable(u)

    /** The face of a button or key that holds words. */
    open fun button(fill: Int, edge: Int = 66): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        setStroke(1, palette.veil(edge))
    }

    /** The face of a button that holds only a white picture, such as Back. */
    open fun pictureButton(): Drawable = ColorDrawable(palette.button)

    /** The background of an app's tile; one that is picked is brighter. */
    open fun tile(picked: Boolean): GradientDrawable = GradientDrawable().apply {
        setColor(palette.accent(if (picked) 170 else 70))
    }
}

/** A title bar of any skin. */
abstract class PageBar(context: Context) : FrameLayout(context) {
    abstract fun setTitle(title: Int)

    abstract fun setTitle(title: CharSequence)
}

/** The original look, after Toyota's Entune 3. */
object EntuneSkin : Skin()

/**
 * After Toyota's current multimedia system: a column of icons down the left, no black title bar, and
 * flat rounded panels in its own blues.
 */
object ModernSkin : Skin() {
    override fun colors(day: Boolean) = if (day) MODERN_DAY else MODERN_NIGHT

    override fun edges(u: Float) = Rect((u * 14).roundToInt(), 0, 0, 0)

    override fun barHeight(u: Float) = (u * ModernLayout.TOP).roundToInt()

    override fun titleBar(context: Context, title: Int, onTitle: () -> Unit): PageBar = ModernBar(context, title, onTitle)

    override fun card(u: Float): Drawable = rounded(palette.cardMiddle, u * ModernLayout.RADIUS)

    override fun button(fill: Int, edge: Int): GradientDrawable = rounded(fill, corner(2.7f))

    override fun pictureButton(): Drawable = rounded(palette.button, corner(2.7f))

    override fun tile(picked: Boolean): GradientDrawable =
        rounded(palette.accent(if (picked) 170 else 70), corner(2.7f))

    // For the faces that aren't told the unit: the screen's height is 100 of them.
    private fun corner(units: Float) = units * Resources.getSystem().displayMetrics.run { min(widthPixels, heightPixels) } / 100f

    fun rounded(fill: Int, radius: Float) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius
    }
}

/** The skin of the chosen [Era]. */
val skin: Skin get() = if (Era.current == Era.MODERN) ModernSkin else EntuneSkin

/** Which system the app looks like, chosen on Setup's Theme Setting page. */
enum class Era(val label: Int) {
    CURRENT(R.string.value_current),
    MODERN(R.string.value_modern);

    companion object {
        var current = CURRENT
            private set

        val modern get() = current == MODERN

        fun load(context: Context) {
            val name = preferences(context).getString(KEY, null)
            current = entries.firstOrNull { it.name == name } ?: CURRENT
        }

        fun choose(context: Context, era: Era) {
            current = era
            // Written at once, as the screen is built again straight after.
            preferences(context).edit().putString(KEY, era.name).commit()
        }

        private fun preferences(context: Context) = context.getSharedPreferences("theme", Context.MODE_PRIVATE)

        private const val KEY = "era"
    }
}
