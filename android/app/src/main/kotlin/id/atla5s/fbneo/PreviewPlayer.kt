package id.atla5s.fbneo

import android.media.AudioTrack
import kotlin.math.roundToInt

/**
 * Arcade cabinet style preview: runs the selected game without input, so it plays its own
 * attract demo. One thread for the whole life of the home screen, because the native core
 * must never be used by two threads at once. Starting a game uses another process.
 */
class PreviewPlayer(
    private val corePath: String, private val store: Store, private val saveDir: String,
    private val listener: Listener,
) : Thread("fbneo-preview") {
    interface Listener {
        /** The picture is moving. Called on the preview thread. */
        fun onPlaying(rom: String, aspect: Float)
        fun onFailed(rom: String)
    }

    private val lock = Object()
    private var wanted: String? = null
    @Volatile private var quit = false
    @Volatile private var redraw = false

    /** The game to show, or null to stop. */
    fun show(rom: String?) = synchronized(lock) {
        wanted = rom
        lock.notifyAll()
    }

    fun requestRedraw() { redraw = true }

    fun shutdown() {
        quit = true
        synchronized(lock) { lock.notifyAll() }
    }

    private fun next(): String? = synchronized(lock) { wanted }

    override fun run() {
        var failed: String? = null
        while (!quit) {
            val rom = synchronized(lock) {
                while (!quit && (wanted == null || wanted == failed)) lock.wait()
                wanted
            } ?: continue
            if (quit) break
            failed = if (play(rom)) null else rom
        }
    }

    /** Runs until another game is wanted. Returns false if this one cannot be shown. */
    private fun play(rom: String): Boolean {
        store.previewLoading = rom
        val options = store.coreOptions()
        val error = Native.load(corePath, rom, store.system.path, saveDir,
            options.keys.toTypedArray(), options.values.toTypedArray())
        if (error != null) {
            store.previewLoading = null
            listener.onFailed(rom)
            return false
        }
        val rate = Native.sampleRate().roundToInt().coerceIn(8000, 192000)
        val fps = Native.fps().takeIf { it > 1 } ?: 60.0
        val track: AudioTrack? = if (store.previewSound) AudioOut.create(rate) else null
        track?.play()
        val audio = ShortArray(rate / 5)
        var frames = 0
        var clock = System.nanoTime()
        try {
            while (!quit && next() == rom) {
                val count = Native.runFrame(audio, true)
                if (redraw) {
                    redraw = false
                    Native.redraw()
                }
                if (track != null && count > 0) track.write(audio, 0, count)
                frames++
                if (frames == 2) listener.onPlaying(rom, Native.aspectRatio())
                if (frames == 180) store.previewLoading = null  // survived: not a crashing game
                // keep the real speed with the clock (the sound write alone is not enough when muted)
                clock += (1_000_000_000 / fps).toLong()
                val wait = (clock - System.nanoTime()) / 1_000_000
                if (wait > 0) sleep(wait) else if (wait < -200) clock = System.nanoTime()
            }
        } finally {
            store.previewLoading = null
            track?.release()
            Native.unload()
        }
        return true
    }
}
