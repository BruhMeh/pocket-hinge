package com.brumeh.pockethinge

import com.brumeh.pockethinge.companion.Check
import com.brumeh.pockethinge.keyboard.KbLayer
import com.brumeh.pockethinge.keyboard.Key
import com.brumeh.pockethinge.panel.PanelEdit
import com.brumeh.pockethinge.panel.PanelEdit.Action
import com.brumeh.pockethinge.panel.PanelEdit.KeyState
import org.junit.Assert.assertEquals
import org.junit.Test

class PanelEditTest {
    @Test fun lettersShiftOnceSpaceAndBack() {
        var r = PanelEdit.press("", KeyState(), Key.Shift)
        r = PanelEdit.press(r.text, r.keys, Key.Text("b"))
        assertEquals("B", r.text)
        r = PanelEdit.press(r.text, r.keys, Key.Text("o"))
        r = PanelEdit.press(r.text, r.keys, Key.Space)
        assertEquals("Bo ", r.text)
        r = PanelEdit.press(r.text, r.keys, Key.Back)
        r = PanelEdit.press(r.text, r.keys, Key.Back)
        assertEquals("B", r.text)
        assertEquals("", PanelEdit.press("", KeyState(), Key.Back).text)
    }

    @Test fun symbolsAreNeverUpperCaseAndLayersSwitch() {
        val sym = PanelEdit.press("", KeyState(), Key.Layer(KbLayer.SYMBOLS)).keys
        assertEquals("/", PanelEdit.press("", sym.copy(shift = true), Key.Text("/")).text)
        assertEquals("Ç", PanelEdit.press("", KeyState(KbLayer.ACCENTS, shift = true), Key.Text("ç")).text)
    }

    @Test fun enterAndHideAreTheEditorsActions() {
        assertEquals(Action.ENTER, PanelEdit.press("x", KeyState(), Key.Enter).action)
        assertEquals("x", PanelEdit.press("x", KeyState(), Key.Enter).text)
        assertEquals(Action.DONE, PanelEdit.press("x", KeyState(), Key.Hide).action)
    }

    @Test fun doneCount() {
        assertEquals(1 to 3, PanelEdit.done(listOf(Check("a", true), Check("b", false), Check("c", false))))
    }
}
