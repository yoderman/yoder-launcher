package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.roundToInt

/**
 * A number pad for typing a frequency. FM is typed with its one decimal and no point, so 935 is 93.5.
 * OK lights once what is typed is a frequency in the band. [tune] is told it in kHz.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class TuneKeypad(context: Context, private val am: Boolean, tune: (Int) -> Unit, close: () -> Unit) :
    FrameLayout(context) {
    private val u = ScreenMetrics(context).u
    private var typed = ""
    private val shown = label("", 8f)
    private val ok = label(context.getString(android.R.string.ok), 4.6f)

    // The frequency typed, or null if the band has no such one.
    private val khz: Int?
        get() {
            val number = typed.toIntOrNull() ?: return null
            return if (am) {
                number.takeIf { it in 530..1710 && it % 10 == 0 }
            } else {
                (number * 100).takeIf { number in 875..1080 }
            }
        }

    init {
        setBackgroundColor(palette.dim)
        isClickable = true
        setOnClickListener { close() }
        val pad = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = ModernSkin.rounded(palette.popup, u * 4)
            setPadding(px(3f), px(3f), px(3f), px(3f))
        }
        pad.addView(shown, LinearLayout.LayoutParams(MATCH_PARENT, px(11f)))
        ok.setOnClickListener {
            khz?.let {
                tune(it)
                close()
            }
        }
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", ""))
        for (row in rows) {
            val line = LinearLayout(context)
            for (key in row) {
                val view = if (key.isEmpty()) ok else label(key, 5.5f).apply { setOnClickListener { press(key) } }
                if (key.isNotEmpty()) view.background = ModernSkin.rounded(palette.pill, u * 2.7f)
                line.addView(view, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { setMargins(px(0.7f), px(0.7f), px(0.7f), px(0.7f)) })
            }
            pad.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, px(12f)))
        }
        addView(pad, LayoutParams(px(60f), WRAP_CONTENT, Gravity.CENTER))
        show()
    }

    private fun press(key: String) {
        typed = if (key == "⌫") typed.dropLast(1) else (typed + key).take(4)
        show()
    }

    private fun show() {
        shown.text = when {
            typed.isEmpty() -> "–"
            am || typed.length < 2 -> typed
            else -> "${typed.dropLast(1)}.${typed.last()}"
        }
        val good = khz != null
        ok.background = ModernSkin.rounded(if (good) palette.accent else palette.pill, u * 2.7f)
        ok.setTextColor(if (good) Color.WHITE else palette.hint)
    }

    private fun label(words: String, size: Float) = AppText(context).apply {
        text = words
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(palette.ink)
        includeFontPadding = false
    }

    private fun px(units: Float) = (u * units).roundToInt()
}
