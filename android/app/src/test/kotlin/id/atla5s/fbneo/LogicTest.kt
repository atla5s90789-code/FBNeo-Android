package id.atla5s.fbneo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class LogicTest {
    // landscape and portrait sizes of a few phones, in pixels
    private val screens = listOf(2160f to 1080f, 1080f to 2160f, 1280f to 720f, 720f to 1280f, 1920f to 1080f, 1080f to 1920f)

    @Test fun defaultControlsAreOnScreenAndDoNotOverlap() {
        for ((w, h) in screens) {
            val all = ControlLayout(w, h).controls
            for (c in all) {
                assertTrue("${c.id} on ${w}x$h", c.x - c.halfWidth >= 0 && c.x + c.halfWidth <= w)
                assertTrue("${c.id} on ${w}x$h", c.y - c.halfHeight >= 0 && c.y + c.halfHeight <= h)
            }
            for (i in all.indices) for (j in i + 1 until all.size) {
                val a = all[i]
                val b = all[j]
                val apart = if (a.round && b.round) hypot(a.x - b.x, a.y - b.y) >= a.halfWidth + b.halfWidth
                else Math.abs(a.x - b.x) >= a.halfWidth + b.halfWidth || Math.abs(a.y - b.y) >= a.halfHeight + b.halfHeight
                assertTrue("${a.id} overlaps ${b.id} on ${w}x$h", apart)
            }
        }
    }

    @Test fun savedLayoutComesBack() {
        val first = ControlLayout(2000f, 1000f)
        first.move(first.get("b1"), 500f, 250f)
        first.resize(first.get("b1"), 0.5f)
        val second = ControlLayout(1000f, 500f)
        second.apply(first.encode())
        assertEquals(250f, second.get("b1").x, 0.01f)
        assertEquals(125f, second.get("b1").y, 0.01f)
        assertEquals(1.5f, second.get("b1").scale, 0.001f)
    }

    @Test fun movingAndResizingStayInLimits() {
        val layout = ControlLayout(2000f, 1000f)
        val pad = layout.get(ControlLayout.PAD)
        layout.move(pad, -50f, 5000f)
        assertEquals(0f, pad.x, 0f)
        assertEquals(1000f, pad.y, 0f)
        layout.resize(pad, 99f)
        assertEquals(ControlLayout.MAX_SCALE, pad.scale, 0f)
        layout.resize(pad, -99f)
        assertEquals(ControlLayout.MIN_SCALE, pad.scale, 0f)
    }

    @Test fun damagedSaveKeepsDefaults() {
        val layout = ControlLayout(2000f, 1000f)
        val before = layout.encode()
        layout.apply("b1:x,y,z;nothing:1,1,1;b2:NaN,0.5,1;b3:0.5;;")
        assertEquals(before, layout.encode())
    }

    @Test fun coverAddresses() {
        assertEquals("Street Fighter II_ The World Warrior", CoverNames.fileName("Street Fighter II: The World Warrior"))
        assertEquals("A _ B _ C_", CoverNames.fileName("A / B & C?"))
        val urls = CoverNames.urls("Metal Slug - Super Vehicle-001 (+test)")
        assertEquals("https://raw.githubusercontent.com/libretro-thumbnails/FBNeo_-_Arcade_Games/master/Named_Boxarts/" +
            "Metal%20Slug%20-%20Super%20Vehicle-001%20%28%2Btest%29.png", urls.first())
        assertEquals(6, urls.size)
    }
}
