package id.atla5s.fbneo

import android.content.Context
import java.io.File

data class Game(val file: File, val title: String) {
    val id: String get() = file.nameWithoutExtension.lowercase()
}

object Games {
    /** BIOS and device sets: needed by other games but not playable on their own. */
    private val bios = setOf(
        "neogeo", "neocdz", "pgm", "pgm2", "skns", "decocass", "isgsm", "midssio", "nmk004",
        "ym2608", "cchip", "bubsys", "namcoc69", "namcoc70", "namcoc75", "coleco", "fdsbios",
        "msx", "spectrum", "spec128", "channelf",
    )

    /** assets/titles.tsv is generated from FBNeo's gamelist.txt during the build. */
    private fun titles(context: Context): Map<String, String> = try {
        context.assets.open("titles.tsv").bufferedReader().useLines { lines ->
            lines.mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) line.substring(0, tab) to line.substring(tab + 1) else null
            }.toMap()
        }
    } catch (e: java.io.IOException) {
        emptyMap()
    }

    fun scan(context: Context, folder: File): List<Game> {
        val names = titles(context)
        return folder.listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in setOf("zip", "7z") }
            .filter { it.nameWithoutExtension.lowercase() !in bios }
            .map { Game(it, names[it.nameWithoutExtension.lowercase()] ?: it.nameWithoutExtension) }
            .sortedBy { it.title.lowercase() }
    }
}
