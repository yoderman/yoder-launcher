package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The page behind the menu's Display button: Screen Off, day or night, and the screen's brightness,
 * which has a page of its own.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class DisplayView(
    context: Context,
    private val leave: () -> Unit,
    private val screenOff: () -> Unit,
    private val setAuto: (Boolean) -> Unit,
    private val setDay: (Boolean) -> Unit,
    private val snapshot: ((Bitmap) -> Unit) -> Unit,
) : FrameLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private var adjusting = false // On the brightness page.
    private var picture: Bitmap? = null // The map, to judge the brightness by.

    init {
        background = palette.panel()
        isClickable = true // Touches must not fall through to the map.
        build()
    }

    /** Back to the first page. */
    fun open() {
        adjusting = false
        build()
    }

    /** Leaves the brightness page. False if already on the first. */
    fun stepBack(): Boolean {
        if (!adjusting) return false
        open()
        return true
    }

    /** Shows what has changed outside this page. */
    fun refresh() {
        if (visibility == VISIBLE) build()
    }

    fun takeOver(old: DisplayView) {
        adjusting = old.adjusting
        picture = old.picture
        build()
    }

    private fun build() {
        removeAllViews()
        val title = if (adjusting) R.string.brightness_title else R.string.menu_display
        val page = column()
        page.addView(
            TitleBar(context, title) { if (!stepBack()) leave() },
            LinearLayout.LayoutParams(MATCH_PARENT, metrics.barHeight),
        )
        if (adjusting) brightness(page) else main(page)
        addView(page, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** [content] with the back button's column beside it. */
    private fun body(content: View) = LinearLayout(context).apply {
        addView(content, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        val edge = EdgeColumn(context) { if (!stepBack()) leave() }
        addView(edge, LinearLayout.LayoutParams(edge.baseWidth, MATCH_PARENT))
    }

    private fun main(page: LinearLayout) {
        val rows = column().apply {
            val side = max(px(2f), metrics.sidePadding)
            setPadding(side, metrics.headroom + metrics.rowHeight, 0, 0)
            addView(rule())
            addRow(R.string.row_screen_off, null, screenOff)
            addRow(R.string.row_auto_day, Theme.auto) { setAuto(!Theme.auto) }
            if (!Theme.auto) addRow(R.string.row_day_mode, Theme.dayMode) { setDay(!Theme.dayMode) }
            addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            // While Auto is new: what it is going by, to check against the car.
            addView(text(readout(), 3.2f).apply { setTextColor(palette.veil(130)) })
        }
        page.addView(body(rows), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val adjust = button(R.string.display_adjust, 5.6f) {
            adjusting = true
            picture = null
            build()
            snapshot { map ->
                picture = map
                if (adjusting) build()
            }
        }
        page.addView(adjust, LinearLayout.LayoutParams(MATCH_PARENT, px(14f)).apply {
            setMargins(px(2f), px(1f), px(2f), px(3f))
        })
    }

    private fun readout(): String {
        val source = context.getString(
            when {
                DayNight.followsUnit(context) -> R.string.readout_unit
                DayNight.isNight(context) != null -> R.string.readout_sun
                else -> R.string.readout_waiting
            },
        )
        val flag = context.getString(if (DayNight.androidNight(context)) R.string.value_on else R.string.value_off)
        return context.getString(R.string.display_readout, source, flag, Brightness.level(context))
    }

    private fun LinearLayout.addRow(label: Int, on: Boolean?, tap: () -> Unit) {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(2.7f), 0, px(2f), 0)
            foreground = pressed()
            addView(text(context.getString(label), 5.3f), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (on != null) addView(switchView(context, u, on), LinearLayout.LayoutParams(px(22f), px(8.4f)))
            isClickable = true
            setOnClickListener { tap() }
        }
        addView(row, LinearLayout.LayoutParams(MATCH_PARENT, metrics.rowHeight))
        addView(rule())
    }

    private fun brightness(page: LinearLayout) {
        val content = LinearLayout(context).apply {
            setPadding(max(px(3f), metrics.sidePadding), px(3f), 0, px(3f))
            val map = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                picture?.let(::setImageBitmap)
                setPadding(1, 1, 1, 1)
                background = GradientDrawable().apply { setStroke(1, palette.border) }
            }
            addView(map, LinearLayout.LayoutParams(px(62f), MATCH_PARENT))
            addView(controls(), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }
        page.addView(body(content), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    private fun controls() = column().apply {
        val level = Brightness.level(context)
        setPadding(px(3f), px(15f), 0, 0)
        val steps = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(step(R.string.brightness_down, level - 1), LinearLayout.LayoutParams(px(10.6f), px(10.6f)))
            val ticks = LinearLayout(context).apply {
                gravity = Gravity.CENTER
                for (index in 0..Brightness.STEPS) {
                    val here = index == level
                    val tick = View(context).apply { setBackgroundColor(if (here) palette.lit else palette.rule) }
                    val slot = FrameLayout(context)
                    slot.addView(tick, FrameLayout.LayoutParams(px(if (here) 1f else 0.7f), px(if (here) 8.6f else 6f), Gravity.CENTER))
                    addView(slot, LinearLayout.LayoutParams(0, px(10.6f), 1f))
                }
            }
            addView(ticks, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(step(R.string.brightness_up, level + 1), LinearLayout.LayoutParams(px(10.6f), px(10.6f)))
        }
        addView(text(context.getString(R.string.brightness_title), 5.3f))
        addView(steps, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(2f) })
        if (!Brightness.allowed(context)) {
            addView(text(context.getString(R.string.brightness_refused), 4f).apply { setPadding(0, px(3f), 0, 0) })
        }
        addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        addView(button(R.string.ok, 5.6f) { open() }, LinearLayout.LayoutParams(px(31f), px(13f)).apply {
            gravity = Gravity.END
        })
    }

    private fun step(label: Int, to: Int) = button(label, 7.6f) {
        if (Brightness.set(context, to)) build() else askToAllow()
    }

    private fun askToAllow() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")),
        )
    }

    private fun button(label: Int, size: Float, action: () -> Unit) = text(context.getString(label), size).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(palette.primary)
            setStroke(1, palette.veil(77))
        }
        foreground = pressed()
        isClickable = true
        setOnClickListener { action() }
    }

    private fun pressed() = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(palette.veil(36)))
        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    }

    private fun text(label: String, size: Float) = AppText(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(palette.ink)
        includeFontPadding = false
    }

    private fun rule() = View(context).apply {
        setBackgroundColor(palette.rule)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1)
    }

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun px(units: Float) = (u * units).roundToInt()
}
