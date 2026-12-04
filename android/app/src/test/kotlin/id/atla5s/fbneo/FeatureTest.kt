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

class ArtworkTest {
    private fun frame(w: Int, h: Int, l: Int, t: Int, r: Int, b: Int) =
        { x: Int, y: Int -> if (x in l until r && y in t until b) 0 else 255 }

    @Test fun findsTheOpeningOfAFrame() {
        val hole = Artwork.findHole(1000, 500, frame(1000, 500, 200, 50, 800, 450))!!
        assertEquals(0.2f, hole.left, 0.001f)
        assertEquals(0.8f, hole.right, 0.001f)
        assertEquals(0.1f, hole.top, 0.001f)
        assertEquals(0.9f, hole.bottom, 0.001f)
    }

    @Test fun solidPicturesAndSpecksHaveNoOpening() {
        assertNull(Artwork.findHole(1000, 500) { _, _ -> 255 })
        assertNull(Artwork.findHole(1000, 500, frame(1000, 500, 495, 245, 505, 255)))
    }

    @Test fun wholeyTransparentPictureCountsAsOneBigOpening() {
        val hole = Artwork.findHole(100, 100) { _, _ -> 0 }!!
        assertEquals(0f, hole.left, 0f)
        assertEquals(1f, hole.right, 0f)
    }

    @Test fun fileOrder() {
        val names = Artwork.candidates(File("a"), "sf2", true).map { it.name }
        assertEquals("sf2_potret.png", names.first())
        assertEquals(true, names.indexOf("default_potret.png") < names.indexOf("sf2.png"))
        assertEquals(listOf("sf2.png", "sf2.jpg", "sf2.webp", "default.png"), Artwork.candidates(File("a"), "sf2", false).map { it.name }.take(4))
        assertEquals("a/default_potret.png", Artwork.target(File("a"), null, true).path)
    }
}

class MameLayoutTest {
    private val xml = """<!-- sengoku3.lay -->
<mamelayout version="2">
  <element name="neogeo"><image file="ng_marq.png" /></element>
  <element name="mini"><image file="sengoku3.png" /></element>
  <element name="bezel"><image file="neogeo_bezel.png" /></element>
  <element name="cpo"><image file="neogeo_cpo.png" /></element>
  <element name="digit" defstate="10"><led7seg><color red="1.0" green="0.3" blue="0.0" /></led7seg></element>
  <view name="Upright_Artwork">
    <screen index="0"><bounds x="580" y="735" width="2840" height="2130" /></screen>
    <bezel element="bezel"><bounds x="0" y="0" width="4000" height="3600" /></bezel>
    <marquee element="mini"><bounds x="3070" y="-1038" width="782" height="950" /></marquee>
    <marquee element="neogeo"><bounds x="0" y="-1126" width="4000" height="1106" /></marquee>
    <cpanel element="cpo"><bounds x="0" y="3600" width="4000" height="1504" /></cpanel>
    <cpanel name="digit1" element="digit"><bounds x="712" y="3751" width="86" height="115" /></cpanel>
  </view>
  <view name="Marquee_Only">
    <marquee element="mini"><bounds x="3070" y="-1038" width="782" height="950" /></marquee>
  </view>
</mamelayout>"""

    @Test fun readsViewsAndSkipsDigits() {
        val layout = MameLayout.parse(xml)
        assertEquals(2, layout.views.size)
        val view = MameLayout.mainView(layout)!!
        assertEquals("Upright_Artwork", view.name)
        assertEquals(4, view.items.size)  // the digit has no picture
        assertEquals(2840f, view.screen!!.w, 0f)
    }

    @Test fun uprightPlanKeepsMarqueeAndPanel() {
        val plan = MameLayout.plan(MameLayout.mainView(MameLayout.parse(xml))!!, true)!!
        // 4000 wide, from -1126 to 5104 high
        assertEquals(2048, plan.height)
        assertEquals(Math.round(4000 * 2048f / 6230f), plan.width)
        assertEquals(4, plan.items.size)
        val screen = plan.screen!!
        assert(screen.y > 0 && screen.bottom < plan.height)
    }

    @Test fun sidewaysPlanKeepsOnlyTheFrame() {
        val plan = MameLayout.plan(MameLayout.mainView(MameLayout.parse(xml))!!, false)!!
        assertEquals(1, plan.items.size)  // only the bezel
        assertEquals(2048, plan.width)
        assertEquals(Math.round(3600 * 2048f / 4000f), plan.height)
    }

    @Test fun noScreenMeansNoPlan() {
        assertNull(MameLayout.mainView(MameLayout.parse("<mamelayout><view name=\"x\"/></mamelayout>")))
    }

    @Test fun doctypeIsRefused() {
        var refused = false
        try { MameLayout.parse("<!DOCTYPE a [<!ENTITY b SYSTEM \"file:///etc/passwd\">]><mamelayout/>") } catch (e: Exception) { refused = true }
        assertEquals(true, refused)
    }
}

class ProfileTest {
    @Test fun frameskipModes() {
        assertEquals("disabled", Store.frameskipOptions(0)["fbneo-frameskip-type"])
        assertEquals("Auto", Store.frameskipOptions(Store.AUTO_FRAMESKIP)["fbneo-frameskip-type"])
        assertEquals("Fixed", Store.frameskipOptions(2)["fbneo-frameskip-type"])
        assertEquals("2", Store.frameskipOptions(2)["fbneo-fixed-frameskip"])
        assertEquals("0", Store.frameskipOptions(Store.AUTO_FRAMESKIP)["fbneo-fixed-frameskip"])
        assertEquals("Auto", Store.frameskipOptions(7)["fbneo-frameskip-type"])
        assertEquals("50", Store.frameskipOptions(7)["fbneo-skip-percent"])
        assertEquals("0", Store.frameskipOptions(2)["fbneo-skip-percent"])
        assertEquals("66%", Store.frameskipName(Store.MAX_FRAMESKIP))
        // frame delay never eats the time the core needs
        assertEquals(8.0, Store.safeDelay(8, 16.7, 3.0), 0.01)
        assertEquals(0.0, Store.safeDelay(8, 16.7, 15.0), 0.01)
        assertEquals(0.0, Store.safeDelay(8, 16.7, 40.0), 0.01)
    }

    @Test fun profilesGetLighterStepByStep() {
        val cpu = Store.profiles.map { it.cpu.removeSuffix("%").toInt() }
        assertEquals(cpu.sortedDescending(), cpu)
        assertEquals("Seimbang", Store.profiles[1].name)
        assertEquals(false, Store.profiles.last().rewind)
    }
}

class AudioStretchTest {
    @Test fun keepsUpMeansNoChange() {
        val s = AudioStretch()
        repeat(30) { s.measure(10.0, 16.7) }
        assertEquals(1.0, s.factor(), 0.0)
        val input = shortArrayOf(1, 2, 3, 4)
        val out = ShortArray(16)
        assertEquals(4, s.stretch(input, 4, s.factor(), out))
        assertArrayEquals(input, out.copyOf(4))
    }

    @Test fun slowGameGetsLongerSound() {
        val s = AudioStretch()
        repeat(60) { s.measure(25.0, 20.0) }  // 25 % too slow
        val f = s.factor()
        assertEquals(1.25 * 1.03, f, 0.02)
        val input = ShortArray(200) { (it / 2 * 100).toShort() }  // 100 frames, rising ramp
        val out = ShortArray(400)
        val written = s.stretch(input, 200, f, out)
        assertEquals(Math.round(100 * f).toInt() * 2, written)
        // a ramp stays a ramp: nothing jumps
        var biggest = 0
        for (i in 1 until written / 2) biggest = maxOf(biggest, Math.abs(out[i * 2] - out[(i - 1) * 2]))
        assert(biggest < 100) { "jump of $biggest" }
    }

    @Test fun limitedAndSafe() {
        val s = AudioStretch()
        repeat(60) { s.measure(200.0, 16.7) }
        assertEquals(2.5, s.factor(), 0.0)
        assertEquals(0, s.stretch(ShortArray(0), 0, 2.0, ShortArray(8)))
        assertEquals(8, s.stretch(ShortArray(4), 4, 2.5, ShortArray(8)))  // cut at the output size
    }
}
