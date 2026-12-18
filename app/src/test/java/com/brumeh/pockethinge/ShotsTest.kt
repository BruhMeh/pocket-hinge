package com.brumeh.pockethinge

import com.brumeh.pockethinge.screens.ShotWhat
import com.brumeh.pockethinge.screens.Shots
import com.brumeh.pockethinge.screens.Stitch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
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
    fun rootCapturesAreHingesAlone() {
        val script = Shots.rootScript(listOf("11", "22"), "/data/user/0/app/cache/shots", 10214)
        val files = "/data/user/0/app/cache/shots/0.png /data/user/0/app/cache/shots/1.png"
        assertTrue(script.contains("screencap -p -d 11 /data/user/0/app/cache/shots/0.png & screencap -p -d 22 /data/user/0/app/cache/shots/1.png & wait"))
        assertTrue(script.contains("chown 10214:10214 $files; chmod 600 $files"))
    }

    @Test
    fun shellCapturesStayPrivateAndComeBackInOrder() {
        val script = Shots.shellScript(listOf("11", "22"))
        // umask first: the files are never readable by other apps, not even for a moment.
        assertTrue(script.startsWith("umask 077;"))
        val mark = script.substringAfter("echo ").substringBefore(";")
        val enc = Base64.getEncoder()
        val a = byteArrayOf(1, 2, 3)
        val b = byteArrayOf(9)
        val pics = Shots.pictures("$mark\n${enc.encodeToString(a)}\n$mark\n${enc.encodeToString(b)}")
        assertArrayEquals(a, pics[0])
        assertArrayEquals(b, pics[1])
        // A failed capture prints nothing after its mark: an empty picture, not a shifted list.
        assertEquals(0, Shots.pictures("$mark\n\n$mark\n${enc.encodeToString(b)}")[0].size)
    }
}
