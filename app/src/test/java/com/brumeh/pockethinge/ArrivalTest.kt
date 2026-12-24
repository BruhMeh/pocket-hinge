package com.brumeh.pockethinge

import com.brumeh.pockethinge.ui.AccessStart
import com.brumeh.pockethinge.ui.Arrival
import com.brumeh.pockethinge.ui.accessStart
import com.brumeh.pockethinge.ui.arrival
import com.brumeh.pockethinge.ui.backToRow
import com.brumeh.pockethinge.ui.afterRemoval
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test

class ArrivalTest {
    @Test
    fun theNamedStartThenTheFirstControlThenThePane() {
        var tried = 0
        assertEquals(Arrival.START, arrival(start = { true }, first = { tried++; true }))
        // The first control is not asked when the start took the focus.
        assertEquals(0, tried)
        // A start that cannot take focus (disabled, not composed yet), or none named.
        assertEquals(Arrival.FIRST, arrival(start = { false }, first = { true }))
        // No control on the page can take focus: the pane is the stop.
        assertEquals(Arrival.PANE, arrival(start = { false }, first = { false }))
    }

    @Test
    fun settingsWithoutAccessStartsOnGrantElseOnTheGuide() {
        assertEquals(AccessStart.GRANT, accessStart(hasRoot = false, hasShell = false, shizukuNeedsPermission = true))
        assertEquals(AccessStart.GUIDE, accessStart(hasRoot = false, hasShell = false, shizukuNeedsPermission = false))
        // With access: the page's first enabled control.
        assertEquals(AccessStart.NONE, accessStart(hasRoot = false, hasShell = true, shizukuNeedsPermission = false))
        assertEquals(AccessStart.NONE, accessStart(hasRoot = true, hasShell = true, shizukuNeedsPermission = false))
    }

    @Test
    fun backFromAPageLandsOnItsRowByKeyElseOnTheFirst() {
        val keys = listOf("emu", "game", "app")
        // The list reordered while the page was open: still the row of that game.
        assertEquals(listOf(false, true, false), keys.mapIndexed { i, k -> backToRow(keys, "game", k, i) })
        // Its row is gone, or nothing was opened: the first row.
        assertEquals(listOf(true, false, false), keys.mapIndexed { i, k -> backToRow(keys, "removed", k, i) })
        assertEquals(listOf(true, false, false), keys.mapIndexed { i, k -> backToRow(keys, null, k, i) })
    }

    @Test
    fun afterARowIsRemovedTheNextTakesTheFocusElseThePrevious() {
        // First, middle: the next row, which now sits where the removed one was.
        assertEquals(0, afterRemoval(index = 0, size = 3))
        assertEquals(1, afterRemoval(index = 1, size = 3))
        // Last: the previous row.
        assertEquals(1, afterRemoval(index = 2, size = 3))
        // Only: none left, the page's start.
        assertNull(afterRemoval(index = 0, size = 1))
    }
}
