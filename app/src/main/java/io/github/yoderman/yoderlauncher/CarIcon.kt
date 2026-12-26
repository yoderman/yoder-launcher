package io.github.yoderman.yoderlauncher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The car on the map: a white ring holding a red slice whose tip is at the car's position and points
 * the way it is heading. On a tilted map both are raised like a shallow wall. The picture is drawn
 * whole for each heading and tilt, as turning a flat picture would make it look like a coin on end.
 *
 * Shapes are laid out on the map's plane in units where the ring's radius is [RADIUS], x to the
 * right and y towards the viewer, and then seen through a camera tilted like the map's.
 */
class CarIcon(screenUnit: Float) {
    private val scale = screenUnit / 6f // The ring is 14% of the screen's height across.
    private val size = 2 * ceil(60 * scale).toInt()

    private class Point(val x: Float, val y: Float)

    private class Wall(val depth: Float, val quad: Path, val foot: FloatArray, val color: Int)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** [heading] is clockwise from the top of the screen and [tilt] is the map's, both in degrees. */
    fun draw(heading: Float, tilt: Float): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(size / 2f, size / 2f)

        val turn = Math.toRadians(heading.toDouble())
        val lean = Math.toRadians(tilt.toDouble())
        val height = HEIGHT * (tilt / FULL_HEIGHT_TILT).coerceIn(0f, 1f)

        fun depth(y: Float, z: Float) = DISTANCE - (y * sin(lean) + z * cos(lean)).toFloat()
        fun project(p: Point, z: Float): FloatArray {
            val k = DISTANCE / depth(p.y, z) * scale
            return floatArrayOf(p.x * k, (p.y * cos(lean) - z * sin(lean)).toFloat() * k)
        }
        fun Path.trace(points: List<Point>, z: Float) = apply {
            points.forEachIndexed { index, point ->
                val (x, y) = project(point, z)
                if (index == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        fun spin(x: Float, y: Float) = Point(
            (x * cos(turn) - y * sin(turn)).toFloat(),
            (x * sin(turn) + y * cos(turn)).toFloat(),
        )

        // The slice with its sharp tip moved along the heading by [shift], sides parallel to the radii.
        fun slice(shift: Float): List<Point> {
            val tip = -shift
            val reach = RADIUS - RING + 0.6f
            fun side(way: Int): Double {
                val angle = Math.PI + way * HALF_ANGLE
                val x = sin(angle)
                val y = -cos(angle)
                val along = tip * y
                val far = -along + sqrt(along * along - (tip * tip - reach * reach))
                return atan2(far * x, -(tip + far * y))
            }
            val from = side(-1).let { if (it < 0) it + 2 * Math.PI else it }
            val to = side(1).let { if (it < 0) it + 2 * Math.PI else it }
            val arc = (0..ARC_STEPS).map {
                val angle = from + (to - from) * it / ARC_STEPS
                spin((reach * sin(angle)).toFloat(), (-reach * cos(angle)).toFloat())
            }
            return listOf(spin(0f, tip)) + arc
        }

        fun circle(radius: Float) = (0 until CIRCLE_STEPS).map {
            val angle = 2 * Math.PI * it / CIRCLE_STEPS
            Point((radius * cos(angle)).toFloat(), (radius * sin(angle)).toFloat())
        }

        val offset = (BORDER / 2 / sin(HALF_ANGLE)).toFloat()
        val white = slice(offset)
        val red = slice(-offset)
        val outer = circle(RADIUS)
        val inner = circle(RADIUS - RING)

        if (height > 0f) {
            val shadow = Path().apply { fillType = Path.FillType.EVEN_ODD }
                .trace(outer.map { Point(it.x * 1.02f, it.y * 1.02f + 4) }, 0f)
                .trace(inner.map { Point(it.x * 0.99f, it.y * 0.99f + 4) }, 0f)
            fill(canvas, shadow, Color.argb(41, 0, 0, 0))

            // Every side wall that faces the viewer, the farthest first.
            val walls = mutableListOf<Wall>()
            fun raise(shape: List<Point>, outward: Int) {
                var area = 0f
                shape.indices.forEach {
                    val a = shape[it]
                    val b = shape[(it + 1) % shape.size]
                    area += a.x * b.y - b.x * a.y
                }
                val way = sign(area) * outward
                shape.indices.forEach {
                    val a = shape[it]
                    val b = shape[(it + 1) % shape.size]
                    val length = hypot(b.x - a.x, b.y - a.y)
                    if (length == 0f) return@forEach
                    val nx = way * (b.y - a.y) / length
                    val ny = -way * (b.x - a.x) / length
                    val midX = (a.x + b.x) / 2
                    val midY = (a.y + b.y) / 2
                    if (nx * -midX + ny * (DISTANCE * sin(lean).toFloat() - midY) <= 0) return@forEach
                    val light = min(1f, 0.72f + 0.16f * ny - 0.12f * nx)
                    val corners = listOf(project(a, height), project(b, height), project(b, 0f), project(a, 0f))
                    val quad = Path()
                    corners.forEachIndexed { i, (x, y) -> if (i == 0) quad.moveTo(x, y) else quad.lineTo(x, y) }
                    quad.close()
                    walls += Wall(
                        depth(midY, height / 2),
                        quad,
                        floatArrayOf(corners[3][0], corners[3][1], corners[2][0], corners[2][1]),
                        Color.rgb((232 * light).toInt(), (234 * light).toInt(), (242 * light).toInt()),
                    )
                }
            }
            raise(white, 1)
            raise(outer, 1)
            raise(inner, -1)
            walls.sortByDescending { it.depth }
            for (wall in walls) {
                fill(canvas, wall.quad, wall.color)
                stroke(canvas, wall.quad, wall.color, 0.6f)
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = 0.9f * scale
                paint.color = Color.rgb(150, 152, 159)
                canvas.drawLine(wall.foot[0], wall.foot[1], wall.foot[2], wall.foot[3], paint)
            }
        }

        val tip = Path().trace(white, height)
        fill(canvas, tip, Color.WHITE)
        stroke(canvas, tip, EDGE, 1.2f * scale)
        fill(canvas, Path().trace(red, height), RED)
        val ring = Path().apply { fillType = Path.FillType.EVEN_ODD }.trace(outer, height).trace(inner, height)
        fill(canvas, ring, Color.WHITE)
        stroke(canvas, ring, EDGE, 1.2f * scale)
        return bitmap
    }

    private fun fill(canvas: Canvas, path: Path, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawPath(path, paint)
    }

    private fun stroke(canvas: Canvas, path: Path, color: Int, width: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.MITER
        paint.strokeWidth = width
        paint.color = color
        canvas.drawPath(path, paint)
    }

    private companion object {
        const val RADIUS = 42f
        const val RING = 4f
        const val BORDER = 3.4f // The white edges along the slice.
        const val HEIGHT = 7f
        const val DISTANCE = 340f // From the camera to the car, which sets how strong the perspective is.
        const val FULL_HEIGHT_TILT = 50f
        const val ARC_STEPS = 24
        const val CIRCLE_STEPS = 144
        val HALF_ANGLE = Math.toRadians(27.5)
        val RED = Color.rgb(255, 10, 54)
        val EDGE = Color.argb(87, 0, 0, 0)
    }
}
