package io.github.yoderman.yoderlauncher

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import org.json.JSONException
import org.json.JSONObject

/** Android Auto, by way of the Open Headunit app. */
object Projection {
    private const val CONNECT = "com.andrerinas.openheadunit.ACTION_CONNECT"
    private const val RAISE = "com.andrerinas.openheadunit.ACTION_RAISE_PROJECTION"

    /** Open Headunit's package; a build of one's own may add a suffix. */
    fun isPlayer(packageName: String) = packageName.startsWith("com.andrerinas.headunitrevived")

    // What Open Headunit sends out when its session changes, and the question that asks it.
    private const val SESSION_STATE = "com.andrerinas.headunitrevived.SESSION_STATE"
    private const val QUERY_STATE = "com.andrerinas.openheadunit.ACTION_QUERY_STATE"

    /** True while Open Headunit has a phone connected. */
    var connected = false
        private set

    private var listening: Pair<Context, BroadcastReceiver>? = null

    /** Follows whether a phone is connected, calling [changed] whenever that changes. */
    fun start(context: Context, changed: () -> Unit) {
        stop()
        val app = context.applicationContext
        fun set(now: Boolean) {
            if (connected == now) return
            connected = now
            changed()
        }
        val states = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.getStringExtra("state")) {
                    "connected", "projecting" -> set(true)
                    "disconnected", "failed" -> set(false)
                }
            }
        }
        app.registerReceiver(states, IntentFilter(SESSION_STATE))
        listening = app to states

        // It may have been connected since before anyone was listening.
        val receiver = receiver(app) ?: return
        app.sendOrderedBroadcast(
            Intent(QUERY_STATE).setComponent(receiver), null,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val reply = resultData ?: return
                    try {
                        set(JSONObject(reply).optBoolean("connected"))
                    } catch (e: JSONException) {
                        // Not an answer; the next change will tell.
                    }
                }
            },
            null, 0, null, null,
        )
    }

    fun stop() {
        listening?.let { (app, states) -> app.unregisterReceiver(states) }
        listening = null
        connected = false // Not known while not listening; [start] asks again.
    }

    /** USB vendor numbers of the makers of Android phones. */
    private val PHONE_MAKERS = setOf(
        0x18D1, // Google, and any phone once Android Auto has taken it over.
        0x04E8, // Samsung
        0x22B8, // Motorola
        0x1004, // LG
        0x2A70, // OnePlus
        0x2717, // Xiaomi
        0x0FCE, // Sony
        0x0BB4, // HTC
        0x12D1, // Huawei
        0x339B, // Honor
        0x22D9, // Oppo and Realme
        0x2D95, // Vivo
        0x19D2, // ZTE
        0x0B05, // Asus
        0x2B0E, // Nothing
        0x2E17, // Essential
        0x2AE5, // Fairphone
        0x1BBB, // TCL and Alcatel
    )

    private fun receiver(context: Context) = context.packageManager
        .queryBroadcastReceivers(Intent(CONNECT), 0)
        .firstOrNull()?.activityInfo?.let { ComponentName(it.packageName, it.name) }

    /**
     * True when Open Headunit is installed and either has a phone connected or something that looks
     * like an Android phone is plugged in. Whether that one will connect can't be told beforehand.
     */
    fun available(context: Context): Boolean {
        val usb = context.getSystemService(UsbManager::class.java) ?: return false
        return (connected || usb.deviceList.values.any(::isPhone)) && receiver(context) != null
    }

    private fun isPhone(device: UsbDevice) = device.vendorId in PHONE_MAKERS &&
        // A memory stick by one of these makers is not a phone.
        (0 until device.interfaceCount).none {
            device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE
        }

    /**
     * Brings Android Auto up. With a phone connected that is one request. Otherwise Open Headunit is
     * opened first, so that something shows while it connects and so that it may put the projection
     * on screen when it has.
     */
    fun open(context: Context) {
        if (connected) return send(context, RAISE)
        val app = receiver(context)?.packageName ?: return
        context.packageManager.getLaunchIntentForPackage(app)?.let(context::startActivity)
        send(context, CONNECT)
    }

    private fun send(context: Context, action: String) {
        val receiver = receiver(context) ?: return
        context.sendBroadcast(
            Intent(action).setComponent(receiver).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES),
        )
    }
}
