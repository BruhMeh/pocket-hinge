package com.brumeh.pockethinge.screens

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A text field's keys: once the field lets the focus go, Android must no longer count them as shown. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [FakeShell::class], instrumentedPackages = ["com.brumeh.pockethinge.shell"])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextFieldKeysTest {
    @get:Rule val rule = createEmptyComposeRule()

    private fun Handheld.keysShown() = shadowOf(activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)).isSoftInputVisible

    @Test fun leavingTheFieldByPadHidesTheKeys() = Handheld(rule).use {
        it.open(1)
        val field = it.text("kbd_try_hint")
        it.walk(field)
        it.press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue("A in the field did not ask for the keys", it.keysShown())
        it.press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("Up did not leave the field: ${it.focused()}", it.focused()?.label != field)
        assertFalse("the keys are still counted as shown after the field let the focus go", it.keysShown())
    }
}
