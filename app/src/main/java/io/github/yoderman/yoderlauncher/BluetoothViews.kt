package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.roundToInt

// The Bluetooth pages that take the whole width, drawn after the reference's.

private fun Context.words(text: CharSequence, size: Float, u: Float) = AppText(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
    setTextColor(palette.ink)
}

private fun box(fill: Int, edge: Int = 66) = GradientDrawable().apply {
    setColor(fill)
    setStroke(1, palette.veil(edge))
}

private fun Context.hairline() = View(this).apply {
    setBackgroundColor(palette.rule)
    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1)
}

private fun Context.stack() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

/** A button of the kind under the reference's lists. */
fun Context.plate(label: Int, u: Float, action: () -> Unit) = words(getString(label), 4.4f, u).apply {
    gravity = Gravity.CENTER
    background = box(palette.veil(28))
    setOnClickListener { action() }
}

/** A device in a list: its profiles' squares, lit while connected, then its name. */
class DeviceRow(
    val name: String,
    val note: String? = null,
    val links: List<Pair<Int, Boolean>> = emptyList(), // An icon and whether it is lit.
    val pick: () -> Unit,
)

/**
 * A list of devices down the page, with an instruction above and buttons below where there are any,
 * and the back button and scrollbar in their column.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class DeviceList(
    context: Context,
    header: Int?,
    devices: List<DeviceRow>,
    buttons: List<View>,
    scrolledTo: Int,
    onBack: () -> Unit,
) : LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val scroll = ScrollView(context)
    val scrolled get() = scroll.scrollY

    init {
        val row = metrics.rowHeight
        var rows = (metrics.height - metrics.barHeight - metrics.headroom) / row - 1
        if (header != null) rows -= 1
        if (buttons.isNotEmpty()) rows -= 1
        rows = rows.coerceAtLeast(2)

        val list = context.stack()
        list.addView(context.hairline())
        for (device in devices) {
            list.addView(rowView(device), LayoutParams(MATCH_PARENT, row - 1))
            list.addView(context.hairline())
        }
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.addView(list)
        scroll.post { scroll.scrollTo(0, scrolledTo) }

        val body = context.stack().apply {
            setPadding(px(2.7f), metrics.headroom - 1, 0, 0)
            header?.let {
                addView(context.words(context.getString(it), 4.6f, u).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(2.3f), 0, 0, 0)
                }, LayoutParams(MATCH_PARENT, row))
            }
            addView(scroll, LayoutParams(MATCH_PARENT, rows * row + 1))
            if (buttons.isNotEmpty()) {
                val bar = LinearLayout(context)
                buttons.forEachIndexed { index, button ->
                    bar.addView(button, LayoutParams(0, px(9.6f), 1f).apply { marginStart = if (index == 0) 0 else px(1.3f) })
                }
                addView(bar, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(2.5f) })
            }
        }
        addView(body, LayoutParams(0, MATCH_PARENT, 1f))

        val edge = EdgeColumn(context, onBack)
        edge.addView(SplitView.ScrollColumn(context, scroll, u, row), LayoutParams(MATCH_PARENT, (rows - 1).coerceAtLeast(3) * row))
        addView(edge, LayoutParams(edge.baseWidth, MATCH_PARENT))
    }

    private fun rowView(device: DeviceRow) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(1.6f), 0, px(1.6f), 0)
        for ((icon, lit) in device.links) {
            addView(ImageView(context).apply {
                setImageResource(icon)
                setColorFilter(palette.icon)
                if (!lit) imageAlpha = 90
                setBackgroundColor(if (lit) palette.primary else palette.veil(20))
                setPadding(px(1.5f), px(1.3f), px(1.5f), px(1.3f))
            }, LayoutParams(px(7.5f), px(7f)).apply { marginEnd = px(1f) })
        }
        addView(context.words(device.name, 5f, u).apply {
            setSingleLine()
            setPadding(px(2.5f), 0, 0, 0)
        })
        device.note?.let {
            addView(context.words(it, 3.7f, u).apply {
                setTextColor(palette.lit)
                setPadding(px(2.3f), 0, 0, 0)
            })
        }
        setOnClickListener { device.pick() }
    }

    private fun px(units: Float) = (u * units).roundToInt()
}

/** A line of the menu for one device. */
class Choice(val label: CharSequence, val icon: Int? = null, val enabled: Boolean, val pick: () -> Unit)

/** What can be done with a paired phone, with Device Info below. */
@SuppressLint("ViewConstructor")
class DeviceMenu(context: Context, choices: List<Choice>, onInfo: () -> Unit, onBack: () -> Unit) : LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u

    init {
        val row = metrics.rowHeight
        val list = context.stack()
        list.addView(context.hairline())
        for (choice in choices) {
            val line = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(3f), 0, px(2f), 0)
                addView(ImageView(context).apply {
                    choice.icon?.let(::setImageResource)
                    setColorFilter(palette.icon)
                }, LayoutParams(px(5.6f), px(5.6f)).apply { marginEnd = px(4f) })
                addView(context.words(choice.label, 5f, u).apply { setSingleLine() })
                if (choice.enabled) setOnClickListener { choice.pick() } else alpha = 0.38f
            }
            list.addView(line, LayoutParams(MATCH_PARENT, row - 1))
            list.addView(context.hairline())
        }
        list.addView(context.plate(R.string.bt_device_info, u, onInfo), LayoutParams(px(40f), px(9.6f)).apply {
            topMargin = px(4f)
            marginStart = px(7f)
        })
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            setPadding(px(10f), metrics.headroom - 1, px(2f), 0)
            clipToPadding = true
            addView(list)
        }
        addView(scroll, LayoutParams(0, MATCH_PARENT, 1f))
        val edge = EdgeColumn(context, onBack)
        addView(edge, LayoutParams(edge.baseWidth, MATCH_PARENT))
    }

    private fun px(units: Float) = (u * units).roundToInt()
}

/**
 * Add Device: the three steps down the left, and [content] for the one under way below its [caption].
 */
@SuppressLint("ViewConstructor")
class AddSteps(context: Context, step: Int, caption: Int, content: View, onBack: () -> Unit) : LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u

    init {
        val row = metrics.rowHeight
        val steps = context.stack().apply {
            setPadding(px(2.7f), metrics.headroom - 1, 0, 0)
            addView(context.hairline())
            for (number in 1..3) {
                addView(context.words(context.getString(R.string.bt_step, number), 5f, u).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(4.5f), 0, 0, 0)
                    if (number == step) setBackgroundColor(palette.veil(40)) else alpha = 0.38f
                }, LayoutParams(MATCH_PARENT, row - 1))
                addView(context.hairline())
            }
        }
        addView(steps, LayoutParams(px(32f), MATCH_PARENT))
        val body = context.stack().apply {
            setPadding(px(4f), metrics.headroom - 1, px(2f), px(3f))
            addView(context.words(context.getString(caption), 4.6f, u).apply { gravity = Gravity.CENTER }, LayoutParams(MATCH_PARENT, row))
            addView(content, LayoutParams(MATCH_PARENT, 0, 1f))
        }
        addView(body, LayoutParams(0, MATCH_PARENT, 1f))
        val edge = EdgeColumn(context, onBack)
        addView(edge, LayoutParams(edge.baseWidth, MATCH_PARENT))
    }

    private fun px(units: Float) = (u * units).roundToInt()
}

/** The phones found so far, with the button for one that isn't among them. */
@SuppressLint("ViewConstructor")
class FoundPhones(context: Context, found: List<Pair<String, BluetoothDevice>>, onPick: (BluetoothDevice) -> Unit, onMissing: () -> Unit) :
    LinearLayout(context) {
    private val u = ScreenMetrics(context).u
    private val scroll = ScrollView(context)
    val scrolled get() = scroll.scrollY

    fun scrollAt(y: Int) = scroll.post { scroll.scrollTo(0, y) }

    init {
        orientation = VERTICAL
        val row = ScreenMetrics(context).rowHeight
        val list = context.stack()
        list.addView(context.hairline())
        for ((name, device) in found) {
            list.addView(context.words(name, 5f, u).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(2.7f), 0, 0, 0)
                setSingleLine()
                setOnClickListener { onPick(device) }
            }, LayoutParams(MATCH_PARENT, row - 1))
            list.addView(context.hairline())
        }
        scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.addView(list)
        addView(scroll, LayoutParams(MATCH_PARENT, 0, 1f))
        addView(context.plate(R.string.bt_cannot_find, u, onMissing), LayoutParams(px(58f), px(9.6f)).apply {
            topMargin = px(2f)
            gravity = Gravity.CENTER_HORIZONTAL
        })
    }

    private fun px(units: Float) = (u * units).roundToInt()
}

/**
 * The framed picture of steps 2 and 3: [question] above a phone while pairing, or the unit, a tick
 * and the phone once [done]. [note] and a Cancel button go below while there is still waiting to do.
 */
@SuppressLint("ViewConstructor")
class PairingPanel(context: Context, question: CharSequence?, done: Boolean, note: Int?, onCancel: (() -> Unit)?) :
    LinearLayout(context) {
    private val u = ScreenMetrics(context).u

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = GradientDrawable().apply { setStroke(1, palette.rule) }
        setPadding(px(2f), px(2.5f), px(2f), px(2f))
        question?.let {
            addView(context.words(it, 4.7f, u).apply { gravity = Gravity.CENTER })
        }
        addView(Picture(context, done), LayoutParams(MATCH_PARENT, 0, 1f).apply { setMargins(0, px(1.5f), 0, px(1.5f)) })
        note?.let {
            addView(context.words(context.getString(it), 3.9f, u).apply {
                gravity = Gravity.CENTER
                setTextColor(palette.lit)
            })
        }
        onCancel?.let {
            addView(context.plate(R.string.wifi_cancel, u, it), LayoutParams(px(58f), px(8.6f)).apply { topMargin = px(1.5f) })
        }
    }

    private fun px(units: Float) = (u * units).roundToInt()

    private class Picture(context: Context, private val done: Boolean) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.icon
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val tall = minOf(h, w * 0.24f)
            val wide = tall * 0.55f
            val top = (h - tall) / 2
            paint.strokeWidth = tall * 0.045f
            val left = if (done) w * 0.78f else (w - wide) / 2
            canvas.drawRoundRect(RectF(left, top, left + wide, top + tall), tall * 0.09f, tall * 0.09f, paint)
            canvas.drawLine(left + wide * 0.35f, top + tall * 0.11f, left + wide * 0.65f, top + tall * 0.11f, paint)
            if (!done) return
            val y = h / 2
            val unit = RectF(w * 0.07f, y - tall * 0.33f, w * 0.07f + tall, y + tall * 0.33f)
            canvas.drawRoundRect(unit, tall * 0.05f, tall * 0.05f, paint)
            paint.strokeWidth = tall * 0.03f
            val mid = (unit.right + left) / 2
            val gap = (left - unit.right) / 7
            for (dot in listOf(-2.4f, -1.5f, 1.5f, 2.4f)) canvas.drawCircle(mid + dot * gap, y, tall * 0.05f, paint)
            val r = tall * 0.16f
            canvas.drawCircle(mid, y, r, paint)
            canvas.drawLine(mid - r * 0.5f, y, mid - r * 0.1f, y + r * 0.4f, paint)
            canvas.drawLine(mid - r * 0.1f, y + r * 0.4f, mid + r * 0.55f, y - r * 0.35f, paint)
        }
    }
}
