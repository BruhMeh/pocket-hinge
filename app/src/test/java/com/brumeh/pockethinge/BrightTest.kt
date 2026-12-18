package com.brumeh.pockethinge

import com.brumeh.pockethinge.screens.Bright
import com.brumeh.pockethinge.screens.TintKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrightTest {
    @Test
    fun percentRoundTripsAndNeverReachesBlack() {
        assertEquals(255, Bright.toValue(100))
        assertEquals(Bright.toValue(1), Bright.toValue(0))
        assertEquals(1, Bright.toPct(0))
        assertEquals(18, Bright.toPct(46))
        (1..100).forEach { assertEquals(it, Bright.toPct(Bright.toValue(it))) }
    }

    @Test
    fun topValueTurnsAutomaticOff() {
        assertEquals("0,128", Bright.topValue(50))
        assertEquals(50, Bright.topPct("0,128"))
        assertNull(Bright.topPct("1,128"))
        assertNull(Bright.topPct(","))
    }

    @Test
    fun tintStaysBelowTheTouchBlockingAlpha() {
        assertEquals(0.4f, Bright.alpha(100), 0.001f)
        assertEquals(0f, Bright.alpha(-5), 0.001f)
        assertTrue(Bright.alpha(1000) <= 0.8f)
        assertEquals(0xFF, Bright.tintColor(TintKind.WARM) ushr 24)
    }

    @Test
    fun topValueKeepsThePanelLevelWhenKnown() {
        assertEquals("settings put system screen_brightness_mode 0; settings put system screen_brightness 1", Bright.topCommand("0,1"))
        // The raw part is written after the setting, once the framework has set its own level.
        val cmd = Bright.topCommand("0,1,9")
        assertTrue(cmd.startsWith("settings put system screen_brightness_mode 0; settings put system screen_brightness 1; "))
        assertTrue(cmd.contains("[ \"\$c\" = \"\$l\" ] && break"))
        assertTrue(cmd.endsWith("{ echo 9 > /sys/class/backlight/panel0-backlight/brightness; } 2>/dev/null; true"))
        assertEquals("settings delete system screen_brightness_mode; settings put system screen_brightness 1", Bright.topCommand(",1"))
        assertEquals("0,1", Bright.topSetting("0,1,9"))
        assertEquals(1, Bright.topPct("0,1,9"))
    }

    @Test fun theTopEntryIsGoneOnlyWhenSomethingElsePutTheSettingBack() {
        // Hinge set 50; the setting is 1 again, as before, by another hand: the old panel level 3 is not written.
        assertTrue(Bright.topGone(before = "0,1,3", set = "0,50", now = "0,1,2"))
        // Hinge itself moved back to 1: the framework's level differs from AYANEO's 9, which stays to put back.
        assertEquals(false, Bright.topGone(before = "0,1,9", set = "0,1", now = "0,1,1"))
        // Hinge's 50 still holds.
        assertEquals(false, Bright.topGone(before = "0,1,3", set = "0,50", now = "0,50,400"))
        assertEquals(false, Bright.topGone(before = "0,1,3", set = null, now = "0,1,2"))
    }
}
