package com.brumeh.pockethinge

import com.brumeh.pockethinge.touch.EdgeBack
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
}
