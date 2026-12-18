package com.brumeh.pockethinge

import com.brumeh.pockethinge.input.ControllerLock.Companion.parse
import com.brumeh.pockethinge.input.PadScreen
import org.junit.Assert.assertEquals
import org.junit.Test

class ControllerLockTest {
    @Test
    fun settingValues() {
        assertEquals(PadScreen.TOP, parse("0", null))
        assertEquals(PadScreen.BOTTOM, parse("2", null))
        assertEquals(PadScreen.FOLLOW, parse("none", null))
        assertEquals(PadScreen.TOP, parse(" 0 ", null))
    }

    @Test
    fun absentSettingFallsBackToTheProp() {
        assertEquals(PadScreen.TOP, parse(null, "0"))
        assertEquals(PadScreen.TOP, parse("", "0"))
        assertEquals(PadScreen.FOLLOW, parse(null, "none"))
        assertEquals(PadScreen.FOLLOW, parse(null, ""))
        assertEquals(PadScreen.FOLLOW, parse(null, null))
    }

    @Test
    fun theSettingWinsOverTheProp() {
        assertEquals(PadScreen.FOLLOW, parse("none", "0"))
        assertEquals(PadScreen.BOTTOM, parse("2", "0"))
    }

    @Test
    fun aMissingDisplayLocksToTheBottomAndJunkIsIgnored() {
        assertEquals(PadScreen.BOTTOM, parse("1", null))
        assertEquals(PadScreen.BOTTOM, parse("4630946412288502659".take(9), null))
        assertEquals(PadScreen.FOLLOW, parse("top", null))
    }
}
