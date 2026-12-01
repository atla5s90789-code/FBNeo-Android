package id.atla5s.fbneo

/** One number in the game's RAM that the player found. Plain Kotlin so it can be unit tested. */
data class Cheat(
    val address: Int, val type: Int, val bcd: Boolean, val value: Long,
    val enabled: Boolean, val name: String,
) {
    companion object {
        val typeNames = listOf("1 byte", "2 byte", "4 byte", "4 byte (68000)")

        /** One line per cheat: address|type|bcd|value|enabled|name */
        fun encode(list: List<Cheat>): String = list.joinToString("") {
            val name = it.name.replace('|', '/').replace('\n', ' ')
            "${it.address}|${it.type}|${if (it.bcd) 1 else 0}|${it.value}|${if (it.enabled) 1 else 0}|$name\n"
        }

        /** Damaged lines are skipped. */
        fun decode(text: String): List<Cheat> = text.lines().mapNotNull { line ->
            val parts = line.split('|', limit = 6)
            if (parts.size < 6) return@mapNotNull null
            val address = parts[0].toIntOrNull() ?: return@mapNotNull null
            val type = parts[1].toIntOrNull() ?: return@mapNotNull null
            val value = parts[3].toLongOrNull() ?: return@mapNotNull null
            if (address < 0 || type !in typeNames.indices || value < 0) return@mapNotNull null
            Cheat(address, type, parts[2] == "1", value, parts[4] == "1", parts[5])
        }

        /** The form the native side takes: address, type, bcd, value for each enabled cheat. */
        fun freezes(list: List<Cheat>): LongArray = list.filter { it.enabled }
            .flatMap { listOf(it.address.toLong(), it.type.toLong(), if (it.bcd) 1L else 0L, it.value) }
            .toLongArray()

        fun hex(address: Int) = "0x%06X".format(address)
    }
}
