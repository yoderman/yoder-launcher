package io.github.yoderman.yoderlauncher

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import kotlin.math.roundToInt

/**
 * How the app is laid out and drawn, apart from its colours ([palette]): the room it leaves the pages,
 * their title bar, cards and buttons. What isn't overridden is the original look.
 */
abstract class Skin {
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

/** The skin in use. There is only one so far. */
val skin: Skin get() = EntuneSkin
