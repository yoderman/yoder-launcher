package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

private const val TILES = 4 // Items on show at once; the arrow brings the rest.

/**
 * Setup's Customize Home Screen page. Choose an item, then the place in the small picture of Home to
 * put it. Change Layout shows the ways Home can be split. Every choice is saved as it is made.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class CustomizeHomeView(context: Context, private val onBack: () -> Unit) : LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private var home = HomeLayout.DEFAULT
    private var chosen: Widget? = null // The item waiting for a place.
    private var more = false // Showing the items past the first few.
    private var picking = false // Showing the splits.

    init {
        orientation = VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(33, 39, 78), Color.rgb(11, 13, 16)),
        )
        isClickable = true // Touches must not fall through to the map.
        padClearOfCutout(px(6f), px(3f))
    }

    fun open() {
        home = HomeLayout.load(context)
        chosen = null
        more = false
        picking = false
        draw()
    }

    /** Leaves the splits for the items, if they are showing. */
    fun closePicker(): Boolean {
        if (!picking) return false
        picking = false
        draw()
        return true
    }

    private fun draw() {
        removeAllViews()
        addView(heading(), LayoutParams(MATCH_PARENT, px(20f)))
        if (picking) {
            addView(splits(), LayoutParams(MATCH_PARENT, 0, 1f))
            return
        }
        addView(items(), LayoutParams(MATCH_PARENT, px(22f)))
        val bottom = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        bottom.addView(
            picture(home, px(64f), px(36f), labelled = true),
            LayoutParams(px(64f), px(36f)).apply { marginStart = px(6f) },
        )
        bottom.addView(View(context), LayoutParams(0, 0, 1f))
        bottom.addView(
            button(context.getString(R.string.customize_change_layout)) {
                chosen = null
                picking = true
                draw()
            },
            LayoutParams(px(70f), px(12f)).apply { marginEnd = px(6f) },
        )
        addView(bottom, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    // The question (or, over the splits, what they are for) and the back button.
    private fun heading() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        val words = if (picking) R.string.customize_change_layout else R.string.customize_question
        addView(text(context.getString(words), 5.4f), LayoutParams(0, WRAP_CONTENT, 1f))
        val back = ImageView(context).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundColor(Color.argb(158, 126, 142, 203))
            val pad = px(0.5f)
            setPadding(pad, pad, pad, pad)
            setOnClickListener { onBack() }
        }
        addView(back, LayoutParams(px(15f), px(11f)))
    }

    private fun items() = LinearLayout(context).apply {
        val shown = Widget.entries.drop(if (more) TILES else 0).take(TILES)
        repeat(TILES) { index ->
            val item = shown.getOrNull(index)
            val tile = if (item == null) {
                View(context)
            } else {
                button(context.getString(item.label), lit = item == chosen) {
                    chosen = if (chosen == item) null else item
                    draw()
                }
            }
            addView(tile, LayoutParams(0, MATCH_PARENT, 1f).apply { marginEnd = px(3f) })
        }
        val arrow = ImageView(context).apply {
            setImageResource(R.drawable.ic_down)
            rotation = if (more) 90f else -90f
            val pad = px(1.5f)
            setPadding(pad, pad, pad, pad)
            setOnClickListener {
                more = !more
                draw()
            }
        }
        addView(arrow, LayoutParams(px(10f), px(10f)).apply { gravity = Gravity.CENTER_VERTICAL })
    }

    private fun splits() = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        for (split in Split.entries) {
            val frame = FrameLayout(context).apply {
                val pad = px(2f)
                setPadding(pad, pad, pad, pad)
                if (split == home.split) setBackgroundColor(Color.argb(150, 126, 142, 203))
                addView(picture(home.split(split), px(32f), px(20f), labelled = false))
                setOnClickListener {
                    if (split != home.split) {
                        home = home.split(split)
                        home.save(context)
                    }
                    closePicker()
                }
            }
            addView(frame, LayoutParams(px(36f), px(24f)).apply {
                marginStart = px(2f)
                marginEnd = px(2f)
            })
        }
    }

    /**
     * A small drawing of Home. With names in it, it is also where the chosen item is put: the places
     * that can take it light up.
     */
    private fun picture(of: HomeLayout, width: Int, height: Int, labelled: Boolean) = FrameLayout(context).apply {
        layoutParams = FrameLayout.LayoutParams(width, height)
        for (slot in of.split.slots) {
            val item = chosen
            val placed = if (labelled && item != null) of.place(item, slot) else null
            val cell = text(if (labelled) context.getString(of.widgets.getValue(slot).label) else "", 4.2f).apply {
                gravity = Gravity.CENTER
                background = box(lit = placed != null)
                if (placed != null) setOnClickListener {
                    home = placed
                    home.save(context)
                    chosen = null
                    draw()
                }
            }
            addView(cell, FrameLayout.LayoutParams((slot.width * width).roundToInt(), (slot.height * height).roundToInt()).apply {
                leftMargin = (slot.left * width).roundToInt()
                topMargin = (slot.top * height).roundToInt()
            })
        }
    }

    private fun box(lit: Boolean) = GradientDrawable().apply {
        setColor(if (lit) Color.argb(150, 126, 142, 203) else Color.argb(40, 255, 255, 255))
        setStroke(px(0.3f).coerceAtLeast(1), Color.argb(224, 214, 218, 238))
    }

    private fun button(label: String, lit: Boolean = false, action: () -> Unit) = text(label, 5.4f).apply {
        gravity = Gravity.CENTER
        background = box(lit)
        setOnClickListener { action() }
    }

    private fun text(label: String, size: Float) = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(Color.rgb(243, 242, 255))
        includeFontPadding = false
    }

    private fun px(units: Float) = (u * units).roundToInt()
}
