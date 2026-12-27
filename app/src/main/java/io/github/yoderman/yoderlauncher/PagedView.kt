package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.roundToInt

private const val ARROW_WIDTH = 15f // Of each page arrow's touch area, in units.

/**
 * Pages to flick between, [height] pixels tall, with an arrow to the next on the side it is and dots
 * underneath. [onPage] hears of every page turned to.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class PagedView(context: Context, pages: List<View>, start: Int, height: Int, onPage: (Int) -> Unit) :
    LinearLayout(context) {
    private val u = ScreenMetrics(context).u

    init {
        orientation = VERTICAL
        val dots = pages.indices.map { dot() }
        lateinit var pager: Pager
        var page = start
        val previous = arrow(forward = false) { pager.turnTo(page - 1) }
        val next = arrow(forward = true) { pager.turnTo(page + 1) }
        fun mark() {
            previous.visibility = if (page > 0) VISIBLE else INVISIBLE
            next.visibility = if (page < pages.lastIndex) VISIBLE else INVISIBLE
            dots.forEachIndexed { index, dot -> dot.alpha = if (index == page) 1f else 0.35f }
        }
        pager = Pager(context, pages, start) {
            page = it
            onPage(it)
            mark()
        }
        mark()
        val row = LinearLayout(context)
        row.addView(previous, LayoutParams(px(ARROW_WIDTH), MATCH_PARENT))
        row.addView(pager, LayoutParams(0, MATCH_PARENT, 1f))
        row.addView(next, LayoutParams(px(ARROW_WIDTH), MATCH_PARENT))
        addView(row, LayoutParams(MATCH_PARENT, height))
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER }
        for (dot in dots) {
            line.addView(dot, LayoutParams(px(1.4f), px(1.4f)).apply {
                marginStart = px(1f)
                marginEnd = px(1f)
            })
        }
        addView(line, LayoutParams(MATCH_PARENT, px(8f)))
    }

    private fun arrow(forward: Boolean, action: () -> Unit) = ImageView(context).apply {
        setImageResource(R.drawable.ic_down)
        setColorFilter(palette.icon)
        rotation = if (forward) -90f else 90f
        val side = px((ARROW_WIDTH - 6f) / 2) // Leaves a chevron six units wide.
        setPadding(side, px(2f), side, px(2f))
        setOnClickListener { action() }
    }

    private fun dot() = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(palette.icon)
        }
    }

    private fun px(units: Float) = (u * units).roundToInt()
}
