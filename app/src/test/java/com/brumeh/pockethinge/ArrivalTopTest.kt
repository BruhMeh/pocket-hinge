package com.brumeh.pockethinge

import com.brumeh.pockethinge.ui.ArrivalTop
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrivalTopTest {
    @Test
    fun openedByTouchScrolledThenTheFirstPressNeverGoesToTheTop() {
        val t = ArrivalTop()
        // Opened by a tap: the activity placed nothing. The first key after the touch: the page gets its first focus.
        t.cancel()
        assertFalse(t.take())
        // A start the page names late (Home's screens), after that press.
        assertFalse(t.take())
    }

    @Test
    fun openedWithThePadGoesToTheTopAndSoDoesALateStartBeforeAnyKey() {
        val t = ArrivalTop()
        t.placed()
        assertTrue(t.take())
        // Asked once only: the next focus change inside the page is not an arrival.
        assertFalse(t.take())
        // The late start, placed again by the activity while no key moved since.
        t.placed()
        assertTrue(t.take())
    }

    @Test
    fun aKeyAfterTheArrivalCancelsIt() {
        val t = ArrivalTop()
        t.placed()
        t.cancel()
        assertFalse(t.take())
    }

    @Test
    fun nothingWholeOnScreenTheFallbackPlacesTheStartAndGoesToTheTop() {
        val t = ArrivalTop()
        // The first press found nothing whole: it cancels, then places the page's start as an arrival.
        t.cancel()
        t.placed()
        assertTrue(t.take())
    }
}
