package com.brumeh.pockethinge

import com.brumeh.pockethinge.safety.Ledger
import com.brumeh.pockethinge.safety.SettingRead
import com.brumeh.pockethinge.safety.SettingValue
import com.brumeh.pockethinge.safety.Store
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingReadTest {
    private val refused: () -> String? = { throw SecurityException("Settings key: <locked_focus_display_id> is not readable.") }
    private val logged = mutableListOf<String>()
    private fun read(own: () -> String?, shell: (suspend () -> String?)?) =
        runBlocking { SettingRead.read("global locked_focus_display_id", own, shell) { logged += it } }

    @Test
    fun ownReadWins() {
        assertEquals(SettingValue("0"), read({ "0" }) { error("not asked") })
        assertEquals(SettingValue(null), read({ null }, null))
        assertTrue(logged.isEmpty())
    }

    @Test
    fun refusedThenTheShellReadsIt() {
        assertEquals(SettingValue("2"), read(refused) { "2\n" })
        // `settings get` prints "null" for an absent key: absent, known.
        assertEquals(SettingValue(null), read(refused) { "null" })
        assertTrue(logged.all { it.contains("SecurityException") && it.contains("through the shell") })
        assertTrue("global locked_focus_display_id" in SettingRead.unreadable)
    }

    @Test
    fun refusedWithoutAShellOrAFailingOneIsUnknown() {
        assertNull(read(refused, null))
        assertNull(read(refused) { null })
        assertNull(read(refused) { throw IllegalStateException() })
        assertTrue(logged.first().contains("no shell"))
    }

    private class MapStore : Store {
        val m = mutableMapOf<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String?) { if (value == null) m.remove(key) else m[key] = value }
        override fun keys() = m.keys
    }

    @Test
    fun anUnknownValueNeverReachesTheLedger() {
        val l = Ledger(MapStore())
        assertFalse(l.keepBefore("controller") { null })
        assertNull(l.before("controller"))
        // A known value is kept; a kept value is never replaced, not even by an unknown one.
        assertTrue(l.keepBefore("controller") { "none" })
        assertTrue(l.keepBefore("controller") { null })
        assertEquals("none", l.before("controller"))
    }
}
