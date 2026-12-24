package com.brumeh.pockethinge

import com.brumeh.pockethinge.ui.FieldEntry
import com.brumeh.pockethinge.ui.fieldEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class FieldEntryTest {
    @Test
    fun aTapLetsTheFieldInADragDoesNot() {
        assertEquals(FieldEntry.KEEP, fieldEntry(tap = true, inField = false))
        // A finger that scrolled the page from the field: no keys, and the D-pad can't enter it later.
        assertEquals(FieldEntry.REVOKE, fieldEntry(tap = false, inField = false))
        // A drag inside a field already being typed in (moving the cursor) keeps it.
        assertEquals(FieldEntry.KEEP, fieldEntry(tap = false, inField = true))
    }
}
