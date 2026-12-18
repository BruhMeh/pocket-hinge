package com.brumeh.pockethinge

import com.brumeh.pockethinge.input.PadMath
import com.brumeh.pockethinge.input.PadSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PadMathTest {
    @Test
    fun aTapIsShortAndStill() {
        assertTrue(PadMath.isTap(120, 5f))
        assertFalse(PadMath.isTap(400, 2f))
        assertFalse(PadMath.isTap(100, 40f))
    }

    @Test
    fun cursorFollowsTheFingerTimesGainAndStaysOnScreen() {
        // Normal speed's gain: 300 px on the bottom → about 600 on top.
        assertEquals(1560f to 540f, PadMath.move(960f, 540f, 300f, 0f, PadSpeed.NORMAL.gain, 1920, 1080))
        assertEquals(1919f to 0f, PadMath.move(1800f, 20f, 300f, -100f, PadSpeed.FAST.gain, 1920, 1080))
        assertEquals(0f to 1079f, PadMath.move(10f, 1070f, -50f, 50f, PadSpeed.SLOW.gain, 1920, 1080))
    }

    @Test
    fun twoFingerScrollNeedsRealTravel() {
        assertNull(PadMath.scroll(960f, 540f, 3f, 4f, 2f, 1920, 1080))
        assertEquals(960f to 140f, PadMath.scroll(960f, 540f, 0f, -200f, 2f, 1920, 1080))
        assertEquals(960f to 0f, PadMath.scroll(960f, 540f, 0f, -400f, 2f, 1920, 1080))
    }

    @Test fun modeIsMouseWithAShellUnlessTouchWasPicked() {
        assertEquals(com.brumeh.pockethinge.input.PadMode.MOUSE, com.brumeh.pockethinge.input.PadMath.mode(null, hasShell = true))
        assertEquals(com.brumeh.pockethinge.input.PadMode.TOUCH, com.brumeh.pockethinge.input.PadMath.mode(com.brumeh.pockethinge.input.PadMode.TOUCH, hasShell = true))
        assertEquals(com.brumeh.pockethinge.input.PadMode.TOUCH, com.brumeh.pockethinge.input.PadMath.mode(com.brumeh.pockethinge.input.PadMode.MOUSE, hasShell = false))
        assertEquals(com.brumeh.pockethinge.input.PadMode.TOUCH, com.brumeh.pockethinge.input.PadMath.mode(null, hasShell = false))
    }
}
