package com.neontap.app

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs

object ScreenUtil {
    /** Full physical display size in the current orientation: [width, height]. */
    @Suppress("DEPRECATION")
    fun size(ctx: Context): IntArray {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            intArrayOf(b.width(), b.height())
        } else {
            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            intArrayOf(dm.widthPixels, dm.heightPixels)
        }
    }

    fun isLandscape(ctx: Context): Boolean {
        val s = size(ctx)
        return s[0] > s[1]
    }
}

object OverlayUtil {
    /**
     * Overlay window positioned in full-screen coordinates (top-left origin).
     *
     * Every NEON TAP window is sized to its own content (a button, the panel, the target marker),
     * never to the screen, so Android only routes touches to it that land inside its bounds.
     *
     * Flag rationale:
     *  - FLAG_NOT_FOCUSABLE      : the window never takes key focus, so the game keeps its keyboard/IME.
     *  - FLAG_NOT_TOUCH_MODAL    : touches OUTSIDE the window bounds go to the app underneath.
     *  - FLAG_SPLIT_TOUCH        : a finger on the overlay and another finger on the game are delivered
     *                              to their own windows at the same time (instead of the first window
     *                              claiming every pointer of the gesture).
     *  - FLAG_NOT_TOUCHABLE is deliberately NOT used: it would make the buttons unable to receive touches.
     *    (On Android 12+ a non-touchable window above an app also blocks touches to that app unless its
     *    alpha is <= 0.8, so a full-screen "decorative" window would be harmful, not helpful.)
     */
    fun params(w: Int, h: Int): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        val lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return lp
    }
}

/**
 * Drags an overlay window. Handles DOWN / MOVE / UP / CANCEL; a touch that never exceeds
 * the touch slop is reported as a tap (onTap), anything else as a drag.
 */
class DragTouchListener(
    private val ctx: Context,
    private val wm: WindowManager,
    private val windowView: View,
    private val lp: WindowManager.LayoutParams,
    private val overflowPx: Int = 0,
    private val onTap: (() -> Unit)? = null,
    private val onDragging: (() -> Unit)? = null,
    private val onDragEnd: (() -> Unit)? = null
) : View.OnTouchListener {

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = e.rawX
                downRawY = e.rawY
                startX = lp.x
                startY = lp.y
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downRawX
                val dy = e.rawY - downRawY
                if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                if (dragging) {
                    val s = ScreenUtil.size(ctx)
                    val maxX = maxOf(-overflowPx, s[0] - windowView.width + overflowPx)
                    val maxY = maxOf(-overflowPx, s[1] - windowView.height + overflowPx)
                    lp.x = (startX + dx).toInt().coerceIn(-overflowPx, maxX)
                    lp.y = (startY + dy).toInt().coerceIn(-overflowPx, maxY)
                    try {
                        wm.updateViewLayout(windowView, lp)
                    } catch (ex: Exception) {
                        // window already removed
                    }
                    onDragging?.invoke()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) onDragEnd?.invoke() else onTap?.invoke()
                dragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) onDragEnd?.invoke()
                dragging = false
                return true
            }
        }
        return false
    }
}
