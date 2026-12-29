package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** Modern's column of icons down the screen's left side. */
@SuppressLint("ViewConstructor") // Only ever built in code.
class ModernRail(context: Context, private val u: Float, actions: List<Pair<Int, () -> Unit>>) : LinearLayout(context) {
    private val icons = actions.map { (picture, action) ->
        ImageView(context).apply {
            setImageResource(picture)
            val pad = (u * 2.2f).roundToInt()
            setPadding(pad, pad, pad, pad)
            isClickable = true
            setOnClickListener { action() }
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = ModernSkin.rounded(palette.glass, u * ModernLayout.RADIUS)
        setPadding(0, (u * 1.7f).roundToInt(), 0, (u * 1.7f).roundToInt())
        val size = (u * 8.7f).roundToInt()
        icons.forEachIndexed { i, icon ->
            if (i > 0) addView(View(context), LayoutParams(1, 0, 1f))
            addView(icon, LayoutParams(size, size))
        }
        select(0)
    }

    fun select(chosen: Int) = icons.forEachIndexed { i, icon ->
        icon.background = if (i != chosen) null else GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(palette.accent)
        }
        icon.setColorFilter(if (i == chosen) Color.WHITE else palette.ink)
    }
}

/**
 * What lies over Modern's map, in its window: the view button at the top left, and along the bottom the
 * panel with search, Home and Work. Touches anywhere else go on to the map.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class ModernMapPanel(context: Context, u: Float, onView: () -> Unit, notYet: () -> Unit) : FrameLayout(context) {
    private val symbol = RailSymbol(context, RailSymbol.Look.NORTH)

    init {
        fun px(units: Float) = (u * units).roundToInt()
        val radius = u * ModernLayout.RADIUS

        fun key(label: Int?, picture: Int?, wide: Boolean) = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = ModernSkin.rounded(palette.pill, u * 2.7f)
            isClickable = true
            setOnClickListener { notYet() }
            if (picture != null) {
                addView(
                    ImageView(context).apply {
                        setImageResource(picture)
                        setColorFilter(palette.ink)
                    },
                    LinearLayout.LayoutParams(px(5f), px(5f)).apply { if (wide) marginEnd = px(1.3f) },
                )
            }
            if (label != null) {
                addView(AppText(context).apply {
                    setText(label)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 3.8f)
                    setTextColor(palette.ink)
                })
            }
        }

        val dock = LinearLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(palette.glass)
                cornerRadii = floatArrayOf(px(3f) * 1f, px(3f) * 1f, px(3f) * 1f, px(3f) * 1f, radius, radius, radius, radius)
            }
            isClickable = true // Touches between its keys must not move the map.
            val pad = px(1.67f)
            setPadding(pad, pad, pad, pad)
            val tall = LinearLayout.LayoutParams.MATCH_PARENT
            addView(key(null, R.drawable.ic_modern_search, false).apply {
                contentDescription = context.getString(R.string.modern_search)
            }, LinearLayout.LayoutParams(px(12f), tall))
            addView(key(R.string.home_title, R.drawable.ic_modern_home, true),
                LinearLayout.LayoutParams(0, tall, 1f).apply { marginStart = pad })
            addView(key(R.string.modern_work, null, true),
                LinearLayout.LayoutParams(0, tall, 1f).apply { marginStart = pad })
        }
        addView(dock, LayoutParams(LayoutParams.MATCH_PARENT, px(ModernLayout.DOCK), Gravity.BOTTOM))

        addView(FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.glass)
            }
            isClickable = true
            setOnClickListener { onView() }
            symbol.ink = palette.ink
            addView(symbol, LayoutParams(px(8f), px(8f), Gravity.CENTER))
        }, LayoutParams(px(10.5f), px(10.5f), Gravity.TOP or Gravity.START).apply {
            leftMargin = px(1.7f)
            topMargin = px(1.7f)
        })
    }

    fun show(look: RailSymbol.Look) {
        symbol.look = look
    }
}

/** Modern has no black title bar: the page's name is a button at the top left, level with the clock. */
@SuppressLint("ViewConstructor") // Only ever built in code.
class ModernBar(context: Context, title: Int, onTitle: () -> Unit) : PageBar(context) {
    private val u = ScreenMetrics(context).u
    private val label = AppText(context, medium = true)

    override fun setTitle(title: Int) = label.setText(title)

    override fun setTitle(title: CharSequence) {
        label.text = title
    }

    init {
        label.apply {
            setText(title)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 4.6f)
            setTextColor(palette.ink)
            includeFontPadding = false
            gravity = Gravity.CENTER
            setSingleLine()
            minWidth = (u * 24).roundToInt()
            val side = (u * 3.5f).roundToInt()
            setPadding(side, 0, side, 0)
            background = ModernSkin.rounded(palette.glass, u * ModernLayout.RADIUS)
            isClickable = true
            setOnClickListener { onTitle() }
        }
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, (u * 8).roundToInt(), Gravity.START).apply {
            topMargin = (u * ModernLayout.MARGIN).roundToInt()
        })
    }
}
