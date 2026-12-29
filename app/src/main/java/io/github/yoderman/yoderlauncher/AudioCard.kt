package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The Home audio widget, laid out after Toyota's: the source, the song, a position line and three
 * buttons between short ticks. A card the height of the screen adds the cover art and the album.
 * A touch off the buttons opens the page for what is playing. Without notification access, the one button calls [allow].
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class AudioCard(
    context: Context,
    private val u: Float,
    private val allow: () -> Unit,
    private val open: () -> Unit,
) : View(context) {
    private val theme = palette
    private val regular = resources.getFont(R.font.yoder_sans_regular)
    private val narrowFont = resources.getFont(R.font.yoder_sans_narrow_regular)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val note = image(R.drawable.ic_note)
    private val person = image(R.drawable.ic_person)
    private val disc = image(R.drawable.ic_disc)
    private val previous = image(R.drawable.ic_previous)
    private val play = image(R.drawable.ic_play)
    private val pause = image(R.drawable.ic_pause)
    private val next = image(R.drawable.ic_next)
    private val buttons = List(4) { RectF() } // Back, play or pause, on, allow access. Empty while not drawn.
    private var held = -1
    private val changed: () -> Unit = { invalidate() }

    // Previous or next held down: the radio seeks, and letting go then does nothing more.
    private val seek = Runnable {
        if (NowPlaying.track?.canSeekStations == true && (held == 0 || held == 2)) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            NowPlaying.seekStation(held == 2)
            held = -1
            invalidate()
        }
    }

    init {
        background = skin.card(u)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        NowPlaying.watch(changed)
    }

    override fun onDetachedFromWindow() {
        NowPlaying.unwatch(changed)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val narrow = w < u * 70
        val tall = h > u * 60
        val track = NowPlaying.track
        buttons.forEach { it.setEmpty() }

        // Sizes are in [u], of which the screen is 100 tall.
        draw(canvas, note, w - u * 5.7f, u * 2f, u * 4f)
        if (!NowPlaying.hasAccess) {
            noAccess(canvas)
            return
        }
        if (track == null) {
            audioOff(canvas)
            return
        }

        val size = u * if (narrow) 4.8f else 5.5f
        val edge = u * if (narrow) 2.7f else 7.7f
        // The source: the app's picture and name.
        var x = edge
        val top = u * 2.6f
        track.icon?.let {
            val side = size * 0.9f
            it.setBounds(x.roundToInt(), (top + size * 0.2f).roundToInt(), (x + side).roundToInt(), (top + size * 0.2f + side).roundToInt())
            it.draw(canvas)
            x += side + u * 1.2f
        }
        line(canvas, track.app, x, top, w - x - u * 7f, size)

        // The source and the song's lines are all the same distance apart.
        val left = u * if (narrow) 2.3f else 5f
        val room = w - left - u * 2f
        val pitch = u * 7.8f
        row(canvas, person, track.artist, left, top + pitch, room, size)
        row(canvas, note, track.title, left, top + pitch * 2, room, size)
        if (tall) {
            row(canvas, disc, track.album, left, top + pitch * 3, room, size)
            // The cover takes what is left above the position line.
            val above = top + pitch * 4 + u
            val art = min(h - u * 17f - above, w - left * 2)
            cover(canvas, track, (w - art) / 2, above, art)
        }

        if (!track.radio) position(canvas, edge, h - u * if (tall) 14f else 13f, w - edge * 2, track.progress())
        transport(canvas, edge, h - u * 11f, w - edge * 2, track)
        if (track.playing) postInvalidateDelayed(TICK_MILLIS)
    }

    /** Words in the middle of the card. */
    private fun audioOff(canvas: Canvas) {
        val size = u * if (width < u * 70) 4.8f else 5.5f
        val words = block(R.string.widget_audio_idle, size, width - u * 4f, Layout.Alignment.ALIGN_CENTER)
        canvas.save()
        canvas.translate(u * 2f, (height - words.height) / 2f)
        words.draw(canvas)
        canvas.restore()
    }

    /** What is missing, and a button at the bottom to put it right. */
    private fun noAccess(canvas: Canvas) {
        line(canvas, context.getString(R.string.menu_audio), u * 2.7f, u * 2f, width - u * 10f, u * 4.5f)
        val words = block(R.string.audio_no_access, u * 4.5f, width - u * 6f, Layout.Alignment.ALIGN_NORMAL)
        canvas.save()
        canvas.translate(u * 3f, u * 9.7f)
        words.draw(canvas)
        canvas.restore()

        val button = buttons[ALLOW]
        button.set(u * 3f, height - u * 14f, width - u * 3f, height - u * 3.7f)
        paint.color = theme.primary
        canvas.drawRect(button, paint)
        if (held == ALLOW) {
            paint.color = theme.veil(40)
            canvas.drawRect(button, paint)
        }
        val label = block(R.string.audio_allow, u * 4.8f, button.width(), Layout.Alignment.ALIGN_CENTER)
        canvas.save()
        canvas.translate(button.left, button.centerY() - label.height / 2f)
        label.draw(canvas)
        canvas.restore()
    }

    private fun block(words: Int, size: Float, room: Float, alignment: Layout.Alignment): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regular
            textSize = size
            color = theme.ink
        }
        val string = context.getString(words)
        return StaticLayout.Builder.obtain(string, 0, string.length, paint, room.toInt().coerceAtLeast(1))
            .setAlignment(alignment)
            .build()
    }

    /** One line with its top at [y]: Narrow if regular is too wide, and cut short if Narrow is too. */
    private fun line(canvas: Canvas, words: String, x: Float, y: Float, room: Float, size: Float) {
        text.textSize = size
        text.color = theme.ink
        text.typeface = regular
        if (text.measureText(words) > room) text.typeface = narrowFont
        val fitted = TextUtils.ellipsize(words, text, room, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fitted, x, y - text.fontMetrics.ascent, text)
    }

    /** A picture and what it stands for. Left out where the player doesn't say. */
    private fun row(canvas: Canvas, picture: Drawable, words: String, x: Float, y: Float, room: Float, size: Float) {
        if (words.isEmpty()) return
        val side = size * 0.82f
        draw(canvas, picture, x, y + (size * 1.25f - side) / 2, side)
        line(canvas, words, x + side + u * 2f, y, room - side - u * 2f, size)
    }

    /** The cover art, or a note where there is none. */
    private fun cover(canvas: Canvas, track: NowPlaying.Track, x: Float, y: Float, side: Float) {
        val art = track.art
        if (art == null) {
            paint.color = theme.accent(72)
            canvas.drawRect(x, y, x + side, y + side, paint)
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

    /** How far through the track. It only shows; it can't be dragged. */
    private fun position(canvas: Canvas, x: Float, y: Float, length: Float, progress: Float) {
        val half = u * 0.25f
        paint.color = theme.veil(100)
        canvas.drawRect(x, y - half, x + length, y + half, paint)
        paint.color = theme.icon
        canvas.drawRect(x, y - half, x + length * progress, y + half, paint)
        canvas.drawCircle(x + length * progress, y, u * 1.6f, paint)
        paint.color = theme.accent
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = u * 0.7f
        canvas.drawCircle(x + length * progress, y, u * 1.25f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun transport(canvas: Canvas, x: Float, y: Float, length: Float, track: NowPlaying.Track) {
        val each = length / 3
        val tall = u * 10.3f
        paint.color = theme.veil(100)
        for (i in 0..3) canvas.drawRect(x + each * i, y + u * 2.3f, x + each * i + u * 0.3f, y + u * 8f, paint)
        val pictures = listOf(previous, if (track.playing) pause else play, next)
        val able = listOf(track.canSkipBack, true, track.canSkipOn)
        val side = u * 7f
        for (i in 0..2) {
            val left = x + each * i
            if (able[i]) buttons[i].set(left, y, left + each, height.toFloat())
            if (held == i && able[i]) {
                paint.color = theme.veil(40)
                canvas.drawRect(left + u * 0.6f, y, left + each - u * 0.3f, y + tall, paint)
            }
            pictures[i].alpha = if (able[i]) 255 else 90
            draw(canvas, pictures[i], left + (each - side) / 2, y + (tall - side) / 2, side)
        }
    }

    private fun image(id: Int) = context.getDrawable(id)!!.mutate().apply { setTint(theme.icon) }

    private fun draw(canvas: Canvas, picture: Drawable, x: Float, y: Float, side: Float) {
        picture.setBounds(x.roundToInt(), y.roundToInt(), (x + side).roundToInt(), (y + side).roundToInt())
        picture.draw(canvas)
    }

    private fun buttonAt(event: MotionEvent) = buttons.indexOfFirst { it.contains(event.x, event.y) }

    /** The button there, or else the card itself; -1 off the card. */
    private fun targetAt(event: MotionEvent): Int {
        val button = buttonAt(event)
        if (button >= 0) return button
        return if (event.x in 0f..width.toFloat() && event.y in 0f..height.toFloat()) CARD else -1
    }

    /** A touch anywhere but on a button opens the page for what is playing. */
    @SuppressLint("ClickableViewAccessibility")
    /** Whether a touch there is on one of the player's buttons, which has its own use for being held. */
    fun onButton(x: Float, y: Float) = buttons.take(3).any { it.contains(x, y) }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = targetAt(event)
                postDelayed(seek, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(seek)
                if (held >= 0 && targetAt(event) == held) {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    when (held) {
                        0 -> NowPlaying.skipBack()
                        1 -> NowPlaying.playOrPause()
                        2 -> NowPlaying.skipOn()
                        ALLOW -> allow()
                        CARD -> open()
                    }
                }
                held = -1
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(seek)
                held = -1
            }
            MotionEvent.ACTION_MOVE -> if (held >= 0 && targetAt(event) != held) held = -1
        }
        invalidate()
        return true
    }

    private companion object {
        const val TICK_MILLIS = 500L
        const val ALLOW = 3
        const val CARD = 4
    }
}
