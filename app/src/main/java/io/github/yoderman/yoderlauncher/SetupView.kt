package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.wifi.SupplicantState
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.ScrollView
import android.content.res.ColorStateList
import android.widget.TextClock
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

const val STORAGE_REQUEST = 2
const val PERMISSION_REQUEST = 3

/**
 * Setup. Software Update, Permissions and Wi-Fi work; other switches and choices move but change nothing
 * yet, and every other row that opens a page opens an empty one.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class SetupView(
    context: Context,
    private val leave: () -> Unit,
    private val retheme: () -> Unit,
    private val restyleMap: () -> Unit,
) : FrameLayout(context) {
    private enum class Step(val title: Int) {
        ROOT(R.string.menu_setup),
        EMPTY(R.string.menu_setup), // Titled after the row that opened it.
        SOFTWARE(R.string.software_update),
        UPDATE_SETTINGS(R.string.update_settings),
        DETAIL(R.string.update_detail),
        TERMS(R.string.update_terms),
        ABOUT(R.string.row_software_info),
        CLOCK(R.string.row_clock),
        LICENSE(R.string.about_license),
        NOTICES(R.string.about_notices),
        CUSTOMIZE(R.string.row_customize_home),
        PERMISSIONS(R.string.row_permissions),
        THEME(R.string.row_theme),
        NETWORKS(R.string.row_available_networks),
        NETWORK(R.string.setup_wifi), // Titled after the network.
        NAME(R.string.wifi_add),
        PASSWORD(R.string.wifi_add), // Titled after the network.
        CONNECTING(R.string.wifi_connecting_title),
        NAVIGATION(R.string.row_navigation_settings),
        MAP_COLOR(R.string.map_color_title),
        BLUETOOTH(R.string.setup_bluetooth), // BluetoothSetup's pages, which title themselves.
        BLUETOOTH_DETAILED(R.string.row_detailed_settings),
        BLUETOOTH_NAME(R.string.row_system_name),
        VEHICLE(R.string.row_vehicle_adapter),
        ZONES(R.string.row_time_zone), // The Clock page's list of time zones.
    }

    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val bar = skin.titleBar(context, R.string.menu_setup) { leave() }
    private sealed class Row(val label: Int) {
        class Page(label: Int, val step: Step = Step.EMPTY) : Row(label)
        class Pick(
            label: Int,
            val values: List<Int>,
            var chosen: Int = 0,
            val save: (Int) -> Unit = {},
            val chose: ((Int) -> Unit)? = null,
        ) : Row(label)
        class Themes(label: Int) : Row(label) // Opens the theme's own panel.

        /** A list of themes, pictured by [day] or night: [chosen] is null when there isn't one answer. */
        class Colour(label: Int, val chosen: Theme?, val day: Boolean, val choose: (Theme) -> Unit) : Row(label)
        class Toggle(label: Int, var on: Boolean, val save: (Boolean) -> Unit = {}) : Row(label)
        class Permission(val grant: Grant) : Row(grant.label)
        class Switch(label: Int, val on: Boolean, val enabled: Boolean = true, val flip: () -> Unit) : Row(label)
        class Fact(label: Int, val value: String) : Row(label)
        class Link(label: Int, val enabled: Boolean = true, val value: String? = null, val follow: () -> Unit) : Row(label)
        class Centred(val value: String) : Row(0)
    }

    private class Section(val category: Category, val rows: List<Row>)

    private val onOff = listOf(R.string.value_on, R.string.value_off)

    private val sections = listOf(
        Section(
            Category(R.string.setup_general, R.drawable.ic_gear),
            listOf(
                Row.Page(R.string.row_clock, Step.CLOCK),
                Row.Pick(
                    R.string.row_language,
                    listOf(R.string.value_english, R.string.value_french, R.string.value_spanish),
                    chosen = General.language(context),
                    chose = ::setLanguage,
                ),
                Row.Page(R.string.row_customize_home, Step.CUSTOMIZE),
                Row.Themes(R.string.row_theme),
                Row.Pick(
                    R.string.row_units,
                    listOf(R.string.value_kml, R.string.value_l100, R.string.value_mpg_us, R.string.value_mpg_imperial),
                    chosen = General.units(context),
                    save = { General.setUnits(context, it) },
                ),
                Row.Pick(
                    R.string.row_temperature,
                    listOf(R.string.value_celsius, R.string.value_fahrenheit),
                    chosen = General.temperature(context),
                    save = { General.setTemperature(context, it) },
                ),
                Row.Toggle(R.string.row_beep, General.beep(context)) { General.setBeep(context, it) },
                Row.Pick(
                    R.string.row_keyboard,
                    listOf(R.string.value_qwerty, R.string.value_qwertz, R.string.value_abc),
                    chosen = General.keyboard(context),
                    save = { General.setKeyboard(context, it) },
                ),
                Row.Toggle(R.string.row_animation, General.animation(context)) { General.setAnimation(context, it) },
                Row.Toggle(R.string.row_map_blur, General.blur(context)) { General.setBlur(context, it) },
                Row.Page(R.string.software_update, Step.SOFTWARE),
                Row.Page(R.string.row_software_update_setting, Step.UPDATE_SETTINGS),
                Row.Page(R.string.row_software_info, Step.ABOUT),
                Row.Page(R.string.row_permissions, Step.PERMISSIONS),
            ),
        ),
        Section(
            Category(R.string.setup_bluetooth, R.drawable.ic_bluetooth),
            emptyList(), // Made afresh from the device's state: see bluetoothRows.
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
                Row.Page(R.string.row_navigation_settings, Step.NAVIGATION),
            ),
        ),
        Section(
            Category(R.string.setup_wifi, R.drawable.ic_wifi),
            emptyList(), // Made afresh from the device's state: see wifiRows.
        ),
        Section(
            Category(R.string.menu_apps, R.drawable.ic_apps),
            listOf(Row.Pick(R.string.row_data_usage, onOff), Row.Toggle(R.string.row_usb_enhanced, on = false)),
        ),
    )

    /** The reference's Detailed Navi. Settings. Only Map Color Customization does anything yet. */
    private val navigationRows = listOf(
        Row.Toggle(R.string.navi_low_fuel, on = true),
        Row.Toggle(R.string.navi_unverified_warning, on = true),
        Row.Toggle(R.string.navi_unverified_guidance, on = true),
        Row.Toggle(R.string.navi_street_names, on = true),
        Row.Link(R.string.navi_poi) {},
        Row.Link(R.string.navi_calibration) {},
        Row.Toggle(R.string.navi_adaptive, on = true),
        Row.Link(R.string.navi_reset_adaptive) {},
        Row.Toggle(R.string.navi_destination_info, on = false),
        Row.Toggle(R.string.navi_intersection_zoom, on = true),
        Row.Toggle(R.string.navi_auto_zoom, on = false),
        Row.Toggle(R.string.navi_border, on = true),
        Row.Link(R.string.map_color_title) {
            naviScroll = split.scrolledTo
            pictured = null
            open(Step.MAP_COLOR)
        },
        Row.Toggle(R.string.navi_speed_limit, on = SpeedSign.shown(context)) { SpeedSign.setShown(context, it) },
        Row.Toggle(R.string.navi_animation, on = true),
        Row.Toggle(R.string.navi_dynamic_route, on = true),
        Row.Toggle(R.string.navi_weather, on = true),
        Row.Link(R.string.navi_defaults) {},
    )

    private var naviScroll = 0
    private var pictured: MapLook? = null // The one last tapped in Map Color Customization.
    private var section = 0
    private var unrolled: Int? = null // The label of the row whose choices are showing.
    private var emptyTitle = R.string.menu_setup
    private var listScroll = 0
    private var aboutScroll = 0

    private val split: SplitView = SplitView(context, sections.map { it.category }, ::choose, ::back)
    private lateinit var downloadBar: ProgressBar
    private lateinit var downloadPercent: TextView
    private val installing = installScreen()
    private val customize = CustomizeHomeView(context, ::back)
    private var step = Step.ROOT
    private var found: Updates? = null
    private var checking = false
    private var popup: View? = null

    private val wifi = Wifi(context)
    private val bluetooth = Bluetooth(context)
    private val phones = BluetoothSetup(context, bluetooth, object : BluetoothHost {
        override fun title(text: CharSequence) = bar.setTitle(text.toString())
        override fun content(view: View) {
            full.removeAllViews()
            full.addView(view, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        override fun dialog(message: String, vararg actions: View) {
            this@SetupView.dialog(message, *actions)
        }
        override fun notice(message: Int, fades: Boolean) = this@SetupView.notice(message, fades)
        override fun button(label: Int, action: () -> Unit): View = this@SetupView.button(label, action = action)
        override fun dismiss() = this@SetupView.dismiss()
        override fun toSetup() = open(Step.ROOT, listScroll)
        override fun toAdapter() = open(Step.VEHICLE)
    })
    private val full = FrameLayout(context) // The Wi-Fi pages that take the whole width.
    private var networks: NetworkList? = null
    private var choosing = false // The next network tapped shows its details.
    private var subject = "" // The network the page is about.
    private var newName: String? = null // A network being typed in rather than picked.
    private var added: Int? = null // Saved just now, to be removed if joining fails.
    private var shown = "" // What the Wi-Fi page was last built from.

    private val installed = context.packageManager.getPackageInfo(context.packageName, 0)

    init {
        addView(split, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
        addView(customize, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
        addView(full, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
        full.visibility = GONE
        full.background = palette.panel()
        full.isClickable = true // Touches must not fall through to the map.
        full.setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(insets.displayCutout?.safeInsetLeft ?: 0, 0, 0, 0)
            insets
        }
        addView(installing, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
        customize.visibility = GONE
        addView(bar, LayoutParams(MATCH_PARENT, metrics.barHeight))
        installing.visibility = GONE
        phones.onInfo = ::deviceInformation
        phones.onChange = ::bluetoothChanged
        split.reset()
        MapUpdate.onProgress = {
            post {
                if (popup != null) return@post
                if (step == Step.SOFTWARE) open(Step.SOFTWARE)
                // Its Delete row depends on what the download has left.
                if (step == Step.UPDATE_SETTINGS && MapUpdate.percent == null) open(step)
            }
        }
        Updater.onProgress = { percent -> post { showDownload(percent) } }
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
        if (step == Step.CONNECTING) cancel()
        if (installing.visibility != VISIBLE) split.reset()
    }

    /** The registered devices, for Phone's Select Device. */
    fun openBluetooth() {
        reset()
        if (installing.visibility == VISIBLE) return
        split.select(sections.indexOfFirst { it.category.label == R.string.setup_bluetooth })
    }

    fun openPermissions() {
        reset()
        if (installing.visibility != VISIBLE) open(Step.PERMISSIONS)
    }

    fun back() {
        when {
            installing.visibility == VISIBLE -> leave()
            step == Step.ROOT -> leave()
            step == Step.CUSTOMIZE -> if (!customize.stepBack()) open(Step.ROOT, listScroll)
            step == Step.SOFTWARE || step == Step.EMPTY || step == Step.ABOUT || step == Step.PERMISSIONS ||
                step == Step.THEME || step == Step.UPDATE_SETTINGS || step == Step.CLOCK -> open(Step.ROOT, listScroll)
            step == Step.LICENSE || step == Step.NOTICES -> open(Step.ABOUT, aboutScroll)
            step == Step.NETWORKS -> open(Step.ROOT)
            step == Step.BLUETOOTH -> phones.back()
            step == Step.BLUETOOTH_DETAILED || step == Step.VEHICLE -> open(Step.ROOT, listScroll)
            step == Step.BLUETOOTH_NAME -> open(Step.BLUETOOTH_DETAILED)
            step == Step.NAVIGATION -> open(Step.ROOT, listScroll)
            step == Step.MAP_COLOR -> open(Step.NAVIGATION, naviScroll)
            step == Step.ZONES -> open(Step.CLOCK)
            step == Step.NETWORK || step == Step.NAME || step == Step.PASSWORD -> open(Step.NETWORKS)
            step == Step.CONNECTING -> cancel()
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
        // Back at the top of Setup, the next visit looks again, online and on the drive.
        if (next == Step.ROOT) found = null
        bar.setTitle(if (next == Step.EMPTY) emptyTitle else next.title)
        if (next == Step.NETWORK) bar.setTitle(subject)
        if (next == Step.PASSWORD) bar.setTitle(context.getString(R.string.wifi_connect_to, subject))
        shown = snapshot()
        val wide = next == Step.NETWORKS || next == Step.NAME || next == Step.PASSWORD || next == Step.CONNECTING ||
            next == Step.MAP_COLOR || next == Step.SOFTWARE || next == Step.UPDATE_SETTINGS ||
            next == Step.DETAIL || next == Step.TERMS || next == Step.BLUETOOTH ||
            next == Step.BLUETOOTH_DETAILED || next == Step.BLUETOOTH_NAME
        phones.showing = next == Step.BLUETOOTH
        if (next != Step.BLUETOOTH) phones.leave()
        full.visibility = if (wide) VISIBLE else GONE
        if (!wide) full.removeAllViews()
        if (next != Step.NETWORKS) {
            networks = null
            choosing = false
        }
        if (wide) {
            split.visibility = GONE
            customize.visibility = GONE
            // Its pages are put up by BluetoothSetup.
            if (next != Step.BLUETOOTH) wideOpen(next, at)
            return
        }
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
                Step.ROOT -> list(rows())
                Step.NETWORK -> details()
                Step.NETWORKS, Step.NAME, Step.PASSWORD, Step.CONNECTING, Step.MAP_COLOR,
                Step.SOFTWARE, Step.UPDATE_SETTINGS, Step.DETAIL, Step.TERMS,
                Step.BLUETOOTH, Step.BLUETOOTH_DETAILED, Step.BLUETOOTH_NAME,
                -> error("Not part of the two-pane view")
                Step.VEHICLE -> vehicle()
                Step.PERMISSIONS -> list(grants.map { Row.Permission(it) })
                Step.THEME -> list(themeRows())
                Step.NAVIGATION -> list(navigationRows)
                Step.EMPTY -> column()
                Step.ABOUT -> about()
                Step.CLOCK -> clock()
                Step.ZONES -> zones()
                Step.LICENSE -> document("LICENSE")
                Step.NOTICES -> document("notices.txt")
                Step.CUSTOMIZE -> error("Not part of the two-pane view")
            },
            at,
            rows = next == Step.ROOT || next == Step.PERMISSIONS || next == Step.NETWORK || next == Step.THEME ||
                next == Step.CLOCK || next == Step.NAVIGATION || next == Step.VEHICLE || next == Step.ZONES,
            canGoBack = next != Step.ROOT,
            floating = if (next == Step.CLOCK) clockPreview() else null,
        )
    }

    private fun list(rows: List<Row>) = column().apply {
        addView(rule())
        for (row in rows) {
            addView(rowView(row), LinearLayout.LayoutParams(MATCH_PARENT, px(12.6f) - 1))
            addView(rule())
            if (row.label == unrolled && row is Row.Pick) {
                row.values.forEachIndexed { index, value ->
                    addView(choice(row, index, value), LinearLayout.LayoutParams(MATCH_PARENT, px(12.6f) - 1))
                    addView(rule())
                }
            }
            if (row.label == unrolled && row is Row.Colour) {
                for (theme in Theme.entries) {
                    addView(choice(row, theme), LinearLayout.LayoutParams(MATCH_PARENT, px(12.6f) - 1))
                    addView(rule())
                }
            }
        }
    }

    private fun rows() = when {
        isWifi() -> wifiRows()
        isBluetooth() -> bluetoothRows()
        else -> withBlurTime(sections[section].rows)
    }

    /** How long the map's blur has been taking, shown under its switch once it has run. */
    private fun withBlurTime(rows: List<Row>): List<Row> {
        val at = rows.indexOfFirst { it.label == R.string.row_map_blur }
        val cost = MapBlur.cost()
        if (at < 0 || cost == null) return rows
        return rows.toMutableList().apply { add(at + 1, Row.Fact(R.string.row_map_blur_time, cost)) }
    }

    private fun isBluetooth() = sections[section].category.label == R.string.setup_bluetooth

    private fun bluetoothRows(): List<Row> {
        val on = bluetooth.on
        return listOf(
            Row.Link(R.string.row_registered_device, enabled = on) {
                if (bluetooth.phones().isEmpty()) askToAdd() else showBluetooth(BluetoothSetup.Page.DEVICES)
            },
            Row.Link(R.string.row_add_device, enabled = on) { showBluetooth(BluetoothSetup.Page.ADD) },
            Row.Link(R.string.row_remove_device, enabled = on) { showBluetooth(BluetoothSetup.Page.REMOVE) },
            Row.Link(R.string.row_vehicle_adapter, enabled = on, value = vehicleState().takeIf { bluetooth.vehicleAddress != null }) {
                if (bluetooth.vehicleAddress == null) {
                    showBluetooth(BluetoothSetup.Page.ADAPTER)
                } else {
                    listScroll = split.scrolledTo
                    open(Step.VEHICLE)
                }
            },
            Row.Link(R.string.row_detailed_settings) {
                listScroll = split.scrolledTo
                open(Step.BLUETOOTH_DETAILED)
            },
        )
    }

    private fun showBluetooth(page: BluetoothSetup.Page) {
        if (step == Step.ROOT) listScroll = split.scrolledTo
        open(Step.BLUETOOTH)
        phones.open(page)
    }

    private fun askToAdd() {
        dialog(
            context.getString(R.string.bt_none_registered),
            button(R.string.update_yes) {
                dismiss()
                showBluetooth(BluetoothSetup.Page.ADD)
            },
            button(R.string.update_no, action = ::dismiss),
        )
    }

    private fun vehicleState() = context.getString(
        when (VehicleLink.state) {
            VehicleLink.State.CONNECTED -> R.string.wifi_connected
            VehicleLink.State.CONNECTING -> R.string.wifi_associating
            else -> R.string.bt_not_connected
        },
    )

    /** The vehicle adapter's own page, which keeps it apart from the phones. */
    private fun vehicle() = column().apply {
        addView(list(listOf(
            Row.Switch(R.string.row_auto_connect, bluetooth.vehicleAuto) {
                bluetooth.vehicleAuto = !bluetooth.vehicleAuto
                VehicleLink.restart(context)
                open(Step.VEHICLE)
            },
            Row.Fact(R.string.row_status, vehicleState()),
            Row.Fact(R.string.row_device_name, bluetooth.vehicleName),
            Row.Fact(R.string.row_bluetooth_address, bluetooth.vehicleAddress ?: "–"),
        )))
        val actions = buttons(
            button(R.string.bt_change_adapter) { showBluetooth(BluetoothSetup.Page.ADAPTER) },
            button(R.string.bt_remove_adapter) {
                dialog(
                    context.getString(R.string.bt_remove_confirm, bluetooth.vehicleName),
                    button(R.string.update_yes) {
                        dismiss()
                        phones.removeAdapter()
                        open(Step.ROOT, listScroll)
                    },
                    button(R.string.update_no, action = ::dismiss),
                )
            },
        ).apply { setPadding(px(3.7f), px(3.3f), px(3.7f), 0) }
        addView(actions)
    }

    private fun deviceInformation(device: BluetoothDevice) {
        full.removeAllViews()
        full.addView(
            wholePage(list(listOf(
                Row.Fact(R.string.row_device_name, bluetooth.nameOf(device)),
                Row.Fact(R.string.row_bluetooth_address, device.address),
                Row.Fact(R.string.row_profiles, ""),
                Row.Centred(bluetooth.profiles(device)),
            )).apply { setPadding(px(2.7f), metrics.headroom - 1, 0, 0) }),
            LayoutParams(MATCH_PARENT, MATCH_PARENT),
        )
    }

    private fun bluetoothSettings() = list(
        listOf(
            Row.Switch(R.string.row_bluetooth_power, bluetooth.on) {
                if (!bluetooth.setOn(!bluetooth.on)) notice(R.string.wifi_refused)
            },
            Row.Link(R.string.row_system_name, enabled = bluetooth.on, value = bluetooth.name + "  ›") {
                open(Step.BLUETOOTH_NAME)
            },
            Row.Fact(R.string.row_bluetooth_address, bluetooth.address),
        ),
    ).apply { setPadding(px(2.7f), metrics.headroom - 1, 0, 0) }

    private fun bluetoothChanged() {
        if (!isShown || popup != null) return
        when {
            step == Step.ROOT && isBluetooth() -> open(Step.ROOT, split.scrolledTo)
            step == Step.VEHICLE || step == Step.BLUETOOTH_DETAILED -> open(step, split.scrolledTo)
            step == Step.BLUETOOTH -> phones.refresh()
        }
    }

    private fun isWifi() = sections[section].category.label == R.string.setup_wifi

    private fun rowView(row: Row) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(3.7f), 0, px(2.7f), 0)
        if (row is Row.Centred) {
            addView(
                text(row.value, 5f).apply { gravity = Gravity.CENTER; setSingleLine() },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
            )
            return@apply
        }
        addView(text(row.label, 5f).apply { setSingleLine() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        when (row) {
            is Row.Page -> setOnClickListener {
                listScroll = split.scrolledTo
                emptyTitle = row.label
                unrolled = null
                open(row.step)
            }
            is Row.Pick -> {
                val open = row.label == unrolled
                if (open) setBackgroundColor(palette.accent(90))
                addView(text(row.values[row.chosen], 5f))
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_down)
                    setColorFilter(palette.icon)
                    if (open) rotation = 180f
                }, LinearLayout.LayoutParams(px(5f), px(5f)).apply { marginStart = px(3f) })
                setOnClickListener { unroll(if (open) null else row) }
            }
            is Row.Themes -> {
                addView(swatch(Theme.current))
                setOnClickListener {
                    listScroll = split.scrolledTo
                    unrolled = null
                    open(Step.THEME)
                }
            }
            is Row.Colour -> {
                val open = row.label == unrolled
                if (open) setBackgroundColor(palette.accent(90))
                row.chosen?.let { addView(swatch(it, row.day), swatchSize().apply { marginEnd = px(3f) }) }
                addView(text(row.chosen?.label ?: R.string.value_custom, 5f))
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_down)
                    setColorFilter(palette.icon)
                    if (open) rotation = 180f
                }, LinearLayout.LayoutParams(px(5f), px(5f)).apply { marginStart = px(3f) })
                setOnClickListener { unroll(if (open) null else row) }
            }
            is Row.Toggle -> {
                addView(switchView(context, metrics.u, row.on), LinearLayout.LayoutParams(px(22f), px(8.4f)))
                setOnClickListener {
                    row.on = !row.on
                    row.save(row.on)
                    open(step, split.scrolledTo)
                }
            }
            is Row.Permission -> {
                addView(switchView(context, metrics.u, row.grant.granted(context)), LinearLayout.LayoutParams(px(22f), px(8.4f)))
                setOnClickListener { change(row.grant) }
            }
            is Row.Switch -> {
                addView(switchView(context, metrics.u, row.on), LinearLayout.LayoutParams(px(22f), px(8.4f)))
                if (row.enabled) setOnClickListener { row.flip() } else alpha = DIM
            }
            is Row.Fact -> addView(text(row.value, 5f))
            is Row.Link -> {
                row.value?.let { addView(text(it, 4.4f)) }
                if (row.enabled) setOnClickListener { row.follow() } else alpha = DIM
            }
            is Row.Centred -> error("Drawn above")
        }
    }

    private fun wifiRows(): List<Row> {
        val on = wifi.on
        return listOf(
            Row.Switch(R.string.row_wifi_power, on) {
                if (!wifi.setOn(!on)) notice(R.string.wifi_refused)
                open(Step.ROOT)
            },
            Row.Switch(R.string.row_wifi_access, wifi.accessing, enabled = on) {
                wifi.setAccessing(!wifi.accessing)
                open(Step.ROOT)
            },
            Row.Centred(wifi.current ?: context.getString(R.string.wifi_none)),
            Row.Link(R.string.row_available_networks, enabled = on) { showNetworks() },
            // Push-button setup, which Android 9 dropped.
            Row.Link(R.string.row_easy_setup, enabled = false) {},
            Row.Link(R.string.row_detailed_settings) {
                emptyTitle = R.string.row_detailed_settings
                open(Step.EMPTY)
            },
        )
    }

    private fun showNetworks() {
        if (!wifi.maySee) {
            (context as Activity).requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                PERMISSION_REQUEST,
            )
            return
        }
        wifi.scan()
        open(Step.NETWORKS)
        if (wifi.locationOff) notice(R.string.wifi_location_off)
    }

    /** Scans again, then lists what was heard. */
    private fun refreshNetworks() {
        wifi.scan()
        notice(R.string.wifi_searching, fades = false)
        val shown = popup
        postDelayed({
            if (popup === shown && step == Step.NETWORKS) open(Step.NETWORKS, networks?.scrolled ?: 0)
        }, NOTICE_MILLIS)
    }

    private fun wideOpen(next: Step, at: Int) {
        val view: View = when (next) {
            Step.NETWORKS -> NetworkList(
                context, wifi.networks(), wifi.current, choosing, at, ::back, ::pick,
                onAdd = {
                    newName = null
                    open(Step.NAME)
                },
                onDetails = {
                    choosing = !choosing
                    open(Step.NETWORKS, networks?.scrolled ?: 0)
                    if (choosing) notice(R.string.wifi_choose)
                },
                onRefresh = ::refreshNetworks,
            ).also { networks = it }
            Step.NAME -> Keyboard(
                context, context.getString(R.string.wifi_enter_name), secret = false,
                longEnough = { it.isNotEmpty() && it.toByteArray().size <= 32 }, ::back,
            ) {
                newName = it
                subject = it
                open(Step.PASSWORD)
            }
            Step.PASSWORD -> {
                val security = if (newName != null) Security.PSK else wifi.network(subject).security
                Keyboard(
                    context, context.getString(R.string.wifi_enter_password), secret = true,
                    longEnough = {
                        when {
                            // A network typed in may have no password.
                            newName != null && it.isEmpty() -> true
                            security == Security.WEP -> it.length >= 5
                            else -> it.length >= 8
                        }
                    },
                    ::back,
                ) { connect(if (it.isEmpty()) Security.OPEN else security, it) }
            }
            Step.MAP_COLOR -> mapColours()
            Step.BLUETOOTH_DETAILED -> wholePage(bluetoothSettings())
            Step.BLUETOOTH_NAME -> Keyboard(
                context, context.getString(R.string.bt_enter_name), secret = false,
                longEnough = { it.isNotBlank() }, ::back,
            ) {
                if (!bluetooth.setName(it)) notice(R.string.wifi_refused)
                open(Step.BLUETOOTH_DETAILED)
            }
            Step.SOFTWARE -> wholePage(software())
            Step.UPDATE_SETTINGS -> wholePage(updateSettings())
            Step.DETAIL -> wholePage(notes(), footer(button(R.string.update_ok) { open(Step.TERMS) }))
            Step.TERMS -> wholePage(
                licenses(),
                footer(
                    button(R.string.update_agree) { confirm() },
                    button(R.string.update_disagree) { open(Step.SOFTWARE) },
                ),
            )
            else -> Connecting(context, subject, ::cancel)
        }
        full.removeAllViews()
        full.addView(view, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /**
     * The reference's Map Color Customization: the looks beside a picture of one. Ours has a column for
     * the day and one for the night.
     */
    private fun mapColours(): View = LinearLayout(context).apply {
        val day = MapLook.style(context)
        val night = MapLook.night(context)
        val shown = pictured ?: MapLook.current(context)
        fun choose(vararg looks: MapLook) {
            looks.forEach { MapLook.choose(context, it) }
            pictured = looks.first()
            // Not while the button is still handling its tap: the page is about to be replaced.
            post {
                open(Step.MAP_COLOR)
                restyleMap()
            }
        }
        fun size() = LinearLayout.LayoutParams(MATCH_PARENT, px(9.6f)).apply { bottomMargin = px(1.6f) }
        fun looks(title: Int, looks: List<MapLook>, chosen: MapLook) = column().apply {
            addView(text(title, 4.4f).apply { gravity = Gravity.CENTER }, size())
            for (look in looks) addView(button(mapName(look), primary = look == chosen) { choose(look) }, size())
        }
        val columns = LinearLayout(context).apply {
            addView(looks(R.string.value_day, MapLook.styles, day), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(
                looks(R.string.value_night, MapLook.nights, night),
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(1.6f) },
            )
        }
        val choices = column().apply { setPadding(px(4.6f), px(3.2f), px(3f), px(4f)) }
        choices.addView(columns, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        choices.addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        choices.addView(
            button(R.string.map_style_default) {
                val first = if (shown in MapLook.nights) MapLook.nights.first() else MapLook.styles.first()
                val other = if (shown in MapLook.nights) MapLook.styles.first() else MapLook.nights.first()
                choose(first, other)
            },
            size(),
        )
        addView(choices, LinearLayout.LayoutParams(px(62f), MATCH_PARENT))
        addView(
            ImageView(context).apply {
                setImageResource(mapPicture(shown))
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(0, px(3.2f), 0, px(4f))
            },
            LinearLayout.LayoutParams(0, MATCH_PARENT, 1f),
        )
        val edge = EdgeColumn(context, ::back)
        addView(edge, LinearLayout.LayoutParams(edge.baseWidth, MATCH_PARENT))
    }

    private fun mapName(look: MapLook) = when (look) {
        MapLook.STYLE_1 -> R.string.map_style_1
        MapLook.STYLE_2 -> R.string.map_style_2
        MapLook.STYLE_3 -> R.string.map_style_3
        MapLook.NAVY -> R.string.map_navy
        MapLook.NEAR_BLACK -> R.string.map_near_black
    }

    private fun mapPicture(look: MapLook) = when (look) {
        MapLook.STYLE_1 -> R.drawable.map_style_1
        MapLook.STYLE_2 -> R.drawable.map_style_2
        MapLook.STYLE_3 -> R.drawable.map_style_3
        MapLook.NAVY -> R.drawable.map_navy
        MapLook.NEAR_BLACK -> R.drawable.map_near_black
    }

    private fun pick(network: Network) {
        subject = network.name
        newName = null
        val saved = network.savedId
        when {
            choosing -> open(Step.NETWORK)
            network.name == wifi.current -> open(Step.NETWORK)
            saved != null -> start(saved, justAdded = false)
            network.security == Security.ENTERPRISE -> notice(R.string.wifi_enterprise)
            network.security == Security.OPEN -> connect(Security.OPEN, "")
            else -> open(Step.PASSWORD)
        }
    }

    private fun connect(security: Security, password: String) {
        val id = wifi.add(subject, security, password, hidden = newName != null)
        if (id == null) notice(R.string.wifi_refused) else start(id, justAdded = true)
    }

    private fun start(id: Int, justAdded: Boolean) {
        added = id.takeIf { justAdded }
        if (!wifi.join(id)) {
            wifi.abandon(subject, added)
            notice(R.string.wifi_refused)
            return
        }
        open(Step.CONNECTING)
        attempt++
        follow(attempt, 0)
    }

    private var attempt = 0 // Tells one try at joining from the next.

    /** Watches a try at joining until it succeeds or runs out of time. */
    private fun follow(mine: Int, waited: Long) {
        postDelayed({
            val screen = full.getChildAt(0) as? Connecting
            if (mine != attempt || step != Step.CONNECTING || screen == null) return@postDelayed
            when {
                wifi.current == subject -> {
                    added = null
                    screen.succeed()
                    postDelayed({ if (mine == attempt && step == Step.CONNECTING) open(Step.ROOT) }, NOTICE_MILLIS)
                }
                waited >= CONNECT_MILLIS -> fail(R.string.wifi_failed)
                else -> {
                    screen.tick(
                        when (wifi.state) {
                            SupplicantState.COMPLETED -> R.string.wifi_receiving
                            SupplicantState.ASSOCIATED, SupplicantState.FOUR_WAY_HANDSHAKE,
                            SupplicantState.GROUP_HANDSHAKE,
                            -> R.string.wifi_authenticating
                            else -> R.string.wifi_associating
                        },
                    )
                    follow(mine, waited + TICK_MILLIS)
                }
            }
        }, TICK_MILLIS)
    }

    private fun fail(message: Int) {
        wifi.abandon(subject, added)
        added = null
        attempt++
        open(Step.NETWORKS)
        notice(message)
    }

    private fun cancel() {
        // Once it has succeeded there is nothing to take back.
        if (wifi.current != subject) wifi.abandon(subject, added)
        added = null
        attempt++
        open(Step.NETWORKS)
    }

    private fun details() = column().apply {
        val network = wifi.network(subject)
        val ours = wifi.ours(network)
        val security = network.seen?.capabilities.orEmpty()
        val name = context.getString(
            when (network.security) {
                Security.OPEN -> R.string.wifi_security_none
                Security.WEP -> R.string.wifi_security_wep
                Security.ENTERPRISE -> R.string.wifi_security_enterprise
                Security.PSK -> if ("WPA2" in security) R.string.wifi_security_wpa2 else R.string.wifi_security_wpa
            },
        )
        val band = network.seen?.let { context.getString(if (it.frequency < 3000) R.string.wifi_band_2 else R.string.wifi_band_5) }
        addView(list(listOf(
            Row.Switch(R.string.row_auto_connect, network.savedId != null && wifi.autoConnects(network), enabled = ours) {
                wifi.setAutoConnect(network, !wifi.autoConnects(network))
                open(Step.NETWORK)
            },
            Row.Fact(R.string.row_security, if (network.seen == null) "–" else name),
            Row.Fact(R.string.row_band, band ?: "–"),
            Row.Fact(R.string.row_mac, network.seen?.BSSID?.uppercase() ?: "–"),
        )))
        val forget = button(R.string.wifi_forget) {
            if (wifi.forget(network)) open(Step.NETWORKS) else notice(R.string.wifi_refused)
        }
        if (!ours) {
            forget.alpha = DIM
            forget.setOnClickListener {
                if (network.savedId != null) notice(R.string.wifi_saved_elsewhere)
            }
        }
        addView(forget, LinearLayout.LayoutParams(MATCH_PARENT, px(9.6f)).apply {
            setMargins(px(3.7f), px(3.3f), px(3.7f), 0)
        })
    }

    /** What the Wi-Fi page on show depends on, so that it is only rebuilt when something has changed. */
    private fun snapshot(): String = when {
        step == Step.ROOT && isWifi() -> "${wifi.on} ${wifi.accessing} ${wifi.current}"
        step == Step.NETWORKS -> wifi.networks().joinToString { "${it.name}/${it.level}/${it.savedId}" } + wifi.current
        else -> ""
    }

    // Pulling a drive out takes what was found on it off the page.
    private val driveChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (found?.fromDrive() != true) return
            found = null
            if (step == Step.SOFTWARE || step == Step.DETAIL || step == Step.TERMS) open(Step.SOFTWARE)
        }
    }

    private val wifiChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // A wrong password is only ever announced.
            val error = intent.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, -1)
            if (step == Step.CONNECTING && error == WifiManager.ERROR_AUTHENTICATING && added != null) {
                fail(R.string.wifi_wrong_password)
                return
            }
            if (!isShown || popup != null || snapshot() == shown) return
            when {
                step == Step.ROOT && isWifi() -> open(Step.ROOT, split.scrolledTo)
                step == Step.NETWORKS -> open(Step.NETWORKS, networks?.scrolled ?: 0)
            }
        }
    }

    // Android scans by itself only now and then.
    private val rescan = object : Runnable {
        override fun run() {
            if (step == Step.NETWORKS && isShown) wifi.scan()
            postDelayed(this, SCAN_MILLIS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val changes = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            addAction(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION)
        }
        context.registerReceiver(wifiChanges, changes)
        phones.register()
        VehicleLink.onChange = ::bluetoothChanged
        val drives = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        context.registerReceiver(driveChanges, drives)
        postDelayed(rescan, SCAN_MILLIS)
    }

    // A message lies outside this view, so it has to be taken away with it.
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView === this && visibility != VISIBLE) {
            dismiss()
            // Nothing is searched for or paired behind another page.
            if (step == Step.BLUETOOTH) phones.leave()
        }
    }

    override fun onDetachedFromWindow() {
        dismiss()
        context.unregisterReceiver(wifiChanges)
        phones.unregister()
        context.unregisterReceiver(driveChanges)
        removeCallbacks(rescan)
        super.onDetachedFromWindow()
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
        if (step == Step.PERMISSIONS || step == Step.CLOCK) open(step, split.scrolledTo)
    }

    fun onPermissionAnswer(permissions: Array<out String>, results: IntArray) {
        refreshPermissions()
        if (step == Step.BLUETOOTH) phones.permissionAnswered()
        // Refused without a question being shown means Android has stopped asking: only settings can grant it.
        val silenced = results.isNotEmpty() && results.all { it != PackageManager.PERMISSION_GRANTED } &&
            permissions.none { (context as Activity).shouldShowRequestPermissionRationale(it) }
        if (silenced) show(appSettings(context))
    }

    private fun unroll(row: Row?) {
        unrolled = row?.label
        open(step, split.scrolledTo)
    }

    private fun choice(row: Row.Pick, index: Int, value: Int) = option(index == row.chosen).apply {
        addView(text(value, 5f))
        setOnClickListener {
            row.chosen = index
            row.save(index)
            unrolled = null
            val chose = row.chose
            // Not while this row is still handling its tap: the whole page may be about to be replaced.
            if (chose != null) post { chose(index) } else unroll(null)
        }
    }

    private fun choice(row: Row.Colour, theme: Theme) = option(theme == row.chosen).apply {
        addView(swatch(theme, row.day), swatchSize().apply { marginEnd = px(3f) })
        addView(text(theme.label, 5f))
        setOnClickListener {
            unrolled = null
            // Not while this row is still handling its tap: the whole page is about to be replaced.
            post {
                row.choose(theme)
                retheme()
            }
        }
    }

    /** The theme's panel, read afresh each time it is drawn. */
    private fun themeRows(): List<Row> {
        val era = Row.Pick(R.string.row_era, Era.entries.map { it.label }, chosen = Era.current.ordinal) { chooseEra(it) }
        // Modern has one set of colours.
        return if (Era.modern) listOf(era, colorRows()[1]) else listOf(era) + colorRows()
    }

    private fun chooseEra(index: Int) {
        val chosen = Era.entries[index]
        if (chosen == Era.current) return
        Era.choose(context, chosen)
        // Too much changes to redraw: the whole screen is built again, coming back to this page.
        post { (context as Activity).recreate() }
    }

    val inTheme get() = step == Step.THEME

    fun openTheme() {
        reset()
        if (installing.visibility != VISIBLE) open(Step.THEME)
    }

    private fun colorRows() = listOf(
        Row.Colour(R.string.row_theme_both, Theme.dayColor.takeIf { it == Theme.nightColor }, Theme.dayMode) { Theme.choose(context, it) },
        Row.Pick(
            R.string.row_day_night,
            listOf(R.string.value_day, R.string.value_night, R.string.value_auto),
            chosen = if (Theme.auto) 2 else if (Theme.dayMode) 0 else 1,
        ) { setDayNight(it) },
        Row.Switch(R.string.row_texture, Theme.texture) {
            Theme.chooseTexture(context, !Theme.texture)
            post { retheme() }
        },
        Row.Switch(R.string.row_gradient, Theme.gradient) {
            Theme.chooseGradient(context, !Theme.gradient)
            post { retheme() }
        },
        Row.Colour(R.string.row_day_color, Theme.dayColor, day = true) { Theme.chooseColor(context, true, it) },
        Row.Colour(R.string.row_night_color, Theme.nightColor, day = false) { Theme.chooseColor(context, false, it) },
    )

    /** Day, night or Auto, which is the same setting as on the Display page. */
    private fun setDayNight(choice: Int) {
        val auto = choice == 2
        // Choosing Auto again must not put back a brightness set by hand since.
        if (auto != Theme.auto) Theme.chooseAuto(context, auto)
        if (auto) DayNight.isNight(context)?.let { Theme.follow(context, it) } else Theme.chooseDay(context, choice == 0)
        retheme()
    }

    private fun option(on: Boolean) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(6f), 0, px(2.7f), 0)
        val radio = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(px(0.5f).coerceAtLeast(1), palette.icon)
                if (on) setColor(palette.accent)
            }
        }
        addView(radio, LinearLayout.LayoutParams(px(4.4f), px(4.4f)).apply { marginEnd = px(3f) })
    }

    private fun swatch(theme: Theme, day: Boolean = Theme.dayMode) = View(context).apply {
        background = SwatchDrawable(theme, day)
        layoutParams = swatchSize()
    }

    private fun swatchSize() = LinearLayout.LayoutParams(px(14f), px(7f))

    /** Carries on where [old] was before the colours changed: what was set, and the place in General. */
    fun takeOver(old: SetupView) {
        for ((mine, theirs) in sections.flatMap { it.rows }.zip(old.sections.flatMap { it.rows })) {
            if (mine is Row.Pick && theirs is Row.Pick) mine.chosen = theirs.chosen
            if (mine is Row.Toggle && theirs is Row.Toggle) mine.on = theirs.on
        }
        listScroll = old.listScroll
        open(if (old.step == Step.THEME || old.step == Step.CLOCK || old.step == Step.ZONES) old.step else Step.ROOT, old.split.scrolledTo)
    }

    /** Drops a find that needs files from a drive which is no longer there. */
    private fun forgetMissing(): Boolean {
        if (found?.filesMissing() != true) return false
        found = null
        return true
    }

    private fun setLanguage(index: Int) {
        General.setLanguage(context, index)
        // Every word on screen changes, so the whole screen is built again.
        (context as Activity).recreate()
    }

    /**
     * The reference's Clock page. The zone and the 24-hour switch are for Yoder's own clocks: an app
     * can't set the unit's time or zone, so that is left to Android's date settings.
     */
    private fun clock() = list(
        listOfNotNull(
            // Its list is long, so it has a page of its own.
            Row.Link(R.string.row_time_zone, value = zoneName()) {
                open(Step.ZONES)
            },
            daylightRow(),
            // On, Yoder's clocks take the unit's time zone. Choosing a zone switches it off.
            Row.Switch(R.string.row_auto_time, General.zone(context) == 0) {
                val here = unitZone()
                General.setZone(context, if (General.zone(context) != 0) 0 else if (here > 0) here else MOUNTAIN)
                post { retheme() }
            },
            Row.Switch(R.string.row_hour_24, General.hour24(context)) {
                General.setHour24(context, !General.hour24(context))
                post { retheme() }
            },
            // Not on Toyota's page.
            Row.Pick(
                R.string.row_title_bar,
                listOf(R.string.title_bar_time, R.string.title_bar_date, R.string.title_bar_both),
                chosen = General.titleBar(context),
                save = { General.setTitleBar(context, it) },
                chose = { retheme() },
            ),
        ),
    )

    private fun zones() = column().apply {
        addView(rule())
        General.zones.forEachIndexed { index, zone ->
            if (index == 0) return@forEachIndexed // Auto is the Clock page's own switch.
            val row = option(index == General.zone(context)).apply {
                addView(text(zone.first, 5f))
                setOnClickListener {
                    General.setZone(context, index)
                    // Not while this row is still handling its tap: the whole page is about to be replaced.
                    post {
                        open(Step.CLOCK)
                        retheme()
                    }
                }
            }
            addView(row, LinearLayout.LayoutParams(MATCH_PARENT, px(12.6f) - 1))
            addView(rule())
        }
    }

    /** Which of the zones the unit itself is set to, or -1 if none of them. */
    private fun unitZone() = General.zones.indexOfFirst { it.second == TimeZone.getDefault().id }

    /** The zone the clocks are showing. */
    private fun zoneName(): String {
        val index = General.zone(context).takeIf { it != 0 } ?: unitZone()
        return if (index > 0) context.getString(General.zones[index].first) else TimeZone.getDefault().displayName
    }

    /** Only for a chosen time zone: on Auto, daylight saving is automatic too. */
    private fun daylightRow(): Row? {
        val id = General.zones[General.zone(context)].second ?: return null
        val observed = TimeZone.getTimeZone(id).useDaylightTime() // Arizona and Hawaii don't.
        return Row.Switch(R.string.row_daylight, observed && General.daylight(context), enabled = observed) {
            General.setDaylight(context, !General.daylight(context))
            post { retheme() }
        }
    }

    /** The time as it will be written, which stays put under the Clock page's rows. */
    /** The time as it will read, on a dark see-through card that lies over the list. */
    private fun clockPreview() = TextClock(context).apply {
        General.apply(this, "h:mm a", "H:mm")
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 5)
        setTextColor(Color.WHITE)
        typeface = resources.getFont(R.font.yoder_sans_regular)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(Color.argb(184, 0, 0, 0)) }
        layoutParams = ViewGroup.LayoutParams(px(32f), px(9.6f))
    }

    private fun updateSettings() = list(
        listOf(
            Row.Switch(R.string.row_auto_check, UpdateSettings.autoCheck(context)) {
                UpdateSettings.setAutoCheck(context, !UpdateSettings.autoCheck(context))
                open(Step.UPDATE_SETTINGS)
            },
            Row.Switch(R.string.row_download_maps, UpdateSettings.downloadMaps(context)) {
                val on = !UpdateSettings.downloadMaps(context)
                UpdateSettings.setDownloadMaps(context, on)
                if (!on) MapUpdate.cancel()
                open(Step.UPDATE_SETTINGS)
            },
            Row.Link(
                R.string.row_delete_partial,
                enabled = MapUpdate.percent != null || MapStore.leftovers(context).isNotEmpty(),
            ) { confirmDelete() },
        ),
    ).apply {
        addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val reset = button(R.string.update_default) {
            UpdateSettings.setAutoCheck(context, false)
            UpdateSettings.setDownloadMaps(context, false)
            MapUpdate.cancel()
            open(Step.UPDATE_SETTINGS)
        }
        addView(reset, LinearLayout.LayoutParams(px(32f), px(9.6f)).apply { setMargins(px(3.7f), px(2f), 0, px(2f)) })
    }

    private fun confirmDelete() = dialog(
        context.getString(R.string.update_delete_confirm),
        button(R.string.update_yes) {
            dismiss()
            MapUpdate.discard(context.applicationContext)
            // While a download is still stopping, onProgress redraws once it has.
            open(Step.UPDATE_SETTINGS)
        },
        button(R.string.update_no, action = ::dismiss),
    )

    private fun software() = page().apply {
        forgetMissing()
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
                button(R.string.update_cancel_download, primary = true) { MapUpdate.cancel() }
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

    /** A page of the updater: the screen's whole width under the title bar, with [footer] held below what scrolls. */
    private fun wholePage(content: View, footer: View? = null): View = LinearLayout(context).apply {
        val scroll = ScrollView(context).apply {
            isFillViewport = true // Lets a short page pin its buttons to the bottom.
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(content, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        val body = column()
        body.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        footer?.let { body.addView(it) }
        addView(body, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))

        val row = metrics.rowHeight
        val rows = ((metrics.height - metrics.barHeight - metrics.headroom) / row - 1).coerceAtLeast(3)
        val edge = EdgeColumn(context, ::back)
        val track = SplitView.ScrollColumn(context, scroll, u, row)
        edge.addView(track, LinearLayout.LayoutParams(MATCH_PARENT, rows * row))
        content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> track.invalidate() }
        addView(edge, LinearLayout.LayoutParams(edge.baseWidth, MATCH_PARENT))
    }

    private fun footer(vararg actions: View) = column().apply {
        setPadding(px(4.6f), 0, px(4.6f), px(3f))
        addView(rule())
        addView(buttons(*actions))
    }

    /** What the app and everything in it are offered under, for agreeing to before an update. */
    private fun licenses() = column().apply {
        addView(document("LICENSE"))
        addView(rule())
        addView(document("notices.txt"))
    }

    private fun notes() = page().apply {
        addView(rule())
        // An app update goes in first; maps are offered again by the next check.
        val maps = found?.maps?.let {
            if (found?.app == null) {
                context.getString(R.string.update_maps_note, it.version)
            } else {
                context.getString(R.string.update_maps_later, it.version)
            }
        }
        val notes = listOfNotNull(found?.app?.notes, maps).joinToString("\n\n")
        addView(text(notes, 5f).apply { setPadding(0, px(3.6f), 0, px(3f)) })
    }

    private fun confirm() {
        val updates = found ?: return
        if (forgetMissing()) {
            open(Step.SOFTWARE)
            notice(R.string.update_drive_removed)
            return
        }
        val bytes = updates.app?.size
            ?: updates.maps?.packs?.filterNot { MapStore.has(context, it) }?.sumOf { it.size } ?: 0L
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

    /**
     * The app alone if there is a newer one, so that a long map download never holds it up. Otherwise
     * the maps, in the background so the map stays usable.
     */
    private fun start(updates: Updates) {
        updates.app?.let {
            install(it)
            return
        }
        val maps = updates.maps ?: return
        found = null
        MapUpdate.start(context.applicationContext, maps, updates.mapFiles) { failure ->
            post {
                if (failure != null) {
                    // Kept for another try, unless its drive has gone or the page has been left.
                    if (step == Step.SOFTWARE) {
                        found = updates
                        open(Step.SOFTWARE)
                    }
                    if (failure is MapUpdate.Cancelled) return@post
                    // Stays up, so the reason can be read and passed on.
                    val reason = failure.message ?: failure.javaClass.simpleName
                    dialog(context.getString(R.string.update_failed_because, reason), button(R.string.update_ok, action = ::dismiss))
                }
            }
        }
        open(Step.SOFTWARE)
        notice(R.string.update_background)
    }

    private fun install(release: Release) {
        // A file on a drive is there already.
        downloadBar.visibility = if (release.file == null) VISIBLE else GONE
        downloadPercent.visibility = downloadBar.visibility
        showDownload(0)
        installing.visibility = VISIBLE
        bar.setTitle(R.string.software_update)
        Updater.install(context.applicationContext, release)
    }

    private fun showDownload(percent: Int) {
        downloadBar.progress = percent
        downloadPercent.text = "$percent%"
    }

    private fun installScreen() = column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(halfway(palette.panelTop, palette.panelBottom))
        isClickable = true
        setPadding(px(4.6f), px(5f), px(4.6f), px(6f))
        addView(text(R.string.update_installing, 5f), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(Spinner(context), LinearLayout.LayoutParams(px(7f), px(7f)).apply { topMargin = px(2.6f) })
        downloadBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(palette.lit)
            progressBackgroundTintList = ColorStateList.valueOf(palette.veil(77))
        }
        addView(downloadBar, LinearLayout.LayoutParams(px(70f), px(3f)).apply { topMargin = px(5f) })
        downloadPercent = text("", 4.4f)
        addView(downloadPercent, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = px(1.6f) })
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
        val shade = messageBox(message, *actions)
        shade.setOnClickListener { dismiss() }
        // Over the whole screen, the title bar and clock included.
        val host = (context as Activity).findViewById<ViewGroup>(android.R.id.content)
        host.addView(shade, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        popup = shade
        return shade
    }

    /** A message over a dimmed page, for whoever adds it to show. */
    fun messageBox(message: String, vararg actions: View): View {
        val box = column().apply {
            background = GradientDrawable().apply {
                setColor(faded(palette.popup, 240))
                setStroke(1, palette.veil(140))
            }
            setPadding(px(4f), px(4.4f), px(4f), px(3.2f))
            addView(text(message, 5f).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, 0, 0, px(1.2f)) })
            if (actions.isNotEmpty()) addView(buttons(*actions))
        }
        return FrameLayout(context).apply {
            setBackgroundColor(palette.dim)
            isClickable = true
            addView(box, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply {
                leftMargin = px(4.5f)
                rightMargin = px(4.5f)
            })
        }
    }

    private fun dismiss() {
        popup?.let { (it.parent as? ViewGroup)?.removeView(it) }
        popup = null
    }

    private fun px(units: Float) = (u * units).roundToInt()

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun page() = column().apply { setPadding(px(4.6f), px(3.2f), px(4.6f), px(3f)) }

    private fun rule() = View(context).apply {
        setBackgroundColor(palette.rule)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1)
    }

    private fun text(label: Int, size: Float) = text(context.getString(label), size)

    private fun text(label: String, size: Float) = AppText(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(palette.ink)
    }

    private fun tableRow(label: String, current: String, new: String, size: Float) = LinearLayout(context).apply {
        addView(text(label, size), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        for ((value, width) in listOf(current to 24f, new to 18f)) {
            addView(text(value, size).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(px(width), WRAP_CONTENT))
        }
    }

    private fun button(label: Int, primary: Boolean = false, action: () -> Unit) = text(label, 4.4f).apply {
        gravity = Gravity.CENTER
        background = skin.button(if (primary) palette.primary else palette.veil(26), if (primary) 115 else 77)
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
        const val MOUNTAIN = 3 // In General.zones.
        const val NOTICE_MILLIS = 2500L
        const val TICK_MILLIS = 500L
        const val CONNECT_MILLIS = 30_000L
        const val SCAN_MILLIS = 35_000L // Android 9 allows four scans in two minutes.
        const val DIM = 0.38f
    }
}
