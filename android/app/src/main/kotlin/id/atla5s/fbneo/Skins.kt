package id.atla5s.fbneo

import android.graphics.Color
import android.graphics.Typeface

/** Look of the menus. All of these are Fbneo's own designs. */
class UiSkin(
    val name: String,
    val background: Int,
    /** null: the background colour follows the selected game */
    val glow: Int?,
    val accent: Int,
    val accentText: Int,
    val text: Int,
    val cardRadius: Int,
    val font: Typeface,
    val scanlines: Boolean = false,
)

/** Look of the on-screen buttons. */
enum class PadSkin(val title: String) { GLASS("Kaca"), ARCADE("Dingdong"), NEON("Neon") }

object Skins {
    private fun hex(value: String) = Color.parseColor(value)

    val all: List<UiSkin> by lazy {
        val sans = Typeface.create("sans-serif-medium", Typeface.BOLD)
        listOf(
            UiSkin("Konsol", hex("#090B14"), null, Color.WHITE, hex("#10121E"), Color.WHITE, 12, sans),
            UiSkin("Neon", hex("#0B0420"), hex("#3A0F6B"), hex("#27E8FF"), hex("#07101C"), Color.WHITE, 18, sans),
            UiSkin("Dingdong", hex("#1A0705"), hex("#7A160C"), hex("#FFC928"), hex("#2A0A04"), hex("#FFF4D6"), 6,
                Typeface.create("sans-serif-condensed", Typeface.BOLD)),
            UiSkin("Retro CRT", hex("#010802"), hex("#073015"), hex("#46FF7A"), hex("#02200A"), hex("#C9FFD6"), 2,
                Typeface.create(Typeface.MONOSPACE, Typeface.BOLD), scanlines = true),
        )
    }

    var current: UiSkin? = null
    fun get(): UiSkin = current ?: all[0]
}
