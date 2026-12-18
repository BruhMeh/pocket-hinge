package com.brumeh.pockethinge

import com.brumeh.pockethinge.ui.FOCUS_BAND
import com.brumeh.pockethinge.ui.FOCUS_MARGIN
import com.brumeh.pockethinge.ui.FocusGap
import com.brumeh.pockethinge.ui.FocusLook
import com.brumeh.pockethinge.ui.bandBottom
import com.brumeh.pockethinge.ui.focusScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusLookTest {
    @Test fun haloEndsTenOutAndReachStaysClearOfTheNextControl() {
        assertEquals(6f, FocusLook.HALO_CENTRE - FocusLook.HALO_STROKE / 2)
        assertEquals(10f, FocusLook.HALO_CENTRE + FocusLook.HALO_STROKE / 2)
        assertEquals(6f, FocusLook.RING_CENTRE + FocusLook.RING_STROKE / 2)
        assertEquals(12f, FocusLook.REACH)
        // 4 dp of card stays clear between the halo and the next ring control.
        assertEquals(4f, FocusGap.value - FocusLook.REACH)
    }

    @Test fun growthIsAtMostTwoDpASideAndFourPercent() {
        // Wide: 2 dp a side.
        assertEquals(1f + 4f / 400f, focusScale(400f, 2f), 1e-6f)
        // Narrow: capped at 4 %.
        assertEquals(1.04f, focusScale(50f, 2f), 1e-6f)
        for (w in listOf(20f, 48f, 104f, 300f, 900f)) assertTrue((focusScale(w, 2f) - 1f) * w / 2 <= 2f + 1e-4f)
    }

    @Test fun bandOnlyWhenTheControlIsNearTheTop() {
        assertEquals(200f, bandBottom(200f, 240f))
        assertNull(bandBottom(241f, 240f))
        // The band and both margins fit a 400 dp pane.
        assertTrue(FOCUS_BAND.value + 2 * FOCUS_MARGIN.value <= 400f)
    }
}
