package id.atla5s.fbneo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/** On-screen D-pad, six action buttons, coin, start and menu. Multi-touch. */
class TouchControls(context: Context, private val opacity: Int, private val vibrate: Boolean,
                    private val onInput: (Int) -> Unit, private val onMenu: () -> Unit) : View(context) {
    // bit numbers are libretro joypad ids
    private class Button(val bit: Int, val text: String, var x: Float = 0f, var y: Float = 0f,
                         var halfWidth: Float = 0f, var halfHeight: Float = 0f, val round: Boolean = true)

    private val actions = listOf(
        Button(Y, "1"), Button(X, "2"), Button(L, "3"),
        Button(B, "4"), Button(A, "5"), Button(R, "6"),
    )
    private val coin = Button(SELECT, "COIN", round = false)
    private val start = Button(START, "START", round = false)
    private val menu = Button(MENU, "≡", round = false)
    private val buttons = actions + coin + start + menu

    private var padX = 0f
    private var padY = 0f
    private var padRadius = 0f
    private var mask = 0
    private var menuDown = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        val unit = min(h / 100f, w / 178f)
        padRadius = 23 * unit
        padX = 30 * unit
        padY = h - 31 * unit
        val r = 8.2f * unit
        actions.forEachIndexed { index, button ->
            button.x = w - (48 - 18.5f * (index % 3)) * unit
            button.y = h - (if (index < 3) 40 else 20) * unit
            button.halfWidth = r
            button.halfHeight = r
        }
        listOf(coin to -21f, menu to 0f, start to 21f).forEach { (button, offset) ->
            button.x = w / 2f + offset * unit
            button.y = 8 * unit
            button.halfWidth = (if (button === menu) 6.5f else 10f) * unit
            button.halfHeight = 4.2f * unit
        }
    }

    private fun ink(alpha: Int) = Color.argb(alpha * opacity / 100, 255, 255, 255)

    private fun shape(canvas: Canvas, button: Button, pressed: Boolean) {
        for (outline in listOf(false, true)) {
            paint.style = if (outline) Paint.Style.STROKE else Paint.Style.FILL
            paint.strokeWidth = context.dp(2).toFloat()
            paint.color = ink(if (outline) 200 else if (pressed) 170 else 50)
            if (button.round) canvas.drawCircle(button.x, button.y, button.halfWidth, paint)
            else canvas.drawRoundRect(button.x - button.halfWidth, button.y - button.halfHeight,
                button.x + button.halfWidth, button.y + button.halfHeight,
                button.halfHeight, button.halfHeight, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = ink(255)
        paint.textSize = button.halfHeight * (if (button.round) 0.9f else 1.05f)
        canvas.drawText(button.text, button.x, button.y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    override fun onDraw(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = ink(30)
        canvas.drawCircle(padX, padY, padRadius, paint)
        paint.style = Paint.Style.STROKE
        paint.color = ink(170)
        canvas.drawCircle(padX, padY, padRadius, paint)
        paint.style = Paint.Style.FILL
        val directions = listOf(Triple(UP, 0f, -1f), Triple(DOWN, 0f, 1f), Triple(LEFT, -1f, 0f), Triple(RIGHT, 1f, 0f))
        for ((bit, dx, dy) in directions) {
            paint.color = ink(if (mask and (1 shl bit) != 0) 255 else 110)
            canvas.drawCircle(padX + dx * padRadius * 0.64f, padY + dy * padRadius * 0.64f, padRadius * 0.17f, paint)
        }
        buttons.forEach { shape(canvas, it, if (it === menu) menuDown else mask and (1 shl it.bit) != 0) }
    }

    /** Eight directions from the angle, with a dead zone in the middle. */
    private fun direction(x: Float, y: Float): Int {
        val dx = x - padX
        val dy = y - padY
        val distance = hypot(dx, dy)
        if (distance > padRadius * 1.35f || distance < padRadius * 0.16f) return 0
        val sector = Math.floorMod(Math.round(atan2(dy, dx) / (Math.PI / 4)).toInt(), 8)
        val right = 1 shl RIGHT
        val left = 1 shl LEFT
        val up = 1 shl UP
        val down = 1 shl DOWN
        return intArrayOf(right, right or down, down, left or down, left, left or up, up, right or up)[sector]
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        var next = 0
        var onMenuButton = false
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            for (i in 0 until event.pointerCount) {
                if (action == MotionEvent.ACTION_POINTER_UP && i == event.actionIndex) continue
                val x = event.getX(i)
                val y = event.getY(i)
                next = next or direction(x, y)
                for (button in buttons) {
                    // touch area is a little larger than the drawing
                    if (kotlin.math.abs(x - button.x) <= button.halfWidth * 1.15f &&
                        kotlin.math.abs(y - button.y) <= button.halfHeight * 1.2f) {
                        if (button === menu) onMenuButton = true else next = next or (1 shl button.bit)
                    }
                }
            }
        }
        if (vibrate && next and mask.inv() != 0) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val openMenu = menuDown && action == MotionEvent.ACTION_UP
        menuDown = onMenuButton
        if (next != mask) {
            mask = next
            onInput(mask)
        }
        invalidate()
        if (openMenu) onMenu()
        return true
    }

    fun release() {
        mask = 0
        menuDown = false
        onInput(0)
        invalidate()
    }

    private companion object {
        const val B = 0
        const val Y = 1
        const val SELECT = 2
        const val START = 3
        const val UP = 4
        const val DOWN = 5
        const val LEFT = 6
        const val RIGHT = 7
        const val A = 8
        const val X = 9
        const val L = 10
        const val R = 11
        const val MENU = 31
    }
}
