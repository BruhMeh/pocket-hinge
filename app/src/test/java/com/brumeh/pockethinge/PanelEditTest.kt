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

    @Test fun guideFieldSearchesUnlessItIsAnAddress() {
        assertEquals(false, PanelEdit.isAddress("Advance Wars"))
        assertEquals(false, PanelEdit.isAddress("Advance"))
        assertEquals(true, PanelEdit.isAddress("gamefaqs.gamespot.com/gba/468480"))
        assertEquals("https://example.com/x", PanelEdit.typedLink("example.com/x")?.url)
        assertEquals("example.com/x", PanelEdit.typedLink("example.com/x/")?.title)
    }

    @Test fun keepAddsAPageOnce() {
        val one = PanelEdit.keep(emptyList(), "https://a.b/c", "Walkthrough")!!
        assertEquals(listOf(com.brumeh.pockethinge.companion.Link("Walkthrough", "https://a.b/c")), one)
        assertEquals(null, PanelEdit.keep(one, "https://a.b/c", "Again"))
        assertEquals("a.b/d", PanelEdit.keep(one, "https://a.b/d", " ")!!.last().title)
    }

    @Test fun commaTypesSlashWhileTheFieldHoldsAnAddress() {
        assertEquals(Key.Text("/"), PanelEdit.slash(Key.Text(","), address = true))
        assertEquals(Key.Text(","), PanelEdit.slash(Key.Text(","), address = false))
        assertEquals(Key.Text("."), PanelEdit.slash(Key.Text("."), address = true))
    }
}
