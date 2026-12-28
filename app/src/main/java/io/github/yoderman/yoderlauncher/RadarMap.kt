package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Point
import kotlin.math.roundToInt

/**
 * The Weather Map: the NEXRAD weather radar, over the launcher's own map, around the car. The radar
 * pictures are the United States only, from the Iowa Environmental Mesonet. Call [close] when done.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class RadarMap(
    context: Context,
    latitude: Double,
    longitude: Double,
    loadStyle: ((json: String, detailed: Boolean) -> Unit) -> Unit,
) : FrameLayout(context) {
    private val u = ScreenMetrics(context).u
    private var map: MapLibreMap? = null
    private var closed = false
    private var loadedAt = 0L

    // Drawn into a texture: a second surface would fight the big map's underneath.
    private val view = MapView(
        context,
        MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .camera(CameraPosition.Builder().target(LatLng(latitude, longitude)).zoom(ZOOM).build())
            .logoEnabled(false)
            .attributionEnabled(false)
            .compassEnabled(false)
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
            .minZoomPreference(3.0)
            .maxZoomPreference(11.0),
    )

    private val offline = words(context.getString(R.string.weather_radar_offline), 3.8f).apply {
        setPadding(px(2f), px(1f), px(2f), px(1f))
        setBackgroundColor(palette.popup)
        visibility = GONE
    }

    init {
        view.onCreate(null)
        view.onStart()
        view.onResume()
        addView(view, LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val zoom = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(button(R.drawable.ic_plus, 1.0))
            addView(button(R.drawable.ic_minus, -1.0))
        }
        addView(zoom, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
        addView(offline, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
        val credit = words("NEXRAD: Iowa Environmental Mesonet · © OpenMapTiles © OpenStreetMap", 2.4f).apply {
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.argb(200, 255, 255, 255))
            setPadding(px(0.8f), px(0.4f), px(0.8f), px(0.4f))
        }
        addView(credit, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        // As on the main map: shown for a few seconds once a launch, and in Licenses after that.
        if (creditGone) {
            credit.visibility = GONE
        } else {
            postDelayed({
                creditGone = true
                credit.animate().alpha(0f).setDuration(FADE_MILLIS).withEndAction { credit.visibility = GONE }
            }, CREDIT_MILLIS)
        }

        loadStyle { json, detailed ->
            if (closed) return@loadStyle
            view.getMapAsync { ready ->
                if (closed) return@getMapAsync
                map = ready
                // Without downloaded maps there is only a world outline, best seen from further out.
                if (!detailed) ready.moveCamera(CameraUpdateFactory.zoomTo(OUTLINE_ZOOM))
                ready.setStyle(Style.Builder().fromJson(json)) {
                    if (closed) return@setStyle
                    it.addSource(GeoJsonSource(CAR, Point.fromLngLat(longitude, latitude)))
                    it.addLayer(
                        CircleLayer(CAR, CAR).withProperties(
                            PropertyFactory.circleRadius(6f),
                            PropertyFactory.circleColor(palette.accent),
                            PropertyFactory.circleStrokeColor(Color.WHITE),
                            PropertyFactory.circleStrokeWidth(2f),
                        ),
                    )
                    addRadar(it)
                }
            }
        }
    }

    /** Fetches newer radar pictures when those shown are a few minutes old. */
    fun refresh() {
        offline.visibility =
            if (context.getSystemService(ConnectivityManager::class.java).activeNetwork == null) VISIBLE else GONE
        if (SystemClock.elapsedRealtime() - loadedAt < STALE_MILLIS) return
        val style = map?.style?.takeIf { it.isFullyLoaded } ?: return
        style.removeLayer(RADAR)
        style.removeSource(RADAR)
        addRadar(style)
    }

    private fun addRadar(style: Style) {
        loadedAt = SystemClock.elapsedRealtime()
        // The number changes every five minutes, so that old pictures aren't taken from the cache.
        val tiles = TileSet("2.2.0", "$TILES?t=${System.currentTimeMillis() / STALE_MILLIS}")
        tiles.maxZoom = 8f // The radar has no finer detail.
        style.addSource(RasterSource(RADAR, tiles, 256))
        val radar = RasterLayer(RADAR, RADAR).withProperties(PropertyFactory.rasterOpacity(0.65f))
        // Under the map's names, so they stay readable.
        val names = style.layers.firstOrNull { it is SymbolLayer }
        if (names != null) style.addLayerBelow(radar, names.id) else style.addLayer(radar)
    }

    fun close() {
        if (closed) return
        closed = true
        map = null
        view.onPause()
        view.onStop()
        view.onDestroy()
    }

    private fun button(icon: Int, steps: Double) = ImageView(context).apply {
        setImageResource(icon)
        setColorFilter(Color.WHITE)
        setBackgroundColor(palette.button)
        val pad = px(2f)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(px(11f), px(11f)).apply { bottomMargin = px(0.6f) }
        setOnClickListener { map?.animateCamera(CameraUpdateFactory.zoomBy(steps)) }
    }

    private fun words(label: String, size: Float) = AppText(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(palette.ink)
        includeFontPadding = false
    }

    private fun px(units: Float) = (u * units).roundToInt()

    private companion object {
        const val TILES = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png"
        const val RADAR = "radar"
        const val CAR = "car"
        const val ZOOM = 7.0
        const val OUTLINE_ZOOM = 4.0
        private var creditGone = false // Lasts as long as the process.
        private const val CREDIT_MILLIS = 5000L
        private const val FADE_MILLIS = 600L
        const val STALE_MILLIS = 5 * 60_000L
    }
}
