package id.atla5s.fbneo

/** Addresses in the libretro thumbnail collection (the one RetroArch uses). */
object CoverNames {
    private const val BASE = "https://thumbnails.libretro.com/FBNeo%20-%20Arcade%20Games"
    private val folders = listOf("Named_Boxarts", "Named_Titles", "Named_Snaps")

    /** Characters the collection replaces with "_" in file names. */
    fun fileName(title: String): String = title.map { if (it in "&*/:`<>?\\|\"") '_' else it }.joinToString("")

    fun urls(title: String): List<String> {
        val name = java.net.URLEncoder.encode(fileName(title), "UTF-8").replace("+", "%20")
        return folders.map { "$BASE/$it/$name.png" }
    }
}
