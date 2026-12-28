package io.github.yoderman.yoderlauncher

import java.io.File
import java.io.RandomAccessFile
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

private const val MAGIC = 0x59534C31 // "YSL1"
private const val HEADER = 8
private const val CELL_BYTES = 16
private const val RECORD_BYTES = 18
private const val CELL = 10_000 // Millionths of a degree.
private const val MARGIN = 500 // How far around the car to look, about 50 metres.

/** The speed limit file of a map pack; yoder-maps' build_speeds.py describes its layout. */
class SpeedLimits(file: File) {
    private val data: MappedByteBuffer =
        RandomAccessFile(file, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
    private val cells: Int
    private val records: Int // Where they start.

    init {
        require(data.getInt(0) == MAGIC) { "Not a speed limit file" }
        cells = data.getInt(4)
        records = HEADER + cells * CELL_BYTES
    }

    /** The limit in miles per hour on the road [at] is driving along, or null if it isn't known. */
    fun limit(at: Place): Int? {
        val latitude = (at.latitude * 1e6).toInt()
        val longitude = (at.longitude * 1e6).toInt()
        val roads = mutableListOf<List<Pair<Double, Double>>>()
        val found = mutableListOf<Int>() // Where each road's record is.
        for (row in Math.floorDiv(latitude - MARGIN, CELL)..Math.floorDiv(latitude + MARGIN, CELL)) {
            for (column in Math.floorDiv(longitude - MARGIN, CELL)..Math.floorDiv(longitude + MARGIN, CELL)) {
                val cell = find(row, column) ?: continue
                val first = data.getInt(cell + 8)
                for (index in first until first + data.getInt(cell + 12)) {
                    val record = records + index * RECORD_BYTES
                    fun degrees(offset: Int) = data.getInt(record + offset) / 1e6
                    roads.add(listOf(degrees(0) to degrees(4), degrees(8) to degrees(12)))
                    found.add(record)
                }
            }
        }
        val road = snapToRoad(at, roads) ?: return null
        val record = found[road.road]
        val speed = data.get(record + if (road.reversed) 17 else 16).toInt() and 0xFF
        return speed.takeIf { it > 0 }
    }

    /** Where the cell's entry is, in a list sorted by row and then column. */
    private fun find(row: Int, column: Int): Int? {
        var low = 0
        var high = cells - 1
        while (low <= high) {
            val middle = (low + high) / 2
            val entry = HEADER + middle * CELL_BYTES
            val order = compareValuesBy(data.getInt(entry) to data.getInt(entry + 4), row to column, { it.first }, { it.second })
            when {
                order < 0 -> low = middle + 1
                order > 0 -> high = middle - 1
                else -> return entry
            }
        }
        return null
    }
}
