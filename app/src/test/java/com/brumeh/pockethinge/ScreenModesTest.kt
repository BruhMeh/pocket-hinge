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
    fun panelPowerNeverTouchesTheModeSetting() {
        assertEquals(ScreenOffMode.BOTTOM, ScreenModes.modeOf(ScreenModes.POWER_BOTTOM))
        assertEquals(ScreenOffMode.TOP, ScreenModes.modeOf(ScreenModes.POWER_TOP))
        assertEquals(ScreenOffMode.TOP, ScreenModes.modeOf("4"))
        val off = ScreenModes.powerOff(ScreenOffMode.TOP, 111L, "/data/app/x/base.apk")
        assertEquals(
            "cp '/data/app/x/base.apk' /data/local/tmp/pockethinge-panel.apk && chmod 644 /data/local/tmp/pockethinge-panel.apk && " +
                "CLASSPATH=/data/local/tmp/pockethinge-panel.apk app_process /system/bin com.brumeh.pockethinge.screens.PanelPowerCli off top 111 || " +
                "{ r=\$?; rm -f /data/local/tmp/pockethinge-panel.apk; (exit \$r); }",
            off,
        )
        val on = ScreenModes.powerOn(ScreenOffMode.BOTTOM, 222L)
        assertTrue(on.startsWith("mv /data/local/tmp/pockethinge-panel.apk /data/local/tmp/pockethinge-panel.apk.on 2>/dev/null; "))
        assertTrue(on.contains("PanelPowerCli on bottom 222 || "))
        assertTrue(on.contains("[ -f /data/local/tmp/pockethinge-panel.apk.on ] && CLASSPATH=/data/local/tmp/pockethinge-panel.apk.on "))
        // The sleep-and-wake fallback only for a panel still off after the other runner had 3 s.
        val fallback = on.indexOf("input keyevent SLEEP")
        val check = on.indexOf("] || { echo 1 > /sys/bus/i2c/devices/2-005d/event_report; input keyevent SLEEP")
        assertTrue(on, check in 0 until fallback && on.substring(0, check).contains("powerMode=On"))
        // The mode only when it is not both-on already (something else switched it since).
        assertTrue(on.contains("[ \"\$(settings get global dual_display_mode)\" = 1 ] || { settings put global dual_display_mode 1;"))
        assertTrue(!off.contains("dual_display_mode"))
        assertTrue(ScreenModes.powerMode(222L).contains("'^Display 222 (internal'"))
        // The hold stops once the copy is gone (Both screens on moved it aside).
        assertTrue(ScreenModes.holdAfterWake(ScreenOffMode.BOTTOM, 222L).contains("[ -f /data/local/tmp/pockethinge-panel.apk ]"))
    }

    @Test
    fun anUnreadablePowerModeCountsAsStillOff() {
        assertEquals(true, ScreenModes.isOff("powerMode=Off\n"))
        assertEquals(false, ScreenModes.isOff("powerMode=On"))
        assertEquals(null, ScreenModes.isOff(""))
        assertTrue(ScreenModes.stillOff("1") { true })
        assertTrue(ScreenModes.stillOff("1") { null })
        assertTrue(!ScreenModes.stillOff("1") { false })
        // AYANEO's own screen off is not Hinge's panel off, and the panel is not read for it.
        assertTrue(!ScreenModes.stillOff("3") { error("not read") })
    }

    @Test
    fun panelIdsComeFromSurfaceFlingerWithThePrimaryOnTop() {
        val out = """
            Display 4630946412288502659 (internal, primary, "")
            Display 4630946708815090308 (internal, "")
        """.trimIndent()
        assertEquals(4630946412288502659L to 4630946708815090308L, ScreenModes.panelIds(out))
        // Another unit, the bottom listed first: the primary is still the top.
        assertEquals(5L to 7L, ScreenModes.panelIds("Display 7 (internal, \"\")\nDisplay 5 (internal, primary, \"\")"))
        // Not two internal panels, or no primary: no ids (the mode switch is used instead).
        assertEquals(null, ScreenModes.panelIds("Display 5 (internal, primary, \"\")"))
        assertEquals(null, ScreenModes.panelIds("Display 5 (internal, \"\")\nDisplay 7 (internal, \"\")"))
        assertEquals(null, ScreenModes.panelIds(""))
        assertEquals(null, ScreenModes.panelIds(null))
    }

    @Test
    fun theFirmwaresStartupTraceIsDroppedFromCommandOutput() {
        val out = """
            java.lang.NumberFormatException: For input string: ""
            	at java.lang.Integer.parseInt(Integer.java:757)
            	at android.os.SystemProperties.<clinit>(SystemProperties.java:94)
            	at com.android.internal.os.RuntimeInit.main(RuntimeInit.java:349)
            no panel 2
        """.trimIndent()
        assertEquals("no panel 2", ScreenModes.withoutStartupTrace(out))
        // Another error and its own trace stay.
        val other = "java.lang.SecurityException: nope\n\tat a.b(C.java:1)\nok"
        assertEquals(other, ScreenModes.withoutStartupTrace(other))
    }

    @Test
    fun aScreenCommandIsShortInTheReport() {
        assertEquals("panel off bottom 222", ScreenModes.brief(ScreenModes.powerOff(ScreenOffMode.BOTTOM, 222L, "/x/base.apk")))
        assertEquals("panel on top 111", ScreenModes.brief(ScreenModes.powerOn(ScreenOffMode.TOP, 111L)))
        assertEquals("settings put global dual_display_mode 3", ScreenModes.brief(ScreenModes.set(ScreenOffMode.BOTTOM)))
        assertEquals(100, ScreenModes.brief(ScreenModes.bothOn()).length)
    }

    @Test
    fun aScreenOffEntryLeftByAProcessThatIsGoneEndsAtStart() {
        // Kept from before the screen went off: both on ("1", or unset). Nothing kept: nothing to end.
        assertTrue(ScreenModes.endedAtStart("1"))
        assertTrue(ScreenModes.endedAtStart(""))
        assertTrue(!ScreenModes.endedAtStart(null))
        // AYANEO's own bottom off was there before Hinge's: that one is the user's, it stays.
        assertTrue(!ScreenModes.endedAtStart("3"))
    }
}
