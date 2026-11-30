package id.atla5s.fbneo

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.roundToInt

/** Runs the core. Writing audio blocks until there is room, which sets the game speed. */
class EmuThread(
    private val corePath: String, private val romPath: String, private val systemDir: String,
    private val saveDir: String, private val options: Map<String, String>,
    private val onStarted: () -> Unit, private val onAspect: (Float) -> Unit,
    private val onError: (String) -> Unit,
) : Thread("fbneo-emulation") {
    @Volatile var paused = false
    @Volatile private var quit = false
    @Volatile private var redraw = false
    private val tasks = ConcurrentLinkedQueue<() -> Unit>()

    fun post(task: () -> Unit) { tasks.add(task) }
    fun requestRedraw() { redraw = true }
    fun shutdown() { quit = true }

    override fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        val error = Native.load(corePath, romPath, systemDir, saveDir,
            options.keys.toTypedArray(), options.values.toTypedArray())
        if (error != null) {
            onError(error)
            return
        }
        onStarted()
        val rate = Native.sampleRate().roundToInt().coerceIn(8000, 192000)
        val fps = Native.fps().takeIf { it > 1 } ?: 60.0
        val track = createTrack(rate)
        val audio = ShortArray(rate / 5)  // far more than one frame of stereo
        var aspect = 0f
        var next = System.nanoTime()
        var playing = false
        try {
            while (!quit) {
                while (true) (tasks.poll() ?: break).invoke()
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
                val count = Native.runFrame(audio)
                val current = Native.aspectRatio()
                if (current != aspect) {
                    aspect = current
                    onAspect(current)
                }
                if (track != null && count > 0 && track.write(audio, 0, count) >= 0) {
                    next = System.nanoTime()
                } else {
                    // no sound available: keep time with the clock instead
                    next += (1_000_000_000 / fps).toLong()
                    val wait = (next - System.nanoTime()) / 1_000_000
                    if (wait > 0) sleep(wait) else if (wait < -200) next = System.nanoTime()
                }
            }
        } finally {
            track?.release()
            Native.unload()
        }
    }

    private fun createTrack(rate: Int): AudioTrack? = try {
        val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val fourFrames = rate / 60 * 4 * 4  // stereo, 16 bit
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(maxOf(minimum, fourFrames))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .takeIf { it.state == AudioTrack.STATE_INITIALIZED }
    } catch (e: RuntimeException) {
        null
    }
}
