package io.github.yoderman.yoderlauncher

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Shows the bundled Zurich map full screen, to judge how well the head unit draws it. */
class MapTestActivity : Activity() {
    private lateinit var mapView: MapView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)

        val options = MapLibreMapOptions.createFromAttributes(this)
            .camera(CameraPosition.Builder().target(ZURICH).zoom(START_ZOOM).build())
            .logoEnabled(false)
            .attributionEnabled(false) // The credit label below is always visible instead.
        mapView = MapView(this, options)
        mapView.onCreate(savedInstanceState)
        status = overlayLabel(getString(R.string.preparing))
        val credit = overlayLabel(getString(R.string.map_credit))

        setContentView(FrameLayout(this).apply {
            addView(mapView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
            addView(credit, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        })

        mapView.addOnDidFailLoadingMapListener { showError(it) }
        mapView.addOnDidBecomeIdleListener { Log.i(TAG, "Map idle") }

        thread(name = "map-data") {
            try {
                val style = loadStyle(copyTiles())
                runOnUiThread { if (!isDestroyed) showMap(style) }
            } catch (e: IOException) {
                Log.e(TAG, "Could not prepare the map", e)
                runOnUiThread { showError(e.message.orEmpty()) }
            }
        }
    }

    private fun showMap(style: String) {
        mapView.getMapAsync { map ->
            map.setStyle(Style.Builder().fromJson(style)) {
                Log.i(TAG, "Style loaded")
                status.setText(R.string.fps_idle)
                map.setOnFpsChangedListener(FrameRate()::onFrame)
            }
        }
    }

    /** MapLibre reads MBTiles only from a real file, so the bundled map is copied out on first launch. */
    private fun copyTiles(): File {
        val target = File(filesDir, TILES)
        val size = assets.openFd(TILES).use { it.length }
        if (target.length() == size) return target

        val partial = File(filesDir, "$TILES.part")
        assets.open(TILES).use { input -> partial.outputStream().use { input.copyTo(it) } }
        if (!partial.renameTo(target)) throw IOException("Could not save $target")
        return target
    }

    private fun loadStyle(tiles: File): String =
        assets.open("bright/style.json").bufferedReader().use { it.readText() }
            .replace("mbtiles://{mbtiles}", "mbtiles://${tiles.absolutePath}")

    private fun showError(message: String) {
        Log.e(TAG, "Map failed: $message")
        status.text = getString(R.string.load_failed, message)
    }

    private fun overlayLabel(label: String) = TextView(this).apply {
        text = label
        textSize = 12f
        setTextColor(Color.BLACK)
        setBackgroundColor(Color.argb(200, 255, 255, 255))
        val pad = (6 * resources.displayMetrics.density).roundToInt()
        setPadding(pad, pad / 2, pad, pad / 2)
    }

    /**
     * Averages the frame rate over recent frames. The map only draws when something changes, so a
     * long gap means it was standing still and starts a new measurement.
     */
    private inner class FrameRate {
        private val recent = ArrayDeque<Double>()

        fun onFrame(fps: Double) {
            if (fps < IDLE_FPS) {
                recent.clear()
                return
            }
            recent.addLast(fps)
            if (recent.size < WINDOW) return
            // Average the frame times, not the rates, so slow frames count for the time they took.
            val average = (recent.size / recent.sumOf { 1 / it }).roundToInt()
            val lowest = recent.min().roundToInt()
            recent.clear()
            Log.i(TAG, "$average fps, lowest $lowest")
            runOnUiThread { status.text = getString(R.string.fps, average, lowest) }
        }
    }

    override fun onStart() {
        super.onStart()
        mapView.onStart()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
    }

    override fun onPause() {
        mapView.onPause()
        super.onPause()
    }

    override fun onStop() {
        mapView.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        mapView.onDestroy()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapView.onLowMemory()
    }

    private companion object {
        const val TAG = "YoderMapTest"
        const val TILES = "zurich_switzerland.mbtiles"
        val ZURICH = LatLng(47.3769, 8.5417)
        const val START_ZOOM = 13.0
        const val WINDOW = 20
        const val IDLE_FPS = 2.0
    }
}
