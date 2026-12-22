package com.brumeh.pockethinge

import com.brumeh.pockethinge.nuts.NutsClient
import com.brumeh.pockethinge.nuts.NutsLive
import com.brumeh.pockethinge.nuts.NutsProfile
import com.brumeh.pockethinge.nuts.NutsSource
import com.brumeh.pockethinge.nuts.NutsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Pocket Nuts provider as the client sees it: rows, replies, or the failures a real one gives. */
private class FakeNuts(
    var live: Map<String, Any?>? = null,
    var profiles: List<Map<String, Any?>>? = null,
    var reply: Map<String, Any?>? = mapOf("ok" to true, "api" to 1),
    var denied: Boolean = false,
    var broken: Boolean = false,
) : NutsSource {
    val calls = mutableListOf<Pair<String, Map<String, String>>>()

    override fun query(path: String): List<Map<String, Any?>>? {
        if (denied) throw SecurityException("Pocket Hinge only")
        if (broken) error("binder died")
        return when (path) {
            "live" -> live?.let { listOf(it) }
            "profiles" -> profiles
            else -> null
        }
    }

    override fun call(method: String, extras: Map<String, String>): Map<String, Any?>? {
        if (denied) throw SecurityException("Pocket Hinge only")
        calls += method to extras
        return reply
    }
}

/** A /live row the way Nuts' cursor hands it over: whole numbers as Long, fractions as Double. */
private fun row(running: Long = 1, ageMs: Long? = 900, fpsTarget: Long = 60, watts: Double? = 9.8) = mapOf(
    "api" to 1L, "nuts_version_code" to 21L, "ts" to 1L, "age_ms" to ageMs, "running" to running,
    "game" to "com.game", "profile" to "com.game", "overlay" to "mini", "control" to 1L, "auto_on" to 1L,
    "fps_target" to fpsTarget, "mode" to "balanced", "action" to "cut", "power_limit_w" to 9L, "fps" to 58.5,
    "low1" to 51.0, "late" to 2L, "watts" to watts, "temp_max" to 64.0, "a_column_from_a_later_nuts" to "x",
)

class NutsClientTest {
    @Test fun notInstalledComesFirst() {
        assertEquals(NutsState.NotInstalled, NutsClient(FakeNuts(live = row())) { false }.live())
    }

    @Test fun noProviderOrNoPermissionAsksForAnUpdate() {
        // An older Nuts without the API: no provider answers.
        assertEquals(NutsState.NoAccess, NutsClient(FakeNuts(live = null)) { true }.live())
        // A Nuts that does not trust this build's key.
        assertEquals(NutsState.NoAccess, NutsClient(FakeNuts(live = row(), denied = true)) { true }.live())
        assertEquals(NutsState.NoAccess, NutsClient(FakeNuts(broken = true)) { true }.live())
    }

    @Test fun connectedOnlyWhileNutsMeasures() {
        val ok = NutsClient(FakeNuts(live = row())) { true }.live()
        assertTrue(ok is NutsState.Connected)
        val l = (ok as NutsState.Connected).live
        assertEquals(listOf<Any?>(1, 60, "balanced", "cut", 58.5, 9.8, 64.0, "com.game"), listOf(l.api, l.fpsTarget, l.mode, l.action, l.fps, l.watts, l.tempMax, l.game))
        assertTrue(NutsClient(FakeNuts(live = row(running = 0))) { true }.live() is NutsState.Idle)
        assertTrue(NutsClient(FakeNuts(live = row(ageMs = 6_001))) { true }.live() is NutsState.Idle)
        assertTrue(NutsClient(FakeNuts(live = row(ageMs = null))) { true }.live() is NutsState.Idle)
        assertTrue(NutsClient(FakeNuts(live = row(ageMs = 6_000))) { true }.live() is NutsState.Connected)
    }

    @Test fun controlIsReadWhenNutsSendsIt() {
        fun control(row: Map<String, Any?>) = NutsLive.from(row).control
        assertEquals(true, control(row()))
        assertEquals(false, control(row() + ("control" to 0L)))
        assertNull(control(row() - "control"))
    }

    @Test fun limitIsReadWhenNutsSendsIt() {
        fun limit(row: Map<String, Any?>) = (NutsClient(FakeNuts(live = row)) { true }.live() as NutsState.Connected).live.limit
        assertNull(limit(row()))
        assertNull(limit(row() + ("limit" to "")))
        assertEquals("system", limit(row() + ("limit" to "system")))
        assertEquals("reach", limit(row() + ("limit" to "reach")))
    }

    @Test fun readingsMayBeMissing() {
        val l = (NutsClient(FakeNuts(live = row(watts = null, fpsTarget = 0))) { true }.live() as NutsState.Connected).live
        assertNull(l.watts)
        assertEquals(0, l.fpsTarget)
    }

    @Test fun setSendsTheKeysAndMapsEveryFailureToAReply() {
        val fake = FakeNuts()
        val client = NutsClient(fake) { true }
        assertEquals(NutsClient.Reply(true), client.set(mapOf("fps" to "60", "profile" to "com.game")))
        assertEquals("set" to mapOf("fps" to "60", "profile" to "com.game"), fake.calls.last())
        fake.reply = mapOf("ok" to false, "error" to "bad value for fps: 500")
        assertEquals(NutsClient.Reply(false, "bad value for fps: 500"), client.set(mapOf("fps" to "500")))
        fake.reply = null
        assertEquals(NutsClient.Reply(false, NutsClient.NO_ANSWER), client.set(mapOf("fps" to "60")))
        fake.denied = true
        assertEquals(NutsClient.Reply(false, NutsClient.NO_PERMISSION), client.set(mapOf("fps" to "60")))
        assertFalse(client.watch())
    }

    @Test fun watchIsDueEveryFiveSeconds() {
        assertTrue(NutsClient.watchDue(null, 0))
        assertFalse(NutsClient.watchDue(1_000, 5_999))
        assertTrue(NutsClient.watchDue(1_000, 6_000))
        assertTrue(NutsClient(FakeNuts()) { true }.watch())
    }

    @Test fun profilesDefaultFirstAsNutsSendsThem() {
        val fake = FakeNuts(
            profiles = listOf(
                mapOf("key" to "", "label" to "Default", "fps_target" to 0L, "mode" to "balanced", "fan" to "ayaneo"),
                mapOf("key" to "com.game", "label" to "Game", "fps_target" to 60L, "mode" to "smooth", "fan" to "quiet"),
            ),
        )
        assertEquals(
            listOf(NutsProfile("", "Default", 0, "balanced", "ayaneo"), NutsProfile("com.game", "Game", 60, "smooth", "quiet")),
            NutsClient(fake) { true }.profiles(),
        )
        assertNull(NutsClient(FakeNuts(denied = true)) { true }.profiles())
    }

    @Test fun debugBuildAlsoCountsTheReleasedNuts() {
        assertEquals(
            listOf("com.brumeh.pocketnuts.debug", "com.brumeh.pocketnuts"),
            com.brumeh.pockethinge.nuts.NutsProvider.packages("com.brumeh.pocketnuts.debug", debug = true),
        )
        assertEquals(listOf("com.brumeh.pocketnuts"), com.brumeh.pockethinge.nuts.NutsProvider.packages("com.brumeh.pocketnuts", debug = false))
        // Only the released one installed: counted, and it gives the debug build no answer, so Home says to update it.
        assertEquals(NutsState.NoAccess, NutsClient(FakeNuts(live = null)) { true }.live())
    }

    @Test fun nutsHoldsTheRefreshRateWheneverItsPinColumnHasAValue() {
        // No column: an older Nuts, as before (not held). Null: no pin. Any number: held, 0 = rate unknown.
        assertFalse(NutsLive.from(row()).refreshHeld)
        assertFalse(NutsLive.from(row() + ("refresh_held_hz" to null)).refreshHeld)
        assertTrue(NutsLive.from(row() + ("refresh_held_hz" to 60L)).refreshHeld)
        assertTrue(NutsLive.from(row() + ("refresh_held_hz" to 0L)).refreshHeld)
        // Also when Nuts' loop is not running (a crash, a reboot): the pin is still Nuts'.
        assertTrue(NutsLive.from(row(running = 0) + ("refresh_held_hz" to 60L)).refreshHeld)
    }

    @Test fun theRefreshPinNeverFailsHinge() {
        val held = row() + ("refresh_held_hz" to 60L)
        assertTrue(NutsClient(FakeNuts(live = held)) { true }.refreshHeld())
        // Not installed, no provider, no access, a broken binder: not held, no exception.
        assertFalse(NutsClient(FakeNuts(live = held)) { false }.refreshHeld())
        assertFalse(NutsClient(FakeNuts(live = null)) { true }.refreshHeld())
        assertFalse(NutsClient(FakeNuts(live = held, denied = true)) { true }.refreshHeld())
        assertFalse(NutsClient(FakeNuts(broken = true)) { true }.refreshHeld())
    }
}
