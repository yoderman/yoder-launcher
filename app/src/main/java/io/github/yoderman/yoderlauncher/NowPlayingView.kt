package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The Audio page's Now Playing screen, laid out after Toyota's: the player, the artist, song and
 * album beside the cover art, a position line that can be dragged, and the buttons. Repeat and
 * shuffle show but can't be used: Android's media sessions don't offer them.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class NowPlayingView(context: Context, private val u: Float) : View(context) {
    private val theme = palette
    private val regular = resources.getFont(R.font.yoder_sans_regular)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val note = image(R.drawable.ic_note)
    private val person = image(R.drawable.ic_person)
    private val disc = image(R.drawable.ic_disc)
    private val repeat = image(R.drawable.ic_repeat)
    private val previous = image(R.drawable.ic_previous)
    private val play = image(R.drawable.ic_play)
    private val pause = image(R.drawable.ic_pause)
    private val next = image(R.drawable.ic_next)
    private val shuffle = image(R.drawable.ic_shuffle)
    private val buttons = List(3) { RectF() } // Back, play or pause, on. Empty while not drawn.
    private val line = RectF() // Where the position line can be taken hold of.
    private var held = -1
    private var dragged: Float? = null // Where the finger has the position, from 0 to 1.

    // Previous or next held down: the radio seeks, and letting go then does nothing more.
    private val seek = Runnable {
        if (NowPlaying.track?.canSeekStations == true && (held == 0 || held == 2)) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            NowPlaying.seekStation(held == 2)
            held = -1
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val track = NowPlaying.track
        buttons.forEach { it.setEmpty() }
        line.setEmpty()
        if (track == null) {
            write(canvas, context.getString(R.string.widget_audio_idle), u * 5f, u * 9f, w - u * 10f, 6f)
            return
        }

        var x = u * 4f
        track.icon?.let {
            val side = u * 6f
            it.setBounds(x.roundToInt(), (u * 4.5f).roundToInt(), (x + side).roundToInt(), (u * 4.5f + side).roundToInt())
            it.draw(canvas)
            x += side + u * 2f
        }
        val art = u * 38f
        val artLeft = w - art - u * 6f
        write(canvas, track.app, x, u * 4f, artLeft - x - u * 2f, 5.5f)
        row(canvas, person, track.artist, u * 17f, artLeft)
        row(canvas, note, track.title, u * 28f, artLeft)
        row(canvas, disc, track.album, u * 39f, artLeft)
        cover(canvas, track, artLeft, u * 5.7f, art)

        val left = u * 6f
        val length = w - left * 2
        // A radio station has no position to show.
        if (!track.radio) {
            val y = u * 57f
            val progress = dragged ?: track.progress()
            paint.color = theme.veil(100)
            canvas.drawRect(left, y - u * 0.25f, left + length, y + u * 0.25f, paint)
            paint.color = theme.icon
            canvas.drawRect(left, y - u * 0.25f, left + length * progress, y + u * 0.25f, paint)
            canvas.drawCircle(left + length * progress, y, u * 1.6f, paint)
            paint.color = theme.accent
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = u * 0.7f
            canvas.drawCircle(left + length * progress, y, u * 1.25f, paint)
            paint.style = Paint.Style.FILL
            if (track.duration > 0) {
                if (track.canSeek) line.set(left, y - u * 5f, left + length, y + u * 5f)
                val at = if (dragged != null) (progress * track.duration).toLong() else track.position()
                write(canvas, time(at), left, u * 60f, length / 3, 4f)
                val rest = "-" + time(track.duration - at)
                text.textSize = u * 4f
                write(canvas, rest, left + length - text.measureText(rest), u * 60f, length / 3, 4f)
            }
        }

        val each = length / 5
        val top = u * 69f
        val tall = u * 11f
        paint.color = theme.veil(100)
        for (i in 0..5) {
            canvas.drawRect(left + each * i, top + u * 2.5f, left + each * i + u * 0.3f, top + u * 8.5f, paint)
        }
        val pictures = listOf(repeat, previous, if (track.playing) pause else play, next, shuffle)
        val able = listOf(false, track.canSkipBack, true, track.canSkipOn, false)
        val side = u * 7f
        for (i in 0..4) {
            val at = left + each * i
            if (i in 1..3 && able[i]) buttons[i - 1].set(at, top, at + each, min(h, top + tall + u * 3f))
            if (i in 1..3 && held == i - 1 && able[i]) {
                paint.color = theme.veil(40)
                canvas.drawRect(at + u * 0.6f, top, at + each - u * 0.3f, top + tall, paint)
            }
            pictures[i].alpha = if (able[i]) 255 else 90
            draw(canvas, pictures[i], at + (each - side) / 2, top + (tall - side) / 2, side)
        }
        if (track.playing) postInvalidateDelayed(TICK_MILLIS)
    }

    private fun time(milliseconds: Long): String {
        val seconds = milliseconds / 1000
        return "%d:%02d".format(java.util.Locale.US, seconds / 60, seconds % 60)
    }

    /** One line with its top at [y], [size] units high, cut short if too long. */
    private fun write(canvas: Canvas, words: String, x: Float, y: Float, room: Float, size: Float) {
        text.textSize = u * size
        text.color = theme.ink
        text.typeface = regular
        val fitted = TextUtils.ellipsize(words, text, room, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fitted, x, y - text.fontMetrics.ascent, text)
    }

    /** A picture and what it stands for. Left out where the player doesn't say. */
    private fun row(canvas: Canvas, picture: Drawable, words: String, y: Float, end: Float) {
        if (words.isEmpty()) return
        draw(canvas, picture, u * 5f, y + u * 1.3f, u * 5.2f)
        write(canvas, words, u * 13f, y, end - u * 15f, 6.3f)
    }

    /** The cover art, or a note where there is none. */
    private fun cover(canvas: Canvas, track: NowPlaying.Track, x: Float, y: Float, side: Float) {
        val art = track.art
        if (art == null) {
            paint.color = theme.accent(72)
            canvas.drawRect(x, y, x + side, y + side, paint)
            note.alpha = 255
            draw(canvas, note, x + side * 0.25f, y + side * 0.25f, side * 0.5f)
            return
        }
        // The middle square of a picture that isn't square.
        val crop = min(art.width, art.height)
        val left = (art.width - crop) / 2
        val top = (art.height - crop) / 2
        paint.alpha = 255
        canvas.drawBitmap(art, Rect(left, top, left + crop, top + crop), RectF(x, y, x + side, y + side), paint)
    }

    private fun image(id: Int) = context.getDrawable(id)!!.mutate().apply { setTint(theme.icon) }

    private fun draw(canvas: Canvas, picture: Drawable, x: Float, y: Float, side: Float) {
        picture.setBounds(x.roundToInt(), y.roundToInt(), (x + side).roundToInt(), (y + side).roundToInt())
        picture.draw(canvas)
    }

    private fun buttonAt(event: MotionEvent) = buttons.indexOfFirst { it.contains(event.x, event.y) }

    private fun along(event: MotionEvent) =
        if (abs(line.width()) < 1f) 0f else ((event.x - line.left) / line.width()).coerceIn(0f, 1f)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = buttonAt(event)
                postDelayed(seek, ViewConfiguration.getLongPressTimeout().toLong())
                dragged = if (line.contains(event.x, event.y)) along(event) else null
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragged != null) dragged = along(event)
                if (held >= 0 && buttonAt(event) != held) held = -1
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(seek)
                val track = NowPlaying.track
                dragged?.let { if (track != null) NowPlaying.seekTo((it * track.duration).toLong()) }
                if (held >= 0 && buttonAt(event) == held) {
                    playSoundEffect(SoundEffectConstants.CLICK)
                    when (held) {
                        0 -> NowPlaying.skipBack()
                        1 -> NowPlaying.playOrPause()
                        else -> NowPlaying.skipOn()
                    }
                }
                held = -1
                dragged = null
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(seek)
                held = -1
                dragged = null
            }
        }
        invalidate()
        return true
    }

    private companion object {
        const val TICK_MILLIS = 500L
    }
}
