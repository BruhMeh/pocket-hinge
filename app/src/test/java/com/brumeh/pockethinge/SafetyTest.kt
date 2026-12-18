package com.brumeh.pockethinge

import com.brumeh.pockethinge.safety.Ledger
import com.brumeh.pockethinge.safety.Store
import com.brumeh.pockethinge.safety.WatchdogScript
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

    @Test fun watchdogRestoresOnlyWhenThePackageIsGone() {
        val s = WatchdogScript.build("com.brumeh.pockethinge.debug", listOf("settings put global locked_focus_display_id none"), periodS = 60)
        val lines = s.lines()
        val check = lines.indexOfFirst { it.contains("if ! pm path com.brumeh.pockethinge.debug") }
        val restore = lines.indexOfFirst { it.trim() == "settings put global locked_focus_display_id none" }
        assertTrue(check in 0 until restore)
        assertTrue(lines.any { it.trim() == "sleep 60" })
        assertTrue(s.contains("echo \$\$ > ${WatchdogScript.PID}"))
        // Removes itself after putting things back; never `settings delete`: the firmware would fall back to its prop.
        assertTrue(lines.drop(restore).any { it.contains("rm -f ${WatchdogScript.FILE} ${WatchdogScript.PID}") })
        assertFalse(s.contains("settings delete"))
    }
}
