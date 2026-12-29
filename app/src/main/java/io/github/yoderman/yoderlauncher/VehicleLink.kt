package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.IOException
import java.util.Locale
import java.util.UUID

/**
 * Keeps the line to the ELM327 open while Auto Connect is on. The car is only read while the Gauges
 * page is showing ([watching]); otherwise the adapter is asked for the battery voltage now and then,
 * to know it is still there. An adapter talks to one app at a time, so switching Auto Connect off
 * leaves it free for another.
 */
@SuppressLint("MissingPermission", "StaticFieldLeak") // Holds the application's context only.
object VehicleLink {
    enum class State { OFF, CONNECTING, CONNECTED, FAILED }

    @Volatile
    var state = State.OFF
        private set

    /** Told on the main thread when [state] changes. */
    var onChange: () -> Unit = {}

    /** What the gauges last read. A null is something the car didn't answer. Temperatures are Celsius. */
    data class Readings(
        val coolant: Int? = null,
        val intake: Int? = null,
        val rpm: Int? = null,
        val battery: Double? = null,
        val mpg: Double? = null,
        val trans: List<Trans> = listOf(Trans(), Trans()),
    )

    /** One transmission temperature tile: which probe it read, and what came back. */
    data class Trans(val probe: Int = -1, val celsius: Double? = null, val answer: String = "")

    @Volatile
    var readings = Readings()
        private set

    /** True while something shows the readings. */
    @Volatile
    var watching = false

    /** Which of [Obd.probes] each of the two transmission tiles reads. */
    @Volatile
    var probes = listOf(0, 1)

    /** Told on the main thread when [readings] changes. */
    var onReadings: () -> Unit = {}

    /** How far the trans temp scan is, and what has answered so far. */
    data class Scan(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val found: List<String> = emptyList())

    @Volatile
    var scan = Scan()
        private set

    /** Told on the main thread when [scan] changes. */
    var onScan: () -> Unit = {}

    /** Asks for a scan, which starts as soon as the adapter is connected, or ends the one running. */
    fun scanning(on: Boolean) {
        scan = if (on) Scan(running = true) else scan.copy(running = false)
        main.post { onScan() }
    }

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
                    reset(line)
                    set(State.CONNECTED, me)
                    var turn = 0
                    var waited = CHECK_MILLIS
                    while (!me.isInterrupted) {
                        if (scan.running) {
                            runScan(line)
                            reset(line) // The scan leaves the adapter addressing one computer.
                        } else if (watching) {
                            read(line, turn++)
                            waited = 0
                            Thread.sleep(PAUSE_MILLIS)
                        } else {
                            if (waited >= CHECK_MILLIS) {
                                ask(line, "ATRV")
                                waited = 0
                            }
                            Thread.sleep(IDLE_MILLIS)
                            waited += IDLE_MILLIS
                        }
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

    private fun reset(line: BluetoothSocket) {
        ask(line, "ATZ")
        // No echo, line feeds, spaces or headers, let it find the car's protocol, and allow long replies.
        for (command in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATSP0", "ATAL")) ask(line, command)
    }

    private fun runScan(line: BluetoothSocket) {
        // Every line of a reply is kept, so that nothing a computer says is lost.
        fun short(answer: String) = answer.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | ")
        val began = System.currentTimeMillis()
        // A first question makes the adapter find the protocol, so that it can name it.
        val supported = short(ask(line, "0100"))
        val protocol = short(ask(line, "ATDPN")).lastOrNull() ?: '0'
        val kLine = protocol in "345" // The ordinary requests were tried there, and none answered.
        val questions = if (kLine) emptyList() else Obd.scan(protocol)
        val found = mutableListOf(
            "Protocol $protocol: ${short(ask(line, "ATDP"))}",
            "0100: $supported",
            "0105 (coolant): ${short(ask(line, "0105"))}",
        )
        // Replies that aren't answers are counted by what they said, with the first request that got each.
        val others = LinkedHashMap<String, Pair<Int, String>>()
        fun tally() = others.map { (reply, seen) -> "$reply x${seen.first} (first ${seen.second})" }
        fun count(key: String, command: String) {
            others[key] = (others[key]?.let { it.first + 1 to it.second }) ?: (1 to command)
        }
        if (kLine) {
            val total = Obd.toyota.size * Obd.mode21.size
            var done = 0
            var answered = 0
            for (connection in Obd.toyota) {
                if (!scan.running || Thread.currentThread().isInterrupted) return
                reset(line)
                Thread.sleep(SETTLE_MILLIS) // The car has to let go of the last connection first.
                val told = connection.setup.map { it to short(ask(line, it)) }.filter { "OK" !in it.second }
                told.forEach { found.add("${connection.name}: ${it.first} said ${it.second}") }
                // The first request is what makes the adapter connect, which can take a while.
                val opened = short(ask(line, "0100", CONNECT_MILLIS))
                found.add("${connection.name} connect: $opened; protocol ${short(ask(line, "ATDPN"))}")
                publishScan(Scan(true, done, total, found + tally()))
                var failures = 0
                val before = answered
                if ("ERROR" !in opened && "UNABLE" !in opened) {
                    for (command in Obd.mode21) {
                        if (!scan.running || Thread.currentThread().isInterrupted) return
                        val reply = ask(line, command, CONNECT_MILLIS)
                        if (Obd.data(reply, command) != null) {
                            found.add("${connection.name} $command: ${short(reply)}")
                            answered++
                        } else {
                            count("${connection.name}: ${short(reply).ifEmpty { "(nothing)" }}", command)
                        }
                        done++
                        publishScan(Scan(true, done, total, found + tally()))
                        // A connection that has dropped isn't worth asking everything.
                        failures = if ("ERROR" in reply || "UNABLE" in reply) failures + 1 else 0
                        if (failures == 3) break
                    }
                }
                if (answered > before) break // This is the way in, so the others aren't needed.
                done = (Obd.toyota.indexOf(connection) + 1) * Obd.mode21.size
            }
            val seconds = (System.currentTimeMillis() - began) / 1000
            val end = "Finished in $seconds s. $answered answered."
            publishScan(Scan(false, done, total, found + tally() + end))
            return
        }
        var header = ""
        var refused = false
        var answered = 0
        questions.forEachIndexed { index, question ->
            if (!scan.running || Thread.currentThread().isInterrupted) return
            if (question.header != header) {
                header = question.header
                val reply = short(ask(line, "ATSH$header"))
                refused = "OK" !in reply
                if (refused) found.add("$header: adapter refused this header: $reply")
            }
            if (!refused) {
                val reply = ask(line, question.command)
                if (Obd.data(reply, question.command) != null) {
                    found.add("$header ${question.command}: ${short(reply)}")
                    answered++
                } else {
                    val key = "$header: ${short(reply).ifEmpty { "(nothing)" }}"
                    count(key, question.command)
                }
            }
            publishScan(Scan(true, index + 1, questions.size, found + tally()))
        }
        val seconds = (System.currentTimeMillis() - began) / 1000
        val end = "Finished in $seconds s. $answered answered."
        publishScan(Scan(false, questions.size, questions.size, found + tally() + end))
    }

    private fun publishScan(next: Scan) {
        synchronized(this) {
            if (!scan.running) return // Stopped while the car was answering.
            scan = next
        }
        main.post { onScan() }
    }

    /**
     * Speed and air flow are read every time, for a lively MPG, and one of the slower things after
     * them in turn.
     */
    private fun read(line: BluetoothSocket, turn: Int) {
        fun bytes(command: String, size: Int) =
            Obd.data(ask(line, command), command)?.takeIf { it.size >= size }

        val kph = bytes("010D", 1)?.get(0)
        val air = bytes("0110", 2)?.let { (it[0] * 256 + it[1]) / 100.0 }
        var next = readings.copy(mpg = if (kph == null || air == null) null else Obd.mpg(kph, air))
        publish(next)
        next = when (turn % 6) {
            0 -> next.copy(rpm = bytes("010C", 2)?.let { (it[0] * 256 + it[1]) / 4 })
            1 -> next.copy(coolant = bytes("0105", 1)?.let { it[0] - 40 })
            2 -> next.copy(intake = bytes("010F", 1)?.let { it[0] - 40 })
            3 -> next.copy(battery = ask(line, "ATRV").filter { it.isDigit() || it == '.' }.toDoubleOrNull())
            else -> {
                val tile = turn % 6 - 4
                val chosen = probes[tile]
                val probe = Obd.probes[chosen]
                val answer = ask(line, probe.command)
                val celsius = Obd.data(answer, probe.command)?.let { Obd.temperature(probe, it) }
                val trans = next.trans.toMutableList()
                trans[tile] = Trans(chosen, celsius, answer.replace('\r', ' ').trim())
                next.copy(trans = trans)
            }
        }
        publish(next)
    }

    private fun publish(next: Readings) {
        if (next == readings) return
        readings = next
        main.post { onReadings() }
    }

    /** Sends a command and reads up to the prompt that ends every answer. */
    private fun ask(line: BluetoothSocket, command: String, millis: Long = ANSWER_MILLIS): String {
        val answer = StringBuilder()
        line.outputStream.write("$command\r".toByteArray())
        line.outputStream.flush()
        // Reading blocks for ever on a silent line, so closing it is what gives up.
        val giveUp = Runnable { close(line) }
        main.postDelayed(giveUp, millis)
        try {
            while (true) {
                val next = line.inputStream.read()
                if (next == -1) throw IOException("closed")
                if (next == '>'.code) break
                answer.append(next.toChar())
            }
        } finally {
            main.removeCallbacks(giveUp)
        }
        return answer.toString()
    }

    private fun set(next: State, from: Thread? = null) {
        synchronized(this) {
            if (from != null && from !== worker) return
            if (state == next) return
            state = next
            if (next != State.CONNECTED) readings = Readings() // Old numbers would pass for live ones.
        }
        main.post {
            onChange()
            onReadings()
        }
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
    private const val ANSWER_MILLIS = 12_000L // The first question waits for the adapter to find the protocol.
    private const val CONNECT_MILLIS = 30_000L
    private const val SETTLE_MILLIS = 5_000L
    private const val PAUSE_MILLIS = 50L
    private const val IDLE_MILLIS = 250L
}
