package io.github.yoderman.yoderlauncher

import java.util.Locale

/**
 * What is asked of the vehicle through the ELM327, and how the answers are read. There is nothing of
 * Android in here.
 */
object Obd {
    /**
     * One way of reading a transmission temperature. Toyota doesn't publish these: they are the ones
     * owners report, and which of them a 2004 4Runner answers is for trying out.
     */
    class Probe(val command: String, val note: String, val first: Int, val celsius: (Int) -> Double)

    private val scaled = { raw: Int -> raw / 256.0 - 40 }

    // Gives Fahrenheit as reported, turned into Celsius like the rest.
    private val hundredths = { raw: Int -> ((raw * 7.0 / 100 - 400) / 10 - 32) / 1.8 }

    /** In the order a tap on a tile steps through them. */
    val probes = listOf(
        Probe("21D9", "1", 4, scaled),
        Probe("21D9", "2", 6, scaled),
        Probe("2182", "1", 0, hundredths),
        Probe("2182", "2", 2, hundredths),
        Probe("21D9", "B", 6, hundredths),
    )

    /**
     * The data bytes of the answer to [command], or null if there is none. Echo, spaces and headers
     * are switched off, so an answer is lines of hex; a long one over CAN is numbered in parts.
     */
    fun data(answer: String, command: String): IntArray? {
        val service = command.substring(0, 2).toInt(16) + 0x40
        val prefix = "%02X%s".format(Locale.US, service, command.substring(2))
        val lines = answer.split('\r', '\n').map { it.replace(" ", "").trim() }.filter { it.isNotEmpty() }
        val parts = lines.filter { it.length > 2 && it[1] == ':' }
        val candidates = if (parts.isEmpty()) lines else listOf(parts.joinToString("") { it.substring(2) })
        val line = candidates.firstOrNull { it.startsWith(prefix) } ?: return null
        return line.substring(prefix.length).chunked(2).filter { it.length == 2 }
            .map { it.toIntOrNull(16) ?: return null }.toIntArray()
    }

    /** Degrees Celsius, or null if the answer is too short to hold them. */
    fun temperature(probe: Probe, data: IntArray): Double? {
        if (data.size < probe.first + 2) return null
        return probe.celsius(data[probe.first] * 256 + data[probe.first + 1])
    }

    /** One thing the trans temp scan asks: a [command] sent with [header]. */
    class Question(val header: String, val command: String)

    /**
     * Everything the scan asks, on the car's [protocol] as the adapter numbers it (3 is ISO 9141-2,
     * 4 and 5 are KWP, 6 to 9 CAN): first the requests owners have reported, then every one of
     * Toyota's mode 21. All of them only read. Each is put to the default address and to those the
     * engine and transmission computers are likely to have.
     */
    fun scan(protocol: Char): List<Question> {
        val headers = when (protocol) {
            '3' -> listOf("686AF1", "6C10F1", "8210F1", "8218F1")
            '4', '5' -> listOf("C133F1", "8110F1", "8118F1")
            '6', '8' -> listOf("7DF", "7E0", "7E1", "7E2")
            else -> listOf("") // Left as the adapter has it.
        }
        val known = listOf("21D9", "2182", "221940", "221E1C")
        val sweep = (0..255).map { "21%02X".format(Locale.US, it) } - known.toSet()
        return listOf(known, sweep).flatMap { commands ->
            headers.flatMap { header -> commands.map { Question(header, it) } }
        }
    }

    /** Another way of connecting to a K-line car: what the adapter is told before the first request. */
    class Connection(val name: String, val setup: List<String>)

    /**
     * Some older Toyotas give their own data only over a connection made to the engine computer at
     * address 13, not over the ordinary OBD one. These are the settings owners of non-US cars report:
     * https://github.com/revampstudio/estima-eva-dash (firmware/logic/elm327.c)
     */
    val toyota = listOf("96" to "8113F1", "96" to "8213F1", "10" to "8013F1").map { (baud, header) ->
        Connection(header, listOf("ATIB$baud", "ATIIA13", "ATSH$header", "ATSPA4", "ATSW00"))
    }

    /** Every request of Toyota's mode 21, the reported ones first. All of them only read. */
    val mode21 = (listOf("21D9", "2182") + (0..255).map { "21%02X".format(Locale.US, it) }).distinct()

    /** Miles per US gallon from road speed and the air going into a petrol engine, which is an estimate. */
    fun mpg(kph: Int, gramsOfAirPerSecond: Double): Double? {
        if (gramsOfAirPerSecond <= 0) return null
        return 7.107 * kph / gramsOfAirPerSecond
    }
}
