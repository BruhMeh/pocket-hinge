package com.brumeh.pockethinge

import com.brumeh.pockethinge.touch.Contact
import com.brumeh.pockethinge.touch.GhostEnv
import com.brumeh.pockethinge.touch.GhostKind
import com.brumeh.pockethinge.touch.GhostPower
import com.brumeh.pockethinge.touch.GhostRawPoint
import com.brumeh.pockethinge.touch.GhostReportFile
import com.brumeh.pockethinge.touch.GhostReportHead
import com.brumeh.pockethinge.touch.GhostReportRoot
import com.brumeh.pockethinge.touch.GhostRound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class GhostReportFileTest {
    private val utc = TimeZone.getTimeZone("UTC")
    /** 22 Dec 2026 20:14 UTC. */
    private val at = 1_797_970_440_000L

    private fun touches(n: Int) = List(n) { i ->
        Contact(1_000L + i * 1_000, 300f, 520f, 40, size = 0.02f, pressure = 0.31f, tool = 1, device = "Someone's pad", group = i + 1, input = "touchscreen")
    }

    private val head = GhostReportHead(
        hinge = "1.0.0", firmware = "01.00_20261104", android = "13", device = "AYANEO Pocket DS", access = "root", madeAt = at + 19 * 60_000,
        hingeOn = listOf("lock bottom touch off", "panel shown", "keyboard off", "touchpad off"),
        ayaneo = mapOf("dual_display_mode" to "1", "dual_display_pointer_mode" to "0", "locked_focus_display_id" to "-1"),
        services = 2, controllers = 1, keyboards = 0, mice = 0,
    )

    private val env = GhostEnv(
        charger = "USB PD", volts = 9f, amps = 1.6f, skinC = 34f, cpuC = 46f,
        topOn = true, topPct = 40, topHz = 120, bottomOn = true, bottomPct = 30, bottomHz = 60, upMs = 125 * 60_000, interrupts = 31,
    )

    private fun round(n: Int, env: GhostEnv? = this.env, screen: List<Boolean>? = List(n) { true }, undelivered: List<GhostRawPoint>? = emptyList()) = GhostRound(
        GhostKind.STILL, 60_000, at, 722f, 541f, GhostPower(true, 31f), GhostPower(true, 32f), 2, 2, touches(n),
        screen = screen, env = env, undelivered = undelivered,
    )

    @Test fun theReportFollowsTheSample() {
        val t = GhostReportFile.text(head, listOf(round(9)), GhostReportRoot(mapOf("touchpad_mode" to "1", "workmode" to "normal_mode"), listOf("[  812.331] goodix: esd check ok")), utc)
        val lines = t.lines()
        assertEquals("Pocket Hinge ghost touch report", lines[0])
        assertEquals("Hinge 1.0.0 · firmware 01.00_20261104 · Android 13 · AYANEO Pocket DS · access: root", lines[1])
        assertEquals("Made 22 Dec 2026 20:33 · 1 round, 22 Dec 20:14-20:15 · 9 touches", lines[2])
        assertTrue("Hinge on: lock bottom touch off · panel shown · keyboard off · touchpad off" in lines)
        assertTrue("AYANEO settings: dual_display_mode 1 · dual_display_pointer_mode 0 · locked_focus_display_id -1" in lines)
        assertTrue("Accessibility services on: 2 (names not included)" in lines)
        assertTrue("Connected: 1 controller, 0 keyboards, 0 mice (names never included)" in lines)
        assertTrue(t, "1 still · 22 Dec 20:14 · 60 s · charging (USB PD, 9.0 V, max 1.6 A) · battery 31-32 °C, skin 34 °C, CPU 46 °C" in lines)
        assertTrue(t, "  top on, 40 %, 120 Hz · bottom on, 30 %, 60 Hz · DS up 2 h 05 min · services 2 at start, 2 at end" in lines)
        assertTrue(t, lines.any { it.startsWith("  9 touches") && "screen 9/9" in it })
        assertTrue(t, lines.any { it.startsWith("1  0:01.0  300,520  ") && it.endsWith("  finger  touchscreen  yes") })
        assertTrue("Touch chip: touchpad_mode 1 · workmode normal_mode" in lines)
        assertTrue(t, "Interrupts: round 1 +31" in lines)
        assertTrue("Sent by the touchscreen, not delivered by Android: round 1 0" in lines)
        assertTrue("Driver log lines during the rounds: 1" in lines)
        assertTrue("  [  812.331] goodix: esd check ok" in lines)
        assertTrue(lines.any { it.startsWith("Seen: 9 touches in round 1.") && "reported all of them" in it })
    }

    /** A value that couldn't be read leaves its part out: never a 0, never an empty "()". */
    @Test fun whatCantBeReadLeaves() {
        val t = GhostReportFile.text(head.copy(controllers = null, keyboards = null, mice = null, services = null, ayaneo = emptyMap(), hingeOn = emptyList()), listOf(round(0, env = null, screen = null, undelivered = null)), null, utc)
        assertFalse(t, "Connected" in t || "Accessibility services" in t || "AYANEO settings" in t || "Hinge on" in t)
        assertFalse(t, "skin" in t || "Hz" in t || "Interrupts" in t || "()" in t)
        assertTrue(t, "1 still · 22 Dec 20:14 · 60 s · charging · battery 31-32 °C" in t)
        assertFalse("no root section without root", "Touchscreen (root)" in t)
        assertFalse("no touches table without touches", "Touches (round" in t)
    }

    @Test fun namesOnlyWhenTickedAndNeverADevicesName() {
        val ticked = GhostReportFile.text(head.copy(serviceNames = listOf("Example Mapper", "Example Launcher")), listOf(round(3)), null, utc)
        assertTrue("Accessibility services on: 2 (Example Mapper, Example Launcher)" in ticked)
        assertFalse("a device's name left", "Someone" in ticked)
        val untouched = GhostReportFile.text(head, listOf(round(3)), null, utc)
        assertFalse("Example Mapper" in untouched)
    }

    @Test fun theTouchscreensUndeliveredTouches() {
        val t = GhostReportFile.text(head, listOf(round(2, undelivered = listOf(GhostRawPoint(120, 40), GhostRawPoint(null, 50)))), GhostReportRoot(), utc)
        assertTrue(t, "Sent by the touchscreen, not delivered by Android: round 1 2 (120,40 ?,50)" in t)
    }

    /**
     * Only lines the driver starts with its own name, in the rounds' time: the DS's real lines (a screen sleep and
     * wake), a tagged one, never SELinux, audit or another part's line that only mentions the driver.
     */
    @Test fun driverLinesAreTheDriversOwn() {
        val dmesg = """
            [29767.751542] goodix-ts 2-005d: Blank by drm notifier, stay awake (event_report=1).
            [29767.924637] goodix-ts 2-005d: Blank by drm notifier, stay awake (event_report=1).
            [29772.358761] goodix-ts 2-005d: Resume by drm notifier.
            [29772.956082] goodix-ts 2-005d: Resume by drm notifier.
            [29770.000000] <6>[T1234] GTP: esd check ok
            [29770.500000] type=1400 audit(1798414740.797:1190133): avc: denied { read } for comm="com.example.app" name="goodix"
            [29771.000000] audit: goodix something
            [29771.100000] init: starting service 'goodix_daemon'...
            [29771.200000] input: goodix-ts as /devices/platform/soc/input/input4
            [29771.300000] fts_ts 1-0038: Device ID:0x1234
            [31000.000000] goodix-ts 2-005d: reset
        """.trimIndent()
        assertEquals(
            listOf(
                "[29767.751542] goodix-ts 2-005d: Blank by drm notifier, stay awake (event_report=1).",
                "[29767.924637] goodix-ts 2-005d: Blank by drm notifier, stay awake (event_report=1).",
                "[29772.358761] goodix-ts 2-005d: Resume by drm notifier.",
                "[29772.956082] goodix-ts 2-005d: Resume by drm notifier.",
                "[29770.000000] <6>[T1234] GTP: esd check ok",
            ),
            GhostReportFile.driverLines(dmesg, listOf(29_700_000L..29_800_000L)),
        )
    }

    /** A ghost storm: 12 rounds of 3000 touches and 500 driver lines stay a file under 500 KB that says what it left out. */
    @Test fun aGhostStormStaysSmall() {
        val rounds = List(12) { round(3000) }
        val lines = List(500) { "[ 1.$it] goodix-ts 2-005d: line $it" }
        val t = GhostReportFile.text(head, rounds, GhostReportRoot(driverLines = lines), utc)
        assertTrue("${t.toByteArray().size} bytes", t.toByteArray().size < 500_000)
        assertTrue(t, "… and 2800 more in round 12" in t.lines())
        assertTrue("Driver log lines during the rounds: 500" in t.lines())
        assertTrue("  … and 400 more" in t.lines())
        // The counts stay whole.
        assertTrue(t, t.lines().any { it.startsWith("Made ") && "36000 touches" in it })
    }

    /** The bottom touchscreen's interrupt count: the gt9xx line, all CPU columns; never the top screen's fts_ts. */
    @Test fun interruptsAreTheBottomChipsLine() {
        val out = """
                       CPU0       CPU1       CPU2       CPU3       CPU4       CPU5       CPU6       CPU7
             384:         16          0          0          0          0          0          0          0  msmgpio  25 Edge      fts_ts
             389:        546          2          0          0          1          0          0          0  msmgpio  39 Edge      gt9xx
        """.trimIndent()
        assertEquals(549L, com.brumeh.pockethinge.touch.GhostEnvRead.interrupts(out))
        assertEquals(null, com.brumeh.pockethinge.touch.GhostEnvRead.interrupts(out.lines().take(2).joinToString("\n")))
        assertEquals(null, com.brumeh.pockethinge.touch.GhostEnvRead.interrupts(""))
    }

    /** The shell's readings, as on the DS: a USB charger at 4.865 V, 0.9 A max, not PD; thermal lines; both levels. */
    @Test fun theSurroundingsAreParsedAndWhatIsMissingStaysOut() {
        val out = "USB\n4865000\n900000\n@@\n3.0A\n@@\n" +
            "Temperature{mValue=34.5, mType=3, mName=skin, mStatus=0}\nTemperature{mValue=46.2, mType=0, mName=cpu-0-0-usr, mStatus=0}\n@@\n0,102\n118"
        val e = com.brumeh.pockethinge.touch.GhostEnvRead.parse(out, charging = true)
        assertEquals("USB", e.charger)
        assertEquals(4.865f, e.volts!!, 0.001f)
        assertEquals(0.9f, e.amps!!, 0.001f)
        assertEquals(34.5f, e.skinC!!, 0.01f)
        assertEquals(46.2f, e.cpuC!!, 0.01f)
        assertEquals(40, e.topPct)
        assertEquals(46, e.bottomPct)
        // PD from the port's power mode.
        assertEquals("USB PD", com.brumeh.pockethinge.touch.GhostEnvRead.parse("USB\n9000000\n1600000\n@@\nusb_power_delivery\n@@\n@@\n", true).charger)
        // On battery no charger fields; nothing read, nothing set.
        val none = com.brumeh.pockethinge.touch.GhostEnvRead.parse("", charging = false)
        assertEquals(GhostEnv(), none)
        assertEquals(null, com.brumeh.pockethinge.touch.GhostEnvRead.parse(out, charging = false).charger)
        // The interrupts: the end section less the start; either side missing leaves it out.
        val end = "$out\n@@\n 389:        600          0  msmgpio  39 Edge      gt9xx"
        assertEquals(54L, com.brumeh.pockethinge.touch.GhostEnvRead.interruptsSince(end, 546))
        assertEquals(null, com.brumeh.pockethinge.touch.GhostEnvRead.interruptsSince(end, null))
        assertEquals(null, com.brumeh.pockethinge.touch.GhostEnvRead.interruptsSince(out, 546))
    }

    @Test fun theTouchDownsAndroidNeverDelivered() {
        val raw = listOf(com.brumeh.pockethinge.touch.TouchSignal.RawDown(1_000, 10, 20), com.brumeh.pockethinge.touch.TouchSignal.RawDown(5_000, 30, 40))
        assertEquals(listOf(raw[1]), com.brumeh.pockethinge.touch.TouchSignal.undelivered(listOf(1_020L), raw))
        // A down in the last 100 ms, or before the start, isn't counted: it may belong to a touch the recorder ignores.
        val edge = raw + com.brumeh.pockethinge.touch.TouchSignal.RawDown(9_950, 1, 1) + com.brumeh.pockethinge.touch.TouchSignal.RawDown(450, 2, 2)
        assertEquals(listOf(raw[1]), com.brumeh.pockethinge.touch.TouchSignal.undelivered(listOf(1_020L), edge, from = 500, to = 10_000 - com.brumeh.pockethinge.touch.TouchSignal.MATCH_MS))
    }

    @Test fun pathsAreScrubbed() {
        val t = GhostReportFile.text(head, listOf(round(1)), GhostReportRoot(driverLines = listOf("[ 1.0] goodix: /storage/emulated/0/x")), utc)
        assertFalse("/storage/emulated" in t)
    }
}
