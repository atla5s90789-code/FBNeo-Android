package id.atla5s.fbneo

import android.graphics.Bitmap
import java.io.File
import java.nio.ShortBuffer

object Pictures {
    fun bitmap(width: Int, height: Int, pixels: ShortArray): Bitmap? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        return Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            .apply { copyPixelsFromBuffer(ShortBuffer.wrap(pixels)) }
    }

    /** The current game picture, stored in the shape it has on screen. Emulation thread only. */
    fun saveCurrent(target: File) {
        val size = Native.frameSize()
        val picture = bitmap(size[0], size[1], Native.framePixels()) ?: return
        val aspect = Native.aspectRatio().takeIf { it > 0 } ?: (4f / 3f)
        val width = if (aspect >= 1) 400 else (400 * aspect).toInt()
        val height = (width / aspect).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(picture, width, height, true)
        target.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
}
