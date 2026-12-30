package dev.cast.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.animation.LinearInterpolator

/** Three rings that grow and fade, like a broadcast signal. Draws behind the logo. */
class RingsView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF4F8CFF.toInt()
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2600
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedFraction; invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val max = minOf(width, height) / 2f
        for (i in 0 until 3) {
            val f = (t + i / 3f) % 1f
            paint.alpha = ((1f - f) * 150).toInt()
            c.drawCircle(cx, cy, max * (0.35f + 0.65f * f), paint)
        }
    }
}
