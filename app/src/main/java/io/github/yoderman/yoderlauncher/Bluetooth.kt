package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import android.util.Log

/** What a phone can be to the unit. The numbers are Android's own, which it doesn't publish. */
enum class Link(val id: Int) { PHONE(16), AUDIO(11) }

/**
 * The device's Bluetooth. Pairing and searching are Android's public calls. Connecting, disconnecting
 * and removing are hidden ones, which only an app targeting Android 9 or older can reach, and which a
 * unit that runs its phone through its own module won't answer.
 */
@SuppressLint("MissingPermission", "PrivateApi", "DiscouragedPrivateApi", "WrongConstant", "HardwareIds")
class Bluetooth(private val context: Context) {
    val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val preferences: SharedPreferences = context.getSharedPreferences("bluetooth", Context.MODE_PRIVATE)
    private val proxies = mutableMapOf<Link, BluetoothProfile>()

    /** Called when a profile becomes reachable. */
    var onReady: () -> Unit = {}

    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            val link = Link.entries.firstOrNull { it.id == profile } ?: return
            proxies[link] = proxy
            onReady()
        }

        override fun onServiceDisconnected(profile: Int) {
            proxies.keys.removeAll { it.id == profile }
        }
    }

    fun open() {
        for (link in Link.entries) {
            if (link !in proxies) adapter?.getProfileProxy(context, listener, link.id)
        }
    }

    fun close() {
        for ((link, proxy) in proxies) adapter?.closeProfileProxy(link.id, proxy)
        proxies.clear()
    }

    val on get() = adapter?.isEnabled == true

    fun setOn(value: Boolean) = (if (value) adapter?.enable() else adapter?.disable()) == true

    val name: String get() = adapter?.name ?: "–"

    fun setName(value: String) = adapter?.setName(value) == true

    /** Android gives apps a made-up address from the adapter; the real one is in the settings. */
    val address: String
        get() = runCatching { Settings.Secure.getString(context.contentResolver, "bluetooth_address") }.getOrNull() ?: "–"

    private fun bonded(): List<BluetoothDevice> = adapter?.bondedDevices.orEmpty().toList()

    fun device(address: String): BluetoothDevice? = runCatching { adapter?.getRemoteDevice(address) }.getOrNull()

    fun nameOf(device: BluetoothDevice): String = device.name?.takeIf { it.isNotBlank() } ?: device.address

    /** The paired phones: everything paired but the vehicle adapter, joined ones first. */
    fun phones(): List<BluetoothDevice> = bonded()
        .filterNot { it.address == vehicleAddress || looksLikeAdapter(it) }
        .sortedWith(compareByDescending<BluetoothDevice> { connected(it) }.thenBy { nameOf(it).lowercase() })

    fun looksLikeAdapter(device: BluetoothDevice) =
        device.bluetoothClass?.majorDeviceClass != BluetoothClass.Device.Major.PHONE &&
            ADAPTER_NAMES.containsMatchIn(device.name.orEmpty())

    /** Whether this unit's Android can be the car end of a profile at all. */
    fun offers(link: Link) = link in proxies

    fun connected(device: BluetoothDevice, link: Link) =
        proxies[link]?.getConnectionState(device) == BluetoothProfile.STATE_CONNECTED

    fun connected(device: BluetoothDevice) = Link.entries.any { connected(device, it) }

    fun connect(device: BluetoothDevice, link: Link) = profileCall("connect", device, link)

    fun disconnect(device: BluetoothDevice, link: Link) = profileCall("disconnect", device, link)

    private fun profileCall(method: String, device: BluetoothDevice, link: Link): Boolean {
        val proxy = proxies[link] ?: return false
        return try {
            val call = try {
                proxy.javaClass.getMethod(method, BluetoothDevice::class.java)
            } catch (hidden: NoSuchMethodException) {
                // Android 9 hides A2DP's connect from apps that ask directly, but not from a
                // request made by reflection itself.
                Class::class.java
                    .getDeclaredMethod("getDeclaredMethod", String::class.java, arrayOf<Class<*>>()::class.java)
                    .invoke(proxy.javaClass, method, arrayOf<Class<*>>(BluetoothDevice::class.java))
                    as java.lang.reflect.Method
            }
            call.invoke(proxy, device) == true
        } catch (e: Exception) {
            Log.w(TAG, "$method $link", e)
            false
        }
    }

    /** Unpairs. */
    fun remove(device: BluetoothDevice): Boolean = hidden(device, "removeBond")

    fun cancelPairing(device: BluetoothDevice) = hidden(device, "cancelBondProcess")

    private fun hidden(device: BluetoothDevice, method: String) = try {
        BluetoothDevice::class.java.getMethod(method).invoke(device) == true
    } catch (e: Exception) {
        Log.w(TAG, method, e)
        false
    }

    /** The profiles a device says it has, by their usual short names. */
    fun profiles(device: BluetoothDevice): String {
        val codes = device.uuids.orEmpty().map { it.uuid.toString().substring(4, 8).lowercase() }.toSet()
        return PROFILES.filter { (_, ids) -> ids.any { it in codes } }.joinToString(", ") { it.first }.ifEmpty { "–" }
    }

    /** The one vehicle adapter, kept apart from the phones. */
    val vehicleAddress: String? get() = preferences.getString(ADDRESS, null)

    val vehicleName: String get() = preferences.getString(NAME, null) ?: vehicleAddress ?: "–"

    var vehicleAuto: Boolean
        get() = preferences.getBoolean(AUTO, true)
        set(value) = preferences.edit().putBoolean(AUTO, value).apply()

    fun setVehicle(device: BluetoothDevice?) {
        preferences.edit().putString(ADDRESS, device?.address).putString(NAME, device?.let(::nameOf)).apply()
    }

    private companion object {
        const val TAG = "Bluetooth"
        const val ADDRESS = "vehicle_address"
        const val NAME = "vehicle_name"
        const val AUTO = "vehicle_auto"
        val ADAPTER_NAMES = Regex("obd|elm ?327|v-?link|vgate|icar|konnwei|viecar", RegexOption.IGNORE_CASE)
        val PROFILES = listOf(
            "A2DP" to listOf("110a", "110b"),
            "AVRCP" to listOf("110c", "110e"),
            "HFP" to listOf("111e", "111f"),
            "PBAP" to listOf("112f"),
            "MAP" to listOf("1132"),
            "OPP" to listOf("1105"),
            "SPP" to listOf("1101"),
        )
    }
}
