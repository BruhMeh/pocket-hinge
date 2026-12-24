package com.brumeh.pockethinge

import androidx.compose.ui.geometry.Rect
import com.brumeh.pockethinge.ui.rightOnRow
import org.junit.Assert.assertEquals
import org.junit.Test

class RightOnRowTest {
    private val cancel = Rect(200f, 600f, 500f, 660f)

    @Test fun nothingOnTheRowMeansNoMove() {
        // Stacked confirm: the action below; the top bar's Refresh up at the right.
        val action = Rect(200f, 680f, 500f, 740f)
        val refresh = Rect(880f, 0f, 950f, 72f)
        assertEquals(emptyList<Int>(), rightOnRow(cancel, listOf(action, refresh)))
    }

    @Test fun theNearestControlToTheRightOnTheRow() {
        val action = Rect(520f, 600f, 820f, 660f)
        val farOnRow = Rect(840f, 610f, 900f, 650f)
        val left = Rect(20f, 600f, 180f, 660f)
        assertEquals(listOf(0, 1), rightOnRow(cancel, listOf(action, farOnRow, left, Rect.Zero)))
    }

    @Test fun aControlBesideOnlyPartlyOverlappingStillCounts() {
        // A list item beside a pane control that sits a little lower.
        assertEquals(listOf(0), rightOnRow(cancel, listOf(Rect(600f, 640f, 900f, 720f))))
    }
}
