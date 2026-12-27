package com.brumeh.pockethinge

import com.brumeh.pockethinge.shell.ShellManager
import com.brumeh.pockethinge.shell.awaitLateShell
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LateShellTest {
    @Test fun stopsProbingOnceTheShellAnswers() = runBlocking {
        var probes = 0
        assertTrue(awaitLateShell(List(10) { 1L }) { ++probes == 3 })
        assertEquals(3, probes)
    }

    @Test fun aDeviceWithoutAnyShellIsNotProbedForEver() = runBlocking {
        var probes = 0
        assertFalse(awaitLateShell(List(4) { 1L }) { probes++; false })
        assertEquals(4, probes)
    }

    @Test fun theLateProbesEndWithinAFewMinutes() {
        val total = ShellManager.LATE_WAITS.sum()
        assertTrue(total in 60_000L..300_000L)
        assertEquals(2_000L, ShellManager.LATE_WAITS.first())
    }
}
