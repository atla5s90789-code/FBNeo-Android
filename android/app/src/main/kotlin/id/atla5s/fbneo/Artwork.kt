package id.atla5s.fbneo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Pictures around the game, like arcade bezels. A picture with a see-through middle is a frame:
 * the game is put inside that opening. A solid picture is a background behind the game.
 */
object Artwork {
    /** The see-through opening, as fractions (0..1) of the picture. */
    data class Hole(val left: Float, val top: Float, val right: Float, val bottom: Float)

    private const val CLEAR = 16

    /** Finds the opening by walking out from the centre. Null when the middle is solid. */
    fun findHole(width: Int, height: Int, alphaAt: (Int, Int) -> Int): Hole? {
        if (width < 8 || height < 8) return null
        val cx = width / 2
        val cy = height / 2
        if (alphaAt(cx, cy) > CLEAR) return null
        var left = cx
        while (left > 0 && alphaAt(left - 1, cy) <= CLEAR) left--
        var right = cx
        while (right < width - 1 && alphaAt(right + 1, cy) <= CLEAR) right++
        var top = cy
        while (top > 0 && alphaAt(cx, top - 1) <= CLEAR) top--
        var bottom = cy
        while (bottom < height - 1 && alphaAt(cx, bottom + 1) <= CLEAR) bottom++
        val hole = Hole(left / width.toFloat(), top / height.toFloat(),
            (right + 1) / width.toFloat(), (bottom + 1) / height.toFloat())
        // a speck or a thin line is not an opening
        return if (hole.right - hole.left < 0.15f || hole.bottom - hole.top < 0.15f) null else hole
    }

    /** Files to try, most specific first. */
    fun candidates(dir: File, rom: String, portrait: Boolean): List<File> {
        val suffix = if (portrait) "_potret" else ""
        val names = listOf("$rom$suffix", "default$suffix") + if (portrait) listOf(rom, "default") else emptyList()
        return names.flatMap { listOf(File(dir, "$it.png"), File(dir, "$it.jpg"), File(dir, "$it.webp")) }
    }

    fun target(dir: File, rom: String?, portrait: Boolean) =
        File(dir, (rom ?: "default") + (if (portrait) "_potret" else "") + ".png")

    class Loaded(val picture: Bitmap, val hole: Hole?, val key: String)

    /** Decodes a picture no larger than needed for a screen. Null if there is none or it is broken. */
    fun load(file: File, limit: Int = 1920): Loaded? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= limit) sample *= 2
        val picture = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val hole = if (picture.hasAlpha())
            findHole(picture.width, picture.height) { x, y -> picture.getPixel(x, y) ushr 24 } else null
        return Loaded(picture, hole, "${file.path}:${file.lastModified()}")
    }
}
