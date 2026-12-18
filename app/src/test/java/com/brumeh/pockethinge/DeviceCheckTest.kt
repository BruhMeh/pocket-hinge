package com.brumeh.pockethinge

import com.brumeh.pockethinge.ui.isPocketDs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCheckTest {
    @Test
    fun pocketDsByManufacturerAndModel() {
        assertTrue(isPocketDs("AYANEO", "Pocket DS"))
        assertTrue(isPocketDs("ayaneo", "POCKET DS "))
    }

    @Test
    fun otherDevicesAreNot() {
        assertFalse(isPocketDs("AYANEO", "Pocket S"))
        assertFalse(isPocketDs("AYANEO", "Pocket DSX"))
        assertFalse(isPocketDs("Retroid", "Pocket DS"))
        assertFalse(isPocketDs("", ""))
    }
}
