package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.IOException
import java.util.UUID

/**
 * Keeps the line to the ELM327 open while Auto Connect is on. Nothing reads the car through it yet:
 * it is asked for the battery voltage now and then, to know it is still there. An adapter talks to
 * one app at a time, so switching Auto Connect off leaves it free for another.
 */
@SuppressLint("MissingPermission", "StaticFieldLeak") // Holds the application's context only.
object VehicleLink {
    enum class State { OFF, CONNECTING, CONNECTED, FAILED }

    @Volatile
    var state = State.OFF
        private set

    /** Told on the main thread when [state] changes. */
    var onChange: () -> Unit = {}

    private var worker: Thread? = null
    private var socket: BluetoothSocket? = null
    private val main = Handler(Looper.getMainLooper())

    /** Starts again from the settings as they now are. */
    @Synchronized
    fun restart(context: Context) {
        stop()
        val bluetooth = Bluetooth(context.applicationContext)
        val address = bluetooth.vehicleAddress
        if (address == null || !bluetooth.vehicleAuto) return
        worker = Thread { run(bluetooth, address) }.apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    fun stop() {
        worker?.interrupt()
        worker = null
        close(socket)
        socket = null
        set(State.OFF)
    }

    private fun run(bluetooth: Bluetooth, address: String) {
        val me = Thread.currentThread()
        while (!me.isInterrupted) {
            var line: BluetoothSocket? = null
            try {
                val device = bluetooth.device(address)
                if (!bluetooth.on || device == null) {
                    set(State.OFF, me)
                } else {
                    set(State.CONNECTING, me)
                    line = device.createRfcommSocketToServiceRecord(SERIAL)
                    synchronized(this) {
                        if (worker !== me) return
                        socket = line
                    }
                    bluetooth.adapter?.cancelDiscovery()
                    line.connect()
                    ask(line, "ATZ")
                    set(State.CONNECTED, me)
                    while (!me.isInterrupted) {
                        Thread.sleep(CHECK_MILLIS)
                        ask(line, "ATRV")
                    }
                }
            } catch (e: IOException) {
                Log.i("VehicleLink", "No adapter: ${e.message}")
                set(State.FAILED, me)
            } catch (e: InterruptedException) {
                return
            } finally {
                close(line)
            }
            try {
                Thread.sleep(RETRY_MILLIS)
            } catch (e: InterruptedException) {
                return
            }
        }
    }

    /** Sends a command and reads up to the prompt that ends every answer. */
    private fun ask(line: BluetoothSocket, command: String) {
        line.outputStream.write("$command\r".toByteArray())
        line.outputStream.flush()
        // Reading blocks for ever on a silent line, so closing it is what gives up.
        val giveUp = Runnable { close(line) }
        main.postDelayed(giveUp, ANSWER_MILLIS)
        try {
            while (true) {
                val next = line.inputStream.read()
                if (next == -1) throw IOException("closed")
                if (next == '>'.code) break
            }
        } finally {
            main.removeCallbacks(giveUp)
        }
    }

    private fun set(next: State, from: Thread? = null) {
        synchronized(this) {
            if (from != null && from !== worker) return
            if (state == next) return
            state = next
        }
        main.post { onChange() }
    }

    private fun close(line: BluetoothSocket?) {
        try {
            line?.close()
        } catch (e: IOException) {
            Log.i("VehicleLink", "Closing: ${e.message}")
        }
    }

    private val SERIAL = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private const val CHECK_MILLIS = 10_000L
    private const val RETRY_MILLIS = 20_000L
    private const val ANSWER_MILLIS = 6_000L
}
