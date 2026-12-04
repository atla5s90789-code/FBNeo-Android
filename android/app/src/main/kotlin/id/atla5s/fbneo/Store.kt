package id.atla5s.fbneo

import android.content.Context
import android.content.pm.ActivityInfo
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
    val artwork = File(base, "artwork")

    var romDir: File
        get() = File(prefs.getString("romDir", null) ?: File(base, "roms").path)
        set(value) = prefs.edit().putString("romDir", value.path).apply()

    var frameskip: Int
        get() = prefs.getInt("frameskip", AUTO_FRAMESKIP).coerceIn(0, MAX_FRAMESKIP)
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

    /** 0 off, 1 light, 2 medium, 3 strong. */
    var vibrateStrength: Int
        get() = prefs.getInt("vibrateStrength", if (prefs.getBoolean("vibrate", true)) 2 else 0).coerceIn(0, 3)
        set(value) = prefs.edit().putInt("vibrateStrength", value).apply()

    var showArtwork: Boolean
        get() = prefs.getBoolean("showArtwork", true)
        set(value) = prefs.edit().putBoolean("showArtwork", value).apply()

    /** Fire buttons labelled A B C ... instead of 1 2 3 ... */
    var buttonLetters: Boolean
        get() = prefs.getBoolean("buttonLetters", true)
        set(value) = prefs.edit().putBoolean("buttonLetters", value).apply()

    /** 0 quality, 1 balanced, 2 light, 3 lightest. */
    var performance: Int
        get() = prefs.getInt("performance", 1).coerceIn(0, profiles.lastIndex)
        set(value) = prefs.edit().putInt("performance", value).apply()

    /** Picks a profile and the settings that belong to it. */
    fun applyProfile(index: Int) {
        val p = profiles[index]
        performance = index
        frameskip = p.frameskip
        lightMode = p.lightInterpolation
        rewind = p.rewind
    }

    /** Stretches sound when a game runs slowly, instead of crackling. */
    var smoothSound: Boolean
        get() = prefs.getBoolean("smoothSound", true)
        set(value) = prefs.edit().putBoolean("smoothSound", value).apply()

    /** Index into [frameDelays]. */
    var frameDelay: Int
        get() = prefs.getInt("frameDelay", 0).coerceIn(0, frameDelays.lastIndex)
        set(value) = prefs.edit().putInt("frameDelay", value).apply()

    /** Index into [soundBuffers]. */
    var soundBuffer: Int
        get() = prefs.getInt("soundBuffer", 1).coerceIn(0, soundBuffers.lastIndex)
        set(value) = prefs.edit().putInt("soundBuffer", value).apply()

    var rewind: Boolean
        get() = prefs.getBoolean("rewind", true)
        set(value) = prefs.edit().putBoolean("rewind", value).apply()

    var autoResume: Boolean
        get() = prefs.getBoolean("autoResume", true)
        set(value) = prefs.edit().putBoolean("autoResume", value).apply()

    var favorites: Set<String>
        get() = prefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("favorites", value).apply()

    var uiSkin: Int
        get() = prefs.getInt("uiSkin", 0)
        set(value) = prefs.edit().putInt("uiSkin", value).apply()

    var padSkin: PadSkin
        get() = PadSkin.values().getOrElse(prefs.getInt("padSkin", 0)) { PadSkin.GLASS }
        set(value) = prefs.edit().putInt("padSkin", value.ordinal).apply()

    /** 0 follows the phone, 1 landscape, 2 portrait. */
    var orientation: Int
        get() = prefs.getInt("orientation", 0)
        set(value) = prefs.edit().putInt("orientation", value).apply()

    fun requestedOrientation(): Int = when (orientation) {
        1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }

    fun padLayout(portrait: Boolean): String? = prefs.getString(if (portrait) "padPortrait" else "padLandscape", null)

    fun setPadLayout(portrait: Boolean, value: String?) =
        prefs.edit().putString(if (portrait) "padPortrait" else "padLandscape", value).apply()

    var preview: Boolean
        get() = prefs.getBoolean("preview", true)
        set(value) = prefs.edit().putBoolean("preview", value).apply()

    var previewSound: Boolean
        get() = prefs.getBoolean("previewSound", false)
        set(value) = prefs.edit().putBoolean("previewSound", value).apply()

    /** Set while a preview is starting; still set at the next launch means it crashed the app. */
    var previewLoading: String?
        get() = prefs.getString("previewLoading", null)
        set(value) {
            // commit, not apply: must be on disk before the core gets a chance to crash
            prefs.edit().putString("previewLoading", value).commit()
        }

    var previewBlocked: Set<String>
        get() = prefs.getStringSet("previewBlocked", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("previewBlocked", value).apply()

    val backgroundImage get() = File(base, "background.jpg")

    var lastGame: String?
        get() = prefs.getString("lastGame", null)
        set(value) = prefs.edit().putString("lastGame", value).apply()

    fun createFolders() {
        listOf(File(base, "roms"), system, saves, states, covers, artwork).forEach { it.mkdirs() }
        // keeps save pictures out of the phone's gallery
        try { File(states, ".nomedia").createNewFile() } catch (e: java.io.IOException) { }
    }

    /** Index into [neoModes]. */
    var neoMode: Int
        get() = prefs.getInt("neoMode", 0).coerceIn(0, neoModes.lastIndex)
        set(value) = prefs.edit().putInt("neoMode", value).apply()

    /** Where the core looks for neogeo.zip: the ROM folder and the system folder. */
    fun neoBiosFound() = listOf(romDir, system, File(system, "fbneo")).any { File(it, "neogeo.zip").isFile }

    /** Core options the player changed for one game. */
    fun gameOptions(rom: File): Map<String, String> =
        prefs.getStringSet("opts.${rom.nameWithoutExtension}", emptySet()).orEmpty()
            .mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            .toMap()

    fun setGameOption(rom: File, key: String, value: String) {
        val all = gameOptions(rom).toMutableMap().apply { put(key, value) }
        prefs.edit().putStringSet("opts.${rom.nameWithoutExtension}", all.map { "${it.key}=${it.value}" }.toSet()).apply()
    }

    fun coreOptions(): Map<String, String> {
        val options = linkedMapOf("fbneo-neogeo-mode" to neoModes[neoMode].first)
        options.putAll(frameskipOptions(frameskip))
        val profile = profiles[performance]
        if (lightMode) {
            options["fbneo-sample-interpolation"] = "disabled"
            options["fbneo-fm-interpolation"] = "disabled"
        }
        profile.fmInterpolation?.let { options["fbneo-fm-interpolation"] = it }
        options["fbneo-cpu-speed-adjust"] = profile.cpu
        options["fbneo-samplerate"] = profile.sampleRate
        return options
    }

    companion object {
        /** frameskip 0..3 is fixed (skip N of N+1 frames); this value skips only when the game runs late. */
        const val AUTO_FRAMESKIP = 4

        /** 5..8 skip a fixed share of the frames, spread evenly (PPSSPP's "percent of FPS"). */
        const val MAX_FRAMESKIP = 8
        val skipPercents = listOf(20, 33, 50, 66)

        fun skipPercent(value: Int) = if (value > AUTO_FRAMESKIP) skipPercents[value - AUTO_FRAMESKIP - 1] else 0

        fun frameskipName(value: Int) = when {
            value == 0 -> "mati"
            value == AUTO_FRAMESKIP -> "otomatis"
            value > AUTO_FRAMESKIP -> "${skipPercent(value)}%"
            else -> "$value"
        }

        /** Core options for one frameskip setting. */
        fun frameskipOptions(value: Int): Map<String, String> = linkedMapOf(
            "fbneo-frameskip-type" to when {
                value == 0 -> "disabled"
                value >= AUTO_FRAMESKIP -> "Auto"  // percent modes drive the same switch from the app
                else -> "Fixed"
            },
            "fbneo-fixed-frameskip" to (if (value in 1..3) value else 0).toString(),
            "fbneo-skip-percent" to skipPercent(value).toString())

        class Profile(val name: String, val about: String, val frameskip: Int, val lightInterpolation: Boolean,
                      val rewind: Boolean, val cpu: String, val sampleRate: String, val fmInterpolation: String?)

        /** Like the quality presets of console emulators, for what a software emulator can trade away. */
        val profiles = listOf(
            Profile("Kualitas", "Semua frame digambar, suara terbaik. Untuk game ringan.",
                0, false, true, "100%", "48000", null),
            Profile("Seimbang", "Frame dilewati hanya saat game tertinggal. Bawaan.",
                AUTO_FRAMESKIP, true, true, "100%", "48000", null),
            Profile("Ringan", "Frame otomatis dilewati, CPU 80%, suara lebih sederhana.",
                AUTO_FRAMESKIP, true, true, "80%", "44100", "disabled"),
            Profile("Sangat ringan", "Gambar tiap 2 frame, CPU 65%, tanpa rewind. Untuk game paling berat.",
                1, true, false, "65%", "44100", "disabled"),
        )

        /** Name and size in video frames: a bigger buffer crackles less but sound lags a little behind. */
        /** Milliseconds to wait before each frame so button presses are read as late as possible. */
        val frameDelays = listOf(0, 2, 4, 6, 8, 10)

        /** Never wait so long that emulating the frame would no longer fit in the time it lasts. */
        fun safeDelay(wanted: Int, frameMillis: Double, emulateMillis: Double): Double =
            minOf(wanted.toDouble(), maxOf(0.0, frameMillis - emulateMillis * 1.4 - 1.0))

        val soundBuffers = listOf("kecil" to 4, "sedang" to 10, "besar" to 20)

        val cpuSpeeds = listOf("100%", "90%", "80%", "70%", "60%", "50%")  // game menu steps

        /** Core option value and the name shown. UNIBIOS has a cheat menu of its own. */
        val neoModes = listOf(
            "DIPSWITCH" to "Ikut pengaturan game (bawaan)",
            "UNIBIOS" to "UNIBIOS (ada menu cheat)",
            "MVS_EUR" to "MVS Eropa/Asia",
            "MVS_USA" to "MVS Amerika",
            "MVS_JAP" to "MVS Jepang",
            "AES_EUR" to "AES Eropa/Asia",
            "AES_JAP" to "AES Jepang",
        )
    }

    fun stateFile(rom: File, slot: Int) = File(states, "${rom.nameWithoutExtension}.slot$slot.state")
    fun autoStateFile(rom: File) = File(states, "${rom.nameWithoutExtension}.auto.state")
    fun cheatFile(rom: File) = File(File(base, "cheats"), "${rom.nameWithoutExtension}.txt")
}
