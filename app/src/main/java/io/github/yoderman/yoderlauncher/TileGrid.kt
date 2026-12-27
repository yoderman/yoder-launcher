package io.github.yoderman.yoderlauncher

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.roundToInt

// The pages of tiles, three across and two down, that the Apps and audio source pages share.

private const val COLUMNS = 3
const val TILES_PER_PAGE = COLUMNS * 2
private const val TILE_HEIGHT = 27f // In units.

/** How tall a page of tiles is, in pixels. */
fun tilePageHeight(u: Float) = 2 * (u * TILE_HEIGHT).roundToInt() + (u * 2).roundToInt()

/** One page of tiles. Empty places keep their space. */
fun tileGrid(context: Context, u: Float, tiles: List<View>) = LinearLayout(context).apply {
    fun px(units: Float) = (u * units).roundToInt()
    orientation = LinearLayout.VERTICAL
    for (row in 0 until TILES_PER_PAGE / COLUMNS) {
        val line = LinearLayout(context)
        for (column in 0 until COLUMNS) {
            val tile = tiles.getOrNull(row * COLUMNS + column) ?: View(context)
            line.addView(tile, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply {
                marginStart = px(1f)
                marginEnd = px(1f)
            })
        }
        addView(line, LinearLayout.LayoutParams(MATCH_PARENT, px(TILE_HEIGHT)).apply { if (row > 0) topMargin = px(2f) })
    }
}

/** A picture over a name. The caller gives it its background and what a tap does. */
fun pictureTile(context: Context, u: Float, picture: Drawable, label: String) = LinearLayout(context).apply {
    fun px(units: Float) = (u * units).roundToInt()
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    setPadding(px(1f), 0, px(1f), 0)
    addView(ImageView(context).apply { setImageDrawable(picture) }, LinearLayout.LayoutParams(px(13f), px(13f)))
    addView(AppText(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * 4.4f)
        setTextColor(palette.ink)
        includeFontPadding = false
        gravity = Gravity.CENTER_HORIZONTAL
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(2f) })
}

/** A tile's background; one that is picked is brighter. */
fun tileFace(picked: Boolean) = GradientDrawable().apply {
    setColor(if (picked) palette.accent(170) else palette.accent(70))
}
