package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import kotlin.math.roundToInt

/** What the quick control panel asks of the rest of the app. */
interface QuickActions {
    fun devices()

    /** 0 is Auto, 1 Dark and 2 Light. */
    fun theme(choice: Int)

    fun brightness(level: Int): Boolean

    fun screenOff()

    fun close()
}

/**
 * Modern's quick controls, after Toyota's: opened from the clock, with the phone connections, a row of
 * round switches, brightness, day and night, and the screen off. A touch outside it closes it.
 */
@SuppressLint("ViewConstructor", "MissingPermission") // Only ever built in code.
class QuickControls(context: Context, private val actions: QuickActions) : FrameLayout(context) {
    private val u = ScreenMetrics(context).u
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val audio = context.getSystemService(AudioManager::class.java)

    init {
        setBackgroundColor(palette.dim)
        isClickable = true
        setOnClickListener { actions.close() }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true // A touch on the panel is not a touch outside it.
            background = ModernSkin.rounded(palette.popup, u * 4)
            clipToOutline = true
            setPadding(px(3f), px(2.5f), px(3f), px(3f))
        }

        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextClock(context).apply {
            General.apply(this, "EEE, MMM d", "EEE, MMM d")
            look(3.6f, palette.hint)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        top.addView(TextClock(context).apply {
            General.apply(this, "h:mm", "H:mm")
            look(6f, palette.ink)
        })
        panel.addView(top)

        // My devices.
        val devices = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ModernSkin.rounded(palette.pill, u * 2.7f)
            setPadding(px(3f), 0, px(3f), 0)
            setOnClickListener { actions.devices() }
        }
        devices.addView(icon(R.drawable.ic_phone, palette.ink), LinearLayout.LayoutParams(px(6f), px(6f)))
        devices.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(context.getString(R.string.quick_devices), 4.4f, palette.ink))
            addView(label(context.getString(if (bluetooth?.isEnabled == true) R.string.quick_bt_on else R.string.quick_bt_off), 3f, palette.hint))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(3f) })
        panel.addView(devices, LinearLayout.LayoutParams(MATCH_PARENT, px(12f)).apply { topMargin = px(2f) })

        // The round switches.
        val switches = LinearLayout(context)
        switches.addView(toggle(R.drawable.ic_wifi, R.string.setup_wifi, wifi.isWifiEnabled) {
            @Suppress("DEPRECATION") // The replacement can't do this from an ordinary app.
            wifi.setWifiEnabled(it)
        }, share())
        switches.addView(toggle(R.drawable.ic_bluetooth, R.string.setup_bluetooth, bluetooth?.isEnabled == true) {
            @Suppress("DEPRECATION")
            if (it) bluetooth?.enable() else bluetooth?.disable()
        }, share())
        switches.addView(toggle(R.drawable.ic_modern_mute, R.string.quick_mute, audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
            audio.adjustStreamVolume(
                AudioManager.STREAM_MUSIC, if (it) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0,
            )
        }, share())
        panel.addView(switches, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(2.5f) })

        // Brightness, day and night, and the screen off.
        val bottom = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val brightness = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ModernSkin.rounded(palette.pill, u * 2.7f)
            setPadding(px(2f), 0, px(1f), 0)
        }
        brightness.addView(icon(R.drawable.ic_wx_sun, palette.ink), LinearLayout.LayoutParams(px(5f), px(5f)))
        brightness.addView(
            LevelSlider(context, u, Brightness.level(context)) { actions.brightness(it) },
            LinearLayout.LayoutParams(0, MATCH_PARENT, 1f),
        )
        bottom.addView(brightness, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        val themes = LinearLayout(context).apply { background = ModernSkin.rounded(palette.pill, u * 2.7f) }
        val chosen = if (Theme.auto) 0 else if (Theme.dayMode) 2 else 1
        listOf(0, R.drawable.ic_wx_moon, R.drawable.ic_wx_sun).forEachIndexed { index, picture ->
            val on = index == chosen
            val ink = if (on) Color.WHITE else palette.ink
            val key = if (picture == 0) {
                label(context.getString(R.string.value_auto), 3.4f, ink).apply { gravity = Gravity.CENTER }
            } else {
                icon(picture, ink).apply { setPadding(px(1.8f), px(1.8f), px(1.8f), px(1.8f)) }
            }
            if (on) key.background = ModernSkin.rounded(palette.accent, u * 2.7f)
            key.setOnClickListener { actions.theme(index) }
            themes.addView(key, LinearLayout.LayoutParams(px(10f), MATCH_PARENT))
        }
        bottom.addView(themes, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT).apply { marginStart = px(1.5f) })
        bottom.addView(icon(R.drawable.ic_modern_power, palette.ink).apply {
            background = ModernSkin.rounded(palette.pill, u * 2.7f)
            setPadding(px(2.5f), px(2.5f), px(2.5f), px(2.5f))
            contentDescription = context.getString(R.string.row_screen_off)
            setOnClickListener { actions.screenOff() }
        }, LinearLayout.LayoutParams(px(10f), MATCH_PARENT).apply { marginStart = px(1.5f) })
        panel.addView(bottom, LinearLayout.LayoutParams(MATCH_PARENT, px(10f)).apply { topMargin = px(2.5f) })

        addView(panel, LayoutParams(px(96f), WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            topMargin = px(ModernLayout.TOP)
            rightMargin = px(ModernLayout.MARGIN)
        })
    }

    /** A circle lit while its thing is on, with its name under it. Turning on takes a moment, so it lights at once. */
    private fun toggle(picture: Int, name: Int, start: Boolean, set: (Boolean) -> Unit): View {
        var on = start
        val circle = icon(picture, palette.ink).apply { setPadding(px(2.8f), px(2.8f), px(2.8f), px(2.8f)) }
        fun draw() {
            circle.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (on) palette.accent else palette.pill)
            }
            circle.setColorFilter(if (on) Color.WHITE else palette.ink)
        }
        draw()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(circle, LinearLayout.LayoutParams(px(11f), px(11f)))
            addView(label(context.getString(name), 3f, palette.hint))
            setOnClickListener {
                on = !on
                set(on)
                draw()
            }
        }
    }

    private fun share() = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)

    private fun icon(picture: Int, ink: Int) = ImageView(context).apply {
        setImageResource(picture)
        setColorFilter(ink)
    }

    private fun TextClock.look(size: Float, ink: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(ink)
        typeface = resources.getFont(R.font.yoder_sans_regular)
        includeFontPadding = false
    }

    private fun label(words: String, size: Float, ink: Int) = AppText(context).apply {
        text = words
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(ink)
        includeFontPadding = false
        setSingleLine()
    }

    private fun px(units: Float) = (u * units).roundToInt()
}
