package io.github.yoderman.yoderlauncher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.SupplicantState
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.provider.Settings

/** How a network keeps others out. Only open, WEP and WPA personal networks can be joined from here. */
enum class Security { OPEN, WEP, PSK, ENTERPRISE }

/** A network in range or saved: the strongest access point heard under its name. */
class Network(
    val name: String,
    val security: Security,
    val level: Int, // Bars out of 3.
    val savedId: Int?,
    val seen: ScanResult?,
)

/**
 * The device's Wi-Fi. This leans on the app targeting Android 9: later targets may not switch Wi-Fi on
 * and off or join networks. Android only lets an app forget or change networks it added itself, so
 * their names are remembered.
 */
@SuppressLint("MissingPermission") // Without location the lists are simply empty.
@Suppress("DEPRECATION") // The replacements can't do this from an ordinary app.
class Wifi(private val context: Context) {
    private val manager = context.applicationContext.getSystemService(WifiManager::class.java)
    private val preferences = context.getSharedPreferences("wifi", Context.MODE_PRIVATE)

    /** Whether "Access to Network" has been switched off. */
    private var paused = false

    val on get() = manager.isWifiEnabled

    fun setOn(value: Boolean): Boolean {
        paused = false
        return manager.setWifiEnabled(value)
    }

    /** The network joined right now, once it has an address. */
    val current: String?
        get() {
            val info = manager.connectionInfo ?: return null
            if (!on || info.supplicantState != SupplicantState.COMPLETED || info.ipAddress == 0) return null
            return unquote(info.ssid)
        }

    val state: SupplicantState? get() = manager.connectionInfo?.supplicantState

    val accessing get() = on && (!paused || current != null)

    fun setAccessing(value: Boolean) {
        paused = !value
        if (value) manager.reconnect() else manager.disconnect()
    }

    val maySee get() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

    /** Android hides networks while location is off. */
    val locationOff get() = Settings.Secure.getInt(
        context.contentResolver, Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_OFF,
    ) == Settings.Secure.LOCATION_MODE_OFF

    fun scan() {
        if (on) manager.startScan()
    }

    /** Networks in range: the joined one first, then saved ones, then by strength. */
    fun networks(): List<Network> {
        val saved = configured()
        val joined = current
        return manager.scanResults.orEmpty()
            .filter { it.SSID.isNotEmpty() }
            .groupBy { it.SSID }
            .map { (name, points) -> network(name, points.maxByOrNull { it.level }, saved) }
            .sortedWith(
                compareByDescending<Network> { it.name == joined }
                    .thenByDescending { it.savedId != null }
                    .thenByDescending { it.seen?.level ?: Int.MIN_VALUE },
            )
    }

    fun network(name: String): Network = networks().firstOrNull { it.name == name } ?: network(name, null, configured())

    private fun configured(): List<WifiConfiguration> = manager.configuredNetworks.orEmpty()

    private fun network(name: String, seen: ScanResult?, saved: List<WifiConfiguration>): Network {
        val capabilities = seen?.capabilities.orEmpty()
        val security = when {
            "EAP" in capabilities -> Security.ENTERPRISE
            "PSK" in capabilities -> Security.PSK
            "WEP" in capabilities -> Security.WEP
            else -> Security.OPEN
        }
        val level = seen?.let { WifiManager.calculateSignalLevel(it.level, 3) + 1 } ?: 0
        return Network(name, security, level, saved.firstOrNull { unquote(it.SSID) == name }?.networkId, seen)
    }

    /** Whether this app saved the network, and so may forget it or stop it connecting by itself. */
    fun ours(network: Network) = network.savedId != null && network.name in names(OURS)

    fun autoConnects(network: Network) = network.name !in names(MANUAL)

    fun setAutoConnect(network: Network, value: Boolean) {
        val id = network.savedId ?: return
        val done = if (value) manager.enableNetwork(id, false) else manager.disableNetwork(id)
        if (done) remember(MANUAL, network.name, !value)
    }

    fun forget(network: Network): Boolean {
        val id = network.savedId ?: return false
        if (!manager.removeNetwork(id)) return false
        remember(OURS, network.name, false)
        remember(MANUAL, network.name, false)
        return true
    }

    /** Starts joining a saved network. False if Android won't. */
    fun join(id: Int): Boolean {
        paused = false
        if (!manager.enableNetwork(id, true)) return false
        return manager.reconnect()
    }

    /** Saves a network and returns its id, or null if Android won't have it. An empty password means none. */
    fun add(name: String, security: Security, password: String, hidden: Boolean): Int? {
        val configuration = WifiConfiguration().apply {
            SSID = "\"$name\""
            hiddenSSID = hidden
            when (security) {
                Security.OPEN -> allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                Security.WEP -> {
                    allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                    allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN)
                    allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED)
                    // A key of 10, 26 or 58 hex digits is the key itself; anything else is text.
                    val hex = password.length in listOf(10, 26, 58) && password.all { it.isHex() }
                    wepKeys[0] = if (hex) password else "\"$password\""
                }
                Security.PSK -> {
                    allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK)
                    val raw = password.length == 64 && password.all { it.isHex() }
                    preSharedKey = if (raw) password else "\"$password\""
                }
                Security.ENTERPRISE -> return null
            }
        }
        val id = manager.addNetwork(configuration)
        if (id == -1) return null
        remember(OURS, name, true)
        remember(MANUAL, name, false)
        return id
    }

    /** Gives up on joining: forgets the network if it was only just added, and goes back to another. */
    fun abandon(name: String, added: Int?) {
        manager.disconnect()
        if (added != null && manager.removeNetwork(added)) remember(OURS, name, false)
        // Joining one network switched the others off.
        for (other in configured()) {
            if (unquote(other.SSID) !in names(MANUAL)) manager.enableNetwork(other.networkId, false)
        }
        manager.reconnect()
    }

    private fun names(key: String): Set<String> = preferences.getStringSet(key, null).orEmpty()

    private fun remember(key: String, name: String, keep: Boolean) {
        val next = if (keep) names(key) + name else names(key) - name
        preferences.edit().putStringSet(key, next).apply()
    }

    private fun unquote(name: String?) = name?.removeSurrounding("\"")?.takeUnless { it == "<unknown ssid>" }

    private fun Char.isHex() = this in '0'..'9' || lowercaseChar() in 'a'..'f'

    private companion object {
        const val OURS = "added"
        const val MANUAL = "manual"
    }
}
