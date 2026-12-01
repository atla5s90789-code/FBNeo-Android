package id.atla5s.fbneo

import android.graphics.*
import android.graphics.drawable.Drawable
import android.util.LruCache
import java.io.File

/** Card picture: the user's cover image if there is one, otherwise a generated one. */
class CardArt(private val game: Game, private val cover: Bitmap?, private val radius: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val box = RectF(bounds)
        if (cover != null) {
            val scale = maxOf(box.width() / cover.width, box.height() / cover.height)
            val matrix = Matrix()
            matrix.setScale(scale, scale)
            matrix.postTranslate(box.left + (box.width() - cover.width * scale) / 2,
                box.top + (box.height() - cover.height * scale) / 2)
            paint.shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                .apply { setLocalMatrix(matrix) }
            canvas.drawRoundRect(box, radius, radius, paint)
            return
        }
        paint.shader = LinearGradient(box.left, box.top, box.right, box.bottom,
            color(game.id, 0.65f, 0.75f), color(game.id, 0.85f, 0.28f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.shader = null
        paint.color = Color.argb(235, 255, 255, 255)
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        paint.textSize = box.height() * 0.30f
        // text in brackets is the ROM revision, not part of the name
        val initials = game.title.substringBefore('(').split(' ').filter { it.firstOrNull()?.isLetterOrDigit() == true }
            .take(3).joinToString("") { it.take(1).uppercase() }
        canvas.drawText(initials, box.centerX(), box.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private val cache = LruCache<String, Bitmap>(24)

        fun forget() = cache.evictAll()

        fun color(id: String, saturation: Float, value: Float): Int {
            val hue = ((id.hashCode() % 360) + 360) % 360
            return Color.HSVToColor(floatArrayOf(hue.toFloat(), saturation, value))
        }

        /** covers/<rom name>.png or .jpg, scaled down while decoding to save memory. */
        fun cover(folder: File, id: String, size: Int): Bitmap? {
            cache.get(id)?.let { return it }
            val file = listOf("png", "jpg").map { File(folder, "$id.$it") }.firstOrNull { it.isFile }
                ?: return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            var sample = 1
            while (minOf(options.outWidth, options.outHeight) / (sample * 2) >= size) sample *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = sample
            return BitmapFactory.decodeFile(file.path, options)?.also { cache.put(id, it) }
        }
    }
}
