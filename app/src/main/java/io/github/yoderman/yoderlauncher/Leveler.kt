package io.github.yoderman.yoderlauncher

/**
 * How much louder to be for the speed: the Toyota's Automatic Sound Levelizer. Each volume step is
 * added at one speed and taken back only [GAP_MPH] lower, and either way the speed has to stay
 * there for a while, so driving at about one of these speeds never moves the volume up and down.
 * The speeds sit between the usual limits.
 */
class Leveler {
    /** In the order Toyota lists them. [upAt] is the speed, in mph, that adds each step. */
    enum class Level(val upAt: List<Int>) {
        HIGH(listOf(28, 43, 58, 73)),
        MID(listOf(33, 53, 73)),
        LOW(listOf(43, 68)),
        OFF(emptyList()),
    }

    /** The volume steps to add now. */
    var step = 0
        private set
    private var level: Level? = null
    private var upSince: Long? = null
    private var downSince: Long? = null
    private var heardAt = 0L

    /** Takes a speed measured at [millis] on a clock that only goes forward. */
    fun update(chosen: Level, mph: Float, millis: Long) {
        // Time without a speed doesn't count towards staying past a point.
        if (millis - heardAt > GAP_MILLIS) {
            upSince = null
            downSince = null
        }
        heardAt = millis
        // A level just chosen is heard at once.
        if (chosen != level) {
            level = chosen
            step = chosen.upAt.count { mph >= it }
            upSince = null
            downSince = null
            return
        }
        val up = chosen.upAt.getOrNull(step)
        upSince = if (up != null && mph >= up) upSince ?: millis else null
        val down = chosen.upAt.getOrNull(step - 1)?.minus(GAP_MPH)
        downSince = if (down != null && mph < down) downSince ?: millis else null
        if (upSince?.let { millis - it >= HOLD_MILLIS } == true) {
            step++
            upSince = null
        } else if (downSince?.let { millis - it >= HOLD_MILLIS } == true) {
            step--
            downSince = null
        }
    }

    /** For when there has been no speed for a long while. */
    fun forget() {
        step = 0
        upSince = null
        downSince = null
    }

    companion object {
        const val GAP_MPH = 10
        const val HOLD_MILLIS = 5_000L
        private const val GAP_MILLIS = 3_000L
    }
}

/**
 * Puts the leveler's steps into a volume, leaving alone what was set by hand. [added] is how many
 * steps of the volume are its own, which is less than asked for when the volume is at its top.
 */
class Boost(var added: Int = 0) {
    private var applied = added // The step last dealt with.

    /** The volume to set for [step], given the [volume] now and its [max], or null to leave it. */
    fun volumeFor(step: Int, volume: Int, max: Int): Int? {
        // Muted, or turned all the way down: nothing moves until it is up again.
        if (step == applied || volume <= 0) return null
        val next = if (step > applied) {
            val louder = minOf(max, volume + step - applied)
            added += louder - volume
            louder
        } else {
            val keep = minOf(added, step)
            val quieter = maxOf(1, volume - (added - keep)) // Never down to silence.
            added = keep
            quieter
        }
        applied = step
        return next.takeIf { it != volume }
    }
}
