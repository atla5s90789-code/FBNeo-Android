package id.atla5s.fbneo

import android.os.Process
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.roundToInt

/** Runs the core. Writing audio blocks until there is room, which sets the game speed. */
class EmuThread(
    private val corePath: String, private val romPath: String, private val systemDir: String,
    private val saveDir: String, private val options: Map<String, String>, private val rewind: Boolean,
    private val smoothSound: Boolean, private val bufferFrames: Int, private val frameDelayMillis: Int,
    private val onStarted: () -> Unit, private val onAspect: (Float) -> Unit,
    private val onError: (String, String) -> Unit,
) : Thread("fbneo-emulation") {
    @Volatile var paused = false
    /** 1 is normal speed; 2 or 3 fast forward. */
    @Volatile var speed = 1
    /** Frames emulated so far. */
    @Volatile var frames = 0L
        private set
    @Volatile var framesPerSecond = 60.0
        private set
    @Volatile private var quit = false
    @Volatile private var redraw = false
    private val tasks = ConcurrentLinkedQueue<() -> Unit>()

    fun post(task: () -> Unit) { tasks.add(task) }
    fun requestRedraw() { redraw = true }
    fun shutdown() { quit = true }

    private fun runTasks() {
        while (true) (tasks.poll() ?: break).invoke()
    }

    override fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        Native.preferFastCores()
        val error = Native.load(corePath, romPath, systemDir, saveDir,
            options.keys.toTypedArray(), options.values.toTypedArray())
        if (error != null) {
            onError(error, Native.coreLog())
            return
        }
        val rate = Native.sampleRate().roundToInt().coerceIn(8000, 192000)
        val fps = Native.fps().takeIf { it > 1 } ?: 60.0
        framesPerSecond = fps
        // a point every half second, up to about a minute
        if (rewind) Native.setRewind(REWIND_MEGABYTES, (fps / 2).roundToInt(), REWIND_POINTS)
        onStarted()
        val track = AudioOut.create(rate, bufferFrames)
        val audio = ShortArray(rate / 5)  // far more than one frame of stereo
        val longer = ShortArray(rate / 2)
        val stretch = AudioStretch()
        val frameMillis = 1000.0 / fps
        var aspect = 0f
        var next = System.nanoTime()
        var playing = false
        var emulateMillis = frameMillis  // smoothed time to emulate a frame; starts cautious
        try {
            while (!quit) {
                runTasks()
                if (redraw) {
                    redraw = false
                    Native.redraw()
                }
                if (paused) {
                    if (playing) { track?.pause(); playing = false }
                    sleep(16)
                    next = System.nanoTime()
                    continue
                }
                if (!playing) { track?.play(); playing = true }
                // fast forward: several frames, but only the last one is drawn and heard
                val steps = speed
                var count = 0
                // frame delay: wait before reading the buttons, within the time that is left over
                if (steps == 1 && frameDelayMillis > 0) {
                    val wait = Store.safeDelay(frameDelayMillis, frameMillis, emulateMillis)
                    if (wait >= 1.0) sleep(wait.toLong())
                }
                val began = System.nanoTime()
                for (step in 1..steps) count = Native.runFrame(audio, step == steps)
                if (steps == 1) emulateMillis = emulateMillis * 0.9 + (System.nanoTime() - began) / 1e6 * 0.1
                if (steps == 1) stretch.measure((System.nanoTime() - began) / 1e6, frameMillis)
                frames += steps
                val current = Native.aspectRatio()
                if (current != aspect) {
                    aspect = current
                    onAspect(current)
                }
                var data = audio
                if (smoothSound && steps == 1 && count > 0) {
                    val factor = stretch.factor()
                    if (factor > 1.0) {
                        count = stretch.stretch(audio, count, factor, longer)
                        data = longer
                    } else stretch.stretch(audio, count, 1.0, longer)  // only remembers the last sample
                }
                if (track != null && count > 0 && track.write(data, 0, count) >= 0) {
                    next = System.nanoTime()
                } else {
                    // no sound available: keep time with the clock instead
                    next += (1_000_000_000 / fps).toLong()
                    val wait = (next - System.nanoTime()) / 1_000_000
                    if (wait > 0) sleep(wait) else if (wait < -200) next = System.nanoTime()
                }
            }
        } finally {
            runTasks()  // an automatic save may have been queued just before leaving
            track?.release()
            Native.unload()
        }
    }

    private companion object {
        const val REWIND_MEGABYTES = 48
        const val REWIND_POINTS = 120
    }
}
