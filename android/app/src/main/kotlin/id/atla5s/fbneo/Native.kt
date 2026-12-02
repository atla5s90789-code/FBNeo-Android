package id.atla5s.fbneo

import android.view.Surface

/** Bridge to cpp/jni.cpp. Apart from setInput and setSurface, use only from the emulation thread. */
object Native {
    init { System.loadLibrary("fbneohost") }

    /** Returns null on success, otherwise an error message. */
    external fun load(corePath: String, rom: String, systemDir: String, saveDir: String,
                      keys: Array<String>, values: Array<String>): String?
    external fun unload()
    external fun reset()
    external fun runFrame(audio: ShortArray, draw: Boolean): Int
    external fun frameSize(): IntArray
    external fun framePixels(): ShortArray
    external fun coreLog(): String
    /** Keeps the calling thread on the fastest cores; returns how many, 0 when nothing changed. */
    external fun preferFastCores(): Int
    /** key, description, values separated by |, current value; repeated for each option */
    external fun options(): Array<String>

    external fun setRewind(megabytes: Int, interval: Int, maxPoints: Int)
    external fun markNow()
    external fun rewindTooBig(): Boolean
    external fun timelineSize(): Int
    /** width, height, frames before the newest point */
    external fun timelineInfo(index: Int): IntArray?
    external fun timelinePixels(index: Int): ShortArray?
    external fun rewindTo(index: Int): Boolean

    external fun memorySize(): Int
    external fun searchStart(type: Int, bcd: Boolean, known: Boolean, value: Long): Int
    external fun searchFilter(compare: Int, value: Long): Int
    external fun searchCount(): Int
    external fun searchResults(limit: Int): LongArray
    external fun searchClear()
    external fun poke(address: Int, type: Int, bcd: Boolean, value: Long): Boolean
    external fun setFreezes(values: LongArray)
    external fun redraw()
    external fun fps(): Double
    external fun sampleRate(): Double
    external fun aspectRatio(): Float
    external fun setInput(mask: Int)
    external fun setOption(key: String, value: String)
    external fun saveState(path: String): Boolean
    external fun loadState(path: String): Boolean
    external fun setSurface(surface: Surface?)
}
