package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** The places a Home widget can go: a quarter or a whole half of the space under the title bar. */
enum class Slot(val left: Float, val top: Float, val width: Float, val height: Float) {
    TOP_LEFT(0f, 0f, 0.5f, 0.5f),
    BOTTOM_LEFT(0f, 0.5f, 0.5f, 0.5f),
    TOP_RIGHT(0.5f, 0f, 0.5f, 0.5f),
    BOTTOM_RIGHT(0.5f, 0.5f, 0.5f, 0.5f),
    LEFT_HALF(0f, 0f, 0.5f, 1f),
    RIGHT_HALF(0.5f, 0f, 0.5f, 1f),
}

/** The cards there are so far. Both only look the part. */
enum class Widget { AUDIO, WEATHER }

/**
 * What is on Home. Navigation is special: it is the live map showing through, so it takes a whole
 * half ([navigation] is LEFT_HALF or RIGHT_HALF) and the cards go in the other one.
 */
class HomeLayout(val navigation: Slot, val widgets: Map<Slot, Widget>) {
    val navigationOnRight get() = navigation == Slot.RIGHT_HALF

    companion object {
        val DEFAULT = HomeLayout(Slot.RIGHT_HALF, mapOf(Slot.TOP_LEFT to Widget.AUDIO, Slot.BOTTOM_LEFT to Widget.WEATHER))
    }
}

/** The cards of a [HomeLayout]. The navigation half is left empty and untouched. */
@SuppressLint("ViewConstructor") // Only ever built in code.
class HomeView(context: Context, layout: HomeLayout) : FrameLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u

    init {
        val areaHeight = metrics.height - metrics.barHeight
        val margin = (u * 1.5f).roundToInt()
        for ((slot, widget) in layout.widgets) {
            // A darker backing, so the map behind the cards' half doesn't compete with them.
            val cell = FrameLayout(context).apply {
                setBackgroundColor(Color.argb(150, 4, 8, 13))
                isClickable = true
                setPadding(margin, margin, margin, margin)
                addView(card(widget), LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }
            addView(cell, LayoutParams((slot.width * metrics.width).roundToInt(), (slot.height * areaHeight).roundToInt()).apply {
                leftMargin = (slot.left * metrics.width).roundToInt()
                topMargin = (slot.top * areaHeight).roundToInt()
            })
            // Keeps a card at the screen's edge out from under a camera cutout.
            if (slot.left == 0f) cell.setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(margin + (insets.displayCutout?.safeInsetLeft ?: 0), margin, margin, margin)
                insets
            }
        }
    }

    private fun card(widget: Widget) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = CardDrawable(u)
        val pad = (u * 3).roundToInt()
        setPadding(pad, pad, pad, pad)
        when (widget) {
            Widget.AUDIO -> {
                addView(text(R.string.menu_audio, 5f))
                addView(centred(text(R.string.widget_audio_idle, 6f)), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(centred(row(R.drawable.ic_previous, R.drawable.ic_play, R.drawable.ic_next)))
            }
            Widget.WEATHER -> {
                addView(text(R.string.widget_weather, 5f))
                val reading = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(icon(R.drawable.ic_sun, 12f))
                    addView(text(R.string.widget_weather_temperature, 8f).apply { setPadding(pad, 0, 0, 0) })
                }
                addView(reading, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(text(R.string.widget_weather_note, 3.9f))
            }
        }
    }

    private fun text(label: Int, size: Float) = TextView(context).apply {
        setText(label)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(Color.rgb(243, 242, 255))
        includeFontPadding = false
    }

    private fun icon(image: Int, size: Float) = ImageView(context).apply {
        setImageResource(image)
        layoutParams = LinearLayout.LayoutParams((u * size).roundToInt(), (u * size).roundToInt())
    }

    private fun centred(view: android.view.View) = FrameLayout(context).apply {
        addView(view, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
    }

    private fun row(vararg images: Int) = LinearLayout(context).apply {
        for (image in images) {
            addView(icon(image, 8f).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = (u * 4).roundToInt()
                (layoutParams as LinearLayout.LayoutParams).marginEnd = (u * 4).roundToInt()
            })
        }
    }
}
