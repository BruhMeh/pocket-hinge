package com.brumeh.pockethinge.apps

import com.brumeh.pockethinge.PocketHingeApp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Whether the panel leaves an app's other screen alone: the list gives the default, the user's own switch wins. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KeepsBottomTest {
    private val games get() = (RuntimeEnvironment.getApplication() as PocketHingeApp).games

    @Test fun aDualScreenAppKeepsTheOtherScreenUntilTheUserSaysNo() {
        for (pkg in listOf("dev.nxnative.android.peanuts", "com.pokedaisy.app", "io.github.exaltds")) {
            assertTrue("$pkg by default", games.keepsBottom(pkg) && games.keepsOther(pkg))
            games.setKeepsBottom(pkg, false)
            assertFalse("$pkg after the user turned it off", games.keepsBottom(pkg) || games.keepsOther(pkg))
        }
        assertFalse(games.keepsBottom("com.retroarch.aarch64"))
    }
}
