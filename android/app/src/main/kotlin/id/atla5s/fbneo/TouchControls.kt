package id.atla5s.fbneo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.hypot

/** On-screen D-pad, six action buttons, coin, start and menu. Multi-touch, movable, resizable. */
class TouchControls(
    context: Context, private val store: Store,
    private val onInput: (Int) -> Unit, private val onMenu: () -> Unit, private val onRewind: () -> Unit,
) : View(context) {
    private val vibration = Vibration(context)
    private var rewindDown = false

    /** Hidden while a physical controller is used; the next touch brings the buttons back. */
    var hiddenForGamepad = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private var layout: ControlLayout? = null
    private var mask = 0
    private var menuDown = false

    /** In edit mode touches move controls instead of pressing them. */
    var editing = false
        set(value) {
            if (field == value) return
            if (!value) save()
            release()
            field = value
            selected = null
            invalidate()
        }
    private var selected: Control? = null
    private var dragX = 0f
    private var dragY = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val dashes = DashPathEffect(floatArrayOf(14f, 10f), 0f)

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        if (w == 0 || h == 0) return
        // keep unfinished edits of the previous orientation
        if (editing) save()
        selected = null
        layout = ControlLayout(w.toFloat(), h.toFloat()).also { it.apply(store.padLayout(it.portrait)) }
    }

    private fun save() {
        layout?.let { store.setPadLayout(it.portrait, it.encode()) }
    }

    fun resizeSelected(delta: Float) {
        val current = layout ?: return
        val targets = selected?.let(::listOf) ?: current.controls  // nothing picked: all of them
        targets.forEach { current.resize(it, delta) }
        invalidate()
    }

    fun resetLayout() {
        val current = layout ?: return
        layout = ControlLayout(width.toFloat(), height.toFloat())
        selected = null
        store.setPadLayout(current.portrait, null)
        invalidate()
    }

    // ---- drawing ----

    private fun alpha(value: Int) = value * (if (editing) 100 else store.buttonOpacity) / 100

    private fun tint(color: Int, value: Int) =
        Color.argb(alpha(value), Color.red(color), Color.green(color), Color.blue(color))

    private fun colorOf(id: String) = when (id) {
        "b1", "b4" -> Color.rgb(235, 52, 52)
        "b2", "b5" -> Color.rgb(250, 190, 30)
        "b3", "b6" -> Color.rgb(40, 130, 240)
        ControlLayout.START -> Color.rgb(40, 190, 90)
        ControlLayout.COIN -> Color.rgb(250, 140, 20)
        else -> Color.rgb(90, 96, 120)
    }

    private fun outline(canvas: Canvas, control: Control, grow: Float = 0f) {
        val w = control.halfWidth + grow
        val h = control.halfHeight + grow
        if (control.round) canvas.drawCircle(control.x, control.y, w, paint)
        else canvas.drawRoundRect(control.x - w, control.y - h, control.x + w, control.y + h, h, h, paint)
    }

    private fun body(canvas: Canvas, control: Control, pressed: Boolean, skin: PadSkin) {
        val line = context.dp(2).toFloat()
        paint.style = Paint.Style.FILL
        when (skin) {
            PadSkin.GLASS -> {
                paint.color = tint(Color.WHITE, if (pressed) 170 else 50)
                outline(canvas, control)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = line
                paint.color = tint(Color.WHITE, 200)
                outline(canvas, control)
            }
            PadSkin.ARCADE -> {
                // black bezel, coloured cap that sinks a little when pressed
                paint.color = tint(Color.BLACK, 230)
                outline(canvas, control, line * 2)
                paint.color = tint(colorOf(control.id), 255)
                outline(canvas, control, if (pressed) -line * 2 else 0f)
                if (!pressed && control.round) {
                    paint.color = tint(Color.WHITE, 90)
                    canvas.drawCircle(control.x - control.halfWidth * 0.25f, control.y - control.halfWidth * 0.3f,
                        control.halfWidth * 0.38f, paint)
                }
            }
            PadSkin.NEON -> {
                val color = if (control.id in listOf("b4", "b5", "b6", ControlLayout.START))
                    Color.rgb(255, 56, 200) else Color.rgb(39, 232, 255)
                paint.color = tint(color, if (pressed) 190 else 25)
                outline(canvas, control)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = line * 3
                paint.color = tint(color, 70)
                outline(canvas, control)
                paint.strokeWidth = line
                paint.color = tint(color, 255)
                outline(canvas, control)
            }
        }
    }

    private fun caption(canvas: Canvas, control: Control) {
        val text = when (control.id) {
            ControlLayout.COIN -> "COIN"
            ControlLayout.START -> "START"
            ControlLayout.MENU -> "≡"
            ControlLayout.REWIND -> "⏪"
            else -> control.id.substring(1).let { n ->
                if (store.buttonLetters) ('A' + (n.toIntOrNull() ?: 1) - 1).toString() else n
            }
        }
        paint.style = Paint.Style.FILL
        paint.color = tint(Color.WHITE, 255)
        paint.textSize = control.halfHeight * (if (control.round) 0.9f else 1.05f)
        canvas.drawText(text, control.x, control.y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun dpad(canvas: Canvas, pad: Control, skin: PadSkin) {
        val r = pad.halfWidth
        val base = when (skin) {
            PadSkin.GLASS -> Color.WHITE
            PadSkin.ARCADE -> Color.BLACK
            PadSkin.NEON -> Color.rgb(39, 232, 255)
        }
        paint.style = Paint.Style.FILL
        paint.color = tint(base, if (skin == PadSkin.ARCADE) 170 else 30)
        canvas.drawCircle(pad.x, pad.y, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dp(2).toFloat()
        paint.color = tint(if (skin == PadSkin.ARCADE) Color.WHITE else base, 170)
        canvas.drawCircle(pad.x, pad.y, r, paint)
        paint.style = Paint.Style.FILL
        var stickX = 0f
        var stickY = 0f
        val directions = listOf(Triple(UP, 0f, -1f), Triple(DOWN, 0f, 1f), Triple(LEFT, -1f, 0f), Triple(RIGHT, 1f, 0f))
        for ((bit, dx, dy) in directions) {
            val on = mask and (1 shl bit) != 0
            if (on) {
                stickX += dx
                stickY += dy
            }
            paint.color = tint(if (skin == PadSkin.ARCADE) Color.WHITE else base, if (on) 255 else 110)
            canvas.drawCircle(pad.x + dx * r * 0.7f, pad.y + dy * r * 0.7f, r * 0.13f, paint)
        }
        if (skin == PadSkin.ARCADE) {  // joystick ball that follows the direction
            val x = pad.x + stickX * r * 0.28f
            val y = pad.y + stickY * r * 0.28f
            paint.color = tint(Color.rgb(225, 35, 35), 255)
            canvas.drawCircle(x, y, r * 0.36f, paint)
            paint.color = tint(Color.WHITE, 110)
            canvas.drawCircle(x - r * 0.1f, y - r * 0.12f, r * 0.12f, paint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val current = layout ?: return
        if (hiddenForGamepad && !editing) return
        val skin = store.padSkin
        if (editing) canvas.drawColor(Color.argb(110, 0, 0, 0))
        for (control in current.controls) {
            if (control.id == ControlLayout.REWIND && !store.rewind && !editing) continue
            if (control.id == ControlLayout.PAD) {
                dpad(canvas, control, skin)
            } else {
                val pressed = when (control.id) {
                    ControlLayout.MENU -> menuDown
                    ControlLayout.REWIND -> rewindDown
                    else -> mask and (1 shl bitOf(control.id)) != 0
                }
                body(canvas, control, pressed, skin)
                caption(canvas, control)
            }
            if (editing) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = context.dp(if (control === selected) 3 else 1).toFloat()
                paint.color = if (control === selected) Color.YELLOW else Color.WHITE
                paint.pathEffect = dashes
                canvas.drawRect(control.x - control.halfWidth - 8, control.y - control.halfHeight - 8,
                    control.x + control.halfWidth + 8, control.y + control.halfHeight + 8, paint)
                paint.pathEffect = null
            }
        }
    }

    // ---- input ----

    /** Eight directions from the angle, with a dead zone in the middle. */
    private fun direction(pad: Control, x: Float, y: Float): Int {
        val dx = x - pad.x
        val dy = y - pad.y
        val distance = hypot(dx, dy)
        if (distance > pad.halfWidth * 1.35f || distance < pad.halfWidth * 0.16f) return 0
        val sector = Math.floorMod(Math.round(atan2(dy, dx) / (Math.PI / 4)).toInt(), 8)
        val right = 1 shl RIGHT
        val left = 1 shl LEFT
        val up = 1 shl UP
        val down = 1 shl DOWN
        return intArrayOf(right, right or down, down, left or down, left, left or up, up, right or up)[sector]
    }

    private fun edit(event: MotionEvent, current: ControlLayout) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                selected = current.controls.lastOrNull { it.contains(event.x, event.y, 1.25f) }
                selected?.let {
                    dragX = it.x - event.x
                    dragY = it.y - event.y
                }
            }
            MotionEvent.ACTION_MOVE -> selected?.let { current.move(it, event.x + dragX, event.y + dragY) }
        }
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val current = layout ?: return false
        if (editing) {
            edit(event, current)
            return true
        }
        if (hiddenForGamepad) {
            hiddenForGamepad = false
            return true
        }
        var next = 0
        var onMenuButton = false
        var onRewindButton = false
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            for (i in 0 until event.pointerCount) {
                if (action == MotionEvent.ACTION_POINTER_UP && i == event.actionIndex) continue
                val x = event.getX(i)
                val y = event.getY(i)
                for (control in current.controls) {
                    if (control.id == ControlLayout.PAD) next = next or direction(control, x, y)
                    // touch area is a little larger than the drawing
                    else if (control.contains(x, y, 1.18f)) {
                        when (control.id) {
                            ControlLayout.MENU -> onMenuButton = true
                            ControlLayout.REWIND -> if (store.rewind) onRewindButton = true
                            else -> next = next or (1 shl bitOf(control.id))
                        }
                    }
                }
            }
        }
        val newPress = next and mask.inv() != 0 || (onMenuButton && !menuDown) || (onRewindButton && !rewindDown)
        if (newPress) vibration.tap(store.vibrateStrength)
        val openMenu = menuDown && action == MotionEvent.ACTION_UP
        menuDown = onMenuButton
        val openRewind = rewindDown && action == MotionEvent.ACTION_UP
        rewindDown = onRewindButton
        if (next != mask) {
            mask = next
            onInput(mask)
        }
        invalidate()
        if (openMenu) onMenu()
        if (openRewind) onRewind()
        return true
    }

    fun release() {
        mask = 0
        menuDown = false
        rewindDown = false
        onInput(0)
        invalidate()
    }

    private companion object {
        // libretro joypad ids
        const val UP = 4
        const val DOWN = 5
        const val LEFT = 6
        const val RIGHT = 7

        fun bitOf(id: String) = when (id) {
            "b1" -> 1   // Y
            "b2" -> 9   // X
            "b3" -> 10  // L
            "b4" -> 0   // B
            "b5" -> 8   // A
            "b6" -> 11  // R
            ControlLayout.COIN -> 2
            else -> 3   // start
        }
    }
}
