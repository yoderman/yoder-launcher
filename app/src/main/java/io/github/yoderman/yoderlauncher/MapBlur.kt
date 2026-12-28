package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import org.maplibre.android.maps.MapView
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A live blur of the map behind Home's cards and behind the map's button strip. Android 9 has no blur of
 * its own for this, and the map is on a surface of its own that views can't read, so a small copy of the
 * part needed is taken from that surface, blurred, and drawn back over the map. It only works while the
 * map is drawing new frames, and at most ten times a second.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class MapBlur(context: Context, private val map: MapView) : View(context) {
    private val thread = HandlerThread("blur").apply { start() }
    private val worker = Handler(thread.looper)

    private var backing: Rect? = null
    private var rail: Rect? = null
    private var soft: Piece? = null
    private var strong: Piece? = null

    /** How far what is blurred behind has slid sideways; the blur is cut to match, over the unmoved map. */
    var shift = 0f
        set(value) {
            field = value
            invalidate()
        }

    private var pending = false
    private var busy = false
    private var startedAt = 0L

    private val softPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val strongPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.3f) })
    }

    /** A blurred bitmap, the part of it to draw, and where on the screen. */
    private class Piece(val bitmap: Bitmap, val from: Rect, val to: Rect)

    private val grab = Runnable { grab() }

    init {
        map.addOnDidFinishRenderingFrameListener(MapView.OnDidFinishRenderingFrameListener { _, _, _ -> request() })
    }

    /** Blurs behind [newBacking] and [newRail], in the map's coordinates. Null leaves that part alone. */
    fun show(newBacking: Rect?, newRail: Rect?) {
        if (newBacking != backing || newRail != rail) {
            backing = newBacking
            rail = newRail
            soft = null
            strong = null
            invalidate()
        }
        request()
    }

    private fun request() {
        if (pending || (backing == null && rail == null)) return
        pending = true
        postDelayed(grab, max(0L, startedAt + INTERVAL - SystemClock.uptimeMillis()))
    }

    private fun grab() {
        pending = false
        if (busy) {
            pending = true
            postDelayed(grab, INTERVAL)
            return
        }
        val surface = map.renderView as? SurfaceView ?: return
        if (!surface.holder.surface.isValid) return
        val behindCards = backing
        val behindRail = rail
        val area = Rect()
        behindCards?.let { area.union(grown(it, CARD_MARGIN)) }
        behindRail?.let { area.union(grown(it, RAIL_MARGIN)) }
        if (!area.intersect(0, 0, surface.width, surface.height)) return
        val copy = Bitmap.createBitmap(max(1, area.width() / SCALE), max(1, area.height() / SCALE), Bitmap.Config.ARGB_8888)
        busy = true
        startedAt = SystemClock.uptimeMillis()
        val from = startedAt
        try {
            PixelCopy.request(surface, area, copy, { result ->
                val copied = SystemClock.uptimeMillis()
                val ok = result == PixelCopy.SUCCESS
                val cards = if (ok) behindCards?.let { blurred(copy, area, it, CARD_MARGIN, 1, 2) } else null
                val strip = if (ok) behindRail?.let { blurred(copy, area, it, RAIL_MARGIN, 2, 3) } else null
                val done = SystemClock.uptimeMillis()
                copy.recycle()
                post {
                    busy = false
                    // The page may have changed while this copy was being made.
                    if (!ok || behindCards != backing || behindRail != rail) return@post
                    soft = cards
                    strong = strip
                    measure(copied - from, done - copied)
                    invalidate()
                }
            }, worker)
        } catch (e: IllegalArgumentException) { // The surface went away.
            busy = false
            copy.recycle()
        }
    }

    private fun grown(rect: Rect, margin: Int) = Rect(rect).apply { inset(-margin, -margin) }

    /**
     * The part of [copy], a small picture of [area], that lies under [target], made [shrink] times smaller
     * again and box blurred [passes] times. It takes [margin] more on every side, so the edges are blurred
     * from the map beyond them like everywhere else.
     */
    private fun blurred(copy: Bitmap, area: Rect, target: Rect, margin: Int, shrink: Int, passes: Int): Piece? {
        val wanted = grown(target, margin)
        if (!wanted.intersect(area)) return null
        val sx = copy.width / area.width().toFloat()
        val sy = copy.height / area.height().toFloat()
        val x = ((wanted.left - area.left) * sx).toInt()
        val y = ((wanted.top - area.top) * sy).toInt()
        val w = (wanted.width() * sx).roundToInt().coerceIn(1, copy.width - x)
        val h = (wanted.height() * sy).roundToInt().coerceIn(1, copy.height - y)
        var part = Bitmap.createBitmap(copy, x, y, w, h)
        if (shrink > 1) part = Bitmap.createScaledBitmap(part, max(1, w / shrink), max(1, h / shrink), true)
        val pw = part.width
        val ph = part.height
        val pixels = IntArray(pw * ph)
        part.getPixels(pixels, 0, pw, 0, 0, pw, ph)
        val spare = IntArray(pw * ph)
        repeat(passes) {
            boxBlur(pixels, spare, pw, ph, 1, pw)
            boxBlur(spare, pixels, ph, pw, pw, 1)
        }
        val out = Bitmap.createBitmap(pixels, pw, ph, Bitmap.Config.ARGB_8888)
        val fx = pw / wanted.width().toFloat()
        val fy = ph / wanted.height().toFloat()
        val from = Rect(
            ((target.left - wanted.left) * fx).roundToInt(), ((target.top - wanted.top) * fy).roundToInt(),
            ((target.right - wanted.left) * fx).roundToInt(), ((target.bottom - wanted.top) * fy).roundToInt(),
        )
        return Piece(out, from, target)
    }

    override fun onDraw(canvas: Canvas) {
        soft?.let { draw(canvas, it, softPaint) }
        strong?.let { draw(canvas, it, strongPaint) }
    }

    private fun draw(canvas: Canvas, piece: Piece, paint: Paint) {
        canvas.save()
        canvas.clipRect(piece.to.left + shift, piece.to.top.toFloat(), piece.to.right + shift, piece.to.bottom.toFloat())
        canvas.drawBitmap(piece.bitmap, piece.from, piece.to, paint)
        canvas.restore()
    }

    fun release() {
        removeCallbacks(grab)
        thread.quitSafely()
    }

    companion object {
        private const val INTERVAL = 100L
        private const val SCALE = 4
        private const val RADIUS = 2
        private const val CARD_MARGIN = 16
        private const val RAIL_MARGIN = 48

        private var copyMillis = -1f
        private var blurMillis = 0f

        private fun measure(copy: Long, blur: Long) {
            val first = copyMillis < 0
            copyMillis = if (first) copy.toFloat() else copyMillis * 0.9f + copy * 0.1f
            blurMillis = if (first) blur.toFloat() else blurMillis * 0.9f + blur * 0.1f
        }

        /** What a recent update took, copying and then blurring, or null before the first. */
        fun cost(): String? =
            if (copyMillis < 0) null else "${copyMillis.roundToInt()} + ${blurMillis.roundToInt()} ms"

        /**
         * A box blur along lines of [length] pixels, [count] of them, from [source] into [target]. Pixels of
         * a line are [step] apart and lines start [pitch] apart, so the same loop does rows and columns.
         */
        private fun boxBlur(source: IntArray, target: IntArray, length: Int, count: Int, step: Int, pitch: Int) {
            val span = RADIUS * 2 + 1
            for (line in 0 until count) {
                val start = line * pitch
                var r = 0
                var g = 0
                var b = 0
                for (i in -RADIUS..RADIUS) {
                    val c = source[start + i.coerceIn(0, length - 1) * step]
                    r += c shr 16 and 0xFF
                    g += c shr 8 and 0xFF
                    b += c and 0xFF
                }
                for (i in 0 until length) {
                    target[start + i * step] = -0x1000000 or (r / span shl 16) or (g / span shl 8) or (b / span)
                    val add = source[start + (i + RADIUS + 1).coerceAtMost(length - 1) * step]
                    val drop = source[start + (i - RADIUS).coerceAtLeast(0) * step]
                    r += (add shr 16 and 0xFF) - (drop shr 16 and 0xFF)
                    g += (add shr 8 and 0xFF) - (drop shr 8 and 0xFF)
                    b += (add and 0xFF) - (drop and 0xFF)
                }
            }
        }
    }
}
