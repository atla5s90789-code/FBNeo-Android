package id.atla5s.fbneo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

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

    /** A MAME artwork pack for this game sitting in the artwork folder, e.g. sengoku3.zip or sengoku3_1.zip. */
    fun packFor(dir: File, rom: String): File? =
        dir.listFiles { f -> f.isFile && f.extension.equals("zip", true) &&
            (f.nameWithoutExtension.equals(rom, true) || f.nameWithoutExtension.startsWith("${rom}_", true)) }
            ?.minByOrNull { it.name.length }

    /** True when the pack has not been converted yet, or was replaced since. */
    fun needsImport(dir: File, rom: String, pack: File): Boolean {
        val done = File(dir, "$rom.png")
        return !done.isFile || done.lastModified() < pack.lastModified()
    }

    /**
     * Turns a MAME artwork pack (a zip with a .lay layout and pictures) into two ordinary pictures:
     * rom.png for a sideways phone and rom_potret.png for an upright one.
     * Returns null when done, otherwise what went wrong.
     */
    fun importPack(input: InputStream, dir: File, rom: String): String? {
        val files = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val bytes = zip.readBytes()
                total += bytes.size
                if (total > 96L * 1024 * 1024) return "Paket artwork terlalu besar"
                files[entry.name.substringAfterLast('/').lowercase()] = bytes
            }
        }
        val layoutText = files.entries.firstOrNull { it.key.endsWith(".lay") }?.value?.toString(Charsets.UTF_8)
            ?: return "Tidak ada file .lay di dalam zip"
        val view = try {
            MameLayout.mainView(MameLayout.parse(layoutText))
        } catch (e: Exception) {
            return "File .lay tidak bisa dibaca"
        } ?: return "Layout tidak punya layar game"
        dir.mkdirs()
        for (portrait in listOf(false, true)) {
            val plan = MameLayout.plan(view, wholeLayout = portrait) ?: return "Ukuran layout tidak masuk akal"
            val canvasBitmap = render(plan, files) ?: return "Gambar artwork tidak bisa dibaca"
            val target = target(dir, rom, portrait)
            target.outputStream().use { canvasBitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            canvasBitmap.recycle()
        }
        return null
    }

    private fun render(plan: MameLayout.Plan, files: Map<String, ByteArray>): Bitmap? {
        val out = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        var drawn = 0
        for (placed in plan.items) {
            val box = RectF(placed.box.x, placed.box.y, placed.box.right, placed.box.bottom)
            val color = placed.element.color
            if (color != null) {
                paint.color = color
                canvas.drawRect(box, paint)
                drawn++
                continue
            }
            val bytes = files[placed.element.file?.substringAfterLast('/')?.lowercase()] ?: continue
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0) continue
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= box.width()) sample *= 2  // no need for more pixels than we paint
            val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }) ?: continue
            canvas.drawBitmap(picture, null, box, paint)
            picture.recycle()
            drawn++
        }
        if (drawn == 0) return null
        // the game goes where the screen is: leave it open
        plan.screen?.let {
            val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
            canvas.drawRect(RectF(it.x, it.y, it.right, it.bottom), clear)
        }
        return out
    }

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
