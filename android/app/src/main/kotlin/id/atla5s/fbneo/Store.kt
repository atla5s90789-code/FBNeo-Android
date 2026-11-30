package id.atla5s.fbneo

import android.content.Context
import android.os.Environment
import java.io.File

/** Folders on shared storage and the app settings. */
class Store(private val context: Context) {
    private val prefs = context.getSharedPreferences("fbneo", Context.MODE_PRIVATE)

    val base = File(Environment.getExternalStorageDirectory(), "Fbneo")
    val system = File(base, "system")
    val saves = File(base, "saves")
    val states = File(base, "states")
    val covers = File(base, "covers")

    var romDir: File
        get() = File(prefs.getString("romDir", null) ?: File(base, "roms").path)
        set(value) = prefs.edit().putString("romDir", value.path).apply()

    var frameskip: Int
        get() = prefs.getInt("frameskip", 0)
        set(value) = prefs.edit().putInt("frameskip", value).apply()

    var lightMode: Boolean
        get() = prefs.getBoolean("lightMode", true)
        set(value) = prefs.edit().putBoolean("lightMode", value).apply()

    var stretch: Boolean
        get() = prefs.getBoolean("stretch", false)
        set(value) = prefs.edit().putBoolean("stretch", value).apply()

    /** Opacity of the touch buttons in percent. */
    var buttonOpacity: Int
        get() = prefs.getInt("opacity", 60)
        set(value) = prefs.edit().putInt("opacity", value).apply()

    var vibrate: Boolean
        get() = prefs.getBoolean("vibrate", true)
        set(value) = prefs.edit().putBoolean("vibrate", value).apply()

    var lastGame: String?
        get() = prefs.getString("lastGame", null)
        set(value) = prefs.edit().putString("lastGame", value).apply()

    fun createFolders() {
        listOf(File(base, "roms"), system, saves, states, covers).forEach { it.mkdirs() }
    }

    fun coreOptions(): Map<String, String> {
        val options = linkedMapOf("fbneo-fixed-frameskip" to frameskip.toString())
        if (lightMode) {
            options["fbneo-sample-interpolation"] = "disabled"
            options["fbneo-fm-interpolation"] = "disabled"
        }
        return options
    }

    fun stateFile(rom: File, slot: Int) = File(states, "${rom.nameWithoutExtension}.slot$slot.state")
}
