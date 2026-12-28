package io.github.yoderman.yoderlauncher

import kotlin.math.asin
import kotlin.math.sqrt

/**
 * The car's pitch and roll from an accelerometer. Vectors are in the screen's directions: x to its
 * right, y up it and z out of it, towards the driver. An accelerometer feels speeding up, braking and
 * cornering as well as gravity, so what GPS knows of those is taken out before the angles are read.
 */
object Attitude {
    class Angles(val pitch: Float, val roll: Float) // Degrees: nose up, and left side low, positive.

    /**
     * [reading] is what is felt now and [level] what was felt parked on level ground, which is what
     * makes up for the screen being mounted at a tilt. [speedingUp] is in m/s² and [turning] is the
     * sideways pull of a corner, speed times rate of turn, positive to the right.
     */
    fun angles(reading: FloatArray, level: FloatArray, speedingUp: Float, turning: Float): Angles? {
        val up = unit(level) ?: return null
        // The car's right is the screen's, less any part of it that points up or down.
        val right = unit(floatArrayOf(1f - up[0] * up[0], -up[0] * up[1], -up[0] * up[2])) ?: return null
        val forward = floatArrayOf( // up × right
            up[1] * right[2] - up[2] * right[1],
            up[2] * right[0] - up[0] * right[2],
            up[0] * right[1] - up[1] * right[0],
        )
        val ahead = dot(reading, forward) - speedingUp
        val across = dot(reading, right) - turning
        val above = dot(reading, up)
        val length = sqrt(ahead * ahead + across * across + above * above)
        if (length < 1f) return null
        return Angles(degrees(asin(ahead / length)), degrees(asin(across / length)))
    }

    private fun degrees(radians: Float) = Math.toDegrees(radians.toDouble()).toFloat()

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    private fun unit(v: FloatArray): FloatArray? {
        val length = sqrt(dot(v, v))
        return if (length < 0.1f) null else floatArrayOf(v[0] / length, v[1] / length, v[2] / length)
    }
}
