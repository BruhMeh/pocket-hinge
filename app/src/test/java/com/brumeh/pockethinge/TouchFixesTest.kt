package com.brumeh.pockethinge

import com.brumeh.pockethinge.touch.EdgeBack
import com.brumeh.pockethinge.touch.PinRules
import com.brumeh.pockethinge.touch.SettingKeys
import com.brumeh.pockethinge.touch.TopRefresh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchFixesTest {
    private val edge = SettingKeys("secure", listOf("back_gesture_inset_scale_left", "back_gesture_inset_scale_right"))

    @Test fun keysJoinSplitAndPutBackAbsentOnesByDeleting() {
        assertEquals(",", edge.join(listOf(null, null)))
        assertEquals(listOf("0.5", ""), edge.split("0.5,"))
        assertEquals(listOf("", ""), edge.split(""))
        assertEquals(
            "settings put secure back_gesture_inset_scale_left 0.5; settings delete secure back_gesture_inset_scale_right",
            edge.command("0.5,"),
        )
    }

    @Test fun edgeBackFromTheLeftScale() {
        assertEquals(EdgeBack.NORMAL, EdgeBack.of(","))
        assertEquals(EdgeBack.NORMAL, EdgeBack.of("1.0,1.0"))
        assertEquals(EdgeBack.NARROW, EdgeBack.of("0.5,0.5"))
        assertEquals(EdgeBack.OFF, EdgeBack.of("0,0"))
        assertEquals(EdgeBack.NORMAL, EdgeBack.of("junk,"))
    }

    @Test fun topIsFastOnlyWithBothRatesAt120OrMore() {
        assertTrue(TopRefresh.of("120,120").fast)
        assertTrue(TopRefresh.of("120.0,165").fast)
        assertFalse(TopRefresh.of("60,120").fast)
        assertFalse(TopRefresh.of(",").fast)
        assertTrue(TopRefresh.of(TopRefresh.FAST_VALUE).fast)
    }

    private val refresh = SettingKeys("system", listOf("min_refresh_rate", "peak_refresh_rate"))

    @Test fun theUninstallWatchdogPutsTheRateBackOnlyWhileItIsStillHinges() {
        // Hinge set 120; the rate before was 60. Gone: 60 back only if both keys still read 120.
        assertEquals(
            "[ \"\$(settings get system min_refresh_rate),\$(settings get system peak_refresh_rate)\" = \"120,120\" ] && " +
                "{ settings put system min_refresh_rate 60; settings put system peak_refresh_rate 60; }",
            refresh.restoreIf("60,60", "120,120"),
        )
        // An absent key before is deleted again, under the same condition.
        assertTrue(refresh.restoreIf(",", "120,120").endsWith("{ settings delete system min_refresh_rate; settings delete system peak_refresh_rate; }"))
    }

    @Test fun aPinThatAppearsWhileHingeSetsTheRateIsNeverKeptAsTheValueToGoBackTo() {
        // Nuts pinned first and Hinge set: no entry before, held after -> the entry may hold the pin's Hz: dropped.
        assertTrue(PinRules.forgetBefore(hadEntry = false, heldNow = true))
        // Hinge set first and Nuts pins afterwards: Hinge's earlier entry (the user's value) stays.
        assertFalse(PinRules.forgetBefore(hadEntry = true, heldNow = true))
        // No pin: a set as before.
        assertFalse(PinRules.forgetBefore(hadEntry = false, heldNow = false))
        assertFalse(PinRules.forgetBefore(hadEntry = true, heldNow = false))
    }
}
