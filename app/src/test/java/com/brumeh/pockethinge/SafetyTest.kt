package com.brumeh.pockethinge

import com.brumeh.pockethinge.safety.Ledger
import com.brumeh.pockethinge.safety.PutBack
import com.brumeh.pockethinge.safety.Store
import com.brumeh.pockethinge.safety.WatchdogScript
import com.brumeh.pockethinge.safety.leftByGone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class MapStore : Store {
    val m = mutableMapOf<String, String>()
    override fun get(key: String) = m[key]
    override fun put(key: String, value: String?) {
        if (value == null) m.remove(key) else m[key] = value
    }
    override fun keys() = m.keys.toSet()
}

class SafetyTest {
    @Test fun beforeIsTheUsersValueNeverHinges() {
        val l = Ledger(MapStore())
        l.beforeWrite("controller", "none")
        l.wrote("controller", "0")
        // A second change through Hinge must not record Hinge's own 0 as "before".
        l.beforeWrite("controller", "0")
        l.wrote("controller", "2")
        assertEquals("none", l.before("controller"))
        assertEquals("2", l.set("controller"))
        assertEquals(listOf("controller"), l.ids())
    }

    @Test fun forgettingStartsOver() {
        val l = Ledger(MapStore())
        l.beforeWrite("controller", "none")
        l.wrote("controller", "0")
        l.forget("controller")
        assertNull(l.before("controller"))
        assertNull(l.set("controller"))
        assertTrue(l.ids().isEmpty())
        l.beforeWrite("controller", "2")
        assertEquals("2", l.before("controller"))
    }

    @Test fun crashAndPendingListsSurviveAndClear() {
        val store = MapStore()
        val l = Ledger(store)
        l.crashed = listOf("controller", "screens")
        l.pending = listOf("screens")
        val again = Ledger(store)
        assertEquals(listOf("controller", "screens"), again.crashed)
        assertEquals(listOf("screens"), again.pending)
        again.crashed = emptyList()
        assertTrue(again.crashed.isEmpty())
        assertFalse(store.m.containsKey(Ledger.CRASHED))
    }

    @Test fun idsIgnoreOtherKeysInTheSameStore() {
        val store = MapStore()
        store.put("wake", "true")
        store.put("watchdog_script", "x")
        val l = Ledger(store)
        l.beforeWrite("screens", "1")
        l.beforeWrite("controller", "none")
        assertEquals(listOf("controller", "screens"), l.ids())
    }

    @Test fun watchdogRestoresOnlyAfterTwoMissesInARow() {
        val s = WatchdogScript.build("com.brumeh.pockethinge.debug", listOf("settings put global locked_focus_display_id none"), periodS = 60)
        val lines = s.lines().map { it.trim() }
        val check = lines.indexOfFirst { it.startsWith("if pm path com.brumeh.pockethinge.debug") }
        val second = lines.indexOf("[ \$miss -lt 2 ] && continue")
        val restore = lines.indexOf("{ settings put global locked_focus_display_id none; } && n=\$((n + 1))")
        // A found package resets the count; one miss (an in-place update) only waits for the next tick.
        assertTrue(lines[check].contains("miss=0; continue"))
        assertTrue(check in 0 until second && second < restore)
        assertTrue(lines.any { it.endsWith("else sleep 60; fi") })
        assertTrue(s.contains("echo \$\$ > ${WatchdogScript.PID}"))
        // Removes itself after putting things back; never `settings delete`: the firmware would fall back to its prop.
        assertTrue(lines.drop(restore).any { it.contains("rm -f ${WatchdogScript.FILE} ${WatchdogScript.PID}") })
        assertFalse(s.contains("settings delete"))
    }

    @Test fun stopAndAliveTrustThePidOnlyWhenItIsStillTheWatchdog() {
        for (cmd in listOf(WatchdogScript.STOP, WatchdogScript.ALIVE)) {
            val read = cmd.indexOf("cat /proc/\$p/cmdline 2>/dev/null | tr '\\0' '\\n' | ")
            val ours = cmd.indexOf("grep -qxF ${WatchdogScript.FILE}")
            assertTrue(cmd, read >= 0 && ours > read)
            // tr never reads /proc itself: it retries forever once the process is gone mid-read.
            assertFalse(cmd, cmd.contains("< /proc/"))
        }
        // The kill comes only after the cmdline check, chained with &&.
        val kill = WatchdogScript.STOP.indexOf("kill -9")
        assertTrue(WatchdogScript.STOP.substring(WatchdogScript.STOP.indexOf("grep -qxF"), kill).trim() == "grep -qxF ${WatchdogScript.FILE} &&")
        assertFalse(WatchdogScript.STOP.contains("kill -9 \$(cat"))
        assertTrue(WatchdogScript.ALIVE.endsWith("&& echo 1 || echo 0"))
    }

    @Test fun aTemporaryStateEndsWhenHingesProcessIsGone() {
        val s = WatchdogScript.build("p.kg", listOf("settings put x y z"), temp = listOf("end-lock"))
        val lines = s.lines().map { it.trim() }
        assertTrue("temp=1" in lines)
        assertTrue(lines.any { it.startsWith("if [ \$temp = 1 ]; then sleep 5; else sleep 60; fi") })
        val alive = lines.indexOfFirst { it.contains("! pidof p.kg") }
        assertTrue(alive >= 0 && lines[alive + 1] == "end-lock")
        // Once ended it stops checking the process and keeps watching for the uninstall.
        assertTrue(lines.drop(alive).contains("temp=0"))
        assertTrue(lines.indexOfFirst { it.startsWith("if pm path p.kg") } > alive)
        // Without a temporary state: no process check, the slow period only.
        val plain = WatchdogScript.build("p.kg", listOf("settings put x y z"))
        assertTrue("temp=0" in plain.lines().map { it.trim() })
        assertFalse(plain.contains("pidof"))
    }

    @Test fun theRootLockRunsFromACopyAndEndsByRemovingIt() {
        val cli = com.brumeh.pockethinge.touch.TouchLockCommands.cli("disable")
        assertTrue(cli.startsWith("CLASSPATH=${com.brumeh.pockethinge.touch.TouchLockCommands.APK} app_process /system/bin "))
        assertTrue(cli.endsWith("com.brumeh.pockethinge.touch.TouchLockCli disable"))
        val end = com.brumeh.pockethinge.touch.TouchLockCommands.end()
        assertTrue(end.contains("TouchLockCli enable") && end.endsWith("rm -f ${com.brumeh.pockethinge.touch.TouchLockCommands.APK}"))
    }

    @Test fun onlyOneWatchdogRunsAndStopEndsEveryCopy() {
        val lines = WatchdogScript.build("p.kg", listOf("settings put x y z")).lines().map { it.trim() }
        // Right after each sleep, before anything is put back: a copy whose pid is not in the file stops.
        val sleep = lines.indexOfFirst { it.startsWith("if [ \$temp = 1 ]; then sleep") }
        assertEquals("[ \"\$(cat ${WatchdogScript.PID} 2>/dev/null)\" = \"\$\$\" ] || exit 0", lines[sleep + 1])
        // STOP: every sh whose whole command line is the script, read through cat (tr never reads /proc).
        val stop = WatchdogScript.STOP
        assertTrue(stop, stop.startsWith("for p in \$(pidof sh); do cat /proc/\$p/cmdline 2>/dev/null | tr '\\0' '\\n' | grep -qxF ${WatchdogScript.FILE} && kill -9 \$p; done;"))
        assertFalse(stop.contains("< /proc/"))
    }

    @Test fun theWatchdogCountsOnlyTheSettingsItPutBack() {
        val s = WatchdogScript.build("p.kg", listOf("settings put x y z", "[ \"\$(settings get a b)\" = \"1\" ] && { settings put a b 0; }"))
        val lines = s.lines().map { it.trim() }
        val start = lines.indexOf("n=0")
        assertEquals("{ settings put x y z; } && n=\$((n + 1))", lines[start + 1])
        // A conditional restore that skipped its write returns 1 and is not counted.
        assertEquals("{ [ \"\$(settings get a b)\" = \"1\" ] && { settings put a b 0; }; } && n=\$((n + 1))", lines[start + 2])
        assertTrue(lines[start + 3].contains("put back \$n of 2 setting(s)"))
    }

    @Test fun aHeldSettingIsNotAFailureButAFailureStillShows() {
        val (done, held, failed) = listOf(PutBack.DONE, PutBack.HELD, PutBack.FAILED)
        assertEquals(PutBack.DONE, PutBack.overall(emptyList()))
        assertEquals(PutBack.DONE, PutBack.overall(listOf(done, done)))
        // Only held entries left: "everything else is back", not "could not be put back".
        assertEquals(PutBack.HELD, PutBack.overall(listOf(done, held)))
        // Anything else failed as well: the failure text stays.
        assertEquals(PutBack.FAILED, PutBack.overall(listOf(held, failed, done)))
    }

    @Test fun putEverythingBackCountsOnlyWhatCanGoBackNow() {
        val held = com.brumeh.pockethinge.safety.SafetyRow(0, "120 Hz or more", "below 120 Hz", held = true)
        val plain = com.brumeh.pockethinge.safety.SafetyRow(0, "off", "on")
        assertEquals(0, com.brumeh.pockethinge.safety.SafetyState(changed = listOf(held)).canPutBack)
        assertEquals(2, com.brumeh.pockethinge.safety.SafetyState(changed = listOf(held, plain, plain)).canPutBack)
        assertEquals(0, com.brumeh.pockethinge.safety.SafetyState().canPutBack)
    }

    @Test fun aLaterStartEndsOnlyWhatAGoneProcessLeft() {
        val all = mapOf("temp.touch" to "end touch", "temp.screen" to "end screen", "wake" to true)
        assertEquals(mapOf("temp.touch" to "end touch", "temp.screen" to "end screen"), leftByGone(all, "temp.", emptySet()))
        // The screen was turned off by this process since it started: its own countdown ends it.
        assertEquals(mapOf("temp.touch" to "end touch"), leftByGone(all, "temp.", setOf("temp.screen")))
    }
}
