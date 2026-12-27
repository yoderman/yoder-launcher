package io.github.yoderman.yoderlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.sign

private const val SLIDE_MILLIS = 250L

/**
 * Pages side by side, one on show. A drag moves them with the finger and a flick turns to the next,
 * even when it starts on something that can be tapped. [onPage] hears of every page turned to.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility") // Only ever built in code.
class Pager(
    context: Context,
    private val pages: List<View>,
    private var page: Int,
    private val onPage: (Int) -> Unit,
) : FrameLayout(context) {
    private val configuration = ViewConfiguration.get(context)
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    init {
        for (view in pages) addView(view, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    fun turnTo(next: Int) {
        val target = next.coerceIn(0, pages.lastIndex)
        if (target != page) {
            page = target
            onPage(target)
        }
        pages.forEachIndexed { index, view ->
            view.animate().translationX((index - page) * width.toFloat())
                .setDuration(if (General.animation(context)) SLIDE_MILLIS else 0).setInterpolator(DecelerateInterpolator())
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        place(0f)
    }

    private fun place(drag: Float) = pages.forEachIndexed { index, view ->
        view.translationX = (index - page) * width + drag
    }

    private fun start(event: MotionEvent) {
        downX = event.x
        downY = event.y
        dragging = false
        velocity?.recycle()
        velocity = VelocityTracker.obtain().apply { addMovement(event) }
    }

    private fun movedSideways(event: MotionEvent): Boolean {
        val across = abs(event.x - downX)
        return across > configuration.scaledTouchSlop && across > abs(event.y - downY)
    }

    // Takes the touch from whatever it started on once it is clearly a sideways drag.
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) start(event)
        if (event.actionMasked == MotionEvent.ACTION_MOVE && movedSideways(event)) dragging = true
        return dragging
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) velocity?.addMovement(event)
        val across = event.x - downX
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (movedSideways(event)) dragging = true
                if (dragging) {
                    // Past either end it gives only a little.
                    val past = (page == 0 && across > 0) || (page == pages.lastIndex && across < 0)
                    place(if (past) across / 4 else across)
                }
            }
            MotionEvent.ACTION_UP -> {
                velocity?.computeCurrentVelocity(1000)
                val speed = velocity?.xVelocity ?: 0f
                val flicked = abs(speed) > configuration.scaledMinimumFlingVelocity * 4
                val step = when {
                    !dragging -> 0
                    flicked -> -sign(speed).toInt()
                    abs(across) > width / 3 -> -sign(across).toInt()
                    else -> 0
                }
                turnTo(page + step)
            }
            MotionEvent.ACTION_CANCEL -> turnTo(page)
        }
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        velocity?.recycle()
        velocity = null
    }
}
