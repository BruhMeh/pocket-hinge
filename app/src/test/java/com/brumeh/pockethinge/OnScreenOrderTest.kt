package com.brumeh.pockethinge

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.brumeh.pockethinge.ui.onScreenOrder
import com.brumeh.pockethinge.ui.placeScroll
import com.brumeh.pockethinge.ui.marginScroll
import org.junit.Assert.assertEquals
import org.junit.Test

class OnScreenOrderTest {
    /** The pane less the ring's room above and the fade's below. */
    private val page = Rect(200f, 160f, 1700f, 900f)

    private fun order(rects: List<Rect>, start: Int?) = onScreenOrder(rects, rects.map { Size(it.width, it.height) }, page, start)

    @Test fun thePagesStartWinsWhenWholeOnScreen() {
        val rows = listOf(Rect(240f, 300f, 1600f, 400f), Rect(240f, 500f, 1600f, 600f))
        assertEquals(listOf(1, 0), order(rows, start = 1))
        assertEquals(listOf(0, 1), order(rows, start = null))
    }

    @Test fun clippedControlsAndOnesOutsideThePaneDoNotCount() {
        val refresh = Rect(1600f, 20f, 1700f, 120f)
        // Scrolled half out of the pane: clipped to 50 of its 110 px.
        val startCut = Rect(240f, 110f, 700f, 160f)
        val row = Rect(240f, 600f, 1600f, 700f)
        // Under the fade at the foot.
        val low = Rect(240f, 860f, 1600f, 960f)
        val full = listOf(Size(100f, 100f), Size(460f, 110f), Size(1360f, 100f), Size(1360f, 100f))
        assertEquals(listOf(2), onScreenOrder(listOf(refresh, startCut, row, low), full, page, start = 1))
    }

    @Test fun topToBottomThenLeftToRight() {
        val right = Rect(900f, 300f, 1600f, 400f)
        val left = Rect(240f, 300f, 860f, 400f)
        val below = Rect(240f, 500f, 1600f, 600f)
        assertEquals(listOf(1, 0, 2), order(listOf(right, left, below), start = null))
    }

    @Test fun nothingWholeOnScreen() {
        assertEquals(emptyList<Int>(), onScreenOrder(listOf(Rect.Zero), listOf(Size(100f, 50f)), page, start = 0))
    }

    @Test fun theFirstPressDoesNotScrollForAControlAlreadyWhole() {
        // Controller's Top, whole but 20 px from the pane's foot: the margin would scroll it up; the first press does not.
        assertEquals(0f, placeScroll(offset = 600f, size = 100f, containerSize = 720f, margin = 128f, quiet = true))
        assertEquals(marginScroll(600f, 100f, 720f, 128f), placeScroll(offset = 600f, size = 100f, containerSize = 720f, margin = 128f, quiet = false))
        // A control Android focused on its way out of touch mode, cut at the foot or off screen: no scroll either while quiet.
        assertEquals(0f, placeScroll(offset = 680f, size = 100f, containerSize = 720f, margin = 128f, quiet = true))
        assertEquals(0f, placeScroll(offset = -300f, size = 100f, containerSize = 720f, margin = 128f, quiet = true))
        assertEquals(marginScroll(680f, 100f, 720f, 128f), placeScroll(offset = 680f, size = 100f, containerSize = 720f, margin = 128f, quiet = false))
    }
}
