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
        val prefix = "%02X%s".format(Locale.US, service, command.substring(2, 4))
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

    /** Miles per US gallon from road speed and the air going into a petrol engine, which is an estimate. */
    fun mpg(kph: Int, gramsOfAirPerSecond: Double): Double? {
        if (gramsOfAirPerSecond <= 0) return null
        return 7.107 * kph / gramsOfAirPerSecond
    }
}
