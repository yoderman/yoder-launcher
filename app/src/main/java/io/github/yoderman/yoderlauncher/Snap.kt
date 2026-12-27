package io.github.yoderman.yoderlauncher

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val METRES_PER_DEGREE = 111_320.0
private const val REACH = 25.0 // Metres from a road within which the car is taken to be on it.
private const val MOST_TURNED = 35f // Degrees between the car's heading and the road's direction.
private const val METRES_PER_DEGREE_TURNED = 0.2 // How much a mismatch in direction counts against a road.

/** A place, and which way the road there runs in the direction of travel. */
class Place(
    val latitude: Double,
    val longitude: Double,
    val course: Float,
    val road: Int = -1, // Which of the roads it was snapped to,
    val reversed: Boolean = false, // and whether it travels against the order of that road's points.
) {
    /** [metres] further on in a straight line. */
    fun ahead(metres: Double): Place {
        val angle = Math.toRadians(course.toDouble())
        return Place(
            latitude + metres * cos(angle) / METRES_PER_DEGREE,
            longitude + metres * sin(angle) / (METRES_PER_DEGREE * cos(Math.toRadians(latitude))),
            course,
        )
    }
}

/**
 * The nearest point to [at] on any of [roads] (each a line of latitude and longitude pairs) that runs
 * the way the car is heading, or null if none is close enough. This only moves what is drawn.
 */
fun snapToRoad(at: Place, roads: List<List<Pair<Double, Double>>>): Place? {
    val east = METRES_PER_DEGREE * cos(Math.toRadians(at.latitude))
    var best: Place? = null
    var bestScore = Double.MAX_VALUE
    for ((number, road) in roads.withIndex()) {
        for (index in 1 until road.size) {
            // Metres east and north of the car.
            val ax = (road[index - 1].second - at.longitude) * east
            val ay = (road[index - 1].first - at.latitude) * METRES_PER_DEGREE
            val dx = (road[index].second - at.longitude) * east - ax
            val dy = (road[index].first - at.latitude) * METRES_PER_DEGREE - ay
            val length = dx * dx + dy * dy
            if (length == 0.0) continue
            val part = (-(ax * dx + ay * dy) / length).coerceIn(0.0, 1.0)
            val x = ax + part * dx
            val y = ay + part * dy
            val away = hypot(x, y)
            if (away > REACH) continue
            var course = Math.toDegrees(atan2(dx, dy)).toFloat().mod(360f)
            // A road runs both ways: take the one nearer the car's heading.
            val reversed = abs(turn(at.course, course)) > 90f
            if (reversed) course = (course + 180f).mod(360f)
            val turned = abs(turn(at.course, course))
            if (turned > MOST_TURNED) continue
            val score = away + turned * METRES_PER_DEGREE_TURNED
            if (score < bestScore) {
                bestScore = score
                best = Place(at.latitude + y / METRES_PER_DEGREE, at.longitude + x / east, course, number, reversed)
            }
        }
    }
    return best
}

/** The short way round from [from] to [to], in degrees. */
private fun turn(from: Float, to: Float) = (to - from + 180f).mod(360f) - 180f
