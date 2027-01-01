package com.beru.driveline

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/** Designer primitives shared by every screen: glass cards, press
 *  feedback, staggered entrances. All cheap on Android 8.1 Go —
 *  gradients + elevation, no blur, no big bitmaps. */
object Ui {
    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    /** Glass card: diagonal translucent gradient, hairline top stroke. */
    fun glass(c: Context, radiusDp: Int = 24): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            Theme.alpha(Theme.SURFACE_CONTROL, 235),
            Theme.alpha(Theme.SURFACE_RAISED, 245),
            Theme.alpha(Theme.SURFACE, 250))).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(c, radiusDp).toFloat()
            setStroke(dp(c, 1), Theme.alpha(Theme.STROKE_STRONG, 200))
        }

    fun pill(c: Context): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(
            Theme.alpha(Theme.SURFACE_CONTROL, 230),
            Theme.alpha(Theme.SURFACE_RAISED, 240))).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(c, 999).toFloat()
        setStroke(dp(c, 1), Theme.alpha(Theme.STROKE_STRONG, 190))
    }

    fun ripple(c: Context, base: GradientDrawable): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(Theme.alpha(Theme.ACCENT, 70)),
            base, null)

    /** Tactile press: quick scale-down, spring back. Returns false so
     *  click listeners still fire. */
    fun pressable(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.96f)
                    .scaleY(0.96f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(OvershootInterpolator(2.2f)).start()
            }
            false
        }
    }

    /** Staggered fade+rise entrance for a container's children. */
    fun staggerIn(parent: ViewGroup, baseDelay: Long = 0) {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            child.alpha = 0f; child.translationY = 26f
            child.animate().alpha(1f).translationY(0f)
                .setStartDelay(baseDelay + i * 70L).setDuration(480)
                .setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
    }

    fun fadeSlideIn(v: View, delay: Long = 0) {
        v.alpha = 0f; v.translationY = 30f
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay)
            .setDuration(520).setInterpolator(DecelerateInterpolator(1.6f)).start()
    }
}
