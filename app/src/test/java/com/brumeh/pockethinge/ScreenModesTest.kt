package com.brumeh.pockethinge

import com.brumeh.pockethinge.screens.ScreenModes
import com.brumeh.pockethinge.screens.ScreenOffMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenModesTest {
    @Test
    fun modesFromAyanoesSetting() {
        assertEquals(ScreenOffMode.BOTTOM, ScreenOffMode.of("3"))
        assertEquals(ScreenOffMode.TOP, ScreenOffMode.of("4\n"))
        // Unset, "both" and AYANEO's unused mode 2 all count as both on.
        assertEquals(ScreenOffMode.NONE, ScreenOffMode.of(null))
        assertEquals(ScreenOffMode.NONE, ScreenOffMode.of("2"))
    }

    @Test
    fun bothOnWritesTheTopBrightnessAgain() {
        val cmd = ScreenModes.set(ScreenOffMode.NONE)
        assertTrue(cmd.startsWith("settings put global dual_display_mode 1;"))
        // Another value, then the user's own: the framework sets the top panel again.
        assertTrue(cmd.contains("screen_brightness \$((b % 254 + 1)); settings put system screen_brightness \$b"))
        // The bottom's touch reporting back on, which the wake fix may have left off.
        assertTrue(cmd.contains("echo 1 > /sys/bus/i2c/devices/2-005d/event_report"))
        assertEquals("settings put global dual_display_mode 3", ScreenModes.set(ScreenOffMode.BOTTOM))
    }

    @Test
    fun wakeFixTurnsTheDarkPanelsTouchOff() {
        assertEquals("echo 0 > /sys/bus/i2c/devices/2-005d/event_report", ScreenModes.wakeFix(root = true))
        assertTrue(ScreenModes.wakeFix(root = false).endsWith("dual_display_mode 3"))
    }

    @Test
    fun bothOnPutsTheTopPanelBackWhenItsLevelIsKnown() {
        assertTrue(ScreenModes.bothOn(topRaw = 9).contains("echo 9 > /sys/class/backlight/panel0-backlight/brightness"))
        assertTrue(!ScreenModes.bothOn().contains("panel0"))
    }
}
