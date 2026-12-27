package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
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
import kotlin.math.roundToInt

// The Wi-Fi pages that take the whole width: the network list, the keyboard and the connecting screen.

private val INK get() = palette.ink
private val ACCENT get() = palette.lit
private val LINE get() = palette.rule

private fun Context.label(text: String, size: Float, u: Float) = AppText(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
    setTextColor(INK)
}

private fun face(fill: Int, edge: Int = 66) = GradientDrawable().apply {
    setColor(fill)
    setStroke(1, palette.veil(edge))
}

private val PLAIN get() = palette.veil(28)
private val PRIMARY get() = palette.primary

/**
 * The networks in range, four rows to a screen, with a scrollbar under the back button and two
 * buttons below. [choosing] lights the Details button.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class NetworkList(
    context: Context,
    networks: List<Network>,
    joined: String?,
    choosing: Boolean,
    scrolledTo: Int,
    onBack: () -> Unit,
    private val onPick: (Network) -> Unit,
    onAdd: () -> Unit,
    onDetails: () -> Unit,
    onRefresh: () -> Unit,
) : LinearLayout(context) {
    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val scroll = ScrollView(context)
    val scrolled get() = scroll.scrollY

    init {
        val row = metrics.rowHeight
        val rows = ((metrics.height - metrics.barHeight - metrics.headroom) / row - 2).coerceAtLeast(2)

        val list = column()
        list.addView(rule())
        for (network in networks) {
            list.addView(rowView(network, network.name == joined), LayoutParams(MATCH_PARENT, row - 1))
            list.addView(rule())
        }
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.addView(list)
        scroll.post { scroll.scrollTo(0, scrolledTo) }

        val buttons = LinearLayout(context).apply {
            addView(button(R.string.wifi_add, false, onAdd), LayoutParams(0, px(9.6f), 1f))
            addView(button(R.string.wifi_refresh, false, onRefresh), LayoutParams(0, px(9.6f), 1f).apply {
                marginStart = px(1.3f)
            })
            addView(button(R.string.wifi_details, choosing, onDetails), LayoutParams(0, px(9.6f), 1f).apply {
                marginStart = px(1.3f)
            })
        }
        val body = column().apply {
            setPadding(px(2.7f), metrics.headroom - 1, 0, 0)
            addView(scroll, LayoutParams(MATCH_PARENT, rows * row + 1))
            addView(buttons, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(5.5f) })
        }
        addView(body, LayoutParams(0, MATCH_PARENT, 1f))

        val edge = EdgeColumn(context, onBack)
        edge.addView(SplitView.ScrollColumn(context, scroll, u, row), LayoutParams(MATCH_PARENT, (rows - 1) * row))
        addView(edge, LayoutParams(edge.baseWidth, MATCH_PARENT))
    }

    private fun rowView(network: Network, joined: Boolean) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(9.3f), 0, px(1.6f), 0)
        val name = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(context.label(network.name, 5f, u).apply { setSingleLine() })
            if (joined) {
                addView(context.label(context.getString(R.string.wifi_connected), 3.7f, u).apply {
                    setTextColor(ACCENT)
                    setPadding(px(2.3f), 0, 0, 0)
                })
            }
        }
        addView(name, LayoutParams(0, WRAP_CONTENT, 1f))
        addView(ImageView(context).apply {
            if (network.security != Security.OPEN) setImageResource(R.drawable.ic_lock)
            setColorFilter(palette.icon)
        }, LayoutParams(px(4.7f), px(4.7f)).apply { marginEnd = px(3f) })
        addView(Signal(context, network.level), LayoutParams(px(6.7f), px(6.7f)))
        setOnClickListener { onPick(network) }
    }

    private fun button(label: Int, lit: Boolean, action: () -> Unit) = context.label(context.getString(label), 4.4f, u).apply {
        gravity = Gravity.CENTER
        background = face(if (lit) PRIMARY else PLAIN)
        setOnClickListener { action() }
    }

    private fun rule() = View(context).apply {
        setBackgroundColor(LINE)
        layoutParams = LayoutParams(MATCH_PARENT, 1)
    }

    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }

    private fun px(units: Float) = (u * units).roundToInt()

    /** The fan of arcs, with those past the strength dimmed. */
    @SuppressLint("ViewConstructor")
    private class Signal(context: Context, private val level: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.icon
            strokeCap = Paint.Cap.ROUND
        }

        override fun onDraw(canvas: Canvas) {
            val s = width / 24f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.2f * s
            // Outer to inner, as circles about the dot at the foot.
            for ((index, radius) in listOf(13f, 9f, 5f).withIndex()) {
                paint.alpha = if (3 - index <= level) 255 else 70
                val box = RectF((12 - radius) * s, (19.4f - radius) * s, (12 + radius) * s, (19.4f + radius) * s)
                canvas.drawArc(box, 228f, 84f, false, paint)
            }
            paint.alpha = 255
            paint.style = Paint.Style.FILL
            canvas.drawCircle(12 * s, 19.4f * s, 1.4f * s, paint)
        }
    }
}

/**
 * The on-screen keyboard, laid out as in the reference. It opens on capitals; the arrow key switches
 * to small letters and "Change type" to punctuation. A [secret] entry shows as asterisks.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class Keyboard(
    context: Context,
    private val hint: String,
    private val secret: Boolean,
    private val longEnough: (String) -> Boolean,
    onBack: () -> Unit,
    private val onDone: (String) -> Unit,
) : LinearLayout(context) {
    private val u = ScreenMetrics(context).u
    private var typed = ""
    private var cursor = 0
    private var capitals = true
    private var symbols = false

    private val entry = context.label("", 4.5f, u).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = face(palette.field, 102)
        setPadding(px(2.7f), 0, px(2.7f), 0)
        setSingleLine()
    }
    private val eraseKey = key("←", 5.5f) { erase() }
    private val leftKey = key("<") { move(-1) }
    private val rightKey = key(">") { move(1) }
    private val keys = LinearLayout(context).apply { orientation = VERTICAL }
    private val doneKey = key(context.getString(R.string.update_ok)) { if (longEnough(typed)) onDone(typed) }

    init {
        orientation = VERTICAL
        setPadding(px(2.7f), px(2.7f), px(2.7f), 0)
        val top = LinearLayout(context).apply {
            setPadding(px(10.3f), 0, 0, 0)
            addView(entry, LayoutParams(0, MATCH_PARENT, 5f))
            addView(eraseKey, LayoutParams(px(12.6f), MATCH_PARENT).apply { marginStart = px(2f) })
            addView(View(context), LayoutParams(0, MATCH_PARENT, 2f))
            addView(leftKey, LayoutParams(px(11f), MATCH_PARENT))
            addView(rightKey, LayoutParams(px(11f), MATCH_PARENT).apply { marginStart = px(0.7f) })
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_back)
                setBackgroundColor(palette.button)
                setPadding(0, px(0.5f), 0, px(0.5f))
                setOnClickListener { onBack() }
            }, LayoutParams(px(15f), MATCH_PARENT).apply { marginStart = px(0.7f) })
        }
        addView(top, LayoutParams(MATCH_PARENT, px(11f)))
        addView(keys, LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = px(2.3f) })
        layKeys()
        show()
    }

    private fun layKeys() {
        keys.removeAllViews()
        if (symbols) {
            // Every ASCII mark, in order.
            keys.addView(line("!\"#$%&'()*"))
            keys.addView(line("+,-./:;<=>"))
            keys.addView(line("?@[\\]^_`{", 0.5f))
            keys.addView(line("|}~", 3.5f))
        } else {
            val (top, middle, bottom) = LAYOUTS[General.keyboard(context)]
            keys.addView(line("1234567890"))
            keys.addView(line(cased(top)))
            keys.addView(line(cased(middle), 0.5f))
            keys.addView(line(cased(bottom), before = key("⇩") {
                capitals = !capitals
                layKeys()
            }.apply { if (!capitals) background = face(PRIMARY) }, after = 1f))
        }
        val bottom = LinearLayout(context)
        fun add(view: View, weight: Float) = bottom.addView(view, LayoutParams(0, MATCH_PARENT, weight).apply {
            marginStart = px(0.7f)
        })
        (doneKey.parent as? LinearLayout)?.removeView(doneKey)
        add(key(context.getString(R.string.wifi_change_type), 4.6f) {
            symbols = !symbols
            layKeys()
        }, 22f)
        add(context.label(if (symbols) "#+=" else "ABC", 5f, u).apply { gravity = Gravity.CENTER }, 12f)
        add(View(context), 1f)
        add(key(context.getString(R.string.wifi_space), 4.6f) { type(' ') }, 26f)
        add(View(context), 16f)
        add(doneKey, 22f)
        keys.addView(bottom, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    private fun cased(letters: String) = if (capitals) letters else letters.lowercase()

    /** A row of ten places: [chars], shifted right by [indent] places, with an optional key before them. */
    private fun line(chars: String, indent: Float = 0f, before: View? = null, after: Float? = null) =
        LinearLayout(context).apply {
            fun place(view: View, weight: Float) = addView(view, LayoutParams(0, MATCH_PARENT, weight).apply {
                marginStart = px(0.7f)
                bottomMargin = px(0.7f)
            })
            if (indent > 0) place(View(context), indent)
            before?.let { place(it, 1f) }
            for (char in chars) place(key(char.toString(), 5.3f) { type(char) }, 1f)
            val rest = after ?: (10 - indent - chars.length)
            if (rest > 0) place(View(context), rest)
            layoutParams = LayoutParams(MATCH_PARENT, 0, 1f)
        }

    private fun type(char: Char) {
        if (typed.length >= MOST) return
        typed = typed.substring(0, cursor) + char + typed.substring(cursor)
        cursor++
        show()
    }

    private fun erase() {
        if (cursor == 0) return
        typed = typed.removeRange(cursor - 1, cursor)
        cursor--
        show()
    }

    private fun move(by: Int) {
        cursor = (cursor + by).coerceIn(0, typed.length)
        show()
    }

    private fun show() {
        val shown = if (secret) "*".repeat(typed.length) else typed
        entry.text = when {
            typed.isEmpty() -> hint
            cursor == typed.length -> shown
            else -> shown.substring(0, cursor) + "|" + shown.substring(cursor)
        }
        entry.setTextColor(if (typed.isEmpty()) palette.hint else INK)
        eraseKey.alpha = if (cursor > 0) 1f else DIM
        leftKey.alpha = if (cursor > 0) 1f else DIM
        rightKey.alpha = if (cursor < typed.length) 1f else DIM
        val ready = longEnough(typed)
        doneKey.background = face(if (ready) PRIMARY else PLAIN)
        doneKey.alpha = if (ready) 1f else DIM
    }

    private fun key(text: String, size: Float = 5.3f, action: () -> Unit) = context.label(text, size, u).apply {
        gravity = Gravity.CENTER
        background = face(PLAIN)
        includeFontPadding = false
        isClickable = true
        setOnClickListener { action() }
    }

    private fun px(units: Float) = (u * units).roundToInt()

    private companion object {
        const val DIM = 0.4f
        const val MOST = 64

        /** The letters of each row, for Setup's QWERTY, QWERTZ and ABC. */
        val LAYOUTS = listOf(
            Triple("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM-"),
            Triple("QWERTZUIOP", "ASDFGHJKL", "YXCVBNM-"),
            Triple("ABCDEFGHIJ", "KLMNOPQRS", "TUVWXYZ-"),
        )
    }
}

/** "Now connecting", with dots running from the device to the network, and Cancel. */
@SuppressLint("ViewConstructor") // Only ever built in code.
class Connecting(context: Context, name: String, onCancel: () -> Unit) : FrameLayout(context) {
    private val u = ScreenMetrics(context).u
    private val dots = Dots(context)
    private val step = context.label("", 5f, u).apply { gravity = Gravity.CENTER }

    init {
        val page = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, px(5.5f), 0, 0)
            for (line in listOf(context.getString(R.string.wifi_now_connecting), name)) {
                addView(context.label(line, 5f, u).apply { gravity = Gravity.CENTER })
            }
            addView(dots, LinearLayout.LayoutParams(px(60f), px(13f)).apply { topMargin = px(8f) })
            addView(step, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4f) })
            addView(context.label(context.getString(R.string.wifi_cancel), 4.4f, u).apply {
                gravity = Gravity.CENTER
                background = face(PLAIN)
                setOnClickListener { onCancel() }
            }, LinearLayout.LayoutParams(px(73f), px(9.6f)).apply { topMargin = px(6f) })
        }
        addView(page, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    fun tick(status: Int) {
        step.setText(status)
        dots.lit = (dots.lit + 1) % 6
        dots.invalidate()
    }

    fun succeed() {
        dots.lit = 5
        dots.invalidate()
        addView(context.label(context.getString(R.string.wifi_success), 5.3f, u).apply {
            gravity = Gravity.CENTER
            background = face(faded(palette.popup, 240), 102)
            isClickable = true
        }, LayoutParams(MATCH_PARENT, px(16.6f), Gravity.TOP).apply { topMargin = px(25f) })
    }

    private fun px(units: Float) = (u * units).roundToInt()

    /** The device, five dots and the network. */
    private class Dots(context: Context) : View(context) {
        var lit = 0
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.icon
            strokeCap = Paint.Cap.ROUND
        }
        private val network = context.getDrawable(R.drawable.ic_wifi)!!.mutate().apply { setTint(palette.icon) }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = h * 0.065f
            canvas.drawRoundRect(RectF(0f, h * 0.2f, h * 1.04f, h * 0.84f), h * 0.04f, h * 0.04f, paint)
            paint.strokeWidth = h * 0.04f
            for (dot in 0 until 5) {
                paint.style = if (dot < lit) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
                canvas.drawCircle(w * 0.35f + dot * w * 0.075f, h * 0.52f, h * 0.055f, paint)
            }
            network.setBounds((w - h).roundToInt(), 0, width, height)
            network.draw(canvas)
        }
    }
}
