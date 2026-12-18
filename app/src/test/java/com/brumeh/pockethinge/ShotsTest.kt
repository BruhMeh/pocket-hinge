package com.brumeh.pockethinge

import com.brumeh.pockethinge.screens.ShotWhat
import com.brumeh.pockethinge.screens.Shots
import com.brumeh.pockethinge.screens.Stitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.GregorianCalendar

class ShotsTest {
    @Test
    fun displaysByHwcIndex() {
        val dump = """
            Display 4630946708815090308 (HWC display 3): port=132 pnpId=QCM displayName=""
            Display 4630946412288502659 (HWC display 0): port=131 pnpId=QCM displayName=""
        """.trimIndent()
        assertEquals("4630946412288502659" to "4630946708815090308", Shots.displays(dump))
        assertNull(Shots.displays("Display 1 (HWC display 0): port=131"))
    }

    @Test
    fun autoTakesTheBottomOnlyWithAnApp() {
        assertEquals(true to true, Shots.targets(ShotWhat.AUTO, bottomApp = true))
        assertEquals(true to false, Shots.targets(ShotWhat.AUTO, bottomApp = false))
        assertEquals(false to true, Shots.targets(ShotWhat.BOTTOM, bottomApp = false))
        assertEquals(true to true, Shots.targets(ShotWhat.BOTH, bottomApp = false))
        assertEquals(true to false, Shots.targets(ShotWhat.TOP, bottomApp = true))
    }

    @Test
    fun bottomCentredUnderTheTop() {
        assertEquals(Stitch(1920, 1848, 448, 1080), Shots.stitch(1920, 1080, 1024, 768))
    }

    @Test
    fun namesShareTheStamp() {
        val stamp = Shots.stamp(GregorianCalendar(2026, 11, 17, 21, 40, 12).time)
        assertEquals("Screenshot_20261217-214012_both.png", Shots.name(stamp, "both"))
    }

    @Test
    fun scriptCapturesInParallelAndOpensTheFiles() {
        val script = Shots.script(listOf("11", "22"))
        // Stale files from an earlier run go first, so a failed capture can't pass for a new one.
        assertTrue(script.startsWith("rm -f ${Shots.file(0)} ${Shots.file(1)};"))
        assertTrue(script.contains("screencap -p -d 11 ${Shots.file(0)} & screencap -p -d 22 ${Shots.file(1)} & wait;"))
        assertTrue(script.endsWith("chmod 644 ${Shots.file(0)} ${Shots.file(1)}"))
    }
}
