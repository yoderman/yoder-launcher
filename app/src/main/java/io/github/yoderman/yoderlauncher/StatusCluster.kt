package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import kotlin.math.roundToInt

/**
 * The clock and the device's status icons. One copy sits in the same place over every page; over the
 * full screen map it also gets a see-through black pill behind it.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class StatusCluster(context: Context) : LinearLayout(context) {
    private val u = ScreenMetrics(context).u
    private val signal = Glyph(context, ::drawSignal)
    private val wifi = ImageView(context).apply { setImageResource(R.drawable.ic_wifi) }
    private val battery = Glyph(context, ::drawBattery)
    private val bluetooth = ImageView(context).apply { setImageResource(R.drawable.ic_bluetooth) }
    private val clock = TextClock(context)
    private val date = TextClock(context)
    // Smaller in Modern's pill.
    private val clockSize get() = if (Era.modern) 4.8f else 8.5f
    private val dateSize get() = if (Era.modern) 3.6f else 5.5f
    private var signalLevel = 0
    private var batteryLevel = 1f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    /** How far the pill reaches past the clock and icons; the layout allows for it. */
    val overhang = (u * if (Era.modern) 3f else 1.5f).roundToInt()

    private val pill = GradientDrawable().apply {
        cornerRadius = u * 10
        setColor(Color.argb(150, 0, 0, 0))
    }

    var overMap = true
        set(value) {
            field = value
            if (Era.modern) {
                // Always a pill, in the theme's own colours.
                pill.setColor(palette.glass)
                background = pill
                setPadding(overhang, 0, overhang, 0)
                minimumHeight = (u * 8).roundToInt()
                tint(palette.ink)
                return
            }
            background = if (value) pill else null
            setPadding(overhang, (u * 0.6f).roundToInt(), overhang, (u * 0.6f).roundToInt())
            // White on the pill; on a title bar, whatever stands out from it.
            tint(if (value) Color.rgb(244, 244, 246) else palette.barInk)
        }

    /** Reads the Clock page's choices again. */
    fun applyClock() {
        General.apply(clock, "h:mm", "H:mm")
        General.apply(date, DATE, DATE)
        val shows = General.titleBar(context)
        clock.visibility = if (shows == 1) GONE else VISIBLE
        date.visibility = if (shows == 0) GONE else VISIBLE
        // Smaller beside the time than on its own.
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, u * if (shows == 2) dateSize else clockSize)
        date.setPadding(0, 0, if (shows == 2) (u * 2.4f).roundToInt() else 0, 0)
    }

    private fun tint(ink: Int) {
        clock.setTextColor(ink)
        date.setTextColor(ink)
        paint.color = ink
        for (icon in listOf(wifi, bluetooth)) icon.setColorFilter(ink)
        signal.invalidate()
        battery.invalidate()
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(date.apply {
            typeface = resources.getFont(R.font.yoder_sans_regular)
            includeFontPadding = false
        })
        addView(clock.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, u * clockSize)
            typeface = resources.getFont(R.font.yoder_sans_regular) // Its digits are all one width.
            includeFontPadding = false
        })
        applyClock()
        val size = (u * if (Era.modern) 3.6f else 4.4f).roundToInt()
        for (icon in listOf(signal, wifi, battery, bluetooth)) {
            addView(icon, LayoutParams(size, size).apply {
                marginStart = (u * if (icon === signal) 2.6f else 1.5f).roundToInt()
            })
        }
        overMap = true
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) batteryLevel = level / scale.toFloat()
            battery.invalidate()
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = showBluetooth()
    }

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifiNetworks = mutableSetOf<Network>()
    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            wifiNetworks += network
            post { showWifi() }
        }

        override fun onLost(network: Network) {
            wifiNetworks -= network
            post { showWifi() }
        }
    }

    private val telephony = context.getSystemService(TelephonyManager::class.java)

    @Suppress("DEPRECATION") // The replacement needs Android 12.
    private var signalListener: PhoneStateListener? = null

    @Suppress("DEPRECATION")
    fun start() {
        context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        context.registerReceiver(bluetoothReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        showBluetooth()
        wifiNetworks.clear()
        showWifi()
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifiCallback,
        )
        signalListener = object : PhoneStateListener() {
            override fun onSignalStrengthsChanged(strength: SignalStrength) {
                signalLevel = strength.level
                signal.invalidate()
            }
        }.also { telephony?.listen(it, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS) }
    }

    @Suppress("DEPRECATION")
    fun stop() {
        context.unregisterReceiver(batteryReceiver)
        context.unregisterReceiver(bluetoothReceiver)
        connectivity.unregisterNetworkCallback(wifiCallback)
        signalListener?.let { telephony?.listen(it, PhoneStateListener.LISTEN_NONE) }
    }

    private fun showWifi() {
        wifi.alpha = if (wifiNetworks.isEmpty()) DIM else 1f
    }

    @SuppressLint("MissingPermission") // BLUETOOTH is enough to ask this on the versions targeted.
    private fun showBluetooth() {
        val on = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
        bluetooth.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun drawSignal(canvas: Canvas, w: Float, h: Float) {
        for (bar in 0 until 4) {
            paint.alpha = if (bar < signalLevel) 235 else (255 * DIM).roundToInt()
            val left = w * (0.08f + bar * 0.23f)
            canvas.drawRect(left, h * (0.65f - bar * 0.17f), left + w * 0.15f, h * 0.85f, paint)
        }
    }

    private fun drawBattery(canvas: Canvas, w: Float, h: Float) {
        paint.alpha = 235
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = w * 0.07f
        canvas.drawRect(w * 0.28f, h * 0.18f, w * 0.72f, h * 0.9f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawRect(w * 0.4f, h * 0.08f, w * 0.6f, h * 0.18f, paint)
        canvas.drawRect(w * 0.36f, h * (0.83f - 0.58f * batteryLevel), w * 0.64f, h * 0.83f, paint)
    }

    @SuppressLint("ViewConstructor")
    private class Glyph(context: Context, val paintOn: (Canvas, Float, Float) -> Unit) : View(context) {
        override fun onDraw(canvas: Canvas) = paintOn(canvas, width.toFloat(), height.toFloat())
    }

    private companion object {
        const val DATE = "EEE MMM d" // "Sun Dec 27"
        const val DIM = 0.35f
    }
}
