package io.github.yoderman.yoderlauncher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.view.View

/** What the Bluetooth pages need of Setup around them. */
interface BluetoothHost {
    fun title(text: CharSequence)
    fun content(view: View)
    fun dialog(message: String, vararg actions: View)
    fun notice(message: Int, fades: Boolean = true)
    fun button(label: Int, action: () -> Unit): View
    fun dismiss()

    /** Back to the Bluetooth list in Setup, or to the vehicle adapter's page. */
    fun toSetup()
    fun toAdapter()
}

/**
 * Registered Device, Add New Device, Remove Device and the choosing of the vehicle adapter. Each
 * takes the screen's whole width.
 */
@SuppressLint("MissingPermission")
class BluetoothSetup(private val context: Context, val bluetooth: Bluetooth, private val host: BluetoothHost) {
    enum class Page { DEVICES, DEVICE, INFO, ADD, REMOVE, ADAPTER }

    private var page = Page.DEVICES
    private var subject: BluetoothDevice? = null // The device the page is about.
    private var list: DeviceList? = null
    private var phones: FoundPhones? = null
    private val found = LinkedHashMap<String, BluetoothDevice>()
    private var searching = false
    private var rounds = 0

    private var stage = 1 // Of Add Device.
    private var passkey: String? = null
    private var pairingAdapter: BluetoothDevice? = null
    private var pin = 0
    private var showAll = false

    fun open(next: Page) {
        page = next
        when (next) {
            Page.ADD -> {
                stage = 1
                passkey = null
                found.clear()
                search()
            }
            Page.ADAPTER -> {
                showAll = false
                found.clear()
                search()
            }
            else -> stop()
        }
        draw()
    }

    /** Ends whatever is under way, on leaving these pages. */
    fun leave() {
        if (stage == 2) subject?.let { if (it.bondState == BluetoothDevice.BOND_BONDING) bluetooth.cancelPairing(it) }
        stage = 1
        pairingAdapter = null
        stop()
    }

    fun back() {
        when {
            page == Page.DEVICE -> open(Page.DEVICES)
            page == Page.INFO -> open(Page.DEVICE)
            page == Page.ADD && stage == 2 -> {
                subject?.let(bluetooth::cancelPairing)
                open(Page.ADD)
            }
            page == Page.ADAPTER && bluetooth.vehicleAddress != null -> {
                leave()
                host.toAdapter()
            }
            else -> {
                leave()
                host.toSetup()
            }
        }
    }

    private fun search() {
        rounds = 0
        searching = true
        discover()
    }

    private fun discover() {
        val adapter = bluetooth.adapter ?: return
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            (context as Activity).requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                PERMISSION_REQUEST,
            )
            return
        }
        if (adapter.isDiscovering) adapter.cancelDiscovery()
        adapter.startDiscovery()
    }

    private fun stop() {
        // Only a search of this app's own is stopped.
        if (searching) bluetooth.adapter?.cancelDiscovery()
        searching = false
    }

    /** Looks again, after the location permission has been answered. */
    fun permissionAnswered() {
        if (searching) discover()
    }

    fun draw() {
        val scrolled = list?.scrolled ?: 0
        val phonesAt = phones?.scrolled ?: 0
        list = null
        phones = null
        when (page) {
            Page.DEVICES -> devices(scrolled, removing = false)
            Page.REMOVE -> devices(scrolled, removing = true)
            Page.DEVICE -> device()
            Page.INFO -> Unit // Drawn by Setup's rows.
            Page.ADD -> add(phonesAt)
            Page.ADAPTER -> adapters(scrolled)
        }
    }

    private fun show(next: DeviceList) {
        list = next
        host.content(next)
    }

    private fun devices(scrolled: Int, removing: Boolean) {
        host.title(context.getString(if (removing) R.string.row_remove_device else R.string.row_registered_device))
        val rows = bluetooth.phones().map { device ->
            val links = listOf(
                R.drawable.ic_phone to bluetooth.connected(device, Link.PHONE),
                R.drawable.ic_music to bluetooth.connected(device, Link.AUDIO),
            )
            val note = if (!removing && bluetooth.connected(device)) context.getString(R.string.wifi_connected) else null
            DeviceRow(bluetooth.nameOf(device), note, links) {
                if (removing) {
                    confirmRemove(device)
                } else {
                    subject = device
                    open(Page.DEVICE)
                }
            }
        }
        show(DeviceList(context, R.string.bt_select_remove.takeIf { removing }, rows, emptyList(), scrolled, ::back))
    }

    private fun confirmRemove(device: BluetoothDevice) = host.dialog(
        context.getString(R.string.bt_remove_confirm, bluetooth.nameOf(device)),
        host.button(R.string.update_yes) {
            host.dismiss()
            if (!bluetooth.remove(device)) host.notice(R.string.wifi_refused)
        },
        host.button(R.string.update_no, host::dismiss),
    )

    private fun device() {
        val device = subject ?: return
        val name = bluetooth.nameOf(device)
        host.title(name)
        val any = bluetooth.connected(device)
        val offered = Link.entries.filter(bluetooth::offers)
        fun tried(worked: Boolean) {
            if (!worked) host.notice(R.string.wifi_refused)
        }
        val choices = mutableListOf(
            Choice(context.getString(R.string.bt_connect, name), enabled = offered.any { !bluetooth.connected(device, it) }) {
                tried(offered.map { bluetooth.connect(device, it) }.any { it })
            },
            Choice(context.getString(R.string.bt_disconnect, name), enabled = any) {
                tried(offered.filter { bluetooth.connected(device, it) }.map { bluetooth.disconnect(device, it) }.all { it })
            },
        )
        for (link in Link.entries) {
            val on = bluetooth.connected(device, link)
            val label = when (link) {
                Link.PHONE -> if (on) R.string.bt_disconnect_phone else R.string.bt_connect_phone
                Link.AUDIO -> if (on) R.string.bt_disconnect_audio else R.string.bt_connect_audio
            }
            val icon = if (link == Link.PHONE) R.drawable.ic_phone else R.drawable.ic_music
            choices += Choice(context.getString(label), icon, enabled = bluetooth.offers(link)) {
                tried(if (on) bluetooth.disconnect(device, link) else bluetooth.connect(device, link))
            }
        }
        host.content(DeviceMenu(context, choices, onInfo = { info() }, ::back))
    }

    private fun info() {
        page = Page.INFO
        host.title(context.getString(R.string.bt_device_information))
        onInfo(subject ?: return)
    }

    /** Set by Setup, which draws rows. */
    var onInfo: (BluetoothDevice) -> Unit = {}

    private fun add(scrolled: Int) {
        host.title(context.getString(R.string.bt_add_device))
        val device = subject
        val content: View
        val caption: Int
        when (stage) {
            1 -> {
                val rows = found.values
                    .filter { it.name != null && it.bondState != BluetoothDevice.BOND_BONDED }
                    .filterNot { it.address == bluetooth.vehicleAddress || bluetooth.looksLikeAdapter(it) }
                    .sortedByDescending { it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.PHONE }
                    .map { bluetooth.nameOf(it) to it }
                content = FoundPhones(context, rows, ::pair, ::discoverable).also {
                    phones = it
                    it.scrollAt(scrolled)
                }
                caption = R.string.bt_select_phone
            }
            2 -> {
                val name = device?.let(bluetooth::nameOf).orEmpty()
                val question = passkey?.let { context.getString(R.string.bt_pin_match, it, name) }
                    ?: context.getString(R.string.bt_pairing_with, name)
                content = PairingPanel(context, question, done = false, R.string.bt_tap_pair.takeIf { passkey != null }, ::back)
                caption = R.string.bt_check_phone
            }
            else -> {
                content = PairingPanel(context, null, done = true, null, null)
                caption = if (device != null && bluetooth.connected(device)) R.string.wifi_connected else R.string.bt_registered
            }
        }
        host.content(AddSteps(context, stage, caption, content, ::back))
    }

    private fun pair(device: BluetoothDevice) {
        stop()
        subject = device
        passkey = null
        if (!device.createBond()) {
            host.notice(R.string.wifi_refused)
            search()
            return
        }
        stage = 2
        draw()
    }

    /** For a phone the unit can't see: lets the phone find the unit instead. */
    private fun discoverable() {
        try {
            context.startActivity(
                Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, DISCOVERABLE_SECONDS),
            )
        } catch (e: ActivityNotFoundException) {
            host.notice(R.string.wifi_refused)
            return
        }
        host.dialog(context.getString(R.string.bt_search_from_phone, bluetooth.name), host.button(R.string.update_ok, host::dismiss))
    }

    private fun adapters(scrolled: Int) {
        host.title(context.getString(R.string.bt_select_adapter))
        val candidates = (bluetooth.adapter?.bondedDevices.orEmpty() + found.values)
            .distinctBy { it.address }
            .filter { it.bluetoothClass?.majorDeviceClass != BluetoothClass.Device.Major.PHONE }
            .filter { if (showAll) it.name != null else bluetooth.looksLikeAdapter(it) }
        val rows = candidates.map { device ->
            val note = if (device.address == bluetooth.vehicleAddress) context.getString(R.string.bt_current) else null
            DeviceRow(bluetooth.nameOf(device), note) { choose(device) }
        }
        val all = host.button(if (showAll) R.string.bt_show_adapters else R.string.bt_show_all) {
            showAll = !showAll
            draw()
        }
        val again = host.button(R.string.bt_search_again) {
            found.clear()
            search()
            draw()
            host.notice(R.string.bt_searching)
        }
        show(DeviceList(context, R.string.bt_plug_in, rows, listOf(all, again), scrolled, ::back))
    }

    private fun choose(device: BluetoothDevice) {
        if (device.type == BluetoothDevice.DEVICE_TYPE_LE) {
            host.notice(R.string.bt_low_energy)
            return
        }
        stop()
        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            adopt(device)
            return
        }
        pairingAdapter = device
        pin = 0
        if (device.createBond()) {
            host.notice(R.string.bt_pairing, fades = false)
        } else {
            pairingAdapter = null
            host.notice(R.string.wifi_refused)
        }
    }

    private fun adopt(device: BluetoothDevice) {
        val old = bluetooth.vehicleAddress
        bluetooth.setVehicle(device)
        if (old != null && old != device.address) bluetooth.device(old)?.let(bluetooth::remove)
        VehicleLink.restart(context)
        pairingAdapter = null
        host.dismiss()
        host.toAdapter()
    }

    /** Forgets the adapter and unpairs it. */
    fun removeAdapter() {
        val address = bluetooth.vehicleAddress ?: return
        bluetooth.setVehicle(null)
        VehicleLink.restart(context)
        bluetooth.device(address)?.let(bluetooth::remove)
    }

    // --- What Android reports ---

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_NAME_CHANGED -> {
                    if (!searching || device == null) return
                    val fresh = found.put(device.address, device) == null
                    if ((fresh || intent.action == BluetoothDevice.ACTION_NAME_CHANGED) && showing && stage == 1) draw()
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> if (searching && ++rounds < ROUNDS) discover()
                BluetoothDevice.ACTION_PAIRING_REQUEST -> if (device != null && showing) pairingAsked(this, intent, device)
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> if (device != null) bondChanged(device, intent)
                else -> onChange()
            }
        }
    }

    /** Whether one of these pages is on the screen; set by Setup. */
    var showing = false

    /** Told when something a page shows may have changed. */
    var onChange: () -> Unit = {}

    private fun pairingAsked(from: BroadcastReceiver, intent: Intent, device: BluetoothDevice) {
        val variant = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)
        if (device.address == pairingAdapter?.address) {
            // An ELM327's PIN is one of two, so it is filled in rather than asked for.
            if (variant == BluetoothDevice.PAIRING_VARIANT_PIN && device.setPin(PINS[pin].toByteArray())) {
                from.abortBroadcast()
            }
            return
        }
        if (page != Page.ADD) return
        // A request from a phone that found the unit itself arrives here too.
        stop()
        subject = device
        stage = 2
        val key = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY, -1)
        passkey = if (key >= 0) "%06d".format(key) else null
        draw()
    }

    private fun bondChanged(device: BluetoothDevice, intent: Intent) {
        val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
        if (device.address == pairingAdapter?.address) {
            if (state == BluetoothDevice.BOND_BONDED) {
                adopt(device)
            } else if (state == BluetoothDevice.BOND_NONE) {
                if (++pin < PINS.size && device.createBond()) return
                pairingAdapter = null
                host.notice(R.string.bt_pair_failed)
            }
            return
        }
        if (showing && page == Page.ADD && device.address == subject?.address && stage == 2) {
            if (state == BluetoothDevice.BOND_BONDED) {
                stage = 3
                for (link in Link.entries) bluetooth.connect(device, link)
                draw()
            } else if (state == BluetoothDevice.BOND_NONE) {
                open(Page.ADD)
                host.notice(R.string.bt_pair_failed)
            }
            return
        }
        onChange()
    }

    fun register() {
        val filter = IntentFilter().apply {
            priority = IntentFilter.SYSTEM_HIGH_PRIORITY - 1 // Ahead of Android's own PIN box.
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED)
            // The profiles' own changes, under names Android doesn't publish.
            addAction("android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.headsetclient.profile.action.CONNECTION_STATE_CHANGED")
        }
        context.registerReceiver(receiver, filter)
        bluetooth.onReady = { onChange() }
        bluetooth.open()
    }

    fun unregister() {
        leave()
        context.unregisterReceiver(receiver)
        bluetooth.close()
    }

    /** A profile joining or leaving changes these pages; pairing and searching draw their own. */
    fun refresh() {
        when {
            page == Page.DEVICES || page == Page.DEVICE || page == Page.REMOVE -> draw()
            page == Page.ADD && stage == 3 -> draw()
        }
    }

    private companion object {
        val PINS = listOf("1234", "0000")
        const val ROUNDS = 5 // Searches of about twelve seconds each.
        const val DISCOVERABLE_SECONDS = 120
    }
}
