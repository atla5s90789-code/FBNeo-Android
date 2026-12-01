package id.atla5s.fbneo

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * Drives the motor directly, so the in-app switch works even when the phone's own
 * "vibrate on touch" setting is off.
 */
class Vibration(context: Context) {
    private val motor = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?

    @Suppress("DEPRECATION")
    fun tap(strength: Int) {
        if (strength <= 0 || motor?.hasVibrator() != true) return
        val duration = longArrayOf(0, 12, 22, 40)[strength.coerceAtMost(3)]
        if (Build.VERSION.SDK_INT >= 26) {
            motor.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            motor.vibrate(duration)
        }
    }

    companion object {
        val names = listOf("mati", "lemah", "sedang", "kuat")
    }
}
