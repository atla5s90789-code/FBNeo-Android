package id.atla5s.fbneo

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** Where the touch controls are. Plain Kotlin so it can be unit tested. */
class Control(
    val id: String, val round: Boolean,
    var x: Float, var y: Float,
    private val baseHalfWidth: Float, private val baseHalfHeight: Float,
    var scale: Float = 1f,
) {
    val halfWidth get() = baseHalfWidth * scale
    val halfHeight get() = baseHalfHeight * scale

    fun contains(px: Float, py: Float, slack: Float = 1f) =
        if (round) hypot(px - x, py - y) <= halfWidth * slack
        else abs(px - x) <= halfWidth * slack && abs(py - y) <= halfHeight * slack
}

class ControlLayout(private val width: Float, private val height: Float) {
    val portrait = height > width
    val controls: List<Control> = defaults()

    fun get(id: String) = controls.first { it.id == id }

    private fun defaults(): List<Control> {
        val unit = if (portrait) min(width / 100f, height / 170f) else min(height / 100f, width / 178f)
        fun circle(id: String, x: Float, y: Float, r: Float) = Control(id, true, x, y, r * unit, r * unit)
        fun capsule(id: String, x: Float, y: Float, w: Float) = Control(id, false, x, y, w * unit, 4.2f * unit)
        val list = mutableListOf<Control>()
        if (portrait) {
            list += circle(PAD, 24 * unit, height - 50 * unit, 20f)
            for (i in 0 until 6) {
                list += circle("b${i + 1}", width - (39.5f - 15.5f * (i % 3)) * unit,
                    height - (if (i < 3) 60 else 42) * unit, 7.4f)
            }
            list += capsule(COIN, width / 2 - 21 * unit, height - 13 * unit, 10f)
            list += capsule(MENU, width / 2, height - 13 * unit, 6.5f)
            list += capsule(START, width / 2 + 21 * unit, height - 13 * unit, 10f)
            list += capsule(REWIND, width / 2 + 40.5f * unit, height - 13 * unit, 6.5f)
        } else {
            list += circle(PAD, 30 * unit, height - 31 * unit, 23f)
            for (i in 0 until 6) {
                list += circle("b${i + 1}", width - (48 - 18.5f * (i % 3)) * unit,
                    height - (if (i < 3) 40 else 20) * unit, 8.2f)
            }
            list += capsule(COIN, width / 2 - 21 * unit, 8 * unit, 10f)
            list += capsule(MENU, width / 2, 8 * unit, 6.5f)
            list += capsule(START, width / 2 + 21 * unit, 8 * unit, 10f)
            list += capsule(REWIND, width / 2 + 42 * unit, 8 * unit, 7f)
        }
        return list
    }

    /** Moves a control, keeping its centre on screen. */
    fun move(control: Control, x: Float, y: Float) {
        control.x = x.coerceIn(0f, width)
        control.y = y.coerceIn(0f, height)
    }

    fun resize(control: Control, delta: Float) {
        control.scale = (control.scale + delta).coerceIn(MIN_SCALE, MAX_SCALE)
    }

    /** "id:x,y,scale;..." with x and y as fractions, so it survives other screen sizes. */
    fun encode(): String = controls.joinToString(";") { "${it.id}:${it.x / width},${it.y / height},${it.scale}" }

    /** Applies a saved layout; anything unknown or damaged keeps its default. */
    fun apply(saved: String?) {
        saved?.split(';')?.forEach { entry ->
            val control = controls.firstOrNull { it.id == entry.substringBefore(':') } ?: return@forEach
            val values = entry.substringAfter(':').split(',').map { it.toFloatOrNull() }
            if (values.size != 3 || values.any { it == null || !it.isFinite() }) return@forEach
            move(control, values[0]!! * width, values[1]!! * height)
            control.scale = values[2]!!.coerceIn(MIN_SCALE, MAX_SCALE)
        }
    }

    companion object {
        const val PAD = "pad"
        const val COIN = "coin"
        const val START = "start"
        const val MENU = "menu"
        const val REWIND = "rewind"
        const val MIN_SCALE = 0.5f
        const val MAX_SCALE = 2f
    }
}
