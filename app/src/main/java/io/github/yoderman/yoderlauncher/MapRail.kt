package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.roundToInt

/**
 * The strip of map buttons down the map's left side: the view button with the compass letter under
 * it at the top, zoom in and out at the bottom.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class MapRail(context: Context, onView: () -> Unit, onZoom: (Double) -> Unit) : LinearLayout(context) {
    private val u = ScreenMetrics(context).u
    private val label = AppText(context)
    private val symbol = ImageView(context)
    private val compass = AppText(context)
    private val zoomIcons = mutableListOf<ImageView>()
    private val circles = mutableListOf<GradientDrawable>()
    private val rules = mutableListOf<View>()

    val stripWidth = (u * 12).roundToInt()

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true // Touches on the strip must not move the map.

        val face = circle().apply {
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 3.2f)
            addView(label, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
            val size = (u * 4.4f).roundToInt()
            addView(symbol, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        }
        compass.setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 3.2f)
        compass.gravity = Gravity.CENTER
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, (u * 3).roundToInt(), 0, (u * 2).roundToInt())
            addView(face)
            addView(compass, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            isClickable = true
            setOnClickListener { onView() }
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        rule()
        addView(View(context), LayoutParams(MATCH_PARENT, 0, 1f))
        zoomButton(R.drawable.ic_plus) { onZoom(1.0) }
        rule()
        zoomButton(R.drawable.ic_minus) { onZoom(-1.0) }
        recolour()
    }

    /**
     * Slate with white buttons. Over a blurred map the strip is thinner, so the blur shows, and by day it
     * is near white with dark buttons, as Toyota's is.
     */
    fun recolour() {
        val blur = General.blur(context)
        val light = blur && palette.day
        setBackgroundColor(
            when {
                light -> faded(Color.rgb(0xF8, 0xF9, 0xFB), 140)
                blur -> faded(palette.glass, 117)
                else -> faded(palette.glass, 184)
            },
        )
        val ink = if (light) Color.rgb(0x30, 0x33, 0x3C) else Color.WHITE
        label.setTextColor(ink)
        compass.setTextColor(ink)
        symbol.setColorFilter(ink)
        zoomIcons.forEach { it.setColorFilter(ink) }
        circles.forEach { it.setStroke((u * 0.25f).roundToInt().coerceAtLeast(1), faded(ink, 209)) }
        rules.forEach { it.setBackgroundColor(faded(ink, 97)) }
    }

    /** Shows [text] or else [image] in the view button, and [direction] under it. */
    fun show(text: String?, image: Int, direction: String) {
        label.text = text.orEmpty()
        symbol.visibility = if (text == null) View.VISIBLE else View.GONE
        if (text == null) symbol.setImageResource(image)
        compass.text = direction
    }

    private fun circle() = FrameLayout(context).apply {
        val size = (u * 7).roundToInt()
        layoutParams = LayoutParams(size, size)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            circles.add(this)
        }
    }

    // The touch target is the whole width of the strip, not only the circle.
    private fun zoomButton(image: Int, action: () -> Unit) {
        val face = circle().apply {
            val size = (u * 4).roundToInt()
            val picture = ImageView(context).apply { setImageResource(image) }
            zoomIcons.add(picture)
            addView(picture, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        }
        addView(FrameLayout(context).apply {
            addView(face, FrameLayout.LayoutParams(face.layoutParams.width, face.layoutParams.height, Gravity.CENTER))
            isClickable = true
            setOnClickListener { action() }
        }, LayoutParams(MATCH_PARENT, (u * 12).roundToInt()))
    }

    private fun rule() {
        val line = View(context)
        rules.add(line)
        addView(line, LayoutParams(stripWidth / 2, 1))
    }
}
