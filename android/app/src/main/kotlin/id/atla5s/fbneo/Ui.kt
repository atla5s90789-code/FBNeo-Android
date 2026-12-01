package id.atla5s.fbneo

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (stroke > 0) setStroke(stroke, strokeColor)
}

fun Context.label(text: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) =
    TextView(this).also {
        it.text = text
        it.textSize = size
        it.setTextColor(color)
        if (bold) it.typeface = Skins.get().font
    }

/** A focusable pill button; white when focused or pressed. */
fun Context.pill(text: String, primary: Boolean = false, onClick: () -> Unit): TextView {
    val view = label(text, 15f, bold = true)
    view.setPadding(dp(26), dp(10), dp(26), dp(10))
    view.isFocusable = true
    view.isClickable = true
    val skin = Skins.get()
    fun style(active: Boolean) {
        val fill = if (active || primary) skin.accent else Color.argb(40, 255, 255, 255)
        view.background = rounded(fill, dp(minOf(24, skin.cardRadius * 2)).toFloat())
        view.setTextColor(if (active || primary) skin.accentText else skin.text)
    }
    style(false)
    view.setOnFocusChangeListener { _, focused -> style(focused) }
    view.setOnClickListener { onClick() }
    return view
}

@Suppress("DEPRECATION")
fun Activity.hideSystemBars() {
    window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or
        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
}
