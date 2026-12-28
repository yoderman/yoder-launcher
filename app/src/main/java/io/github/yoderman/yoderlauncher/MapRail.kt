package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.roundToInt

/**
 * The strip of map buttons down the map's left side: the view button with the compass letter under
 * it at the top, zoom in and out at the bottom.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class MapRail(context: Context, onView: () -> Unit, onZoom: (Double) -> Unit) : LinearLayout(context) {
    private val u = ScreenMetrics(context).u
    private val symbol = RailSymbol(context, RailSymbol.Look.NORTH)
    private val compass = AppText(context)
    private val zoomSymbols = mutableListOf<RailSymbol>()
    private val rules = mutableListOf<View>()

    val stripWidth = (u * 14).roundToInt()
    private val buttonSize = (u * 8).roundToInt()

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true // Touches on the strip must not move the map.

        compass.setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 4.8f)
        compass.gravity = Gravity.CENTER
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, (u * 2.7f).roundToInt(), 0, (u * 2).roundToInt())
            addView(symbol, LayoutParams(buttonSize, buttonSize))
            addView(compass, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            isClickable = true
            setOnClickListener { onView() }
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        rule()
        addView(View(context), LayoutParams(MATCH_PARENT, 0, 1f))
        zoomButton(RailSymbol.Look.PLUS) { onZoom(1.0) }
        rule()
        zoomButton(RailSymbol.Look.MINUS) { onZoom(-1.0) }
        recolour()
    }

    /**
     * Slate with white buttons by night, and near white with dark buttons by day, as Toyota's is. Over a
     * blurred map the strip is thinner, so the blur shows.
     */
    fun recolour() {
        val blur = General.blur(context)
        val light = palette.day
        setBackgroundColor(
            when {
                light -> faded(palette.glass, if (blur) 140 else 242)
                blur -> faded(palette.glass, 117)
                else -> faded(palette.glass, 184)
            },
        )
        val ink = if (light) Color.rgb(0x30, 0x33, 0x3C) else Color.WHITE
        compass.setTextColor(ink)
        symbol.ink = ink
        zoomSymbols.forEach { it.ink = ink }
        rules.forEach { it.setBackgroundColor(faded(ink, 97)) }
    }

    /** Shows [look] in the view button, and [direction] under it. */
    fun show(look: RailSymbol.Look, direction: String) {
        symbol.look = look
        compass.text = direction
    }

    // The touch target is the whole width of the strip, not only the circle.
    private fun zoomButton(look: RailSymbol.Look, action: () -> Unit) {
        val face = RailSymbol(context, look)
        zoomSymbols.add(face)
        addView(FrameLayout(context).apply {
            addView(face, FrameLayout.LayoutParams(buttonSize, buttonSize, Gravity.CENTER))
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
