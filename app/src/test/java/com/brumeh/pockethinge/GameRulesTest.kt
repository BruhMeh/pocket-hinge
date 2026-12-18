package com.brumeh.pockethinge

import com.brumeh.pockethinge.apps.GameRules
import com.brumeh.pockethinge.apps.OpensOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameRulesTest {
    private val ayaneo = "com.ayaneo.home/com.ayaneo.gamewindow.service.WindowKeyEventService:com.ayaneo.gamewindow/com.ayaneo.gamewindow.service.WindowKeyEventService"
    private val ours = "com.brumeh.pockethinge.debug/com.brumeh.pockethinge.apps.HingeHelper"

    @Test fun theHelperIsAppendedAndRemovedWithoutTouchingAyaneosServices() {
        val on = GameRules.append(ayaneo, ours)
        assertEquals("$ayaneo:$ours", on)
        assertEquals(on, GameRules.append(on, ours))
        assertTrue(GameRules.has(on, ours))
        assertEquals(ayaneo, GameRules.remove(on, ours))
        assertEquals(ours, GameRules.append(null, ours))
        assertEquals("", GameRules.remove(ours, ours))
        assertFalse(GameRules.has(ayaneo, ours))
    }

    @Test fun theWatchdogsRemovalKeepsTheOthers() {
        val cmd = GameRules.removeCommand(ours)
        assertTrue(cmd.contains("grep -vxF '$ours'"))
        assertTrue(cmd.startsWith("v=\$(settings get secure enabled_accessibility_services)"))
    }

    @Test fun onlyAppsThatCopeAreMovedAndOnlyAgainstTheirRule() {
        assertEquals(0, GameRules.moveTo(OpensOn.TOP, 2, "com.github.stenzek.duckstation"))
        assertNull(GameRules.moveTo(OpensOn.TOP, 0, "com.github.stenzek.duckstation"))
        assertNull(GameRules.moveTo(null, 2, "com.github.stenzek.duckstation"))
        // RetroArch keeps the old screen's size after a move: it opens right only from Hinge.
        assertNull(GameRules.moveTo(OpensOn.TOP, 2, "com.retroarch.aarch64"))
    }

    @Test fun hingeAyaneoAndTheSystemAreNotGames() {
        assertFalse(GameRules.listed("com.brumeh.pockethinge.debug", "com.brumeh.pockethinge.debug"))
        assertFalse(GameRules.listed("com.ayaneo.home", "x"))
        assertFalse(GameRules.listed("com.android.settings", "x"))
        assertTrue(GameRules.listed("com.retroarch.aarch64", "x"))
    }

    @Test fun theListKeepsItsOrderWhileOpenAndAppendsNewApps() {
        val frozen = listOf("a", "b", "c")
        // "c" came to the front (now newest first in the store), "d" is new, "b" was removed.
        val now = listOf("c", "d", "a")
        assertEquals(listOf("a", "c", "d"), GameRules.keepOrder(frozen, now) { it })
        assertEquals(listOf("x", "y"), GameRules.keepOrder(emptyList(), listOf("x", "y")) { it })
    }
}
