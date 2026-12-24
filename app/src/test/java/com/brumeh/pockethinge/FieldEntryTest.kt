package com.brumeh.pockethinge

import com.brumeh.pockethinge.ui.FieldBack
import com.brumeh.pockethinge.ui.FieldEntry
import com.brumeh.pockethinge.ui.fieldBack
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

    @Test
    fun backInTouchModeLetsTheFieldGo() {
        // The pad's B: the ring around the field takes the focus, the keys close.
        assertEquals(FieldBack.RING, fieldBack(touch = false))
        // Back after a tap: the ring can't take the focus in touch mode, so the field must let it go or Back does nothing.
        assertEquals(FieldBack.CLEAR, fieldBack(touch = true))
    }
}
