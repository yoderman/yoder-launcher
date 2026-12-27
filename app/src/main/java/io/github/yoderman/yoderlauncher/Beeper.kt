package io.github.yoderman.yoderlauncher

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.hypot

/** With Setup's Beep on, a short beep for each tap on the screen. Drags and pinches are silent. */
class Beeper(private val context: Context) {
    private var tone: ToneGenerator? = null
    private var downX = 0f
    private var downY = 0f
    private var tapping = false

    fun onTouch(event: MotionEvent) {
        // The slop needs a context that is attached, so it is read here and not at the start.
        fun moved() = hypot(event.x - downX, event.y - downY) > ViewConfiguration.get(context).scaledTouchSlop
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                tapping = true
            }
            MotionEvent.ACTION_MOVE -> if (moved()) tapping = false
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> tapping = false
            MotionEvent.ACTION_UP -> if (tapping && !moved() && General.beep(context)) beep()
        }
    }

    private fun beep() {
        try {
            val generator = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, VOLUME).also { tone = it }
            generator.startTone(ToneGenerator.TONE_PROP_BEEP, MILLIS)
        } catch (e: RuntimeException) {
            Log.e("Beeper", "No beep", e) // The unit's audio can refuse a tone generator.
        }
    }

    fun release() {
        tone?.release()
        tone = null
    }

    private companion object {
        const val VOLUME = 80 // Out of 100, of the media volume.
        const val MILLIS = 60
    }
}
