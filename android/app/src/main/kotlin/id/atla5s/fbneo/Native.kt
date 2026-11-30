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
    external fun runFrame(audio: ShortArray): Int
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
