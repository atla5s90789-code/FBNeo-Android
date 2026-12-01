package id.atla5s.fbneo

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Saving, picking and downloading pictures. All functions block: call off the main thread. */
object Covers {
    enum class Result { SAVED, NOT_FOUND, NO_CONNECTION }

    private const val TAG = "FbneoCover"
    private const val LIMIT = 8 * 1024 * 1024

    private fun readLimited(input: java.io.InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(32 * 1024)
        while (true) {
            val got = input.read(chunk)
            if (got < 0) return out.toByteArray()
            out.write(chunk, 0, got)
            if (out.size() > LIMIT) return null
        }
    }

    /** Decodes at no more than about [size] pixels and writes it to [target]. */
    private fun store(data: ByteArray, target: File, size: Int, format: Bitmap.CompressFormat): Boolean {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / (sample * 2) >= size) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return false
        target.parentFile?.mkdirs()
        val temporary = File(target.path + ".tmp")
        val ok = temporary.outputStream().use { bitmap.compress(format, 90, it) } && temporary.renameTo(target)
        if (!ok) temporary.delete()
        return ok
    }

    fun coverFile(folder: File, id: String) = File(folder, "$id.png")

    fun remove(folder: File, id: String) {
        listOf("png", "jpg").forEach { File(folder, "$id.$it").delete() }
    }

    /** Copies a picture the user picked from the phone. */
    fun importPicture(resolver: ContentResolver, uri: Uri, target: File, size: Int,
                      format: Bitmap.CompressFormat): Boolean = try {
        val data = resolver.openInputStream(uri)?.use(::readLimited)
        data != null && store(data, target, size, format)
    } catch (e: IOException) {
        false
    } catch (e: SecurityException) {
        false
    }

    /** Box art first, then the title screen, then a gameplay picture. */
    fun download(game: Game, folder: File): Result {
        for (address in CoverNames.urls(game.title)) {
            try {
                val connection = URL(address).openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                try {
                    val code = connection.responseCode
                    Log.i(TAG, "$code $address")
                    if (code == HttpURLConnection.HTTP_NOT_FOUND) continue
                    if (code != HttpURLConnection.HTTP_OK) return Result.NO_CONNECTION
                    val data = connection.inputStream.use(::readLimited) ?: continue
                    if (store(data, coverFile(folder, game.id), 640, Bitmap.CompressFormat.PNG)) return Result.SAVED
                } finally {
                    connection.disconnect()
                }
            } catch (e: IOException) {
                Log.w(TAG, "$address: $e")
                return Result.NO_CONNECTION
            }
        }
        return Result.NOT_FOUND
    }
}
