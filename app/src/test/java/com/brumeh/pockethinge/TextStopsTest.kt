package com.brumeh.pockethinge

import com.brumeh.pockethinge.ui.textStops
import org.junit.Assert.assertEquals
import org.junit.Test

class TextStopsTest {
    /** The top screen's pane and the focus margin, in dp. */
    private fun stops(vararg parts: ClosedFloatingPointRange<Float>) = textStops(parts.toList(), 404f, 64f)

    @Test fun aRunThatFitsNeedsNoStop() {
        assertEquals(emptySet<Int>(), stops(0f..120f, 128f..260f))
        assertEquals(emptySet<Int>(), stops())
    }

    @Test fun aLongerRunStopsWhereADirectionWouldPassAPartUnseen() {
        // The recorder's table and So far, about 350 dp: going down the table is never whole, going up So far is not.
        assertEquals(setOf(0, 1), stops(0f..200f, 210f..350f))
    }

    @Test fun oneLongBlockIsOneStop() {
        // An app's page without access: the disabled options and their reason, about 440 dp.
        assertEquals(setOf(0), stops(0f..440f))
        assertEquals(emptySet<Int>(), stops(0f..250f))
    }

    @Test fun shortPartsNearTheControlsNeedNoStop() {
        // Settings' Automation: how to (top), the command list, Last commands (bottom); only the middle is passed unseen.
        assertEquals(setOf(1), stops(0f..60f, 68f..300f, 308f..360f))
    }
}
