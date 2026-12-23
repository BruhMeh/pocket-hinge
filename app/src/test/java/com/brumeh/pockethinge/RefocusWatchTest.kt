package com.brumeh.pockethinge

import android.view.KeyEvent
import com.brumeh.pockethinge.ui.RefocusWatch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefocusWatchTest {
    private val a = KeyEvent.KEYCODE_BUTTON_A

    @Test
    fun focusBackAfterAClickTookItsControlArms() {
        val w = RefocusWatch()
        w.key(a)
        assertFalse(w.pageFocus(false))
        assertTrue(w.pageFocus(true))
        // Once only.
        assertFalse(w.pageFocus(true))
    }

    @Test
    fun aDpadMoveNeverArms() {
        val w = RefocusWatch()
        // Left into the rail and back with the D-pad.
        w.key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFalse(w.pageFocus(false))
        w.key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFalse(w.pageFocus(true))
        // An A then a D-pad move before the focus comes back: the move placed it.
        w.key(a)
        assertFalse(w.pageFocus(false))
        w.key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFalse(w.pageFocus(true))
    }

    @Test
    fun focusGainedWithoutALossDoesNotArm() {
        val w = RefocusWatch()
        // A on a rail section: the page only gains the focus (the rail's click arms on its own).
        w.key(a)
        assertFalse(w.pageFocus(true))
    }
}
