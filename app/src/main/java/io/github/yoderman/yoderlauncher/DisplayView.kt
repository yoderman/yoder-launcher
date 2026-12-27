package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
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
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The page behind the menu's Display button: Screen Off, day or night, and the screen's brightness,
 * which has a page of its own: three pictures to judge it by, paged with arrows, over a slider.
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
    private var preview = 0 // Which picture: the test pattern, a page of settings, the map.
    private var picture: Bitmap? = null // The map as it was when the brightness page was opened.
    private var slider: LevelSlider? = null

    init {
        background = palette.panel()
        isClickable = true // Touches must not fall through to the map.
        build()
    }

    /** Back to the first page. */
    fun open() {
        adjusting = false
        preview = 0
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
        if (visibility != VISIBLE) return
        // Building the slider again would drop a finger that is dragging it.
        if (adjusting) slider?.level = Brightness.level(context) else build()
    }

    fun takeOver(old: DisplayView) {
        adjusting = old.adjusting
        preview = old.preview
        picture = old.picture
        build()
    }

    private fun build() {
        removeAllViews()
        slider = null
        val title = if (adjusting) R.string.display_general else R.string.menu_display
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
        val content = FrameLayout(context).apply {
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(insets.displayCutout?.safeInsetLeft ?: 0, 0, 0, 0)
                insets
            }
        }
        // The picture has the screen's shape, as big as fits between the arrows and above the slider.
        val shape = metrics.width.toFloat() / metrics.height
        val tallest = metrics.height - metrics.barHeight - px(25.3f)
        val width = min((tallest * shape).roundToInt(), metrics.width - px(36f))
        val height = (width / shape).roundToInt()
        content.addView(picture(), LayoutParams(width, height, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = px(3.3f)
        })
        val edge = EdgeColumn(context) { stepBack() }
        content.addView(edge, LayoutParams(edge.baseWidth, MATCH_PARENT, Gravity.END))
        val arrowWidth = px(15.3f)
        val inset = max((edge.baseWidth - arrowWidth) / 2, 0)
        val top = px(3.3f) + (height - px(14f)) / 2
        for ((step, side) in listOf(-1 to Gravity.START, 1 to Gravity.END)) {
            val arrow = button(if (step < 0) R.string.preview_previous else R.string.preview_next, 5f) {
                preview = (preview + step + PREVIEWS) % PREVIEWS
                build()
            }
            content.addView(arrow, LayoutParams(arrowWidth, px(14f), Gravity.TOP or side).apply {
                setMargins(inset, top, inset, 0)
            })
        }
        content.addView(
            controls(),
            LayoutParams(min(px(117f), metrics.width - px(4f)), px(15.3f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                .apply { bottomMargin = px(2.7f) },
        )
        page.addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    private fun picture(): View {
        val view = if (preview == 0) {
            TestPattern(context)
        } else {
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(if (preview == 1) settingsSample() else picture)
            }
        }
        return FrameLayout(context).apply {
            setPadding(1, 1, 1, 1)
            background = GradientDrawable().apply { setStroke(1, palette.border) }
            addView(view, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
    }

    /**
     * A picture of a page of settings, in the chosen colours. It is made of the same parts as Setup,
     * not Setup itself, which takes over the update and Wi-Fi notices when it is built.
     */
    private fun settingsSample(): Bitmap {
        val categories = listOf(
            Category(R.string.setup_general, R.drawable.ic_gear),
            Category(R.string.setup_bluetooth, R.drawable.ic_bluetooth),
            Category(R.string.menu_audio, R.drawable.ic_music),
            Category(R.string.menu_phone, R.drawable.ic_phone),
            Category(R.string.setup_navigation, R.drawable.ic_pin),
            Category(R.string.setup_wifi, R.drawable.ic_wifi),
        )
        val split = SplitView(context, categories, {}, {})
        split.select(0)
        val rows = column().apply {
            addView(rule())
            sampleRow(R.string.row_clock)
            sampleRow(R.string.row_language, text(context.getString(R.string.value_english), 5f))
            sampleRow(R.string.row_customize_home)
            sampleRow(R.string.row_theme, View(context).apply { background = SwatchDrawable(Theme.current) }, 14f, 7f)
            sampleRow(R.string.row_day_mode, switchView(context, u, Theme.dayMode), 22f, 8.4f)
            sampleRow(R.string.row_beep, switchView(context, u, true), 22f, 8.4f)
            sampleRow(R.string.row_animation, switchView(context, u, true), 22f, 8.4f)
        }
        split.show(rows, rows = true, canGoBack = false)
        val screen = column().apply {
            addView(TitleBar(context, R.string.menu_setup) {}, LinearLayout.LayoutParams(MATCH_PARENT, metrics.barHeight))
            addView(split, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        // Drawn once, off the screen.
        screen.measure(
            MeasureSpec.makeMeasureSpec(metrics.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(metrics.height, MeasureSpec.EXACTLY),
        )
        screen.layout(0, 0, metrics.width, metrics.height)
        val bitmap = Bitmap.createBitmap(metrics.width, metrics.height, Bitmap.Config.ARGB_8888)
        screen.draw(Canvas(bitmap))
        return bitmap
    }

    private fun LinearLayout.sampleRow(label: Int, value: View? = null, width: Float = 0f, height: Float = 0f) {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(3.7f), 0, px(2.7f), 0)
            addView(text(context.getString(label), 5f), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (value != null) {
                addView(value, LinearLayout.LayoutParams(
                    if (width > 0) px(width) else WRAP_CONTENT, if (height > 0) px(height) else WRAP_CONTENT,
                ))
            }
        }
        addView(row, LinearLayout.LayoutParams(MATCH_PARENT, metrics.rowHeight - 1))
        addView(rule())
    }

    /** Down, the slider under its name, and up. */
    private fun controls() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        val allowed = Brightness.allowed(context)
        val level = LevelSlider(context, u, Brightness.level(context)) { Brightness.set(context, it) || askToAllow() }
        slider = level
        val middle = column().apply {
            val name = if (allowed) R.string.brightness_title else R.string.brightness_refused
            addView(text(context.getString(name), if (allowed) 4.7f else 3.6f).apply { gravity = Gravity.CENTER })
            addView(level, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        addView(step(R.string.brightness_down, -1), LinearLayout.LayoutParams(px(14f), px(13.3f)))
        addView(middle, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply {
            marginStart = px(3f)
            marginEnd = px(3f)
        })
        addView(step(R.string.brightness_up, 1), LinearLayout.LayoutParams(px(14f), px(13.3f)))
    }

    private fun step(label: Int, by: Int) = button(label, 8f) {
        val to = (Brightness.level(context) + by).coerceIn(0, Brightness.STEPS)
        if (Brightness.set(context, to)) {
            slider?.level = to
        } else {
            askToAllow()
        }
    }

    /** Opens the permission's screen. Returns true, as the matter is then dealt with. */
    private fun askToAllow(): Boolean {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")),
        )
        return true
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

    private companion object {
        const val PREVIEWS = 3
    }
}
