package com.brumeh.pockethinge

import com.brumeh.pockethinge.ui.FieldEntry
import com.brumeh.pockethinge.ui.fieldEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class FieldEntryTest {
    @Test
    fun aTapLetsTheFieldInADragDoesNot() {
        // Two frames after a tap the field has the focus (it consumed the up itself): its leave stays.
        assertEquals(FieldEntry.KEEP, fieldEntry(inField = true))
        // A finger that scrolled the page from the field never asked for the focus: the leave goes, so the D-pad can't
        // enter the field later.
        assertEquals(FieldEntry.REVOKE, fieldEntry(inField = false))
    }
}
