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

    /** A keyboard that keeps the pad's B for itself (Gboard): the field must take it first, on the way to the keyboard. */
    @Test fun padBClosesAKeyboardThatKeepsTheKey() = Handheld(rule).use {
        it.open(1)
        val field = it.text("kbd_try_hint")
        it.walk(field)
        val root = it.activity.window.decorView
        fun b(action: Int) = root.dispatchKeyEventPreIme(KeyEvent(action, KeyEvent.KEYCODE_BUTTON_B))
        it.press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse("B was taken with no keyboard on screen", b(KeyEvent.ACTION_DOWN))
        root.dispatchApplyWindowInsets(
            android.view.WindowInsets.Builder().setVisible(android.view.WindowInsets.Type.ime(), true)
                .setInsets(android.view.WindowInsets.Type.ime(), android.graphics.Insets.of(0, 0, 0, 400)).build(),
        )
        it.settle()
        assertTrue("the keyboard got B first", b(KeyEvent.ACTION_DOWN))
        it.settle()
        assertFalse("B did not close the keys", it.keysShown())
        assertTrue("B left the page's focus elsewhere: ${it.focused()}", it.focused()?.label == field)
        assertFalse("the next B must go back", b(KeyEvent.ACTION_DOWN))
    }
}
