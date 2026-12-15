package com.neontap.app

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.widget.TextView

/** Neon design system: colors, gradient drawables, pill buttons. */
object ThemeManager {
    val BLACK = 0xFF05060A.toInt()
    val CHARCOAL = 0xFF0D0F17.toInt()
    val MIDNIGHT = 0xFF0A1026.toInt()
    val CYAN = 0xFF00F0FF.toInt()
    val BLUE = 0xFF2D6BFF.toInt()
    val VIOLET = 0xFF9D4DFF.toInt()
    val MAGENTA = 0xFFFF2BD6.toInt()
    val TEXT = 0xFFE8F4FF.toInt()
    val MUTED = 0xFF8A93A8.toInt()
    val GOOD = 0xFF35FFA0.toInt()
    val WARN = 0xFFFFB020.toInt()
    val BAD = 0xFFFF4D6A.toInt()

    val DISPLAY: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)

    const val PILL_NORMAL = 0
    const val PILL_PRIMARY = 1
    const val PILL_DANGER = 2
    const val PILL_SELECTED = 3

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
    fun dp(ctx: Context, v: Int): Int = dp(ctx, v.toFloat())

    fun appBackground(): Drawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(BLACK, MIDNIGHT, BLACK))

    /** Rounded box with a cyan->violet gradient border. */
    fun gradientBox(ctx: Context, radiusDp: Float, fill: Int, borderDp: Float = 1.5f, borderAlpha: Int = 255): Drawable {
        val r = dp(ctx, radiusDp).toFloat()
        val b = dp(ctx, borderDp)
        val outer = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(CYAN, VIOLET)).apply {
            cornerRadius = r
            alpha = borderAlpha
        }
        val inner = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = maxOf(0f, r - b)
        }
        val ld = LayerDrawable(arrayOf<Drawable>(outer, inner))
        ld.setLayerInset(1, b, b, b, b)
        return ld
    }

    /** Dark glass panel. */
    fun glass(ctx: Context, radiusDp: Float = 18f): Drawable =
        gradientBox(ctx, radiusDp, 0xEE0D1019.toInt(), 1.2f, 160)

    fun chip(ctx: Context, selected: Boolean): Drawable =
        if (selected) {
            GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF00C2D1.toInt(), 0xFF7B3FE4.toInt())
            ).apply { cornerRadius = dp(ctx, 12).toFloat() }
        } else {
            gradientBox(ctx, 12f, CHARCOAL, 1f, 110)
        }

    fun primary(ctx: Context, danger: Boolean): Drawable {
        val colors = if (danger) {
            intArrayOf(0xFFFF2B6A.toInt(), 0xFFB0188F.toInt())
        } else {
            intArrayOf(0xFF00C9D8.toInt(), 0xFF8238F0.toInt())
        }
        return GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
            cornerRadius = dp(ctx, 14).toFloat()
        }
    }

    /** Floating round button: soft glow, gradient ring, dark core. */
    fun orb(ctx: Context, active: Boolean, warn: Boolean): Drawable {
        val glow = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(
                if (warn) 0x33FFB020
                else if (active) 0x6600F0FF
                else 0x2200F0FF
            )
        }
        val ringColors = if (warn) intArrayOf(WARN, 0xFFFF7A1A.toInt()) else intArrayOf(CYAN, VIOLET)
        val ring = GradientDrawable(GradientDrawable.Orientation.TL_BR, ringColors).apply {
            shape = GradientDrawable.OVAL
        }
        val core = if (active) {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B8798.toInt(), 0xFF5A2BB0.toInt())
            ).apply { shape = GradientDrawable.OVAL }
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xF2101420.toInt())
            }
        }
        val ld = LayerDrawable(arrayOf<Drawable>(glow, ring, core))
        ld.setLayerInset(1, dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3))
        ld.setLayerInset(2, dp(ctx, 5), dp(ctx, 5), dp(ctx, 5), dp(ctx, 5))
        return ld
    }

    fun dot(color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    fun pill(ctx: Context, text: String, style: Int = PILL_NORMAL): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 12f
        typeface = DISPLAY
        letterSpacing = 0.06f
        gravity = Gravity.CENTER
        setTextColor(if (style == PILL_SELECTED) 0xFF001418.toInt() else TEXT)
        setPadding(dp(ctx, 12), dp(ctx, 9), dp(ctx, 12), dp(ctx, 9))
        background = when (style) {
            PILL_PRIMARY -> primary(ctx, false)
            PILL_DANGER -> primary(ctx, true)
            PILL_SELECTED -> chip(ctx, true)
            else -> chip(ctx, false)
        }
    }
}
