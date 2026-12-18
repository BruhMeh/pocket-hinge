package com.brumeh.pockethinge

import com.brumeh.pockethinge.automation.Access
import com.brumeh.pockethinge.automation.AutoCommand
import com.brumeh.pockethinge.automation.Reject
import com.brumeh.pockethinge.automation.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCommandTest {
    private val all = Access(shell = true, root = true, overlay = true, panelOn = true)

    private fun reason(r: Result<List<Step>>) = (r.exceptionOrNull() as AutoCommand.Rejected).reason

    @Test
    fun stepsComeInTheFixedOrderWhateverTheirOrder() {
        val steps = AutoCommand.parse(
            linkedMapOf("screenshot" to "both", "controller" to "Top", "screens" to "top", "brightness_top" to "40", "file" to "two"),
            all,
        ).getOrThrow()
        assertEquals(
            listOf(Step.Screens("top"), Step.Controller("top"), Step.Brightness(true, 40), Step.Screenshot("both", "two")),
            steps,
        )
    }

    @Test
    fun oneBadKeyOrValueRejectsTheWholeIntent() {
        assertEquals(Reject.Unknown("volume"), reason(AutoCommand.parse(mapOf("controller" to "top", "volume" to "3"), all)))
        assertEquals(Reject.Value("brightness_top", "140"), reason(AutoCommand.parse(mapOf("brightness_top" to "140"), all)))
        assertEquals(Reject.Value("swap", "yes"), reason(AutoCommand.parse(mapOf("swap" to "yes"), all)))
        // file only with both or auto, and never alone.
        assertEquals(Reject.Value("file", "two"), reason(AutoCommand.parse(mapOf("screenshot" to "top", "file" to "two"), all)))
        assertEquals(Reject.Value("file", "one"), reason(AutoCommand.parse(mapOf("file" to "one"), all)))
        assertEquals(Reject.Empty, reason(AutoCommand.parse(emptyMap(), all)))
    }

    @Test
    fun missingAccessRejectsBeforeAnythingApplies() {
        val shellOnly = Access(shell = true, root = false, overlay = false, panelOn = false)
        assertEquals(Reject.NeedsRoot, reason(AutoCommand.parse(mapOf("controller" to "top", "brightness_bottom" to "50"), shellOnly)))
        assertEquals(Reject.NeedsOverlay, reason(AutoCommand.parse(mapOf("panel" to "hide"), shellOnly)))
        assertEquals(Reject.PanelOff, reason(AutoCommand.parse(mapOf("panel" to "show"), all.copy(panelOn = false))))
        assertEquals(Reject.NeedsShell, reason(AutoCommand.parse(mapOf("screenshot" to "auto"), Access(false, false, true, true))))
        // Without root the touch lock still has the overlay route.
        assertTrue(AutoCommand.parse(mapOf("bottom_touch" to "off"), shellOnly).isSuccess)
    }

    @Test
    fun tokenReadsWithOrWithoutDashes() {
        val t = AutoCommand.newToken()
        assertEquals(12, t.length)
        assertTrue(t.none { it in "01lo" })
        assertEquals(14, AutoCommand.shown(t).length)
        assertTrue(AutoCommand.sameToken(AutoCommand.shown(t).uppercase(), t))
        assertFalse(AutoCommand.sameToken(null, t))
        assertFalse(AutoCommand.sameToken("x$t", t))
    }
}
