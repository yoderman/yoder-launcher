package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import java.util.Locale
import kotlin.math.roundToInt

const val STORAGE_REQUEST = 2
const val PERMISSION_REQUEST = 3

/**
 * Setup. Software Update and Permissions work; other switches and choices move but change nothing
 * yet, and every other row that opens a page opens an empty one.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class SetupView(context: Context, private val leave: () -> Unit) : FrameLayout(context) {
    private enum class Step(val title: Int) {
        ROOT(R.string.menu_setup),
        EMPTY(R.string.menu_setup), // Titled after the row that opened it.
        SOFTWARE(R.string.software_update),
        DETAIL(R.string.update_detail),
        TERMS(R.string.update_terms),
        ABOUT(R.string.row_software_info),
        LICENSE(R.string.about_license),
        NOTICES(R.string.about_notices),
        CUSTOMIZE(R.string.row_customize_home),
        PERMISSIONS(R.string.row_permissions),
    }

    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val bar = TitleBar(context, R.string.menu_setup) { leave() }
    private sealed class Row(val label: Int) {
        class Page(label: Int, val step: Step = Step.EMPTY) : Row(label)
        class Pick(label: Int, val values: List<Int>, var chosen: Int = 0) : Row(label)
        class Toggle(label: Int, var on: Boolean) : Row(label)
        class Permission(val grant: Grant) : Row(grant.label)
    }

    private class Section(val category: Category, val rows: List<Row>)

    private val onOff = listOf(R.string.value_on, R.string.value_off)

    private val sections = listOf(
        Section(
            Category(R.string.setup_general, R.drawable.ic_gear),
            listOf(
                Row.Page(R.string.row_clock),
                Row.Pick(
                    R.string.row_language,
                    listOf(R.string.value_english, R.string.value_french, R.string.value_spanish),
                ),
                Row.Page(R.string.row_customize_home, Step.CUSTOMIZE),
                Row.Pick(
                    R.string.row_theme,
                    listOf(R.string.value_blue, R.string.value_amber, R.string.value_red, R.string.value_green),
                ),
                Row.Pick(
                    R.string.row_units,
                    listOf(R.string.value_kml, R.string.value_l100, R.string.value_mpg_us, R.string.value_mpg_imperial),
                    chosen = 2,
                ),
                Row.Pick(R.string.row_temperature, listOf(R.string.value_celsius, R.string.value_fahrenheit)),
                Row.Toggle(R.string.row_beep, on = true),
                Row.Pick(R.string.row_keyboard, listOf(R.string.value_qwerty, R.string.value_qwertz, R.string.value_abc)),
                Row.Toggle(R.string.row_animation, on = true),
                Row.Page(R.string.software_update, Step.SOFTWARE),
                Row.Page(R.string.row_software_info, Step.ABOUT),
                Row.Page(R.string.row_permissions, Step.PERMISSIONS),
            ),
        ),
        Section(
            Category(R.string.setup_bluetooth, R.drawable.ic_bluetooth),
            listOf(Row.Page(R.string.row_registered_device), Row.Page(R.string.row_add_device), Row.Page(R.string.row_remove_device)),
        ),
        Section(
            Category(R.string.menu_audio, R.drawable.ic_music),
            listOf(Row.Page(R.string.row_common), Row.Page(R.string.row_radio)),
        ),
        Section(
            Category(R.string.menu_phone, R.drawable.ic_phone),
            listOf(
                Row.Page(R.string.row_connect_phone),
                Row.Page(R.string.row_sounds),
                Row.Page(R.string.row_notifications),
                Row.Page(R.string.row_contacts),
                Row.Page(R.string.row_messaging),
            ),
        ),
        Section(
            Category(R.string.setup_navigation, R.drawable.ic_pin),
            listOf(
                Row.Page(R.string.home_title),
                Row.Page(R.string.row_favorites),
                Row.Page(R.string.row_areas_to_avoid),
                Row.Page(R.string.row_navigation_settings),
            ),
        ),
        Section(
            Category(R.string.setup_wifi, R.drawable.ic_wifi),
            listOf(
                Row.Toggle(R.string.row_hotspot, on = false),
                Row.Pick(R.string.row_password, onOff),
                Row.Page(R.string.row_how_to_connect),
            ),
        ),
        Section(
            Category(R.string.menu_apps, R.drawable.ic_apps),
            listOf(Row.Pick(R.string.row_data_usage, onOff), Row.Toggle(R.string.row_usb_enhanced, on = false)),
        ),
    )

    private var section = 0
    private var unrolled: Row.Pick? = null // The choice list showing under its row.
    private var emptyTitle = R.string.menu_setup
    private var listScroll = 0
    private var aboutScroll = 0

    private val split: SplitView = SplitView(context, sections.map { it.category }, ::choose, ::back)
    private val installing = installScreen()
    private val customize = CustomizeHomeView(context, ::back)
    private var step = Step.ROOT
    private var found: Updates? = null
    private var checking = false
    private var popup: View? = null

    private val installed = context.packageManager.getPackageInfo(context.packageName, 0)

    init {
        addView(split, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
        addView(customize, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
        addView(installing, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
        customize.visibility = GONE
        addView(bar, LayoutParams(MATCH_PARENT, metrics.barHeight))
        installing.visibility = GONE
        split.reset()
        MapUpdate.onProgress = {
            post { if (step == Step.SOFTWARE && popup == null) open(Step.SOFTWARE) }
        }
        Updater.onNotInstalled = { cancelled ->
            post {
                installing.visibility = GONE
                open(Step.SOFTWARE)
                if (!cancelled) notice(R.string.update_failed)
            }
        }
    }

    /** Back to the top of Setup, unless an install is under way. */
    fun reset() {
        if (installing.visibility != VISIBLE) split.reset()
    }

    fun back() {
        when {
            installing.visibility == VISIBLE -> leave()
            step == Step.ROOT -> leave()
            step == Step.CUSTOMIZE -> if (!customize.stepBack()) open(Step.ROOT, listScroll)
            step == Step.SOFTWARE || step == Step.EMPTY || step == Step.ABOUT || step == Step.PERMISSIONS ->
                open(Step.ROOT, listScroll)
            step == Step.LICENSE || step == Step.NOTICES -> open(Step.ABOUT, aboutScroll)
            else -> open(Step.SOFTWARE)
        }
    }

    private fun choose(index: Int) {
        if (installing.visibility == VISIBLE) return
        section = index
        unrolled = null
        open(Step.ROOT)
    }

    private fun open(next: Step, at: Int = 0) {
        step = next
        dismiss()
        bar.setTitle(if (next == Step.EMPTY) emptyTitle else next.title)
        // This one page has the screen's whole width.
        val whole = next == Step.CUSTOMIZE
        split.visibility = if (whole) GONE else VISIBLE
        customize.visibility = if (whole) VISIBLE else GONE
        if (whole) {
            customize.open()
            return
        }
        split.show(
            when (next) {
                Step.ROOT -> list(sections[section].rows)
                Step.PERMISSIONS -> list(grants.map { Row.Permission(it) })
                Step.EMPTY -> column()
                Step.SOFTWARE -> software()
                Step.DETAIL -> notes(button(R.string.update_ok) { open(Step.TERMS) })
                Step.TERMS -> notes(
                    button(R.string.update_agree) { confirm() },
                    button(R.string.update_disagree) { open(Step.SOFTWARE) },
                )
                Step.ABOUT -> about()
                Step.LICENSE -> document("LICENSE")
                Step.NOTICES -> document("notices.txt")
                Step.CUSTOMIZE -> error("Not part of the two-pane view")
            },
            at,
            rows = next == Step.ROOT || next == Step.PERMISSIONS,
            canGoBack = next != Step.ROOT,
        )
    }

    private fun list(rows: List<Row>) = column().apply {
        addView(rule())
        for (row in rows) {
            addView(rowView(row), LinearLayout.LayoutParams(MATCH_PARENT, px(12.6f) - 1))
            addView(rule())
            if (row === unrolled && row is Row.Pick) {
                row.values.forEachIndexed { index, value ->
                    addView(choice(row, index, value), LinearLayout.LayoutParams(MATCH_PARENT, px(12.6f) - 1))
                    addView(rule())
                }
            }
        }
    }

    private fun rowView(row: Row) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(3.7f), 0, px(2.7f), 0)
        addView(text(row.label, 5f).apply { setSingleLine() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        when (row) {
            is Row.Page -> setOnClickListener {
                listScroll = split.scrolledTo
                emptyTitle = row.label
                unrolled = null
                open(row.step)
            }
            is Row.Pick -> {
                val open = row === unrolled
                if (open) setBackgroundColor(Color.argb(90, 126, 142, 203))
                addView(text(row.values[row.chosen], 5f))
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_down)
                    if (open) rotation = 180f
                }, LinearLayout.LayoutParams(px(5f), px(5f)).apply { marginStart = px(3f) })
                setOnClickListener { unroll(if (open) null else row) }
            }
            is Row.Toggle -> {
                addView(switch(row.on), LinearLayout.LayoutParams(px(22f), px(8.4f)))
                setOnClickListener {
                    row.on = !row.on
                    open(Step.ROOT, split.scrolledTo)
                }
            }
            is Row.Permission -> {
                addView(switch(row.grant.granted(context)), LinearLayout.LayoutParams(px(22f), px(8.4f)))
                setOnClickListener { change(row.grant) }
            }
        }
    }

    private fun change(grant: Grant) {
        if (grant.runtime.isNotEmpty() && !grant.granted(context)) {
            (context as Activity).requestPermissions(grant.runtime.toTypedArray(), PERMISSION_REQUEST)
        } else {
            show(grant.screen(context))
        }
    }

    /** Opens an Android settings screen, or the app's own page where a device has left that one out. */
    private fun show(screen: Intent) {
        try {
            context.startActivity(screen)
        } catch (e: ActivityNotFoundException) {
            try {
                context.startActivity(appSettings(context))
            } catch (again: ActivityNotFoundException) {
                Log.e("Setup", "No settings screen to open", again)
            }
        }
    }

    /** Reads the switches again, after Android has had the screen. */
    fun refreshPermissions() {
        if (step == Step.PERMISSIONS) open(Step.PERMISSIONS, split.scrolledTo)
    }

    fun onPermissionAnswer(permissions: Array<out String>, results: IntArray) {
        refreshPermissions()
        // Refused without a question being shown means Android has stopped asking: only settings can grant it.
        val silenced = results.isNotEmpty() && results.all { it != PackageManager.PERMISSION_GRANTED } &&
            permissions.none { (context as Activity).shouldShowRequestPermissionRationale(it) }
        if (silenced) show(appSettings(context))
    }

    private fun unroll(row: Row.Pick?) {
        unrolled = row
        open(Step.ROOT, split.scrolledTo)
    }

    private fun choice(row: Row.Pick, index: Int, value: Int) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(6f), 0, px(2.7f), 0)
        val radio = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(px(0.5f).coerceAtLeast(1), Color.WHITE)
                if (index == row.chosen) setColor(Color.rgb(126, 142, 203))
            }
        }
        addView(radio, LinearLayout.LayoutParams(px(4.4f), px(4.4f)).apply { marginEnd = px(3f) })
        addView(text(value, 5f))
        setOnClickListener {
            row.chosen = index
            unroll(null)
        }
    }

    // As in the reference: a marker at the left edge, lit when on, and the word.
    private fun switch(on: Boolean) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.argb(30, 255, 255, 255))
        val bar = View(context).apply { setBackgroundColor(if (on) Color.rgb(170, 184, 240) else Color.argb(70, 255, 255, 255)) }
        addView(bar, LinearLayout.LayoutParams(px(3f), MATCH_PARENT))
        addView(text(if (on) R.string.value_on else R.string.value_off, 5f).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun software() = page().apply {
        addView(text(context.getString(R.string.update_model, Build.MODEL), 5f).apply { setPadding(0, 0, 0, px(5f)) })
        addView(tableRow("", context.getString(R.string.update_current), context.getString(R.string.update_new), 3.9f))
        addView(rule())
        val name = context.getString(R.string.app_name)
        val new = found?.app?.let { "v${it.version}" } ?: "–"
        addView(tableRow(name, "v${installed.longVersionCode}", new, 5f).apply { setPadding(0, px(3f), 0, 0) })
        val maps = MapStore.installed(context)?.let { "v${it.version}" } ?: "–"
        val newMaps = MapUpdate.percent?.let { "$it%" } ?: found?.maps?.let { "v${it.version}" } ?: "–"
        addView(tableRow(context.getString(R.string.update_navigation), maps, newMaps, 5f).apply { setPadding(0, px(3f), 0, 0) })
        addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        // Model Info and History are in the reference; they do nothing yet.
        addView(buttons(
            button(R.string.update_model_info) {},
            button(R.string.update_history) {},
            if (MapUpdate.percent != null) {
                button(R.string.update_downloading, primary = true) {}
            } else if (found == null) {
                button(R.string.update_check, primary = true) { check() }
            } else {
                button(R.string.update_software, primary = true) { open(Step.DETAIL) }
            },
        ))
    }

    private fun about() = page().apply {
        fun paragraph(text: String, size: Float = 4.4f) =
            addView(text(text, size).apply { setPadding(0, 0, 0, px(3f)) })
        paragraph("${context.getString(R.string.app_name)} v${installed.longVersionCode}", 5f)
        paragraph(context.getString(R.string.about_own))
        addView(rule())
        paragraph(context.getString(R.string.about_credits))
        addView(buttons(button(R.string.about_license) { read(Step.LICENSE) }, button(R.string.about_notices) { read(Step.NOTICES) }))
    }

    private fun read(next: Step) {
        aboutScroll = split.scrolledTo
        open(next)
    }

    /** A long text from the app's assets, a paragraph at a time. */
    private fun document(name: String) = page().apply {
        val whole = context.assets.open(name).bufferedReader().use { it.readText() }
        for (paragraph in whole.split(Regex("\\n\\s*\\n"))) {
            addView(text(paragraph, 3.6f).apply { setPadding(0, 0, 0, px(2.4f)) })
        }
    }

    /** Looks online and on a USB drive. Reading the drive needs permission, asked for the first time. */
    fun check(mayAsk: Boolean = true) {
        if (checking) return
        val permission = Manifest.permission.READ_EXTERNAL_STORAGE
        if (mayAsk && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            (context as Activity).requestPermissions(arrayOf(permission), STORAGE_REQUEST)
            return // MapActivity calls back once the question is answered.
        }
        checking = true
        notice(R.string.update_checking, fades = false)
        Updater.check(context.applicationContext) { result ->
            post {
                checking = false
                if (step != Step.SOFTWARE) return@post
                val updates = result.getOrNull()
                when {
                    updates == null -> notice(R.string.update_check_failed)
                    updates.app == null && updates.maps == null -> notice(R.string.update_none)
                    else -> {
                        found = updates
                        open(Step.SOFTWARE)
                        notice(R.string.update_found)
                    }
                }
            }
        }
    }

    private fun notes(vararg actions: View) = page().apply {
        addView(rule())
        val maps = found?.maps?.let { context.getString(R.string.update_maps_note, it.version) }
        val notes = listOfNotNull(found?.app?.notes, maps).joinToString("\n\n")
        addView(text(notes, 5f).apply { setPadding(0, px(3.6f), 0, px(3f)) })
        addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        addView(rule())
        addView(buttons(*actions))
    }

    private fun confirm() {
        val updates = found ?: return
        val bytes = (updates.app?.size ?: 0L) +
            (updates.maps?.packs?.filterNot { MapStore.has(context, it) }?.sumOf { it.size } ?: 0L)
        val size = String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
        dialog(
            context.getString(R.string.update_confirm, size),
            button(R.string.update_yes) {
                dismiss()
                start(updates)
            },
            button(R.string.update_no, action = ::dismiss),
        )
    }

    /** Maps first, in the background so the map stays usable; then the app, which restarts it. */
    private fun start(updates: Updates) {
        val maps = updates.maps
        if (maps == null) {
            updates.app?.let(::install)
            return
        }
        found = null
        MapUpdate.start(context.applicationContext, maps, updates.mapFiles) { done ->
            post {
                if (!done) {
                    found = updates
                    if (step == Step.SOFTWARE) open(Step.SOFTWARE)
                    notice(R.string.update_failed)
                } else {
                    updates.app?.let(::install)
                }
            }
        }
        open(Step.SOFTWARE)
        notice(R.string.update_background)
    }

    private fun install(release: Release) {
        installing.visibility = VISIBLE
        bar.setTitle(R.string.software_update)
        Updater.install(context.applicationContext, release)
    }

    private fun installScreen() = column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(Color.rgb(22, 26, 47))
        isClickable = true
        setPadding(px(4.6f), px(5f), px(4.6f), px(6f))
        addView(text(R.string.update_installing, 5f), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(ProgressBar(context), LinearLayout.LayoutParams(px(9f), px(9f)).apply { topMargin = px(2.6f) })
        addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        addView(text(R.string.update_keep_on, 5f))
        addView(text(R.string.update_no_usb, 5f).apply { setPadding(0, px(1.8f), 0, px(6f)) })
        addView(rule())
    }

    private fun notice(message: Int, fades: Boolean = true) {
        val shown = dialog(context.getString(message))
        if (fades) postDelayed({ if (popup === shown) dismiss() }, NOTICE_MILLIS)
    }

    private fun dialog(message: String, vararg actions: View): View {
        dismiss()
        val box = column().apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(240, 9, 12, 20))
                setStroke(1, Color.argb(140, 255, 255, 255))
            }
            setPadding(px(4f), px(4.4f), px(4f), px(3.2f))
            addView(text(message, 5f).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, 0, 0, px(1.2f)) })
            if (actions.isNotEmpty()) addView(buttons(*actions))
        }
        val shade = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(148, 3, 5, 10))
            isClickable = true
            addView(box, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply {
                leftMargin = px(4.5f)
                rightMargin = px(4.5f)
            })
        }
        split.panel.addView(shade, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        popup = shade
        return shade
    }

    private fun dismiss() {
        popup?.let(split.panel::removeView)
        popup = null
    }

    private fun px(units: Float) = (u * units).roundToInt()

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun page() = column().apply { setPadding(px(4.6f), px(3.2f), px(4.6f), px(3f)) }

    private fun rule() = View(context).apply {
        setBackgroundColor(Color.argb(87, 160, 168, 215))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1)
    }

    private fun text(label: Int, size: Float) = text(context.getString(label), size)

    private fun text(label: String, size: Float) = AppText(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(Color.rgb(243, 242, 255))
    }

    private fun tableRow(label: String, current: String, new: String, size: Float) = LinearLayout(context).apply {
        addView(text(label, size), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        for ((value, width) in listOf(current to 24f, new to 18f)) {
            addView(text(value, size).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(px(width), WRAP_CONTENT))
        }
    }

    private fun button(label: Int, primary: Boolean = false, action: () -> Unit) = text(label, 4.4f).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(if (primary) Color.argb(158, 126, 142, 203) else Color.argb(26, 255, 255, 255))
            setStroke(1, Color.argb(if (primary) 115 else 77, 255, 255, 255))
        }
        isClickable = true
        setOnClickListener { action() }
    }

    private fun buttons(vararg actions: View) = LinearLayout(context).apply {
        setPadding(0, px(3f), 0, 0)
        actions.forEachIndexed { index, action ->
            addView(action, LinearLayout.LayoutParams(0, px(9.6f), 1f).apply { marginStart = if (index == 0) 0 else px(1.6f) })
        }
    }

    private companion object {
        const val NOTICE_MILLIS = 2500L
    }
}
