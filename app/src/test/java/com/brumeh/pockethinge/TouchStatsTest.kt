package com.brumeh.pockethinge

import com.brumeh.pockethinge.touch.CheckVerdict
import com.brumeh.pockethinge.touch.ToolVerdict
import com.brumeh.pockethinge.touch.TouchStats
import org.junit.Assert.assertEquals
import org.junit.Test

class TouchStatsTest {
    @Test fun checkNamesTheFirstCauseTheUserCanActOn() {
        val fast = List(20) { 2L }
        assertEquals(CheckVerdict.GOOD, TouchStats.check(fast, 0, 20, topFast = true).verdict)
        // A missed tap outranks everything, then a slow delivery; the top's rate is only a note.
        assertEquals(CheckVerdict.MISSED, TouchStats.check(fast.drop(1), 1, 20, topFast = false).verdict)
        // Below 120 Hz a good delivery stays good, with the top's rate as a note; a slow delivery is measured, so it wins.
        val good60 = TouchStats.check(fast, 0, 20, topFast = false)
        assertEquals(CheckVerdict.GOOD, good60.verdict)
        assertEquals(false, good60.topFast)
        assertEquals(CheckVerdict.SLOW_DELIVERY, TouchStats.check(List(20) { 12L }, 0, 20, topFast = false).verdict)
        assertEquals(CheckVerdict.SLOW_DELIVERY, TouchStats.check(List(20) { 12L }, 0, 20, topFast = true).verdict)
    }

    @Test fun checkReportsMedianAndMax() {
        val r = TouchStats.check(listOf(1L, 2L, 3L, 9L, 2L), 0, 5, true)
        assertEquals(2L, r.medianMs)
        assertEquals(9L, r.maxMs)
        assertEquals(0L, TouchStats.check(emptyList(), 20, 20, true).medianMs)
    }

    @Test fun accuracyInMillimetresAt227Dpi() {
        // 10-15 px measured on the Pocket DS ≈ 1.1-1.7 mm.
        val r = TouchStats.accuracy(List(9) { 12.5f }, 0, 9)
        assertEquals(1.4f, r.meanMm, 0.001f)
        assertEquals(ToolVerdict.GOOD, r.verdict)
        assertEquals(ToolVerdict.MISSES, TouchStats.accuracy(List(6) { 12f }, 3, 9).verdict)
        assertEquals(ToolVerdict.IMPRECISE, TouchStats.accuracy(List(9) { 30f }, 0, 9).verdict)
    }
}
