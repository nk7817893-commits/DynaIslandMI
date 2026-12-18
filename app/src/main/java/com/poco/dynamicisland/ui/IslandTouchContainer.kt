package com.poco.dynamicisland.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout
import kotlin.math.abs

class IslandTouchContainer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    interface GestureCallback {
        fun onCompactTap()
        fun onCompactSwipeLeft()
        fun onCompactSwipeRight()
        fun onExpandedSwipeUp()
    }

    var isExpandedMode: Boolean = false
    var gestureCallback: GestureCallback? = null

    private var downX = 0f
    private var downY = 0f
    private var gestureTriggered = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                gestureTriggered = false
                if (!isExpandedMode) {
                    // Compact pill handles tap & horizontal swipe directly
                    return true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (isExpandedMode) {
                    if (dy < -SWIPE_UP_THRESHOLD && abs(dy) > abs(dx)) {
                        gestureTriggered = true
                        return true
                    }
                } else {
                    if (abs(dx) > SWIPE_HORIZONTAL_THRESHOLD && abs(dx) > abs(dy)) {
                        return true
                    }
                }
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                gestureTriggered = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (isExpandedMode && !gestureTriggered && dy < -SWIPE_UP_THRESHOLD && abs(dy) > abs(dx)) {
                    gestureTriggered = true
                    gestureCallback?.onExpandedSwipeUp()
                    return true
                }
                if (!isExpandedMode && !gestureTriggered && abs(dx) > SWIPE_HORIZONTAL_THRESHOLD && abs(dx) > abs(dy)) {
                    gestureTriggered = true
                    if (dx < 0f) {
                        gestureCallback?.onCompactSwipeLeft()
                    } else {
                        gestureCallback?.onCompactSwipeRight()
                    }
                    return true
                }
            }

            MotionEvent.ACTION_UP -> {
                if (!gestureTriggered) {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (isExpandedMode) {
                        if (dy < -SWIPE_UP_THRESHOLD && abs(dy) > abs(dx)) {
                            gestureCallback?.onExpandedSwipeUp()
                        }
                    } else {
                        if (abs(dx) > SWIPE_HORIZONTAL_THRESHOLD && abs(dx) > abs(dy)) {
                            if (dx < 0f) {
                                gestureCallback?.onCompactSwipeLeft()
                            } else {
                                gestureCallback?.onCompactSwipeRight()
                            }
                        } else if (abs(dx) < TAP_SLOP && abs(dy) < TAP_SLOP) {
                            gestureCallback?.onCompactTap()
                        }
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    companion object {
        private const val SWIPE_HORIZONTAL_THRESHOLD = 40f
        private const val SWIPE_UP_THRESHOLD = 35f
        private const val TAP_SLOP = 24f
    }
}
