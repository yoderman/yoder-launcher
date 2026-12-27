package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.text.Layout
import android.text.TextPaint
import android.widget.TextView

/**
 * Text in Yoder Sans, the app's font. It is the regular width, and the Narrow one where the text is
 * too wide for its space in regular and Narrow makes it fit. A paragraph too long even for Narrow
 * wraps in regular.
 */
@SuppressLint("ViewConstructor", "AppCompatCustomView") // Only ever built in code; there is no AppCompat.
class AppText(context: Context, medium: Boolean = false) : TextView(context) {
    private val regular = context.resources.getFont(
        if (medium) R.font.yoder_sans_medium else R.font.yoder_sans_regular,
    )
    private val narrow = context.resources.getFont(
        if (medium) R.font.yoder_sans_narrow_medium else R.font.yoder_sans_narrow_regular,
    )

    init {
        typeface = regular
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var fitting = regular
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val room = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
            val trial = TextPaint(paint)
            fun fits() = Layout.getDesiredWidth(text, trial) <= room
            trial.typeface = regular
            if (!fits()) {
                trial.typeface = narrow
                if (fits()) fitting = narrow
            }
        }
        if (typeface != fitting) typeface = fitting
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
