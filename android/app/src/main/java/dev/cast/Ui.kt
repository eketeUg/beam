package dev.cast

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Beam look: dark navy, soft cards, blue accent (like Android TV). */
object Ui {
    const val BG = 0xFF0B1020.toInt()
    const val CARD = 0xFF161D33.toInt()
    const val CARD_HI = 0xFF222E52.toInt()
    const val ACCENT = 0xFF4F8CFF.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val MUTED = 0xFF9AA6C4.toInt()
    const val DANGER = 0xFFFF5C6C.toInt()
    const val OK = 0xFF3DDC97.toInt()

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun round(c: Context, color: Int, radiusDp: Int = 20) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(c, radiusDp).toFloat()
    }

    fun text(c: Context, s: String, sp: Float, color: Int = TEXT, bold: Boolean = false) =
        TextView(c).apply {
            text = s; textSize = sp; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    fun button(c: Context, label: String, fill: Int = CARD_HI, color: Int = TEXT, onClick: () -> Unit) =
        Button(c).apply {
            text = label; isAllCaps = false; textSize = 16f; setTextColor(color)
            background = round(c, fill, 16)
            stateListAnimator = null
            minHeight = dp(c, 52)
            setPadding(dp(c, 16), 0, dp(c, 16), 0)
            setOnClickListener { onClick() }
            // Small press effect.
            setOnTouchListener { v, e ->
                when (e.action) {
                    android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }
                false
            }
        }

    fun card(c: Context, fill: Int = CARD) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = round(c, fill, 20)
        setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 16))
    }

    fun lp(c: Context, topDp: Int = 0, w: Int = LinearLayout.LayoutParams.MATCH_PARENT, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT, weight).apply { topMargin = dp(c, topDp) }

    fun center(v: View) = v.also { (it as? TextView)?.gravity = Gravity.CENTER }

    /** Show or hide with a short fade. */
    fun fadeTo(v: View, visible: Boolean) {
        if (visible && v.visibility != View.VISIBLE) {
            v.alpha = 0f; v.visibility = View.VISIBLE
            v.animate().alpha(1f).setDuration(300).start()
        } else if (!visible && v.visibility == View.VISIBLE) {
            v.animate().alpha(0f).setDuration(200).withEndAction { v.visibility = View.GONE }.start()
        }
    }
}
