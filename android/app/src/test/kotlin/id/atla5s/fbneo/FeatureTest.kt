package id.atla5s.fbneo

import android.view.KeyEvent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class FeatureTest {
    @Test fun cheatsComeBackAndDamagedLinesAreSkipped() {
        val list = listOf(Cheat(0x12AB, 0, false, 9, true, "Nyawa"), Cheat(4, 3, true, 99999999, false, "a|b\nc"))
        val back = Cheat.decode(Cheat.encode(list))
        assertEquals(list[0], back[0])
        assertEquals("a|b c".replace('|', '/'), back[1].name)
        assertEquals(1, Cheat.decode("rusak\n-1|0|0|1|1|x\n1|9|0|1|1|x\n1|0|0|y|1|x\n2|1|0|5|1|ok\n").size)
    }

    @Test fun onlyEnabledCheatsAreLocked() {
        val list = listOf(Cheat(1, 0, false, 5, false, "mati"), Cheat(8, 2, true, 1234, true, "aktif"))
        assertArrayEquals(longArrayOf(8, 2, 1, 1234), Cheat.freezes(list))
    }

    @Test fun controllerButtons() {
        assertEquals(0, Gamepad.map(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(3, Gamepad.map(KeyEvent.KEYCODE_BUTTON_START))
        assertEquals(Gamepad.REWIND, Gamepad.map(KeyEvent.KEYCODE_BUTTON_L2))
        assertNull(Gamepad.map(KeyEvent.KEYCODE_VOLUME_UP))
        assertNull(Gamepad.map(KeyEvent.KEYCODE_BACK))
    }

    @Test fun stickAndHat() {
        assertEquals(0, Gamepad.directions(0f, 0f, 0.3f, -0.3f))
        assertEquals((1 shl 4) or (1 shl 7), Gamepad.directions(0f, 0f, 0.9f, -0.9f))
        assertEquals(1 shl 6, Gamepad.directions(-1f, 0f, 0.9f, 0f))  // the hat wins
    }

    @Test fun favouritesFirstAndSearch() {
        val games = listOf("kof98" to "King of Fighters 98", "dino" to "Cadillacs and Dinosaurs", "sf2" to "Street Fighter II")
            .map { Game(File("${it.first}.zip"), it.second) }
        assertEquals(listOf("dino", "kof98", "sf2"), Games.arrange(games, emptySet(), "").map { it.id })
        assertEquals(listOf("sf2", "dino", "kof98"), Games.arrange(games, setOf("sf2"), " ").map { it.id })
        assertEquals(listOf("kof98", "sf2"), Games.arrange(games, emptySet(), "FIGHT").map { it.id })
        assertEquals(listOf("dino"), Games.arrange(games, emptySet(), "dino").map { it.id })
    }
}
