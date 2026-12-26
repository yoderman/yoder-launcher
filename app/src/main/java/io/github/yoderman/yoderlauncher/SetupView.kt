package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

/** Setup: so far only General, with Software Update and its steps. */
@SuppressLint("ViewConstructor") // Only ever built in code.
class SetupView(context: Context, private val leave: () -> Unit) : FrameLayout(context) {
    private enum class Step(val title: Int) {
        ROOT(R.string.menu_setup),
        SOFTWARE(R.string.software_update),
        DETAIL(R.string.update_detail),
        TERMS(R.string.update_terms),
    }

    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val bar = TitleBar(context, R.string.menu_setup) { leave() }
    private val split = SplitView(context, listOf(Category(R.string.setup_general, R.drawable.ic_gear)), { open(Step.ROOT) }, ::back)
    private val installing = installScreen()
    private var step = Step.ROOT
    private var found: Release? = null
    private var checking = false
    private var overlay: View? = null

    private val installed = context.packageManager.getPackageInfo(context.packageName, 0)

    init {
        addView(split, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
        addView(installing, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = metrics.barHeight })
        addView(bar, LayoutParams(MATCH_PARENT, metrics.barHeight))
        installing.visibility = GONE
        split.select(0)
        Updater.onNotInstalled = { cancelled ->
            post {
                installing.visibility = GONE
                open(Step.SOFTWARE)
                if (!cancelled) notice(R.string.update_failed)
            }
        }
    }

    /** Back to the top of Setup, unless an install is under way. */
    fun reset() {
        if (installing.visibility != VISIBLE) open(Step.ROOT)
    }

    fun back() {
        when {
            installing.visibility == VISIBLE -> leave()
            step == Step.ROOT -> leave()
            step == Step.SOFTWARE -> open(Step.ROOT)
            else -> open(Step.SOFTWARE)
        }
    }

    private fun open(next: Step) {
        step = next
        dismiss()
        bar.setTitle(next.title)
        split.show(
            when (next) {
                Step.ROOT -> list()
                Step.SOFTWARE -> software()
                Step.DETAIL -> notes(button(R.string.update_ok) { open(Step.TERMS) })
                Step.TERMS -> notes(
                    button(R.string.update_agree) { confirm() },
                    button(R.string.update_disagree) { open(Step.SOFTWARE) },
                )
            },
        )
    }

    private fun list() = column().apply {
        addView(rule())
        addView(text(R.string.software_update, 5f).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(3.7f), 0, 0, 0)
            setOnClickListener { open(Step.SOFTWARE) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, px(12.6f)))
        addView(rule())
    }

    private fun software() = page().apply {
        addView(text(context.getString(R.string.update_model, Build.MODEL), 5f).apply { setPadding(0, 0, 0, px(5f)) })
        addView(tableRow("", context.getString(R.string.update_current), context.getString(R.string.update_new), 3.9f))
        addView(rule())
        val name = context.getString(R.string.app_name)
        val new = found?.let { "v${it.version}" } ?: "–"
        addView(tableRow(name, "v${installed.longVersionCode}", new, 5f).apply { setPadding(0, px(3f), 0, 0) })
        addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        // Model Info and History are in the reference; they do nothing yet.
        addView(buttons(
            button(R.string.update_model_info) {},
            button(R.string.update_history) {},
            if (found == null) {
                button(R.string.update_check, primary = true, ::check)
            } else {
                button(R.string.update_software, primary = true) { open(Step.DETAIL) }
            },
        ))
    }

    private fun check() {
        if (checking) return
        checking = true
        notice(R.string.update_checking, fades = false)
        Updater.latest { result ->
            post {
                checking = false
                if (step != Step.SOFTWARE) return@post
                val release = result.getOrNull()
                when {
                    release == null -> notice(R.string.update_check_failed)
                    release.version <= installed.longVersionCode -> notice(R.string.update_none)
                    else -> {
                        found = release
                        open(Step.SOFTWARE)
                        notice(R.string.update_found)
                    }
                }
            }
        }
    }

    private fun notes(vararg actions: View) = page().apply {
        addView(rule())
        addView(text(found?.notes.orEmpty(), 5f).apply { setPadding(0, px(3.6f), 0, px(3f)) })
        addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        addView(rule())
        addView(buttons(*actions))
    }

    private fun confirm() {
        val release = found ?: return
        val size = String.format(Locale.US, "%.1f MB", release.size / 1_000_000.0)
        dialog(
            context.getString(R.string.update_confirm, size),
            button(R.string.update_yes) {
                dismiss()
                installing.visibility = VISIBLE
                bar.setTitle(R.string.software_update)
                Updater.install(context.applicationContext, release)
            },
            button(R.string.update_no, action = ::dismiss),
        )
    }

    private fun installScreen() = column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(Color.rgb(22, 26, 47))
        isClickable = true
        setPadding(px(4.6f), px(5f), px(4.6f), px(6f))
        addView(text(R.string.update_installing, 5f), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(ProgressBar(context), LinearLayout.LayoutParams(px(9f), px(9f)).apply { topMargin = px(2.6f) })
        addView(View(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        addView(text(R.string.update_keep_on, 5f))
        addView(text(R.string.update_no_usb, 5f).apply { setPadding(0, px(1.8f), 0, px(6f)) })
        addView(rule())
    }

    private fun notice(message: Int, fades: Boolean = true) {
        val shown = dialog(context.getString(message))
        if (fades) postDelayed({ if (overlay === shown) dismiss() }, NOTICE_MILLIS)
    }

    private fun dialog(message: String, vararg actions: View): View {
        dismiss()
        val box = column().apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(240, 9, 12, 20))
                setStroke(1, Color.argb(140, 255, 255, 255))
            }
            setPadding(px(4f), px(4.4f), px(4f), px(3.2f))
            addView(text(message, 5f).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, 0, 0, px(1.2f)) })
            if (actions.isNotEmpty()) addView(buttons(*actions))
        }
        val shade = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(148, 3, 5, 10))
            isClickable = true
            addView(box, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply {
                leftMargin = px(4.5f)
                rightMargin = px(4.5f)
            })
        }
        split.panel.addView(shade, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        overlay = shade
        return shade
    }

    private fun dismiss() {
        overlay?.let(split.panel::removeView)
        overlay = null
    }

    private fun px(units: Float) = (u * units).roundToInt()

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun page() = column().apply { setPadding(px(4.6f), px(3.2f), px(4.6f), px(3f)) }

    private fun rule() = View(context).apply {
        setBackgroundColor(Color.argb(87, 160, 168, 215))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1)
    }

    private fun text(label: Int, size: Float) = text(context.getString(label), size)

    private fun text(label: String, size: Float) = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(Color.rgb(243, 242, 255))
    }

    private fun tableRow(label: String, current: String, new: String, size: Float) = LinearLayout(context).apply {
        addView(text(label, size), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        for ((value, width) in listOf(current to 24f, new to 18f)) {
            addView(text(value, size).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(px(width), WRAP_CONTENT))
        }
    }

    private fun button(label: Int, primary: Boolean = false, action: () -> Unit) = text(label, 4.4f).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(if (primary) Color.argb(158, 126, 142, 203) else Color.argb(26, 255, 255, 255))
            setStroke(1, Color.argb(if (primary) 115 else 77, 255, 255, 255))
        }
        isClickable = true
        setOnClickListener { action() }
    }

    private fun buttons(vararg actions: View) = LinearLayout(context).apply {
        setPadding(0, px(3f), 0, 0)
        actions.forEachIndexed { index, action ->
            addView(action, LinearLayout.LayoutParams(0, px(9.6f), 1f).apply { marginStart = if (index == 0) 0 else px(1.6f) })
        }
    }

    private companion object {
        const val NOTICE_MILLIS = 2500L
    }
}
