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

    @Test
    fun darkBottomNeverTouchesTheModeSetting() {
        assertEquals(ScreenOffMode.BOTTOM, ScreenModes.modeOf(ScreenModes.DARK))
        assertEquals(ScreenOffMode.TOP, ScreenModes.modeOf("4"))
        assertEquals(
            "echo 0 > /sys/class/backlight/panel1-backlight/brightness; echo 0 > /sys/bus/i2c/devices/2-005d/event_report",
            ScreenModes.dark(),
        )
        assertTrue(
            ScreenModes.undark(38).startsWith(
                "echo 38 > /sys/class/backlight/panel1-backlight/brightness; echo 1 > /sys/bus/i2c/devices/2-005d/event_report; ",
            ),
        )
        // The mode only when it is not both-on already (something else turned the bottom off since).
        assertTrue(ScreenModes.undark(38).contains("[ \"\$(settings get global dual_display_mode)\" = 1 ] || { settings put global dual_display_mode 1;"))
        assertTrue(!ScreenModes.dark().contains("dual_display_mode"))
        assertTrue(ScreenModes.darkAfterWake().contains("echo 0 > /sys/class/backlight/panel1-backlight/brightness"))
    }

    @Test
    fun anUnreadableBacklightCountsAsStillDark() {
        assertTrue(ScreenModes.stillDark("1") { 0 })
        assertTrue(ScreenModes.stillDark("1") { null })
        assertTrue(!ScreenModes.stillDark("1") { 38 })
        // AYANEO's own bottom off is not Hinge's dark bottom, and the node is not read for it.
        assertTrue(!ScreenModes.stillDark("3") { error("not read") })
    }
}
