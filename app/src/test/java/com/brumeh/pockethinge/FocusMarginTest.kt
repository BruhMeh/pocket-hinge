package com.brumeh.pockethinge

import com.brumeh.pockethinge.ui.dpadScrollStep
import com.brumeh.pockethinge.ui.marginScroll
import com.brumeh.pockethinge.ui.outOfView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.brumeh.pockethinge.ui.fitsAtTop
import org.junit.Test

class FocusMarginTest {
    // A 480 px viewport, 48 px rows, 64 px of context wanted around the focused one.
    private fun scroll(offset: Float, size: Float = 48f) = marginScroll(offset, size, 480f, 64f)

    @Test fun keepsContextAboveAndBelowTheFocusedControl() {
        assertEquals(0f, scroll(200f))
        // Just under the top edge: scroll up until 64 px above it show (the card's title).
        assertEquals(-54f, scroll(10f))
        // Near the bottom: scroll down until 64 px below it show.
        assertEquals(52f, scroll(420f))
    }

    @Test fun aTallControlGetsLessMarginAndKeepsItsTop() {
        // 400 px tall: only (480 - 400) / 2 = 40 px fit on each side.
        assertEquals(-30f, scroll(10f, 400f))
        // Taller than the viewport: its top edge goes to the top.
        assertEquals(100f, scroll(100f, 600f))
    }

    @Test fun aPressesOnlyAControlInView() {
        fun by(top: Float, size: Float = 48f) = outOfView(top, size, 480f, 64f)
        // Whole, also right at an edge, and with 1 px past it.
        assertEquals(0f, by(0f))
        assertEquals(0f, by(432f))
        assertEquals(0f, by(-1f))
        assertEquals(0f, by(433f))
        // Cut or gone: scrolled back with its margin.
        assertEquals(-66f, by(-2f))
        assertEquals(66f, by(434f))
        assertEquals(-264f, by(-200f))
        assertEquals(832f, by(1200f))
        // Taller than the pane: in view while it covers half of it, else its top comes in.
        assertEquals(0f, by(-360f, 600f))
        assertEquals(-361f, by(-361f, 600f))
        assertEquals(0f, by(240f, 600f))
        assertEquals(241f, by(241f, 600f))
    }

    @Test fun downWithNothingBelowScrollsTwoThirdsPastTheLastControl() {
        // Focus in the top bar, or on the last control already at the edge: still two thirds, so
        // text below the last control is reachable (the scroll state stops at the end).
        assertEquals(320f, dpadScrollStep(480f, -60f, -12f, down = true, margin = 16f))
        assertEquals(320f, dpadScrollStep(480f, 8f, 56f, down = true, margin = 16f))
        assertEquals(320f, dpadScrollStep(480f, 380f, 428f, down = false, margin = 16f))
    }

    @Test fun aPageStartsAtItsTopOnlyWhenTheFirstControlFitsThere() {
        // Home: the first chip ends 300 px down a 900 px viewport: start at the top.
        assertTrue(fitsAtTop(contentBottom = 300f, height = 900f, margin = 144f))
        // Settings: the first enabled control is the switch at 880 px: stay where focus put it.
        assertFalse(fitsAtTop(contentBottom = 880f, height = 900f, margin = 144f))
        assertTrue(fitsAtTop(756f, 900f, 144f))
    }
}
