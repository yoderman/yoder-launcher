package io.github.yoderman.yoderlauncher

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.net.ConnectivityManager
import android.net.Uri
import android.provider.Settings
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.gestures.RotateGestureDetector
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.location.LocationComponent
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentConstants
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString

/** Shows the map full screen, following the GPS position. */
class MapActivity : Activity() {
    /** MAP is the map full screen; HOME is the map under a title bar; MENU is the page of tiles; APPS the picked apps;
     * AUDIO the sound sources and the radio;
     * DISPLAY the screen's own settings; INFO the weather and the gauges. */
    private enum class Page { MAP, HOME, MENU, SETUP, APPS, AUDIO, DISPLAY, INFO, PHONE }

    private var page = Page.MAP
    private var slide: ValueAnimator? = null // Between Home and the menu or the full screen map.
    private lateinit var homeBar: View
    private lateinit var homeButton: View
    private lateinit var mapView: MapView
    private lateinit var status: TextView
    private lateinit var gpsStatus: TextView
    /** The three views, in the order the rail button steps through them. All keep the car centred. */
    private enum class ViewMode(val camera: Int, val zoom: Double, val tilt: Double) {
        NORTH_2D(CameraMode.TRACKING_GPS_NORTH, 16.0, 0.0),
        FOLLOW_2D(CameraMode.TRACKING_GPS, 16.0, 0.0),
        FOLLOW_3D(CameraMode.TRACKING_GPS, 17.5, 55.0),
    }

    private lateinit var homeLayout: HomeLayout // As chosen in Setup.
    private var mapLook: MapLook? = null // What the map was last coloured as.
    private var styleRequest = 0 // Tells one reading of the map's style from the next.
    private var shownTop = 0.0 // The camera's top padding, as last asked for.
    private var shownLeft = 0.0 // The map's padding at the sides, likewise.
    private var shownRight = 0.0
    private lateinit var metrics: ScreenMetrics
    private lateinit var rail: MapRail
    private lateinit var blur: MapBlur
    private lateinit var home: View
    // Modern's own parts, only there in that era.
    private var modernRail: ModernRail? = null
    private var modernPanel: ModernMapPanel? = null
    private var modernFrame: ModernMapFrame? = null
    private var quick: View? = null // Modern's quick controls, while they are open.
    private var modernPage = 0 // Of Home, kept while the screen's views are rebuilt.
    private lateinit var wrapper: FrameLayout
    private var cutoutLeft = 0
    private var mode = ViewMode.FOLLOW_2D
    private var moved = false // The user has panned, turned or zoomed away from the chosen view.
    private var map: MapLibreMap? = null
    @Volatile private var downloadedMaps = false
    private lateinit var locationManager: LocationManager
    private var location: LocationComponent? = null
    private var lastFix: Location? = null
    private var lastGpsFixAt = 0L
    private var heading = 0f // Degrees from north; kept while stopped.
    private var headingKnown = false
    private var arriving: ValueAnimator? = null // Moving the camera to a view.
    private var speedLimits: List<SpeedLimits> = emptyList()
    private lateinit var speedSign: SpeedSign
    private var started = false
    private lateinit var statusCluster: StatusCluster
    private lateinit var mapControls: View
    private lateinit var menu: MenuView
    private lateinit var credits: List<View> // The map credit, where it shows.
    private lateinit var setup: SetupView
    private lateinit var apps: AppsView
    private lateinit var audio: AudioView
    private lateinit var phone: PhoneView
    private lateinit var displayPage: DisplayView
    private lateinit var info: InfoView
    private lateinit var root: FrameLayout
    private var blackout: View? = null // Over everything while the screen is off.
    private val dayNightClock = object : Runnable {
        override fun run() {
            followDayNight()
            mapView.postDelayed(this, DAY_NIGHT_MILLIS)
        }
    }
    private lateinit var carIcon: CarIcon
    private var networkWatcher: ConnectivityManager.NetworkCallback? = null
    private var shownHeading = 0f // Eases towards [heading], for the icon.
    private var turning: ValueAnimator? = null
    private var drawnHeading = Float.NaN
    private var drawnTilt = Float.NaN

    private val beeper = Beeper(this)

    override fun attachBaseContext(base: Context) = super.attachBaseContext(General.localized(base))

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(event)
        // After the views, so that the tap turning Beep on is heard.
        beeper.onTouch(event)
        return handled
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        // A map you are driving with shouldn't let the screen sleep.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        locationManager = getSystemService(LocationManager::class.java)

        val options = MapLibreMapOptions.createFromAttributes(this)
            .camera(CameraPosition.Builder().target(COLORADO_SPRINGS).zoom(START_ZOOM).build())
            .logoEnabled(false)
            .attributionEnabled(false) // Our own credit label below stands in for it.
            // The compass would be a second, different way back to north up.
            .compassEnabled(false)
            .tiltGesturesEnabled(false)
            .minZoomPreference(WORLD_MIN_ZOOM)
        mapView = MapView(this, options)
        mapView.onCreate(savedInstanceState)
        status = overlayLabel(getString(R.string.preparing))
        val credit = overlayLabel(getString(R.string.map_credit))

        gpsStatus = overlayLabel(getString(R.string.gps_waiting)).apply { textSize = 16f }
        val preferences = getPreferences(MODE_PRIVATE)
        mode = ViewMode.entries.firstOrNull { it.name == preferences.getString(PREF_MODE, null) } ?: ViewMode.FOLLOW_2D
        Theme.load(this) // First: the era decides the sizes.
        metrics = ScreenMetrics(this)
        carIcon = CarIcon(metrics.u)
        rail = MapRail(this, ::onViewButton, ::zoom)
        updateRail()

        // For testing until there is a real way off the full screen map.
        homeButton = Button(this).apply {
            setText(R.string.home_title)
            setOnClickListener { showPage(Page.HOME) }
        }
        val corner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(homeButton, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(credit, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }

        // The labels and button sit in their own layer, which keeps clear of cutouts and rounded corners
        // while the map runs edge to edge beneath.
        val overlay = FrameLayout(this).apply {
            addView(status, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
            addView(corner, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
            addView(gpsStatus, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            speedSign = SpeedSign(this@MapActivity)
            val wide = (metrics.u * 13.5f).roundToInt()
            addView(speedSign, FrameLayout.LayoutParams(wide, wide * 7 / 6, Gravity.BOTTOM or Gravity.START))
            setOnApplyWindowInsetsListener { view, insets ->
                val margin = (CORNER_MARGIN_DP * resources.displayMetrics.density).roundToInt()
                val cutout = insets.displayCutout
                view.setPadding(
                    margin + (cutout?.safeInsetLeft ?: 0),
                    margin + (cutout?.safeInsetTop ?: 0),
                    margin + (cutout?.safeInsetRight ?: 0),
                    margin + (cutout?.safeInsetBottom ?: 0),
                )
                insets
            }
        }
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        mapControls = overlay
        menu = newMenu()
        homeBar = newHomeBar()
        statusCluster = StatusCluster(this)
        VehicleLink.restart(applicationContext)
        setup = newSetup()
        apps = newApps()
        audio = newAudio()
        phone = newPhone()
        displayPage = newDisplay()
        info = newInfo()
        homeLayout = HomeLayout.load(this)
        Weather.restore(this)
        home = newHome()
        // As tall as the title bar, so the clock sits at the same spot with or without one.
        val statusStrip = FrameLayout(this).apply {
            padClearOfCutout(0, metrics.sidePadding - statusCluster.overhang)
            addView(
                statusCluster,
                FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END),
            )
        }
        credits = listOf(credit, menu.footerText)
        if (creditGone) credits.forEach { it.visibility = View.GONE }
        root = FrameLayout(this).apply {
            addView(mapView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            blur = MapBlur(this@MapActivity, mapView)
            addView(blur, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            if (Era.modern) {
                modernFrame = ModernMapFrame(this@MapActivity, metrics.u).apply { visibility = View.GONE }
                modernPanel = newModernPanel()
                addView(modernFrame, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                // Modern's Home covers the whole screen: it has no title bar.
                addView(home, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                addView(modernPanel, FrameLayout.LayoutParams(0, 0))
            } else {
                addView(home, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
            }
            addView(rail)
            addView(homeBar, FrameLayout.LayoutParams(MATCH_PARENT, metrics.barHeight))
            addView(menu, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(setup, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(apps, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(audio, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(phone, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(displayPage, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(info, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(statusStrip, FrameLayout.LayoutParams(MATCH_PARENT, metrics.barHeight))
        }
        // Everything, the map included, sits in what the skin's edges leave.
        wrapper = FrameLayout(this).apply {
            addView(root, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply {
                metrics.edges.let { setMargins(it.left, it.top, it.right, it.bottom) }
            })
        }
        if (Era.modern) addModernRail()
        setContentView(wrapper)
        // The sizes of Modern's map parts depend on the room there turns out to be.
        root.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (Era.modern && (r - l != oldR - oldL || b - t != oldB - oldT)) {
                root.post {
                    layoutMapControls()
                    showView()
                }
            }
        }
        if (Era.modern) {
            statusCluster.setOnClickListener { showQuick() }
        }
        // Changing the language builds the screen again, from Setup.
        if (savedInstanceState?.getBoolean(IN_SETUP) == true) {
            setup.reset()
            if (savedInstanceState.getBoolean(IN_THEME)) setup.openTheme()
            showPage(Page.SETUP)
        }

        layoutMapControls()
        // A fresh start opens Home.
        if (savedInstanceState == null) showPage(Page.HOME)
        rail.setOnApplyWindowInsetsListener { _, insets ->
            val inset = insets.displayCutout?.safeInsetLeft ?: 0
            if (inset != cutoutLeft) {
                cutoutLeft = inset
                rail.post {
                    layoutMapControls()
                    showBlur()
                }
            }
            insets
        }

        mapView.addOnDidFailLoadingMapListener { showError(it) }
        mapView.addOnDidBecomeIdleListener { Log.i(TAG, "Map idle") }

        MapUpdate.onInstalled = {
            runOnUiThread {
                reloadMap()
                gpsStatus.visibility = View.GONE
            }
        }
        checkForUpdatesAtStart()
        val look = MapLook.current(this)
        mapLook = look
        thread(name = "map-data") {
            try {
                // Not under a download, as when the screen is built again for another language.
                if (MapUpdate.percent == null) MapStore.cleanUp(this)
                File(filesDir, "colorado-springs.mbtiles").delete() // Came with earlier versions.
                val style = loadStyle(look)
                runOnUiThread { if (!isDestroyed) showMap(style) }
            } catch (e: IOException) {
                Log.e(TAG, "Could not prepare the map", e)
                runOnUiThread { showError(e.message.orEmpty()) }
            }
        }

        if (!hasLocationPermission()) {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                LOCATION_REQUEST,
            )
        }
    }

    private fun newHome(): View = if (Era.modern) {
        ModernHome(
            this, modernPage, ::modernWidget,
            moved = ::followModernHome,
            reordered = {
                layoutMapControls()
                showView()
            },
            tips = ::showTips,
        )
    } else {
        HomeView(this, homeLayout, homeActions)
    }.apply { visibility = View.GONE }

    private fun showQuick() {
        closeQuick()
        quick = QuickControls(this, quickActions)
        root.addView(quick, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun closeQuick() {
        root.removeView(quick ?: return)
        quick = null
    }

    private val quickActions = object : QuickActions {
        override fun devices() {
            closeQuick()
            setup.openBluetooth()
            showPage(Page.SETUP)
        }

        override fun theme(choice: Int) {
            val auto = choice == 0
            // Choosing Auto again must not put back a brightness set by hand since.
            if (auto != Theme.auto) Theme.chooseAuto(this@MapActivity, auto)
            if (auto) {
                DayNight.isNight(this@MapActivity)?.let { Theme.follow(this@MapActivity, it) }
            } else {
                Theme.chooseDay(this@MapActivity, choice == 2)
            }
            // Not while the key is still handling its tap: it is about to be replaced.
            mapView.post {
                retheme()
                showQuick()
            }
        }

        override fun brightness(level: Int): Boolean {
            if (!Brightness.set(this@MapActivity, level)) {
                closeQuick()
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            }
            return true
        }

        override fun screenOff() {
            closeQuick()
            this@MapActivity.screenOff()
        }

        override fun close() = closeQuick()
    }

    private fun modernWidget(widget: Widget): View = when (widget) {
        Widget.AUDIO -> AudioCard(this, metrics.u, homeActions::openPermissions, homeActions::openPlaying)
        Widget.WEATHER -> WeatherCard(this, metrics.u, homeActions::position, homeActions::openWeather)
        Widget.PHONE -> PhoneCard(this, metrics.u, homeActions::openPhone, homeActions::message)
        Widget.GPS -> GpsCard(this, metrics.u, homeActions::message)
        Widget.CLOCK -> clockCard(this, metrics.u, narrow = true)
        Widget.NAVIGATION -> error("The map is not a card")
    }

    private fun showTips() {
        val box = setup.messageBox(getString(R.string.modern_tip_list))
        box.setOnClickListener { root.removeView(box) }
        root.addView(box, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun newModernPanel() = ModernMapPanel(this, metrics.u, ::onViewButton) {
        flash(getString(R.string.modern_not_yet))
    }.apply { visibility = View.GONE }

    /** The column of icons, in the room the skin leaves at the left. */
    private fun addModernRail() {
        val u = metrics.u
        val rail = ModernRail(
            this,
            u,
            listOf(
                R.drawable.ic_modern_home to { showPage(Page.HOME) },
                R.drawable.ic_modern_nav to { showPage(Page.MAP) },
                R.drawable.ic_music to {
                    audio.open()
                    showPage(Page.AUDIO)
                },
                R.drawable.ic_phone to {
                    phone.open()
                    showPage(Page.PHONE)
                },
                R.drawable.ic_gear to { showPage(Page.MENU) },
            ),
        )
        modernRail = rail
        wrapper.setBackgroundColor(palette.bar)
        val margin = (u * ModernLayout.MARGIN).roundToInt()
        wrapper.addView(
            rail,
            FrameLayout.LayoutParams((u * 11.33f).roundToInt(), MATCH_PARENT, Gravity.START).apply {
                setMargins(margin, margin, 0, margin)
            },
        )
        // A cutout at the left moves the column and everything beside it over, once and for all of them.
        wrapper.setOnApplyWindowInsetsListener { _, insets ->
            val cut = insets.displayCutout?.safeInsetLeft ?: 0
            (rail.layoutParams as FrameLayout.LayoutParams).leftMargin = margin + cut
            (root.layoutParams as FrameLayout.LayoutParams).leftMargin = metrics.edges.left + cut
            wrapper.requestLayout()
            val passed = if (cut > 0 && insets.displayCutout?.safeInsetRight == 0) insets.consumeDisplayCutout() else insets
            root.dispatchApplyWindowInsets(passed)
            insets.consumeSystemWindowInsets()
        }
    }

    private fun areaWidth() = if (root.width > 0) root.width else metrics.width

    private fun areaHeight() = if (root.height > 0) root.height else metrics.height

    private fun modernLayout() = ModernLayout(metrics.u, areaWidth(), areaHeight())

    /** The window the map shows in, on Home or full screen. */
    private fun modernMapPlace(): Rect {
        val layout = modernLayout()
        return if (page == Page.HOME) (home as ModernHome).mapPlace(layout) else layout.whole()
    }

    /** Keeps what lies over the map with its window, as Home's pages slide. */
    private fun followModernHome() {
        val view = home as? ModernHome ?: return
        modernPage = view.page
        val (x, y) = if (page == Page.HOME) view.mapShift() else 0f to 0f
        for (over in listOfNotNull(modernPanel, mapControls)) {
            over.translationX = x
            over.translationY = y
        }
        if (page == Page.HOME) modernPanel?.visibility = if (view.editing) View.GONE else View.VISIBLE
    }

    /** The menu's tiles, in order. Those without an action don't do anything yet. */
    private fun menuItems() = listOf(
        MenuItem(R.string.menu_destination, R.drawable.ic_pin) { showPage(Page.MAP) },
        MenuItem(R.string.menu_audio, R.drawable.ic_music) {
            audio.open()
            showPage(Page.AUDIO)
        },
        MenuItem(R.string.menu_phone, R.drawable.ic_phone) {
            phone.open()
            showPage(Page.PHONE)
        },
        MenuItem(R.string.menu_apps, R.drawable.ic_apps) {
            apps.open()
            showPage(Page.APPS)
        },
        MenuItem(R.string.menu_info, R.drawable.ic_info) {
            info.open()
            showPage(Page.INFO)
        },
        MenuItem(R.string.menu_setup, R.drawable.ic_gear) {
            setup.reset()
            showPage(Page.SETUP)
        },
    )

    private fun newMenu() = MenuView(
        this, R.string.menu_title, menuItems(), R.string.map_credit,
        onTitle = { showPage(Page.HOME) },
        onDisplay = {
            displayPage.open()
            showPage(Page.DISPLAY)
        },
    ).apply { visibility = View.GONE }

    private fun newDisplay() = DisplayView(
        this,
        leave = { showPage(Page.MENU) },
        screenOff = ::screenOff,
        setAuto = { on ->
            Theme.chooseAuto(this, on)
            val night = if (on) DayNight.isNight(this) else null
            if (night != null) Theme.follow(this, night)
            // Not while the row is still handling its tap. Setup's Day Mode row changes too.
            mapView.post(::retheme)
        },
        setDay = { on ->
            Theme.chooseDay(this, on)
            mapView.post(::retheme)
        },
        snapshot = { ready -> map?.snapshot { ready(it) } },
    ).apply { visibility = View.GONE }

    /** A black cover with the backlight turned right down, until the screen is touched. */
    @SuppressLint("ClickableViewAccessibility")
    private fun screenOff() {
        if (blackout != null) return
        blackout = View(this).apply {
            setBackgroundColor(Color.BLACK)
            // Lifting the finger ends it, so the touch goes nowhere else.
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_UP) screenOn()
                true
            }
        }
        root.addView(blackout, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        window.attributes = window.attributes.apply { screenBrightness = 0f }
    }

    private fun screenOn() {
        root.removeView(blackout ?: return)
        blackout = null
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    /**
     * Switches between day and night when Auto says so. Waits while Setup or Apps is open, as building
     * them again would lose the user's place.
     */
    private fun followDayNight() {
        DayNight.observe(this)
        if (Theme.auto && page != Page.SETUP && page != Page.APPS && page != Page.AUDIO && page != Page.PHONE) {
            val night = DayNight.isNight(this)
            if (night != null && Theme.follow(this, night)) retheme()
        }
        displayPage.refresh()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        followDayNight()
    }

    private fun newHomeBar(): View =
        skin.titleBar(this, R.string.home_title) { showPage(Page.MENU) }.apply { visibility = View.GONE }

    private fun newSetup(): SetupView =
        SetupView(this, { showPage(Page.MENU) }, ::retheme, ::restyleMap).apply { visibility = View.GONE }

    private fun newPhone() = PhoneView(
        this,
        onTitle = { showPage(Page.MENU) },
        selectDevice = {
            setup.openBluetooth()
            showPage(Page.SETUP)
        },
        message = ::flash,
    ).apply { visibility = View.GONE }

    /** A message over the page that goes by itself. */
    private fun flash(text: String) {
        val box = setup.messageBox(text)
        box.setOnClickListener { root.removeView(box) }
        root.addView(box, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        box.postDelayed({ root.removeView(box) }, FLASH_MILLIS)
    }

    private fun newApps() = AppsView(this) { showPage(Page.MENU) }.apply { visibility = View.GONE }

    private fun newInfo() = InfoView(
        this,
        position = ::carPosition,
        mapStyle = ::radarStyle,
        leave = { showPage(Page.MENU) },
    ).apply { visibility = View.GONE }

    private fun newAudio() = AudioView(this) { showPage(Page.MENU) }.apply { visibility = View.GONE }

    /** Builds every view that has the theme's colours again. */
    private fun retheme() {
        slide?.end() // Its views are about to be replaced.
        val oldSetup = setup
        setup = newSetup()
        replace(oldSetup, setup)
        setup.takeOver(oldSetup)
        menu = newMenu().also { replace(menu, it) }
        homeBar = newHomeBar().also { replace(homeBar, it) }
        apps = newApps().also { replace(apps, it) }
        audio = newAudio().also { replace(audio, it) }
        phone = newPhone().also { replace(phone, it) }
        val oldInfo = info
        info = newInfo()
        replace(oldInfo, info)
        info.takeOver(oldInfo)
        val oldDisplay = displayPage
        displayPage = newDisplay()
        replace(oldDisplay, displayPage)
        displayPage.takeOver(oldDisplay)
        home = newHome().also { replace(home, it) }
        if (Era.modern) {
            modernPanel = newModernPanel().also { replace(modernPanel!!, it) }
            modernFrame?.invalidate()
            wrapper.removeView(modernRail)
            addModernRail()
            wrapper.requestApplyInsets()
        }
        rail.recolour()
        restyleMap()
        statusCluster.applyClock()
        credits = listOf(credits.first(), menu.footerText)
        if (creditGone) menu.footerText.visibility = View.GONE
        showPage(page)
    }

    /** Puts [next] where [old] is. */
    private fun replace(old: View, next: View) {
        val parent = old.parent as ViewGroup
        val at = parent.indexOfChild(old)
        val params = old.layoutParams
        parent.removeView(old)
        parent.addView(next, at, params)
        next.requestApplyInsets()
    }

    /** Builds Home again if Setup has changed it. */
    private fun refreshHome() {
        if (Era.modern) return // Its order is its own, changed only on it.
        val chosen = HomeLayout.load(this)
        if (chosen == homeLayout) return
        homeLayout = chosen
        home = HomeView(this, chosen, homeActions).also { replace(home, it) }
    }

    private val homeActions = object : HomeActions {
        override fun openPermissions() = this@MapActivity.openPermissions()

        override fun openPlaying() = this@MapActivity.openPlaying()

        override fun openWeather() {
            info.openWeather()
            showPage(Page.INFO)
        }

        override fun openPhone(name: String?, contacts: Boolean) {
            phone.openAt(name, contacts)
            showPage(Page.PHONE)
        }

        override fun position() = carPosition()

        override fun message(text: String) = flash(text)
    }

    private fun carPosition() = lastFix?.let { it.latitude to it.longitude } ?: DayNight.lastPosition(this)

    /** Setup's Permissions page, for a card on Home that needs something allowed. */
    private fun openPermissions() {
        setup.openPermissions()
        showPage(Page.SETUP)
    }

    /**
     * From Home's audio card: the sources if nothing is playing or paused, and otherwise the screen
     * for what is, which for Android Auto is the projection itself.
     */
    private fun openPlaying() {
        val player = NowPlaying.track?.packageName
        if (if (player == null) Projection.connected else Projection.isPlayer(player)) return Projection.open(this)
        when {
            player == null -> audio.openSources()
            Radio.isPlayer(player) -> audio.openRadio()
            else -> audio.openNowPlaying()
        }
        showPage(Page.AUDIO)
    }

    private fun showPage(next: Page) {
        closeQuick()
        slide?.end()
        val from = page
        // Nothing moves before the screen is first laid out.
        val animate = General.animation(this) && root.isLaidOut && !Era.modern
        val menuSlides = animate && ((from == Page.HOME && next == Page.MENU) || (from == Page.MENU && next == Page.HOME))
        val mapOpens = animate && from == Page.HOME && next == Page.MAP
        val mapCloses = animate && from == Page.MAP && next == Page.HOME
        if (next == Page.HOME) refreshHome()
        speedSign.refresh() // Setup may have switched it.
        page = next
        // Catches up on a change that waited for Setup or Apps to be left.
        if (next != Page.SETUP && next != Page.APPS && next != Page.AUDIO && next != Page.PHONE) mapView.post(::followDayNight)
        displayPage.visibility = if (next == Page.DISPLAY) View.VISIBLE else View.GONE
        menu.visibility = if (next == Page.MENU) View.VISIBLE else View.GONE
        homeBar.visibility = if (next == Page.HOME && !Era.modern) View.VISIBLE else View.GONE
        setup.visibility = if (next == Page.SETUP) View.VISIBLE else View.GONE
        val overTheMap = next == Page.MENU || next == Page.SETUP || next == Page.APPS || next == Page.AUDIO ||
            next == Page.DISPLAY || next == Page.INFO || next == Page.PHONE
        phone.visibility = if (next == Page.PHONE) View.VISIBLE else View.GONE
        info.visibility = if (next == Page.INFO) View.VISIBLE else View.GONE
        info.showing(next == Page.INFO && started)
        apps.visibility = if (next == Page.APPS) View.VISIBLE else View.GONE
        audio.visibility = if (next == Page.AUDIO) View.VISIBLE else View.GONE
        val noMap = overTheMap || (next == Page.HOME && homeLayout.navigation == null && !Era.modern)
        mapControls.visibility = if (noMap) View.INVISIBLE else View.VISIBLE
        homeButton.visibility = if (next == Page.MAP && !Era.modern) View.VISIBLE else View.GONE
        statusCluster.overMap = next == Page.MAP
        home.visibility = if (next == Page.HOME) View.VISIBLE else View.GONE
        rail.visibility = if (noMap || Era.modern) View.GONE else View.VISIBLE
        // Setup may have switched the blur.
        rail.recolour()
        (home as? HomeView)?.recolour()
        if (Era.modern) {
            if (next != Page.HOME) (home as ModernHome).edit(false)
            modernFrame?.visibility = if (next == Page.MAP) View.VISIBLE else View.GONE
            modernPanel?.visibility = if (next == Page.MAP || next == Page.HOME) View.VISIBLE else View.GONE
            modernRail?.select(
                when (next) {
                    Page.HOME -> 0
                    Page.MAP -> 1
                    Page.AUDIO -> 2
                    Page.PHONE -> 3
                    else -> 4
                },
            )
        }
        showBlur()
        if (overTheMap) {
            // From Home the map stays put. Otherwise the car shows, centred, behind the tiles.
            if (next == Page.MENU && (Era.modern || from != Page.HOME || arriving?.isRunning == true)) showView()
        } else {
            layoutMapControls()
            showView(glide = mapOpens || mapCloses) // The car's place on the screen differs between the two map pages.
        }
        when {
            menuSlides -> slideMenu(opening = next == Page.MENU)
            mapOpens -> slideToMap()
            mapCloses -> slideFromMap()
        }
    }

    /** Runs [step] from 0 to 1, then [done], which also runs if the slide is cut short. */
    private fun slide(step: (Float) -> Unit, done: () -> Unit) {
        step(0f)
        slide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SLIDE_MILLIS
            interpolator = DecelerateInterpolator()
            addUpdateListener { step(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    slide = null
                    done()
                }
            })
            start()
        }
    }

    /**
     * The menu is the page to the right of Home: Home's cards and button strip leave to the left as the tiles
     * come in. The map stays put, and the menu's dimming fades in over it.
     */
    private fun slideMenu(opening: Boolean) {
        val homeHasMap = homeLayout.navigation != null
        home.visibility = View.VISIBLE
        homeBar.visibility = View.VISIBLE
        menu.visibility = View.VISIBLE
        rail.visibility = if (homeHasMap) View.VISIBLE else View.GONE
        mapControls.visibility = if (homeHasMap) View.VISIBLE else View.INVISIBLE
        showBlur(Page.HOME)
        val moving = listOf(home, rail)
        moving.forEach { it.setLayerType(View.LAYER_TYPE_HARDWARE, null) }
        slide({ part ->
            val shown = if (opening) part else 1f - part
            val x = -shown * metrics.width
            moving.forEach { it.translationX = x }
            blur.shift = x
            mapControls.alpha = 1f - shown
            menu.reveal(shown)
        }) {
            moving.forEach {
                it.translationX = 0f
                it.setLayerType(View.LAYER_TYPE_NONE, null)
            }
            blur.shift = 0f
            mapControls.alpha = 1f
            menu.reveal(1f)
            if (opening) {
                home.visibility = View.GONE
                homeBar.visibility = View.GONE
                rail.visibility = View.GONE
                mapControls.visibility = View.INVISIBLE
            } else {
                menu.visibility = View.GONE
            }
            showBlur()
        }
    }

    /** Home's cards are gone at once; then its title bar leaves upwards and the map's strip comes in. */
    private fun slideToMap() {
        homeBar.visibility = View.VISIBLE
        homeButton.visibility = View.INVISIBLE
        slide({ moveBarAndRail(it) }) {
            moveBarAndRail(1f)
            rail.translationX = 0f
            blur.shift = 0f
            homeBar.translationY = 0f
            homeBar.visibility = View.GONE
            homeButton.visibility = View.VISIBLE
        }
    }

    /** The other way round: the cards appear once the title bar is down and the strip has left. */
    private fun slideFromMap() {
        home.visibility = View.INVISIBLE
        layoutRail(onHome = false) // Where it was, until it has left.
        rail.visibility = View.VISIBLE
        statusCluster.overMap = true
        showBlur(Page.MAP)
        slide({ moveBarAndRail(1f - it) }) {
            moveBarAndRail(0f)
            statusCluster.background?.alpha = 255
            statusCluster.overMap = false
            rail.translationX = 0f
            blur.shift = 0f
            layoutRail(onHome = true)
            rail.visibility = if (homeLayout.navigation == null) View.GONE else View.VISIBLE
            home.visibility = View.VISIBLE
            showBlur()
        }
    }

    /** [part] is 0 with Home's title bar down and no strip at the left, and 1 the other way round. */
    private fun moveBarAndRail(part: Float) {
        homeBar.translationY = -part * metrics.barHeight
        val x = -(1f - part) * (rail.stripWidth + cutoutLeft)
        rail.translationX = x
        blur.shift = x
        statusCluster.background?.alpha = (part * 255).roundToInt() // The clock's pill.
    }

    @Deprecated("The replacement needs Android 13.")
    override fun onBackPressed() {
        if (blackout != null) return screenOn()
        if (quick != null) return closeQuick()
        when (page) {
            Page.DISPLAY -> if (!displayPage.stepBack()) showPage(Page.MENU)
            Page.SETUP -> setup.back()
            Page.APPS -> if (!apps.stepBack()) showPage(Page.MENU)
            Page.AUDIO -> if (!audio.stepBack()) showPage(Page.MENU)
            Page.INFO -> if (!info.stepBack()) showPage(Page.MENU)
            Page.PHONE -> if (!phone.stepBack()) showPage(Page.MENU)
            Page.MENU -> showPage(Page.HOME)
            Page.HOME -> (home as? ModernHome)?.takeIf { it.editing }?.edit(false) ?: showPage(Page.MAP)
            // A home app has nowhere to go back to.
            Page.MAP -> if (!isHomeApp(this)) @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    /** Hides the status and navigation bars. A swipe from the edge shows them for a moment. */
    @Suppress("DEPRECATION") // The replacement needs Android 11.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android brings the bars back after dialogs and app switches, so hide them on every return.
        if (!hasFocus) return
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    /**
     * The downloaded maps can be zoomed out to about a continent, less when tilted, where far-off map
     * would otherwise run out. The bundled outline has no detail, so it stays zoomed out. Panning stops
     * short of the date line, so the world doesn't come round again.
     */
    private fun limitCamera(map: MapLibreMap) {
        val worldZoom = if (mode == ViewMode.FOLLOW_3D) WORLD_MIN_ZOOM_3D else WORLD_MIN_ZOOM
        map.setMinZoomPreference(if (downloadedMaps) worldZoom else WORLD_MIN_ZOOM)
        map.setMaxZoomPreference(if (downloadedMaps) MAX_ZOOM else OUTLINE_MAX_ZOOM)
        // Half the screen's width in degrees of longitude, when zoomed all the way out.
        val widthDp = resources.displayMetrics.run { widthPixels / density }
        val edge = 180.0 - widthDp / (TILE_DP * 2.0.pow(WORLD_MIN_ZOOM)) * 180.0
        map.setLatLngBoundsForCameraTarget(
            LatLngBounds.from(MAX_LATITUDE, edge, -MAX_LATITUDE, -edge),
        )
    }

    /** Switches to newly installed maps. */
    private fun reloadMap() {
        val map = map ?: return
        val look = MapLook.current(this)
        mapLook = look
        val mine = ++styleRequest
        thread(name = "map-data") {
            val json = loadStyle(look)
            runOnUiThread {
                // A later choice may have been made while this one was being read.
                if (isDestroyed || mine != styleRequest) return@runOnUiThread
                limitCamera(map)
                map.setStyle(Style.Builder().fromJson(json)) {
                    addCarImages(it)
                    styleCarLayer(it)
                    drawnHeading = Float.NaN
                    updateCarIcon()
                    showView()
                }
            }
        }
    }

    /** Colours the map again if day, night or the chosen style calls for it. */
    private fun restyleMap() {
        if (MapLook.current(this) != mapLook) reloadMap()
    }

    private fun showMap(style: String) {
        mapView.getMapAsync { map ->
            limitCamera(map)
            map.setStyle(Style.Builder().fromJson(style)) {
                showPosition(map, it)
                Log.i(TAG, "Style loaded")
                fadeCredit()
                status.visibility = View.GONE
                this.map?.let { restyleMap() } // The look may have changed while the map was starting.
            }
        }
    }

    /** The map credit shows for a few seconds when the app is first started, and not again. */
    private fun fadeCredit() {
        if (creditGone) return
        mapView.postDelayed({
            creditGone = true
            for (credit in credits) {
                credit.animate().alpha(0f).setDuration(FADE_MILLIS).withEndAction { credit.visibility = View.GONE }
            }
        }, CREDIT_MILLIS)
    }

    /**
     * Adds the car, and keeps the map centred on it, turned the way the car is heading, until
     * the user moves, turns or zooms the map.
     */
    @SuppressLint("MissingPermission") // Positions are fed in by hand, only once permission is granted.
    private fun showPosition(map: MapLibreMap, style: Style) {
        // The car's picture is our own, redrawn as it turns; the library's other parts are blanked.
        addCarImages(style)
        val component = map.locationComponent
        component.activateLocationComponent(
            LocationComponentActivationOptions.builder(this, style)
                .useDefaultLocationEngine(false)
                .locationComponentOptions(
                    LocationComponentOptions.builder(this)
                        .foregroundName(CAR_IMAGE)
                        .foregroundStaleName(CAR_IMAGE)
                        .backgroundName(BLANK_IMAGE)
                        .backgroundStaleName(BLANK_IMAGE)
                        .bearingName(BLANK_IMAGE)
                        .accuracyAlpha(0f)
                        .elevation(0f)
                        .enableStaleState(false)
                        .minZoomIconScale(1f)
                        .maxZoomIconScale(1f)
                        .build(),
                )
                .build(),
        )
        component.isLocationComponentEnabled = true
        component.renderMode = RenderMode.NORMAL
        styleCarLayer(style)
        map.addOnCameraMoveListener(::updateCarIcon)
        component.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
            override fun onCameraTrackingDismissed() = showMoved()

            override fun onCameraTrackingChanged(currentMode: Int) = updateCarIcon()
        })
        location = component
        this.map = map
        lastFix?.let(component::forceLocationUpdate)
        showView()

        // On Home the map is a widget, and a tap on it opens it full screen.
        map.addOnMapClickListener {
            val onHome = page == Page.HOME
            if (onHome) showPage(Page.MAP)
            onHome
        }

        // Holding the map on Modern's Home starts moving the widgets, like holding any other.
        map.addOnMapLongClickListener {
            val view = home as? ModernHome
            if (page == Page.HOME && view != null) view.edit(true)
            view != null && page == Page.HOME
        }

        // A drag already stops following; turning and zooming have to be told to.
        map.addOnRotateListener(object : MapLibreMap.OnRotateListener {
            override fun onRotateBegin(detector: RotateGestureDetector) = stopFollowing()
            override fun onRotate(detector: RotateGestureDetector) {}
            override fun onRotateEnd(detector: RotateGestureDetector) {}
        })
        map.addOnScaleListener(object : MapLibreMap.OnScaleListener {
            override fun onScaleBegin(detector: StandardScaleGestureDetector) = stopFollowing()
            override fun onScale(detector: StandardScaleGestureDetector) {}
            override fun onScaleEnd(detector: StandardScaleGestureDetector) {}
        })
        // Catches the tap zooms, which the two listeners above don't see.
        map.addOnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) stopFollowing()
        }
    }

    private fun addCarImages(style: Style) {
        style.addImage(CAR_IMAGE, carIcon.draw(0f, 0f))
        style.addImage(BLANK_IMAGE, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
    }

    /** The picture already shows the heading and tilt, so it has to face the screen unturned. */
    private fun styleCarLayer(style: Style) {
        style.getLayer(LocationComponentConstants.FOREGROUND_LAYER)?.setProperties(
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconRotate(0f),
            PropertyFactory.iconOffset(arrayOf(0f, 0f)),
        )
    }

    /** Redraws the car when its direction on the screen or the map's tilt has changed. */
    private fun updateCarIcon() {
        val map = map ?: return
        val style = map.style?.takeIf { it.isFullyLoaded } ?: return
        val camera = map.cameraPosition
        // While the map turns with the car, the car points straight up.
        val facing = if (location?.cameraMode == CameraMode.TRACKING_GPS) {
            0f
        } else {
            (shownHeading - camera.bearing.toFloat()).mod(360f)
        }
        val tilt = camera.tilt.toFloat()
        if (abs(facing - drawnHeading) < 1f && abs(tilt - drawnTilt) < 1f) return
        drawnHeading = facing
        drawnTilt = tilt
        style.addImage(CAR_IMAGE, carIcon.draw(facing, tilt))
    }

    private fun turnCarTo(target: Float) {
        turning?.cancel()
        val from = shownHeading
        val sweep = (target - from + 180f).mod(360f) - 180f // The short way round.
        if (sweep == 0f) return
        turning = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = TURN_MILLIS
            addUpdateListener {
                shownHeading = (from + sweep * it.animatedFraction).mod(360f)
                updateCarIcon()
            }
            start()
        }
    }

    private fun stopFollowing() {
        location?.cameraMode = CameraMode.NONE
        showMoved()
    }

    private fun showMoved() {
        moved = true
        updateRail()
    }

    /** Recentres on the car, with the chosen view's rotation, tilt and usual zoom. */
    /** The camera's padding, which puts the car where the map can be seen. */
    private data class Padding(val left: Int, val top: Double, val right: Int, val bottom: Double)

    private fun mapPadding(): Padding {
        // The car is centred where the map shows, and in 3D sits low there to show more road ahead.
        val onHome = page == Page.HOME
        val bar = if (onHome) metrics.barHeight else 0
        val divider = homeLayout.split.divider(metrics.width)
        // The button strip covers the map's left edge (and, at the screen's edge, so does any cutout).
        val left = when {
            !onHome -> 0
            homeLayout.navigation == Slot.RIGHT_HALF -> divider + rail.stripWidth
            homeLayout.navigation == Slot.LEFT_HALF -> rail.stripWidth + cutoutLeft
            else -> 0
        }
        val right = if (onHome && homeLayout.navigation == Slot.LEFT_HALF) metrics.width - divider else 0
        val ahead = if (mode == ViewMode.FOLLOW_3D && page != Page.MENU) (metrics.height - bar) * AHEAD_SHARE else 0.0
        return Padding(left, bar + ahead, right, 0.0)
    }

    private fun modernMapPadding(): Padding {
        // Over the map behind other pages, the car is simply centred.
        if (page != Page.HOME && page != Page.MAP) return Padding(0, 0.0, 0, 0.0)
        val place = modernMapPlace()
        val panel = modernLayout().dock
        val ahead = if (mode == ViewMode.FOLLOW_3D) (place.height() - panel) * AHEAD_SHARE else 0.0
        return Padding(
            place.left, place.top + ahead, areaWidth() - place.right, (areaHeight() - place.bottom + panel).toDouble(),
        )
    }

    private fun showView(glide: Boolean = false) {
        val component = location
        // Turning following off reports that the user moved the map, so this has to happen first.
        arriving?.cancel()
        component?.cameraMode = CameraMode.NONE
        moved = false
        updateRail()
        if (component == null) return
        val map = map ?: return
        limitCamera(map)
        map.uiSettings.isTiltGesturesEnabled = mode == ViewMode.FOLLOW_3D // The other views are flat.
        // Buildings stand up only in the tilted view; the flat ones show their footprints.
        val buildings = PropertyFactory.visibility(if (mode == ViewMode.FOLLOW_3D) Property.VISIBLE else Property.NONE)
        map.style?.layers?.filter { it.id.startsWith(BUILDINGS_3D) }?.forEach { it.setProperties(buildings) }
        val (left, top, right, bottom) = if (Era.modern) modernMapPadding() else mapPadding()
        val startTop = shownTop
        // The car's place across the screen is set at once, on its own, so that it doesn't depend on the
        // animation getting that far.
        // Between Home and the full screen map it glides across instead, along with the title bar and strip.
        val startLeft = if (glide) shownLeft else left.toDouble()
        val startRight = if (glide) shownRight else right.toDouble()
        shownLeft = startLeft
        shownRight = startRight
        map.moveCamera(CameraUpdateFactory.paddingTo(startLeft, startTop, startRight, bottom))
        // Animated here: following on its own jumps straight to the view when already centred on the car.
        // Each frame aims at where the car is by then, so that following takes over with nothing to adjust.
        val chosen = mode
        val shownPage = page
        val from = map.cameraPosition
        val start = from.target ?: return
        fun move(part: Float) {
            fun between(a: Double, b: Double) = a + (b - a) * part
            val bearing = if (chosen == ViewMode.NORTH_2D) 0.0 else heading.toDouble()
            val turn = (bearing - from.bearing + 180.0).mod(360.0) - 180.0 // The short way round.
            val camera = CameraPosition.Builder()
                .zoom(between(from.zoom, chosen.zoom))
                .tilt(between(from.tilt, chosen.tilt))
                .bearing((from.bearing + turn * part).mod(360.0))
                .padding(between(startLeft, left.toDouble()), between(startTop, top), between(startRight, right.toDouble()), bottom)
                .target(
                    lastFix?.let {
                        LatLng(between(start.latitude, it.latitude), between(start.longitude, it.longitude))
                    } ?: start,
                )
            map.moveCamera(CameraUpdateFactory.newCameraPosition(camera.build()))
            shownTop = between(startTop, top)
            shownLeft = between(startLeft, left.toDouble())
            shownRight = between(startRight, right.toDouble())
        }
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = when {
                !General.animation(this@MapActivity) -> 0L
                glide -> SLIDE_MILLIS
                else -> VIEW_MILLIS.toLong()
            }
            if (glide) interpolator = DecelerateInterpolator()
            addUpdateListener {
                // A touch on the map, or another view or page, takes over.
                if (chosen != mode || moved || shownPage != page) return@addUpdateListener cancel()
                move(it.animatedValue as Float)
                if (it.animatedFraction >= 1f) component.cameraMode = chosen.camera
            }
        }
        arriving = animator
        if (animator.duration == 0L) {
            move(1f)
            component.cameraMode = chosen.camera
        } else {
            animator.start()
        }
    }

    /** The view button: back to the current view after the map was moved, otherwise on to the next one. */
    private fun onViewButton() {
        if (!moved) {
            mode = ViewMode.entries[(mode.ordinal + 1) % ViewMode.entries.size]
            getPreferences(MODE_PRIVATE).edit().putString(PREF_MODE, mode.name).apply()
        }
        showView()
    }

    private fun zoom(steps: Double) {
        val map = map ?: return
        stopFollowing()
        val update = CameraUpdateFactory.zoomBy(steps)
        if (General.animation(this)) map.animateCamera(update, ZOOM_MILLIS) else map.moveCamera(update)
    }

    /** Tells the blur which parts of the screen have the map behind something. */
    private fun showBlur(shown: Page = page) {
        if (Era.modern || !General.blur(this) || (shown != Page.HOME && shown != Page.MAP)) return blur.show(null, null)
        val onHome = shown == Page.HOME
        val side = homeLayout.navigation
        val divider = homeLayout.split.divider(metrics.width)
        val top = if (onHome) metrics.barHeight else 0
        val cards = when {
            !onHome -> null
            side == Slot.RIGHT_HALF -> Rect(0, top, divider, metrics.height)
            side == Slot.LEFT_HALF -> Rect(divider, top, metrics.width, metrics.height)
            else -> Rect(0, top, metrics.width, metrics.height)
        }
        // Where layoutMapControls puts the strip.
        val left = if (onHome && side == Slot.RIGHT_HALF) divider else 0
        val width = rail.stripWidth + if (left > 0) 0 else cutoutLeft
        val strip = if (onHome && side == null) null else Rect(left, top, left + width, metrics.height)
        blur.show(cards, strip)
    }

    private fun updateRail() {
        val facing = if (mode == ViewMode.NORTH_2D) 0f else heading
        val compass = resources.getStringArray(R.array.compass)
        val direction = compass[(facing / 45f).roundToInt().mod(compass.size)]
        modernPanel?.show(
            when {
                moved -> RailSymbol.Look.RECENTER
                mode == ViewMode.NORTH_2D -> RailSymbol.Look.NORTH
                mode == ViewMode.FOLLOW_3D -> RailSymbol.Look.TILTED
                else -> RailSymbol.Look.FOLLOW
            },
        )
        when {
            moved -> rail.show(RailSymbol.Look.RECENTER, "")
            mode == ViewMode.NORTH_2D -> rail.show(RailSymbol.Look.NORTH, direction)
            mode == ViewMode.FOLLOW_3D -> rail.show(RailSymbol.Look.TILTED, direction)
            else -> rail.show(RailSymbol.Look.FOLLOW, direction)
        }
    }

    /** Puts the rail down the left side of wherever the map shows, and the map's labels beside it. */
    /** Full screen, the strip runs to the screen's edge and its buttons clear any cutout. */
    private fun layoutRail(onHome: Boolean) {
        val divider = homeLayout.split.divider(metrics.width)
        val left = if (onHome && homeLayout.navigation == Slot.RIGHT_HALF) divider else 0
        val cutout = if (left > 0) 0 else cutoutLeft
        rail.setPadding(cutout, 0, 0, 0)
        rail.layoutParams = FrameLayout.LayoutParams(rail.stripWidth + cutout, MATCH_PARENT).apply {
            leftMargin = left
            topMargin = if (onHome) metrics.barHeight else 0
        }
    }

    private fun layoutMapControls() {
        if (Era.modern) return layoutModernMap()
        val onHome = page == Page.HOME
        layoutRail(onHome)
        val divider = homeLayout.split.divider(metrics.width)
        val left = if (onHome && homeLayout.navigation == Slot.RIGHT_HALF) divider else 0
        val top = if (onHome) metrics.barHeight else 0
        mapControls.layoutParams = (mapControls.layoutParams as FrameLayout.LayoutParams).apply {
            leftMargin = left + rail.stripWidth
            topMargin = top
            rightMargin = if (onHome && homeLayout.navigation == Slot.LEFT_HALF) metrics.width - divider else 0
        }
    }

    private fun layoutModernMap() {
        if (page != Page.HOME && page != Page.MAP) return
        val place = modernMapPlace()
        val params = {
            FrameLayout.LayoutParams(place.width(), place.height()).apply {
                leftMargin = place.left
                topMargin = place.top
            }
        }
        modernPanel?.layoutParams = params()
        // The labels and speed sign stay clear of the panel along the bottom.
        mapControls.layoutParams = params().apply { height = place.height() - modernLayout().dock }
        followModernHome()
    }

    // Android 9 calls all of these, so none can be left to the newer SDK's default versions.
    private val positionListener = object : LocationListener {
        override fun onLocationChanged(fix: Location) = onFix(fix)
        override fun onProviderEnabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) gpsStatus.setText(R.string.gps_waiting)
        }

        override fun onProviderDisabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) showGpsStatus(R.string.gps_off)
        }

        @Deprecated("Never called from Android 10 on")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    private val nmeaListener = OnNmeaMessageListener { sentence, _ -> Drive.onNmea(sentence) }

    private fun onFix(fix: Location) {
        Drive.onFix(fix)
        // The network position is only a rough stand-in for while GPS has nothing to say.
        if (fix.provider == LocationManager.GPS_PROVIDER) {
            lastGpsFixAt = fix.elapsedRealtimeNanos
        } else if (lastGpsFixAt != 0L && fix.elapsedRealtimeNanos - lastGpsFixAt < GPS_STALE_NANOS) {
            return
        }
        // A GPS bearing means nothing when standing still, so the last one from moving is kept.
        val moving = fix.provider == LocationManager.GPS_PROVIDER && fix.hasBearing() && fix.speed >= MOVING_SPEED
        if (moving) {
            heading = fix.bearing
            headingKnown = true
        }
        val shown = Location(fix).apply { bearing = heading }
        place(shown, moving)
        lastFix = shown
        updateRail()
        DayNight.remember(this, fix)
        location?.forceLocationUpdate(shown)
        turnCarTo(heading)

        when {
            !downloadedMaps -> showGpsStatus(R.string.no_maps)
            fix.provider != LocationManager.GPS_PROVIDER -> showGpsStatus(R.string.gps_rough)
            else -> gpsStatus.visibility = View.GONE
        }
    }

    /**
     * Moves where the car is drawn: onto the road it is driving along, and while moving as far on as it
     * will have got by the next fix, so that it glides there without stopping to wait.
     */
    private fun place(shown: Location, moving: Boolean) {
        if (shown.provider != LocationManager.GPS_PROVIDER) return
        val at = Place(shown.latitude, shown.longitude, heading)
        // Left as it was while stopped, when there is no fresh heading to tell roads apart by.
        if (moving) speedSign.limit = speedLimits.firstNotNullOfOrNull { it.limit(at) }
        val road = if (headingKnown) snapToRoad(at, roadsAround(at)) else null
        var place = road ?: at
        if (moving) place = place.ahead(shown.speed * LOOK_AHEAD_SECONDS)
        shown.latitude = place.latitude
        shown.longitude = place.longitude
    }

    /** The roads drawn near [at]. There are none while it is off the screen or without downloaded maps. */
    private fun roadsAround(at: Place): List<List<Pair<Double, Double>>> {
        val map = map ?: return emptyList()
        if (!downloadedMaps) return emptyList()
        val style = map.style?.takeIf { it.isFullyLoaded } ?: return emptyList()
        val layers = style.layers.filter { it is LineLayer && it.sourceLayer == "transportation" }.map { it.id }
        val point = map.projection.toScreenLocation(LatLng(at.latitude, at.longitude))
        val reach = SNAP_SEARCH_DP * resources.displayMetrics.density
        val area = RectF(point.x - reach, point.y - reach, point.x + reach, point.y + reach)
        return map.queryRenderedFeatures(area, *layers.toTypedArray()).flatMap { feature ->
            if (feature.getStringProperty("class") in NOT_ROADS) return@flatMap emptyList()
            val lines = when (val shape = feature.geometry()) {
                is LineString -> listOf(shape.coordinates())
                is MultiLineString -> shape.coordinates()
                else -> emptyList()
            }
            lines.map { line -> line.map { it.latitude() to it.longitude() } }
        }
    }

    private fun showGpsStatus(message: Int) {
        gpsStatus.setText(message)
        gpsStatus.visibility = View.VISIBLE
    }

    /**
     * With Automatic Update Check on, looks once a run for new software, as soon as there is a network
     * to look on, and only says so: nothing is downloaded.
     */
    private fun checkForUpdatesAtStart() {
        if (checkedForUpdates || !UpdateSettings.autoCheck(this)) return
        val watcher = object : ConnectivityManager.NetworkCallback() {
            private var checking = false

            override fun onAvailable(network: android.net.Network) {
                if (checking || checkedForUpdates) return
                checking = true
                Updater.check(applicationContext) { result ->
                    runOnUiThread {
                        checking = false
                        // A failure waits for the next network.
                        val updates = result.getOrNull() ?: return@runOnUiThread
                        checkedForUpdates = true
                        stopWatchingNetwork()
                        if (!isDestroyed && (updates.app != null || updates.maps != null)) announceUpdate()
                    }
                }
            }
        }
        networkWatcher = watcher
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(watcher)
    }

    private fun stopWatchingNetwork() {
        networkWatcher?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        networkWatcher = null
    }

    private fun announceUpdate() {
        val message = setup.messageBox(getString(R.string.update_found_at_start))
        message.setOnClickListener { root.removeView(message) }
        root.addView(message, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        message.postDelayed({ root.removeView(message) }, UPDATE_NOTICE_MILLIS)
    }

    private fun hasLocationPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun startPositionUpdates() {
        if (!hasLocationPermission()) return
        val providers = locationManager.allProviders
        if (LocationManager.GPS_PROVIDER !in providers) {
            showGpsStatus(R.string.no_gps)
            return
        }
        if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) showGpsStatus(R.string.gps_off)
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (provider in providers) locationManager.requestLocationUpdates(provider, UPDATE_MILLIS, 0f, positionListener)
        }
        locationManager.removeNmeaListener(nmeaListener) // Never two of it.
        locationManager.addNmeaListener(nmeaListener, Handler(Looper.getMainLooper()))
    }

    @Deprecated("The file picker answers this way without the AndroidX libraries.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val picture = data?.data
        if (requestCode != StationArt.REQUEST || resultCode != RESULT_OK || picture == null) return
        StationArt.chosen(this, picture)
        audio.renamed()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == STORAGE_REQUEST) setup.check(mayAsk = false)
        if (requestCode == PERMISSION_REQUEST) setup.onPermissionAnswer(permissions, grantResults)
        if (requestCode == PHONE_REQUEST) phone.onPermissionAnswer()
        val location = requestCode == LOCATION_REQUEST ||
            (requestCode == PERMISSION_REQUEST && Manifest.permission.ACCESS_FINE_LOCATION in permissions)
        if (!location) return
        if (!hasLocationPermission()) {
            showGpsStatus(R.string.no_permission)
            return
        }
        showGpsStatus(R.string.gps_waiting)
        SpeedVolumeService.sync(this)
        if (started) startPositionUpdates()
    }

    /**
     * The downloaded maps if there are any, otherwise the outline of the world that comes with the
     * app, which is only enough to show roughly where the car is.
     */
    private fun loadStyle(look: MapLook): String {
        val base = assets.open("bright/style.json").bufferedReader().use { it.readText() }
        val maps = MapStore.installed(this)
        downloadedMaps = maps != null
        speedLimits = maps?.packs.orEmpty().filter { it.speed }.mapNotNull { pack ->
            runCatching { SpeedLimits(MapStore.fileFor(this, pack)) }
                .onFailure { Log.w(TAG, "Unreadable ${pack.file}", it) }
                .getOrNull()
        }
        return styleJson(look, base, maps)
    }

    private fun styleJson(look: MapLook, base: String, maps: MapCatalog?): String {
        val style = if (maps != null) {
            MapStore.style(this, base, maps)
        } else {
            base.replace("mbtiles://{mbtiles}", "pmtiles://asset://$WORLD_OUTLINE")
        }
        return look.paint(style)
    }

    /** The map's style for the weather map, and whether there are downloaded maps behind it. */
    private fun radarStyle(ready: (String, Boolean) -> Unit) {
        val look = MapLook.current(this)
        thread(name = "radar-style") {
            try {
                val base = assets.open("bright/style.json").bufferedReader().use { it.readText() }
                val maps = MapStore.installed(this)
                val json = styleJson(look, base, maps)
                runOnUiThread { if (!isDestroyed) ready(json, maps != null) }
            } catch (e: IOException) {
                Log.e(TAG, "No style for the weather map", e)
            }
        }
    }

    private fun showError(message: String) {
        Log.e(TAG, "Map failed: $message")
        status.text = getString(R.string.load_failed, message)
        status.visibility = View.VISIBLE
    }

    private fun overlayLabel(label: String) = AppText(this).apply {
        text = label
        textSize = 12f
        setTextColor(Color.BLACK)
        setBackgroundColor(Color.argb(200, 255, 255, 255))
        val pad = (6 * resources.displayMetrics.density).roundToInt()
        setPadding(pad, pad / 2, pad, pad / 2)
    }

    override fun onStart() {
        super.onStart()
        mapView.onStart()
        statusCluster.start()
        NowPlaying.start(this)
        started = true
        startPositionUpdates()
        info.showing(page == Page.INFO)
        SpeedVolumeService.sync(this)
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
        setup.refreshPermissions()
        // Notification access may just have been given.
        if (NowPlaying.allowed(this) != NowPlaying.hasAccess) NowPlaying.start(this)
        dayNightClock.run()
        if (page == Page.APPS) apps.refresh()
    }

    /** Pressing Home, when this is the home app, goes to the Home page, and from there to the Menu. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        screenOn()
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return
        // Coming back from another app also lands here; that only ever shows Home.
        val inFront = intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT == 0
        showPage(if (inFront && page == Page.HOME) Page.MENU else Page.HOME)
    }

    override fun onPause() {
        mapView.removeCallbacks(dayNightClock)
        mapView.onPause()
        super.onPause()
    }

    override fun onStop() {
        slide?.end()
        started = false
        info.showing(false)
        statusCluster.stop()
        NowPlaying.stop()
        locationManager.removeUpdates(positionListener)
        locationManager.removeNmeaListener(nmeaListener)
        mapView.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        stopWatchingNetwork()
        turning?.cancel()
        arriving?.cancel()
        beeper.release()
        map = null // Nothing redraws the car from here on.
        blur.release()
        mapView.onDestroy()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView.onSaveInstanceState(outState)
        outState.putBoolean(IN_SETUP, page == Page.SETUP)
        outState.putBoolean(IN_THEME, page == Page.SETUP && setup.inTheme)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapView.onLowMemory()
    }

    private companion object {
        var creditGone = false // Lasts as long as the process, so a recreated screen doesn't bring it back.
        var checkedForUpdates = false // The start-up check is once a run, too.
        const val UPDATE_NOTICE_MILLIS = 5000L
        const val CREDIT_MILLIS = 5000L
        const val FADE_MILLIS = 600L
        const val TAG = "YoderMap"
        const val WORLD_OUTLINE = "world.pmtiles" // Zoom levels 0 and 1 of the planet pack.
        const val BUILDINGS_3D = "building-3d" // The layer's name in the style.
        val COLORADO_SPRINGS = LatLng(38.8339, -104.8214)
        const val START_ZOOM = 16.0
        const val PREF_MODE = "view"
        const val FLASH_MILLIS = 2500L
        const val IN_SETUP = "in_setup"
        const val IN_THEME = "in_theme"
        const val ZOOM_MILLIS = 250
        const val SLIDE_MILLIS = 250L // As pages turn.
        const val AHEAD_SHARE = 0.4
        const val OUTLINE_MAX_ZOOM = 4.0
        const val MAX_ZOOM = 20.0
        const val WORLD_MIN_ZOOM = 3.0
        const val WORLD_MIN_ZOOM_3D = 6.0
        const val MAX_LATITUDE = 75.0
        const val TILE_DP = 512 // The width of the whole world at zoom 0.
        const val VIEW_MILLIS = 750
        const val DAY_NIGHT_MILLIS = 30_000L
        const val TURN_MILLIS = 800L
        const val CAR_IMAGE = "car"
        const val BLANK_IMAGE = "car-blank"
        const val MOVING_SPEED = 1f // Metres per second, a slow walk.
        const val LOOK_AHEAD_SECONDS = 1.0 // About the time between fixes.
        const val SNAP_SEARCH_DP = 24
        val NOT_ROADS = setOf("path", "track", "rail", "transit", "ferry", "pier", "aerialway")


        const val CORNER_MARGIN_DP = 16
        const val LOCATION_REQUEST = 1
        const val UPDATE_MILLIS = 1000L
        const val GPS_STALE_NANOS = 10_000_000_000L
    }
}
