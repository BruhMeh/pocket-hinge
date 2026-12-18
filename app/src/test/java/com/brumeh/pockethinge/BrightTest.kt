package com.brumeh.pockethinge

import com.brumeh.pockethinge.screens.Bright
import com.brumeh.pockethinge.screens.TintKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrightTest {
    @Test
    fun percentRoundTripsAndNeverReachesBlack() {
        assertEquals(255, Bright.toValue(100))
        assertEquals(Bright.toValue(1), Bright.toValue(0))
        assertEquals(1, Bright.toPct(0))
        assertEquals(18, Bright.toPct(46))
        (1..100).forEach { assertEquals(it, Bright.toPct(Bright.toValue(it))) }
    }

    @Test
    fun topValueTurnsAutomaticOff() {
        assertEquals("0,128", Bright.topValue(50))
        assertEquals(50, Bright.topPct("0,128"))
        assertNull(Bright.topPct("1,128"))
        assertNull(Bright.topPct(","))
    }

    @Test
    fun tintStaysBelowTheTouchBlockingAlpha() {
        assertEquals(0.4f, Bright.alpha(100), 0.001f)
        assertEquals(0f, Bright.alpha(-5), 0.001f)
        assertTrue(Bright.alpha(1000) <= 0.8f)
        assertEquals(0xFF, Bright.tintColor(TintKind.WARM) ushr 24)
    }
}
