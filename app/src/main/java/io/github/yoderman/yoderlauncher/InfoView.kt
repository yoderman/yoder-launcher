package io.github.yoderman.yoderlauncher

import android.widget.ScrollView
import android.graphics.Typeface
import android.content.Intent
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Menu > Info: a page of two tiles, opening the weather or the gauges. The weather page follows
 * Toyota's (Camry manual OM06125U, pages 139-140); the gauges are our own.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class InfoView(
    context: Context,
    private val position: () -> Pair<Double, Double>?,
    private val mapStyle: ((String, Boolean) -> Unit) -> Unit,
    private val leave: () -> Unit,
) : LinearLayout(context) {
    private enum class Page { TILES, WEATHER, GAUGES, SCAN }

    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val bar = TitleBar(context, R.string.info_title) { leave() }
    private val body = FrameLayout(context)
    private val preferences = context.getSharedPreferences("info", Context.MODE_PRIVATE)
    private var page = Page.TILES
    private var tab = 0 // Current, 3 Day, 6/12 Hour, or the map.
    private var shown = false

    // The parts that change while a page is up.
    private var weatherSplit: SplitView? = null
    private var gauges: GaugePage? = null
    private var scanPage: ScanPage? = null
    private var radar: RadarMap? = null

    private val weatherChanged = { if (page == Page.WEATHER) showWeather() }

    private val tick = object : Runnable {
        override fun run() {
            if (page == Page.WEATHER) showWeather()
            postDelayed(this, TICK_MILLIS)
        }
    }

    init {
        orientation = VERTICAL
        background = palette.panel()
        isClickable = true // Touches must not fall through to the map.
        addView(bar, LayoutParams(MATCH_PARENT, metrics.barHeight))
        addView(body, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    /** Starts at the two tiles. */
    fun open() = go(Page.TILES)

    /** Straight to the current weather, from Home's widget. */
    fun openWeather() {
        tab = 0
        go(Page.WEATHER)
    }

    /** Keeps the place [old] was at, when the colours change. */
    fun takeOver(old: InfoView) {
        old.showing(false)
        tab = old.tab
        go(old.page)
        shown = false
    }

    /** Back to the tiles from a page they opened. */
    fun stepBack(): Boolean {
        if (page == Page.TILES) return false
        go(if (page == Page.SCAN) Page.GAUGES else Page.TILES)
        return true
    }

    /** Told when the page comes on screen or leaves it, so that nothing is read while unseen. */
    fun showing(on: Boolean) {
        shown = on
        removeCallbacks(tick)
        Weather.unwatch(weatherChanged)
        if (on) {
            Weather.watch(weatherChanged)
            VehicleLink.onReadings = {
                gauges?.show()
                scanPage?.show()
            }
            VehicleLink.onScan = { scanPage?.show() }
            post(tick)
        }
        VehicleLink.watching = on && page == Page.GAUGES
        if (on) gauges?.show() else closeRadar()
    }

    private fun closeRadar() {
        radar?.let {
            it.close()
            (it.parent as? ViewGroup)?.removeView(it)
        }
        radar = null
    }

    private fun go(next: Page) {
        closeRadar()
        page = next
        weatherSplit = null
        gauges = null
        if (scanPage != null) VehicleLink.scanning(false)
        scanPage = null
        body.removeAllViews()
        bar.setTitle(
            when (next) {
                Page.TILES -> R.string.info_title
                Page.WEATHER -> R.string.info_weather
                Page.GAUGES -> R.string.info_gauges
                Page.SCAN -> R.string.scan_title
            },
        )
        when (next) {
            Page.TILES -> body.addView(tiles())
            Page.WEATHER -> body.addView(weather())
            Page.GAUGES -> GaugePage().also {
                gauges = it
                body.addView(it.view)
                it.show()
            }
            Page.SCAN -> ScanPage().also {
                scanPage = it
                body.addView(it.view)
                it.show()
            }
        }
        body.requestApplyInsets() // What was just added has to be told where the camera cutout is.
        VehicleLink.watching = shown && next == Page.GAUGES
        if (shown && next == Page.WEATHER) showWeather()
    }

    private fun edge(onBack: () -> Unit) = EdgeColumn(context, onBack)

    // The Menu's own tiles, in the Menu's places.
    private fun tiles() = FrameLayout(context).apply {
        val items = listOf(
            MenuItem(R.string.info_weather, R.drawable.ic_wx_partly) { go(Page.WEATHER) },
            MenuItem(R.string.info_gauges, R.drawable.ic_gauge) { go(Page.GAUGES) },
        )
        addView(menuGrid(context, metrics, items), FrameLayout.LayoutParams(
            WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply { topMargin = (metrics.menuUnit * 5).roundToInt() })
        val column = edge(leave)
        addView(column, FrameLayout.LayoutParams(column.baseWidth, MATCH_PARENT, Gravity.END))
    }

    // The weather.

    private fun weather(): SplitView {
        val categories = listOf(
            Category(R.string.weather_current, 0),
            Category(R.string.weather_3_day, 0),
            Category(R.string.weather_6_12, 0),
            Category(R.string.weather_checked, 0, inert = true),
            Category(R.string.weather_national, 0, inert = true),
            Category(R.string.weather_map, 0),
        )
        val split = SplitView(context, categories, onSelect = {
            tab = it
            if (weatherSplit != null) showWeather()
        }, onBack = { go(Page.TILES) })
        split.select(tab)
        weatherSplit = split
        return split
    }

    private fun showWeather() {
        val split = weatherSplit ?: return
        val here = position()
        if (tab == MAP_TAB && here != null) return showRadar(split, here)
        closeRadar()
        if (shown && here != null && tab != MAP_TAB) Weather.refresh(context, here.first, here.second)
        val report = Weather.report.takeIf { tab != MAP_TAB }
        if (report == null) {
            val message = when {
                here == null -> R.string.weather_no_position
                Weather.failed -> R.string.weather_failed
                else -> R.string.weather_loading
            }
            split.show(words(context.getString(message), 4.6f).apply {
                gravity = Gravity.CENTER
                setPadding(px(3f), 0, px(3f), 0)
            }, canGoBack = true)
            return
        }
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(px(2.6f), px(3.5f), 0, px(1.5f))
        }
        column.addView(words(report.place ?: context.getString(R.string.weather_here), 5f).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(1.6f), 0, 0, 0)
            setSingleLine()
        }, LayoutParams(MATCH_PARENT, px(11.3f)))
        column.addView(rule(), LayoutParams(MATCH_PARENT, 1))
        val middle = when (tab) {
            0 -> current(report)
            1 -> columns(report.days.map { day ->
                Column(dayName(day.date), day.sky, "${day.high}° / ${day.low}°")
            })
            else -> columns(
                listOf(Column(context.getString(R.string.weather_now), report.current.sky, "${report.current.temperature}°")) +
                    report.hours.map {
                        Column(context.getString(R.string.weather_in_hours, it.ahead), it.sky, "${it.temperature}°")
                    },
            )
        }
        column.addView(middle, LayoutParams(MATCH_PARENT, 0, 1f))

        val foot = FrameLayout(context)
        foot.addView(words("Weather data by Open-Meteo.com", 2.8f).apply { setTextColor(palette.hint) },
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.START or Gravity.BOTTOM))
        val minutes = ((SystemClock.elapsedRealtime() - report.taken) / 60_000).toInt()
        val age = if (minutes < 5) {
            context.getString(R.string.weather_as_now)
        } else {
            context.getString(R.string.weather_as_of, minutes)
        }
        foot.addView(words(age, 3.5f).apply { setTextColor(palette.hint) },
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.BOTTOM))
        column.addView(foot, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        split.show(column, canGoBack = true)
    }

    private fun showRadar(split: SplitView, here: Pair<Double, Double>) {
        if (!shown) return
        val map = radar ?: RadarMap(context, here.first, here.second, mapStyle).also {
            radar = it
            it.setPadding(px(1.3f), px(2.3f), 0, px(2f))
            split.show(it, canGoBack = true)
        }
        map.refresh()
    }

    private fun current(report: Weather.Report) = LinearLayout(context).apply {
        val now = report.current
        val left = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(picture(skyIcon(now.sky)), LayoutParams(px(20f), px(20f)))
            addView(words(context.getString(skyName(now.sky)), 4.8f).apply { gravity = Gravity.CENTER })
            val degrees = if (report.fahrenheit) "°F" else "°C"
            addView(words("${now.temperature}$degrees", 8.6f).apply { gravity = Gravity.CENTER })
        }
        addView(left, LayoutParams(px(33f), MATCH_PARENT))
        addView(View(context).apply { setBackgroundColor(palette.rule) }, LayoutParams(1, MATCH_PARENT).apply {
            topMargin = px(1.5f)
            bottomMargin = px(1.5f)
        })
        val compass = resources.getStringArray(R.array.compass)
        val from = compass[(now.windFrom / 45f).roundToInt().mod(compass.size)]
        val speed = if (report.fahrenheit) "mph" else "km/h"
        val facts = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(px(2.6f), 0, 0, 0)
            for ((label, value) in listOf(
                R.string.weather_humidity to "${now.humidity}%",
                R.string.weather_wind to "$from ${now.wind}$speed",
                R.string.weather_feels to "${now.feelsLike}°",
            )) {
                val row = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(words(context.getString(label), 5f), LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(words(value, 5f), LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = px(1.3f) })
                }
                addView(row, LayoutParams(MATCH_PARENT, px(12f)))
                addView(rule(), LayoutParams(MATCH_PARENT, 1))
            }
        }
        addView(facts, LayoutParams(0, MATCH_PARENT, 1f))
    }

    private class Column(val heading: String, val sky: Weather.Sky, val degrees: String)

    private fun columns(all: List<Column>) = LinearLayout(context).apply {
        all.forEachIndexed { index, it ->
            if (index > 0) {
                addView(View(context).apply { setBackgroundColor(palette.rule) }, LayoutParams(1, MATCH_PARENT).apply {
                    topMargin = px(1.5f)
                    bottomMargin = px(1.5f)
                })
            }
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                addView(words(it.heading, 4.6f).apply { gravity = Gravity.CENTER })
                addView(picture(skyIcon(it.sky)), LayoutParams(px(14.5f), px(14.5f)).apply {
                    topMargin = px(2.5f)
                    bottomMargin = px(2.5f)
                })
                addView(words(it.degrees, 6f).apply { gravity = Gravity.CENTER })
                addView(words(context.getString(skyName(it.sky)), 3.8f).apply {
                    gravity = Gravity.CENTER
                    setTextColor(palette.hint)
                })
            }, LayoutParams(0, MATCH_PARENT, 1f))
        }
    }

    private fun dayName(date: String): String {
        val utc = TimeZone.getTimeZone("UTC")
        val read = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = utc }
        val write = SimpleDateFormat("EEE d", Locale(General.languages[General.language(context)])).apply { timeZone = utc }
        return read.parse(date)?.let(write::format) ?: date
    }

    // The gauges.

    private inner class GaugePage {
        private val trans = List(2) { Tile(if (it == 0) R.string.gauge_trans_1 else R.string.gauge_trans_2, 17f, hasNote = true) }
        private val coolant = Tile(R.string.gauge_coolant, 9.3f)
        private val intake = Tile(R.string.gauge_intake, 9.3f)
        private val battery = Tile(R.string.gauge_battery, 9.3f)
        private val engine = Tile(R.string.gauge_engine, 9.3f)
        private val mpg = MpgBar(context, u)

        val view = LinearLayout(context).apply {
            orientation = VERTICAL
            val top = LinearLayout(context)
            val tiles = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(px(4f), px(2.3f), px(1.3f), 0)
                val large = LinearLayout(context)
                trans.forEachIndexed { index, tile ->
                    large.addView(tile.view, LayoutParams(0, MATCH_PARENT, 1f).apply {
                        if (index > 0) leftMargin = px(1.3f)
                    })
                    tile.view.isClickable = true
                    tile.view.setOnClickListener { next(index) }
                }
                addView(large, LayoutParams(MATCH_PARENT, 0, 39f))
                val small = LinearLayout(context)
                listOf(coolant, intake, battery, engine).forEachIndexed { index, tile ->
                    small.addView(tile.view, LayoutParams(0, MATCH_PARENT, 1f).apply {
                        if (index > 0) leftMargin = px(1.3f)
                    })
                }
                // A tool for finding the transmission temperature, ours rather than Toyota's.
                small.addView(button(R.string.gauge_scan) { go(Page.SCAN) },
                    LayoutParams(px(16f), MATCH_PARENT).apply { leftMargin = px(1.3f) })
                addView(small, LayoutParams(MATCH_PARENT, 0, 21f).apply { topMargin = px(2f) })
                addView(mpg, LayoutParams(MATCH_PARENT, px(17f)).apply { setMargins(0, px(2f), 0, px(2f)) })
            }
            top.addView(tiles, LayoutParams(0, MATCH_PARENT, 1f))
            val column = edge { go(Page.TILES) }
            top.addView(column, LayoutParams(column.baseWidth, MATCH_PARENT))
            addView(top, LayoutParams(MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(insets.displayCutout?.safeInsetLeft ?: 0, 0, 0, 0)
                insets
            }
        }

        init {
            VehicleLink.probes = List(2) { chosen(it) }
        }

        private fun chosen(tile: Int) = preferences.getInt("$PROBE$tile", tile).coerceIn(0, Obd.probes.lastIndex)

        private fun next(tile: Int) {
            preferences.edit().putInt("$PROBE$tile", (chosen(tile) + 1) % Obd.probes.size).apply()
            VehicleLink.probes = List(2) { chosen(it) }
            show()
        }

        fun show() {
            val connected = VehicleLink.state == VehicleLink.State.CONNECTED
            val title = SpannableStringBuilder(context.getString(R.string.info_gauges))
            if (!connected) {
                val from = title.length
                title.append("    ").append(context.getString(R.string.gauge_not_connected))
                title.setSpan(RelativeSizeSpan(0.55f), from, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                title.setSpan(ForegroundColorSpan(palette.barInk), from, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            bar.setTitle(title)

            val readings = VehicleLink.readings
            val fahrenheit = General.temperature(context) == 1
            val degrees = if (fahrenheit) "°F" else "°C"
            fun shown(celsius: Double?) =
                celsius?.let { (if (fahrenheit) it * 1.8 + 32 else it).roundToInt().toString() }
            trans.forEachIndexed { index, tile ->
                val chosen = chosen(index)
                val probe = Obd.probes[chosen]
                val name = context.getString(
                    if (probe.note == "B") R.string.gauge_formula else R.string.gauge_sensor, probe.command, probe.note,
                )
                // Until the car has been asked this way, there is nothing to show for it.
                val read = readings.trans[index].takeIf { it.probe == chosen }
                tile.value(shown(read?.celsius), degrees)
                tile.note?.text = if (read != null && read.celsius == null) {
                    context.getString(R.string.gauge_reply, name, read.answer.take(ANSWER_SHOWN).ifEmpty { "–" })
                } else {
                    context.getString(R.string.gauge_tap, name)
                }
            }
            coolant.value(shown(readings.coolant?.toDouble()), degrees)
            intake.value(shown(readings.intake?.toDouble()), degrees)
            battery.value(readings.battery?.let { String.format(Locale.US, "%.1f", it) }, "V")
            engine.value(readings.rpm?.toString(), "rpm")
            mpg.value = readings.mpg
        }
    }

    private fun button(label: Int, onClick: () -> Unit) = words(context.getString(label), 4.4f).apply {
        gravity = Gravity.CENTER
        background = CardDrawable(u)
        isClickable = true
        setOnClickListener { onClick() }
    }

    // The trans temp scan: what answered, to be read off the screen or shared.

    private inner class ScanPage {
        private val status = words("", 3.8f)
        private val results = words("", 3.6f).apply { typeface = Typeface.MONOSPACE }
        private val start = button(R.string.scan_start) { VehicleLink.scanning(!VehicleLink.scan.running) }

        val view = LinearLayout(context).apply {
            val column = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(px(4f), px(2.3f), px(1.3f), px(2f))
                addView(status, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(ScrollView(context).apply { addView(results) },
                    LayoutParams(MATCH_PARENT, 0, 1f).apply { setMargins(0, px(2f), 0, px(2f)) })
                val buttons = LinearLayout(context)
                buttons.addView(start, LayoutParams(px(32f), MATCH_PARENT))
                buttons.addView(button(R.string.scan_share) { share() },
                    LayoutParams(px(32f), MATCH_PARENT).apply { leftMargin = px(1.3f) })
                addView(buttons, LayoutParams(MATCH_PARENT, px(11f)))
            }
            addView(column, LayoutParams(0, MATCH_PARENT, 1f))
            val side = edge { go(Page.GAUGES) }
            addView(side, LayoutParams(side.baseWidth, MATCH_PARENT))
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(insets.displayCutout?.safeInsetLeft ?: 0, 0, 0, 0)
                insets
            }
        }

        private fun share() {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, VehicleLink.scan.found.joinToString("\n"))
            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        fun show() {
            val scan = VehicleLink.scan
            status.text = when {
                VehicleLink.state != VehicleLink.State.CONNECTED -> context.getString(R.string.gauge_not_connected)
                scan.total > 0 -> context.getString(R.string.scan_progress, scan.done, scan.total)
                else -> context.getString(R.string.scan_help)
            }
            start.text = context.getString(if (scan.running) R.string.scan_stop else R.string.scan_start)
            results.text = scan.found.joinToString("\n")
        }
    }

    private inner class Tile(label: Int, private val size: Float, hasNote: Boolean = false) {
        private val number = words("", size).apply { gravity = Gravity.CENTER }
        val note = if (hasNote) {
            words("", 3.2f).apply {
                gravity = Gravity.CENTER
                setTextColor(palette.hint)
                setSingleLine()
            }
        } else {
            null
        }
        val view = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            background = CardDrawable(u)
            setPadding(px(0.6f), 0, px(0.6f), 0)
            addView(words(context.getString(label), 4.4f).apply {
                gravity = Gravity.CENTER
                setSingleLine()
            }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(number, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            this@Tile.note?.let { addView(it, LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        }

        fun value(value: String?, unit: String) {
            val text = SpannableStringBuilder(value ?: "– –").append(" ").append(unit)
            val from = text.length - unit.length - 1
            text.setSpan(RelativeSizeSpan(0.42f), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(ForegroundColorSpan(palette.hint), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            number.text = text
        }
    }

    private fun words(label: String, size: Float) = AppText(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(palette.ink)
        includeFontPadding = false
    }

    private fun picture(icon: Int) = ImageView(context).apply {
        setImageResource(icon)
        setColorFilter(if (palette.day) palette.ink else palette.icon)
    }

    private fun rule() = View(context).apply { setBackgroundColor(palette.rule) }

    private fun px(units: Float) = (u * units).roundToInt()

    private companion object {
        const val MAP_TAB = 5 // Weather Map's place in the left column.
        const val PROBE = "probe_"
        const val TICK_MILLIS = 30_000L
        const val ANSWER_SHOWN = 24
    }
}

/**
 * Instant MPG as a scale across the page, after the economy gauge under a BMW's tachometer: a bar
 * from nought to where the pointer stands, with the figure at the end.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
private class MpgBar(context: Context, private val u: Float) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = resources.getFont(R.font.yoder_sans_regular)
    }
    private val label = context.getString(R.string.gauge_mpg)

    init {
        background = CardDrawable(u)
    }

    var value: Double? = null
        set(next) {
            if (field == next) return
            field = next
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val from = u * 16.7f
        val to = w - u * 25f
        fun x(mpg: Double) = from + (to - from) * (mpg / TOP).toFloat()
        val y = h * 0.41f
        paint.color = palette.ink
        paint.textSize = u * 5f
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText(label, u * 3.7f, h * 0.5f, paint)
        paint.textSize = u * 3.5f
        paint.textAlign = Paint.Align.CENTER
        for (mark in 0..TOP step 2) {
            val major = mark % 10 == 0
            paint.strokeWidth = u * if (major) 0.65f else 0.33f
            canvas.drawLine(x(mark.toDouble()), y, x(mark.toDouble()), y + u * if (major) 4.7f else 2.7f, paint)
            if (major) canvas.drawText(mark.toString(), x(mark.toDouble()), h - u * 1.3f, paint)
        }
        value?.let {
            val at = x(it.coerceIn(0.0, TOP.toDouble()))
            paint.color = palette.accent
            canvas.drawRect(from, y - u * 3.3f, at, y - u * 1.3f, paint)
            paint.color = palette.lit
            canvas.drawRect(at - u * 0.5f, y - u * 4.7f, at + u * 0.5f, y + u * 5.3f, paint)
        }
        paint.color = palette.ink
        paint.textSize = u * 8.7f
        paint.textAlign = Paint.Align.RIGHT
        val figure = value?.let { String.format(Locale.US, "%.1f", it.coerceAtMost(99.9)) } ?: "– –"
        canvas.drawText(figure, w - u * 3.3f, h * 0.66f, paint)
    }

    private companion object {
        const val TOP = 40
    }
}

/** The name of what the sky is doing, from the WMO weather code Open-Meteo answers with. */
fun skyName(sky: Weather.Sky) = when (sky.code) {
    0, 1 -> if (sky.day) R.string.sky_sunny else R.string.sky_clear
    2 -> R.string.sky_partly
    3 -> R.string.sky_cloudy
    45, 48 -> R.string.sky_fog
    in 71..77, 85, 86 -> R.string.sky_snow
    in 95..99 -> R.string.sky_storm
    else -> R.string.sky_rain
}

fun skyIcon(sky: Weather.Sky) = when (skyName(sky)) {
    R.string.sky_sunny -> R.drawable.ic_wx_sun
    R.string.sky_clear -> R.drawable.ic_wx_moon
    R.string.sky_partly -> R.drawable.ic_wx_partly
    R.string.sky_cloudy -> R.drawable.ic_wx_cloud
    R.string.sky_fog -> R.drawable.ic_wx_fog
    R.string.sky_snow -> R.drawable.ic_wx_snow
    R.string.sky_storm -> R.drawable.ic_wx_storm
    else -> R.drawable.ic_wx_rain
}
