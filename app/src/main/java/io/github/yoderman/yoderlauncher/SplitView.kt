package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.roundToInt

class Category(val label: Int, val icon: Int)

/**
 * The two-pane page under a title bar: categories on the left (30% of the width), the chosen one's
 * content on the right, and a column down the right edge that is always kept free for the back
 * button, at its top, and a scrollbar when the content is taller than the screen.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class SplitView(
    context: Context,
    categories: List<Category>,
    private val onSelect: (Int) -> Unit,
    onBack: () -> Unit,
) : LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val rows = mutableListOf<View>()
    private val scroll = ScrollView(context)
    private val column = ScrollColumn(context, scroll, u)

    /** Holds the content and anything laid over it, such as a dialog. */
    val panel = FrameLayout(context)

    init {
        orientation = HORIZONTAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(33, 39, 78), Color.rgb(11, 13, 16)),
        )
        isClickable = true // Touches must not fall through to the map.

        val list = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundColor(Color.rgb(53, 52, 63))
            val top = (u * 3.5f).roundToInt()
            setPadding(0, top, 0, 0)
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(insets.displayCutout?.safeInsetLeft ?: 0, top, 0, 0)
                insets
            }
        }
        categories.forEachIndexed { index, category ->
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding((u * 3).roundToInt(), 0, (u * 2).roundToInt(), 0)
                val size = (u * 6).roundToInt()
                addView(ImageView(context).apply { setImageResource(category.icon) }, LayoutParams(size, size))
                addView(TextView(context).apply {
                    setText(category.label)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 5)
                    setTextColor(Color.rgb(243, 242, 255))
                    setPadding((u * 2.4f).roundToInt(), 0, 0, 0)
                })
                setOnClickListener { select(index) }
            }
            rows += row
            list.addView(row, LayoutParams(MATCH_PARENT, (u * 12.6f).roundToInt()))
        }
        addView(list, LayoutParams((metrics.width * 0.3f).roundToInt(), MATCH_PARENT))

        scroll.isFillViewport = true // Lets a short page pin its buttons to the bottom.
        scroll.isVerticalScrollBarEnabled = false
        panel.addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(panel, LayoutParams(0, MATCH_PARENT, 1f))

        val edge = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val back = FrameLayout(context).apply {
                val size = (u * 8).roundToInt()
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_back)
                    background = GradientDrawable().apply {
                        setColor(Color.argb(40, 255, 255, 255))
                        setStroke(1, Color.argb(90, 255, 255, 255))
                    }
                    val pad = (u * 1.4f).roundToInt()
                    setPadding(pad, pad, pad, pad)
                }, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                setOnClickListener { onBack() }
            }
            addView(back, LayoutParams(MATCH_PARENT, (u * 12.6f).roundToInt()))
            addView(column, LayoutParams(MATCH_PARENT, 0, 1f))
            padClearOfCutout(0, 0)
        }
        addView(edge, LayoutParams(max((u * 12).roundToInt(), metrics.sidePadding), MATCH_PARENT))
    }

    fun select(index: Int) {
        rows.forEachIndexed { i, row ->
            row.setBackgroundColor(if (i == index) Color.rgb(99, 96, 122) else Color.TRANSPARENT)
        }
        onSelect(index)
    }

    /** Replaces the right-hand content, scrolled to the top. */
    fun show(content: View) {
        scroll.removeAllViews()
        scroll.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        scroll.scrollTo(0, 0)
        scroll.post { column.invalidate() }
    }

    /** A thumb and two arrows that page by a screenful; draws nothing when everything fits. */
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private class ScrollColumn(context: Context, val scroll: ScrollView, val u: Float) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(126, 142, 203) }

        init {
            scroll.setOnScrollChangeListener { _, _, _, _, _ -> invalidate() }
            scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> invalidate() }
            setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_UP && overflow() > 0) {
                    if (event.y < u * 10) scroll.smoothScrollBy(0, -scroll.height)
                    if (event.y > height - u * 10) scroll.smoothScrollBy(0, scroll.height)
                }
                true
            }
        }

        private fun overflow() = (scroll.getChildAt(0)?.height ?: 0) - scroll.height

        override fun onDraw(canvas: Canvas) {
            val overflow = overflow()
            if (overflow <= 0) return
            val x = width / 2f
            val arrow = u * 1.8f
            paint.strokeWidth = u * 0.6f
            for ((y, up) in listOf(u * 5 to 1, height - u * 5 to -1)) {
                canvas.drawLine(x - arrow, y + up * arrow / 2, x, y - up * arrow / 2, paint)
                canvas.drawLine(x, y - up * arrow / 2, x + arrow, y + up * arrow / 2, paint)
            }
            val track = height - u * 20
            val thumb = track * scroll.height / (scroll.height + overflow)
            val top = u * 10 + (track - thumb) * scroll.scrollY / overflow
            canvas.drawRect(x - u / 2, top, x + u / 2, top + thumb, paint)
        }
    }
}
