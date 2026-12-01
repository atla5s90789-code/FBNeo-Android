package id.atla5s.fbneo

import android.view.KeyEvent
import kotlin.math.abs

/** Physical controller to libretro joypad bits. */
object Gamepad {
    const val REWIND = 100
    const val FAST = 101
    const val MENU = 102

    /** A joypad bit number, one of the actions above, or null for keys the game does not use. */
    fun map(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> 4
        KeyEvent.KEYCODE_DPAD_DOWN -> 5
        KeyEvent.KEYCODE_DPAD_LEFT -> 6
        KeyEvent.KEYCODE_DPAD_RIGHT -> 7
        KeyEvent.KEYCODE_BUTTON_A -> 0
        KeyEvent.KEYCODE_BUTTON_B -> 8
        KeyEvent.KEYCODE_BUTTON_X -> 1
        KeyEvent.KEYCODE_BUTTON_Y -> 9
        KeyEvent.KEYCODE_BUTTON_L1 -> 10
        KeyEvent.KEYCODE_BUTTON_R1 -> 11
        KeyEvent.KEYCODE_BUTTON_SELECT -> 2
        KeyEvent.KEYCODE_BUTTON_START -> 3
        KeyEvent.KEYCODE_BUTTON_L2 -> REWIND
        KeyEvent.KEYCODE_BUTTON_R2 -> FAST
        KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_THUMBL -> MENU
        else -> null
    }

    /** Hat switch and left stick as direction bits. */
    fun directions(hatX: Float, hatY: Float, stickX: Float, stickY: Float): Int {
        val x = if (abs(hatX) > 0.5f) hatX else stickX
        val y = if (abs(hatY) > 0.5f) hatY else stickY
        var mask = 0
        if (y < -0.5f) mask = mask or (1 shl 4)
        if (y > 0.5f) mask = mask or (1 shl 5)
        if (x < -0.5f) mask = mask or (1 shl 6)
        if (x > 0.5f) mask = mask or (1 shl 7)
        return mask
    }
}
