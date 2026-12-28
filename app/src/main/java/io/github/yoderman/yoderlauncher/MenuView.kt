package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** One tile. To change the menu, edit the list of these; a tile without an [open] action does nothing. */
class MenuItem(val label: Int, val icon: Int, val open: (() -> Unit)? = null)

private const val COLUMNS = 4
private const val ROWS = 2

/** The tiles, four across and two down, as on every page of tiles. */
fun menuGrid(context: Context, metrics: ScreenMetrics, items: List<MenuItem>): GridLayout {
    require(items.size <= COLUMNS * ROWS) { "A menu holds at most ${COLUMNS * ROWS} items" }
    val mu = metrics.menuUnit
    return GridLayout(context).apply {
        columnCount = COLUMNS
        rowCount = ROWS
        for (index in 0 until COLUMNS * ROWS) {
            // Empty places still take their space, so tiles never move when the list changes.
            val tile = items.getOrNull(index)?.let { menuTile(context, metrics, it) } ?: android.view.View(context)
            addView(tile, GridLayout.LayoutParams().apply {
                width = (mu * 33).roundToInt()
                height = width
                leftMargin = if (index % COLUMNS == 0) 0 else (mu * 4).roundToInt()
                topMargin = if (index < COLUMNS) 0 else (mu * 4).roundToInt()
            })
        }
    }
}

private fun menuTile(context: Context, metrics: ScreenMetrics, item: MenuItem) = LinearLayout(context).apply {
    val mu = metrics.menuUnit
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER_HORIZONTAL
    background = skin.card(metrics.u)
    foreground = pressed(palette.veil(36), 0f)
    setPadding(0, (mu * 2.4f).roundToInt(), 0, (mu * 2.6f).roundToInt())
    addView(ImageView(context).apply {
        setImageResource(item.icon)
        setColorFilter(palette.icon)
    }, LinearLayout.LayoutParams(
        (mu * 12.5f).roundToInt(), 0, 1f,
    ))
    addView(AppText(context).apply {
        setText(item.label)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, mu * 5)
        setTextColor(palette.ink)
        includeFontPadding = false
        gravity = Gravity.CENTER_HORIZONTAL // The label is as wide as the tile.
    })
    isClickable = true
    setOnClickListener { item.open?.invoke() }
}

private fun pressed(color: Int, radius: Float) = StateListDrawable().apply {
    val shade = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }
    addState(intArrayOf(android.R.attr.state_pressed), shade)
    addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
}

/**
 * A page of tiles, always four across and two down, under a title bar and over whatever is behind it,
 * dimmed. [footer] is the small print in the bottom left corner.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class MenuView(
    context: Context,
    title: Int,
    items: List<MenuItem>,
    footer: Int,
    onTitle: () -> Unit,
    private val onDisplay: () -> Unit,
) : FrameLayout(context) {
    private val metrics = ScreenMetrics(context)

    private val bar = skin.titleBar(context, title, onTitle)
    private val sliding = mutableListOf<android.view.View>()

    /**
     * How much of the menu is there, from 0 to 1, while it slides in from the right: the tiles move, and the
     * dimming and the title fade where they are.
     */
    fun reveal(part: Float) {
        background.alpha = (part * 255).roundToInt()
        bar.alpha = part
        sliding.forEach { it.translationX = (1f - part) * metrics.width }
    }

    /** The small print, for whoever takes it away again. */
    val footerText = AppText(context)

    init {
        setBackgroundColor(palette.scrim)
        isClickable = true // Touches must not fall through to the map.
        val u = metrics.u
        val mu = metrics.menuUnit

        addView(bar, LayoutParams(MATCH_PARENT, metrics.barHeight))

        val grid = menuGrid(context, metrics, items)
        addView(grid, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = metrics.barHeight + (mu * 5).roundToInt()
        })

        val blockWidth = (mu * 144).roundToInt()
        val foot = FrameLayout(context)
        sliding += listOf(grid, foot)
        foot.addView(footerText.apply {
            setText(footer)
            textSize = 10f
            setTextColor(palette.veil(150))
        }, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
        foot.addView(displayButton(), LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        addView(foot, LayoutParams(blockWidth, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = u.roundToInt()
        })
    }

    private fun displayButton() = AppText(context).apply {
        val mu = metrics.menuUnit
        setText(R.string.menu_display)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, mu * 5)
        setTextColor(palette.icon)
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        val icon = context.getDrawable(R.drawable.ic_display)!!.mutate()
        icon.setTint(palette.icon)
        val size = (mu * 4.4f).roundToInt()
        icon.setBounds(0, 0, size, size)
        setCompoundDrawables(icon, null, null, null)
        compoundDrawablePadding = (mu * 1.2f).roundToInt()
        setPadding((mu * 4.4f).roundToInt(), (mu * 1.8f).roundToInt(), (mu * 4.4f).roundToInt(), (mu * 1.8f).roundToInt())
        background = GradientDrawable().apply {
            cornerRadius = mu * 10
            setColor(faded(palette.pill, 219))
        }
        foreground = pressed(Color.argb(90, 200, 208, 232), mu * 10)
        isClickable = true
        setOnClickListener { onDisplay() }
    }
}
