package com.brumeh.pockethinge

import com.brumeh.pockethinge.apps.Profile
import com.brumeh.pockethinge.apps.ProfileRules
import com.brumeh.pockethinge.input.PadScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileRulesTest {
    @Test fun dualScreenEmulatorsKeepTheBottom() {
        assertTrue(ProfileRules.dualScreen("me.magnum.melondualds"))
        assertTrue(ProfileRules.dualScreen("org.azahar_emu.azahar"))
        assertTrue(ProfileRules.dualScreen("info.cemu.cemu"))
        // Apps that draw their own page on the other screen (a map, a companion, the second screen of a DS game).
        assertTrue(ProfileRules.dualScreen("dev.nxnative.android.peanuts"))
        assertTrue(ProfileRules.dualScreen("com.pokedaisy.app"))
        assertTrue(ProfileRules.dualScreen("io.github.exaltds"))
        assertFalse(ProfileRules.dualScreen("com.retroarch.aarch64"))
        assertFalse(ProfileRules.dualScreen("com.github.stenzek.duckstation"))
    }

    @Test fun whatEndsAProfile() {
        val self = "com.brumeh.pockethinge"
        assertFalse(ProfileRules.leaves("duck", null, true, false, self))
        assertFalse(ProfileRules.leaves("duck", "duck", true, false, self))
        assertTrue(ProfileRules.leaves("ra", "duck", true, false, self))
        assertTrue(ProfileRules.leaves("com.ayaneo.home.launcher", "duck", false, true, self))
        assertTrue(ProfileRules.leaves(self, "duck", false, false, self))
        // A keyboard, a system dialog, AYANEO's overlay: the game is still there.
        assertFalse(ProfileRules.leaves("com.google.android.inputmethod.latin", "duck", false, false, self))
        assertFalse(ProfileRules.leaves("com.android.systemui", "duck", false, false, self))
    }

    @Test fun putBackOnlyWhatIsStillOurs() {
        assertEquals(PadScreen.FOLLOW, ProfileRules.putBack(PadScreen.FOLLOW, PadScreen.TOP, PadScreen.TOP))
        assertNull(ProfileRules.putBack(PadScreen.FOLLOW, PadScreen.TOP, PadScreen.BOTTOM))
        assertNull(ProfileRules.putBack(PadScreen.TOP, PadScreen.TOP, PadScreen.TOP))
    }

    @Test fun emptyProfile() {
        assertTrue(Profile().empty)
        assertFalse(Profile(topPct = 40).empty)
        assertFalse(Profile(bottomOff = true).empty)
    }
}
