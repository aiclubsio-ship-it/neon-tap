package com.neontap.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.min

/**
 * Target editor: a draggable crosshair marker plus a SAVE / DELETE / CANCEL bar,
 * shown over whatever app is underneath so the target can be placed precisely.
 */
class TargetManager(
    private val ctx: Context,
    private val wm: WindowManager,
    private val repo: ConfigurationRepository
) {
    private var marker: CrosshairView? = null
    private var bar: LinearLayout? = null
    private var coordText: TextView? = null
    private var buttonId = 0
    private var onDone: (() -> Unit)? = null

    fun isEditing(): Boolean = marker != null

    fun begin(id: Int, done: () -> Unit) {
        end()
        Automation.engine.stopAll()
        buttonId = id
        onDone = done

        val cfg = repo.getButton(id)
        val screen = ScreenUtil.size(ctx)
        val landscape = ScreenUtil.isLandscape(ctx)
        val size = ThemeManager.dp(ctx, 56)
        val usePos = cfg.hasTarget && cfg.targetLandscape == landscape
        val cx = if (usePos) (cfg.targetXFrac * screen[0]).toInt() else screen[0] / 2
        val cy = if (usePos) (cfg.targetYFrac * screen[1]).toInt() else screen[1] / 2

        val m = CrosshairView(ctx)
        val mlp = OverlayUtil.params(size, size)
        mlp.x = cx - size / 2
        mlp.y = cy - size / 2
        m.setOnTouchListener(
            DragTouchListener(
                ctx, wm, m, mlp,
                overflowPx = size / 2,
                onDragging = { updateReadout() },
                onDragEnd = { updateReadout() }
            )
        )

        val b = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ThemeManager.glass(ctx)
            setPadding(ThemeManager.dp(ctx, 10), ThemeManager.dp(ctx, 8), ThemeManager.dp(ctx, 10), ThemeManager.dp(ctx, 8))
        }
        val coords = TextView(ctx).apply {
            textSize = 13f
            setTextColor(ThemeManager.CYAN)
            typeface = ThemeManager.DISPLAY
            setPadding(ThemeManager.dp(ctx, 4), 0, ThemeManager.dp(ctx, 12), 0)
        }
        b.addView(coords)
        val gap = ThemeManager.dp(ctx, 6)
        fun addPill(text: String, style: Int, action: () -> Unit) {
            val p = ThemeManager.pill(ctx, text, style)
            p.setOnClickListener { action() }
            b.addView(p, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = gap })
        }
        addPill("SAVE", ThemeManager.PILL_PRIMARY) { save() }
        if (cfg.hasTarget) addPill("DELETE", ThemeManager.PILL_DANGER) { delete() }
        addPill("CANCEL", ThemeManager.PILL_NORMAL) { end() }

        val blp = OverlayUtil.params(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        blp.x = 0
        blp.y = screen[1] - ThemeManager.dp(ctx, 200)
        // The coordinate text doubles as a drag handle so the bar can be moved off the target.
        coords.setOnTouchListener(DragTouchListener(ctx, wm, b, blp))

        try {
            wm.addView(m, mlp)       // marker first, bar on top so its buttons stay reachable
            wm.addView(b, blp)
        } catch (ex: Exception) {
            Toast.makeText(ctx, "Could not show the target editor (overlay permission?)", Toast.LENGTH_LONG).show()
            try { wm.removeViewImmediate(m) } catch (e2: Exception) { }
            return
        }
        marker = m
        bar = b
        coordText = coords
        b.post {
            blp.x = ((screen[0] - b.width) / 2).coerceAtLeast(0)
            try { wm.updateViewLayout(b, blp) } catch (ex: Exception) { }
            updateReadout()
        }
        m.post { updateReadout() }
    }

    /** True on-screen center of the marker (accounts for any window offsets). */
    private fun readCenter(): IntArray {
        val m = marker ?: return intArrayOf(0, 0)
        val loc = IntArray(2)
        m.getLocationOnScreen(loc)
        return intArrayOf(loc[0] + m.width / 2, loc[1] + m.height / 2)
    }

    private fun updateReadout() {
        val c = readCenter()
        coordText?.text = "BTN $buttonId  X ${c[0]}  Y ${c[1]}"
    }

    private fun save() {
        val c = readCenter()
        val s = ScreenUtil.size(ctx)
        val x = c[0].coerceIn(0, s[0] - 1)
        val y = c[1].coerceIn(0, s[1] - 1)
        val cfg = repo.getButton(buttonId)
        cfg.hasTarget = true
        cfg.targetXFrac = x.toFloat() / s[0]
        cfg.targetYFrac = y.toFloat() / s[1]
        cfg.targetLandscape = ScreenUtil.isLandscape(ctx)
        repo.updateButton(cfg)
        Toast.makeText(ctx, "Target $buttonId saved at ($x, $y)", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun delete() {
        val cfg = repo.getButton(buttonId)
        cfg.hasTarget = false
        repo.updateButton(cfg)
        Toast.makeText(ctx, "Target $buttonId deleted", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun finish() {
        val d = onDone
        end()
        d?.invoke()
    }

    /** Closes the editor without saving. */
    fun cancel() {
        end()
    }

    private fun end() {
        marker?.let {
            try { wm.removeViewImmediate(it) } catch (ex: Exception) { }
        }
        bar?.let {
            try { wm.removeViewImmediate(it) } catch (ex: Exception) { }
        }
        marker = null
        bar = null
        coordText = null
        onDone = null
    }
}

internal class CrosshairView(ctx: Context) : View(ctx) {
    private val density = ctx.resources.displayMetrics.density

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = ThemeManager.CYAN
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x3300F0FF
    }
    private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = ThemeManager.VIOLET
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ThemeManager.MAGENTA
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - ring.strokeWidth
        canvas.drawCircle(cx, cy, r, glow)
        canvas.drawCircle(cx, cy, r, ring)
        val arm = r * 0.55f
        canvas.drawLine(cx - r - 4f * density, cy, cx - arm, cy, cross)
        canvas.drawLine(cx + arm, cy, cx + r + 4f * density, cy, cross)
        canvas.drawLine(cx, cy - r - 4f * density, cx, cy - arm, cross)
        canvas.drawLine(cx, cy + arm, cx, cy + r + 4f * density, cross)
        canvas.drawCircle(cx, cy, 3.5f * density, dot)
    }
}
