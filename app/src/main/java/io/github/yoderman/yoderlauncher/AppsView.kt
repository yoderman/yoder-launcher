package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import kotlin.concurrent.thread
import kotlin.math.roundToInt

private const val COLUMNS = 3
private const val PAGE = COLUMNS * 2 // Apps on a page.
private const val PREFS = "apps"
private const val CHOSEN = "chosen" // Component names, one to a line, in the order they were added.

/**
 * The Apps page: the apps picked for it, a tap opening one. Its App Catalog button lists everything
 * installed, where a tap adds an app to the page or takes it off again. It starts with none.
 */
@SuppressLint("ViewConstructor") // Only ever built in code.
class AppsView(context: Context, onTitle: () -> Unit) : LinearLayout(context) {
    private class App(val component: ComponentName, val label: String, val icon: Drawable)

    private val metrics = ScreenMetrics(context)
    private val u = metrics.u
    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val bar = TitleBar(context, R.string.menu_apps, onTitle)
    private val categories: CategoryList
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val edge = EdgeColumn(context) { stepBack() }
    private var installed = emptyList<App>() // By name.
    private var catalog = false
    private var page = 0
    private var catalogPage = 0
    private var cutoutLeft = 0

    init {
        orientation = VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(33, 39, 78), Color.rgb(11, 13, 16)),
        )
        isClickable = true // Touches must not fall through to the map.
        addView(bar, LayoutParams(MATCH_PARENT, metrics.barHeight))

        val panes = LinearLayout(context)
        categories = CategoryList(context, listOf(Category(R.string.apps_all, R.drawable.ic_apps))) {}
        panes.addView(categories, LayoutParams((metrics.width * 0.3f).roundToInt(), MATCH_PARENT))
        panes.addView(body, LayoutParams(0, MATCH_PARENT, 1f))
        panes.addView(edge, LayoutParams(edge.baseWidth, MATCH_PARENT))
        addView(panes, LayoutParams(MATCH_PARENT, 0, 1f))

        // The category list keeps clear of a cutout itself; without it, the body has to.
        body.setOnApplyWindowInsetsListener { _, insets ->
            cutoutLeft = insets.displayCutout?.safeInsetLeft ?: 0
            padBody()
            insets
        }
    }

    /** Shows the page itself, from its first apps. */
    fun open() {
        catalog = false
        page = 0
        show()
        refresh()
    }

    /** Reads the installed apps again, as they may have changed. */
    fun refresh() {
        thread(name = "apps") {
            val found = find()
            post {
                installed = found
                show()
            }
        }
    }

    /** Goes back from the catalog to the page, if the catalog is showing. */
    fun stepBack(): Boolean {
        if (!catalog) return false
        catalog = false
        show()
        return true
    }

    private fun find(): List<App> {
        val packages = context.packageManager
        val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packages.queryIntentActivities(launchable, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map {
                App(
                    ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                    it.loadLabel(packages).toString(),
                    it.loadIcon(packages),
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    private fun chosen() = preferences.getString(CHOSEN, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    private fun show() {
        bar.setTitle(if (catalog) R.string.app_catalog else R.string.menu_apps)
        categories.visibility = if (catalog) GONE else VISIBLE
        edge.back.visibility = if (catalog) VISIBLE else INVISIBLE
        padBody()
        body.removeAllViews()

        val apps = if (catalog) {
            installed
        } else {
            val byName = installed.associateBy { it.component.flattenToString() }
            chosen().mapNotNull(byName::get) // An app since removed just doesn't show.
        }
        val pages = apps.chunked(PAGE).map(::grid)
        if (pages.isNotEmpty()) {
            val start = (if (catalog) catalogPage else page).coerceAtMost(pages.lastIndex)
            val inCatalog = catalog
            val paged = PagedView(context, pages, start, 2 * px(TILE_HEIGHT) + px(2f)) {
                if (inCatalog) catalogPage = it else page = it
            }
            body.addView(paged, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = metrics.headroom })
        }
        if (!catalog) {
            body.addView(View(context), LayoutParams(MATCH_PARENT, 0, 1f))
            body.addView(catalogButton(), LayoutParams(WRAP_CONTENT, px(11f)).apply {
                gravity = Gravity.END
                bottomMargin = px(2f)
            })
        }
    }

    private fun padBody() = body.setPadding(if (catalog) cutoutLeft else 0, 0, 0, 0)

    // One page of apps, three across and two down. Empty places keep their space.
    private fun grid(apps: List<App>) = LinearLayout(context).apply {
        orientation = VERTICAL
        for (row in 0 until PAGE / COLUMNS) {
            val line = LinearLayout(context)
            for (column in 0 until COLUMNS) {
                val tile = apps.getOrNull(row * COLUMNS + column)?.let(::tile) ?: View(context)
                line.addView(tile, LayoutParams(0, MATCH_PARENT, 1f).apply {
                    marginStart = px(1f)
                    marginEnd = px(1f)
                })
            }
            addView(line, LayoutParams(MATCH_PARENT, px(TILE_HEIGHT)).apply { if (row > 0) topMargin = px(2f) })
        }
    }

    private fun tile(app: App) = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(px(1f), 0, px(1f), 0)
        addView(ImageView(context).apply { setImageDrawable(app.icon) }, LayoutParams(px(13f), px(13f)))
        addView(words(app.label, 4.4f).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(2f) })
        val name = app.component.flattenToString()
        if (catalog) {
            background = face(name in chosen())
            setOnClickListener {
                val now = chosen()
                val added = name !in now
                val next = if (added) now + name else now - name
                preferences.edit().putString(CHOSEN, next.joinToString("\n")).apply()
                background = face(added)
            }
        } else {
            background = face(false)
            setOnClickListener { launch(app.component) }
        }
    }

    // A tile's background; one that is on the page is brighter and outlined in the catalog.
    private fun face(picked: Boolean) = GradientDrawable().apply {
        setColor(if (picked) Color.argb(170, 126, 142, 203) else Color.argb(70, 126, 142, 203))
        if (picked) setStroke(px(0.5f).coerceAtLeast(2), Color.WHITE)
    }

    private fun catalogButton() = words(context.getString(R.string.app_catalog), 4.8f).apply {
        gravity = Gravity.CENTER
        setPadding(px(4f), 0, px(4f), 0)
        background = face(false)
        setOnClickListener {
            catalog = true
            catalogPage = 0
            show()
        }
    }

    private fun words(label: String, size: Float) = AppText(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u * size)
        setTextColor(Color.rgb(243, 242, 255))
        includeFontPadding = false
    }

    private fun launch(component: ComponentName) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            failed()
        } catch (e: SecurityException) {
            failed()
        }
    }

    private fun failed() = Toast.makeText(context, R.string.app_failed, Toast.LENGTH_SHORT).show()

    private fun px(units: Float) = (u * units).roundToInt()

    private companion object {
        const val TILE_HEIGHT = 27f // In units.
    }
}
