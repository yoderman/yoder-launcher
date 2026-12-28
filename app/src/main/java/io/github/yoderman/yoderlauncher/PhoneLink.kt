package io.github.yoderman.yoderlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.util.Log

/**
 * The unit's own Bluetooth service, which places calls and fetches the phonebook over Android's
 * hands-free profile. Its services are open to any app, so this needs no special signing. It draws
 * the incoming and in-call window itself. Spoken to by transaction number, as read from the unit's
 * firmware; on anything else there is nothing to bind and calls aren't offered.
 */
object PhoneLink {
    private const val PACKAGE = "com.hcn.bluetoothservice"
    private const val PREFIX = "com.hcn.bluetooth.service."

    private class Service(val name: String, val descriptor: String) : ServiceConnection {
        var binder: IBinder? = null
        var bound = false

        override fun onServiceConnected(component: ComponentName, service: IBinder) {
            binder = service
        }

        override fun onServiceDisconnected(component: ComponentName) {
            binder = null
        }

        fun bind(context: Context) {
            if (bound) return
            val intent = Intent(PREFIX + name).setPackage(PACKAGE)
            bound = try {
                context.applicationContext.bindService(intent, this, Context.BIND_AUTO_CREATE)
            } catch (e: SecurityException) {
                Log.w("PhoneLink", name, e)
                false
            }
        }

        /** Whether the service took the call. */
        fun send(code: Int, fill: (Parcel) -> Unit): Boolean {
            val target = binder ?: return false
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken(descriptor)
                fill(data)
                val taken = target.transact(code, data, reply, 0)
                reply.readException()
                taken
            } catch (e: Exception) {
                Log.w("PhoneLink", "$name $code", e)
                false
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
    }

    private val calls = Service("BluetoothHfpclientService", PREFIX + "IBluetoothHfpclientService")
    private val adapter = Service("BluetoothAdapterManagerService", PREFIX + "IBluetoothAdapterManagerService")

    fun bind(context: Context) {
        calls.bind(context)
        adapter.bind(context)
    }

    val canCall get() = calls.binder != null

    fun dial(number: String) = calls.send(DIAL) { it.writeString(number) }

    /** Asks for the phone's contacts or call history; they arrive in Android's own lists. */
    fun download(type: Int) = adapter.send(DOWNLOAD) { it.writeInt(type) }

    const val CONTACTS = 2
    const val HISTORY = 6

    private const val DIAL = 2
    private const val DOWNLOAD = 31
}
