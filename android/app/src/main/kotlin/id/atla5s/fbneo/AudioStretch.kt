package id.atla5s.fbneo

/**
 * When a game cannot run at full speed it makes less sound than the speaker plays, and the gaps are
 * heard as crackling. Stretching each frame's sound to the time the frame really took keeps it
 * continuous; the pitch drops a little, exactly as in the slowed-down game.
 */
class AudioStretch {
    private var busy = 0.0
    private var lastLeft = 0
    private var lastRight = 0

    /** Smoothed time one frame takes to emulate, as a multiple of the time it should take. */
    var load = 1.0
        private set

    /** Reports how long a frame of [frameMillis] took to emulate. */
    fun measure(tookMillis: Double, frameMillis: Double) {
        busy = if (busy == 0.0) tookMillis else busy * 0.9 + tookMillis * 0.1
        load = busy / frameMillis
    }

    /** How much longer the sound should be: 1 when keeping up. */
    fun factor(): Double = if (load > 1.03) minOf(load * 1.03, MAX) else 1.0

    /**
     * Stretches [count] interleaved stereo samples from [input] into [output] by [factor] (1 or more).
     * Returns the number of samples written.
     */
    fun stretch(input: ShortArray, count: Int, factor: Double, output: ShortArray): Int {
        val frames = count / 2
        if (frames == 0) return 0
        if (factor <= 1.0) {
            System.arraycopy(input, 0, output, 0, count)
            lastLeft = input[count - 2].toInt()
            lastRight = input[count - 1].toInt()
            return count
        }
        val outFrames = minOf(Math.round(frames * factor).toInt(), output.size / 2)
        for (i in 0 until outFrames) {
            val position = i / factor
            val index = position.toInt()
            val fraction = position - index
            val aL = if (index == 0) lastLeft else input[(index - 1) * 2].toInt()
            val aR = if (index == 0) lastRight else input[(index - 1) * 2 + 1].toInt()
            val next = minOf(index, frames - 1)
            val bL = input[next * 2].toInt()
            val bR = input[next * 2 + 1].toInt()
            // between the sample before this position and the one after it
            output[i * 2] = (aL + (bL - aL) * fraction).toInt().toShort()
            output[i * 2 + 1] = (aR + (bR - aR) * fraction).toInt().toShort()
        }
        lastLeft = input[(frames - 1) * 2].toInt()
        lastRight = input[(frames - 1) * 2 + 1].toInt()
        return outFrames * 2
    }

    private companion object {
        const val MAX = 2.5
    }
}
