package com.brumeh.pockethinge

import com.brumeh.pockethinge.panel.GuideMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuideMapTest {
    @Test fun bigMapsAreSampled() {
        assertEquals(1, GuideMap.sample(661, 1478))
        assertEquals(2, GuideMap.sample(8000, 3000))
        assertEquals(4, GuideMap.sample(9000, 16_000))
    }

    @Test fun fittedInTheView() {
        assertEquals(331f to 739f, GuideMap.fit(661, 1478, 860f, 739f).let { (w, h) -> Math.round(w).toFloat() to h })
    }

    @Test fun movesStayWithinTheMap() {
        // Fitted, a map that fills the view can't move.
        assertEquals(0f, GuideMap.clamp(50f, 860f, 1f, 860f))
        // At 2× it overhangs by 860: up to 430 each way.
        assertEquals(430f, GuideMap.clamp(900f, 860f, 2f, 860f))
        assertEquals(-200f, GuideMap.clamp(-200f, 860f, 2f, 860f))
    }

    @Test fun placeRoundTrips() {
        val p = GuideMap.Place(2f, 0.25f, -0.1f)
        assertEquals(p, GuideMap.place(GuideMap.place(p)))
        assertNull(GuideMap.place(""))
        assertEquals(GuideMap.MAX_ZOOM, GuideMap.place("99,0,0")!!.zoom)
    }

    @Test fun zoomSteps() {
        assertEquals(2f, GuideMap.more(1f))
        assertEquals(GuideMap.MAX_ZOOM, GuideMap.more(GuideMap.MAX_ZOOM))
        assertEquals(1f, GuideMap.less(1.5f))
    }
}
