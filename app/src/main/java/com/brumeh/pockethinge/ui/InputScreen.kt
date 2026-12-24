@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.brumeh.pockethinge.ui

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.padding
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.brumeh.pockethinge.keyboard.KbLang
import com.brumeh.pockethinge.input.PadSpeed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.input.PadScreen

/** Input: the controller lock and the bottom keyboard; the touchpad joins them with its card. */
@Composable
fun InputScreen(vm: HomeViewModel) {
    Page(R.string.nav_input, vm) {
        ControllerCard(vm, note = true)
        KeyboardCard(vm)
        TouchpadCard(vm)
    }
}

/**
 * The bottom keyboard: what it does, its state, Turn on… → the disclosure in place (Android warns
 * that a keyboard can read what is typed; this says what Hinge's does) → Agree and turn on / Not
 * now; Turn off brings the keyboard the user had back. Then the language and a field to try it.
 */
@Composable
private fun KeyboardCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val lang by vm.keyboardLang.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    // Turn on and Turn off take turns in one control: the notice closing, or Allow removing itself, hands focus back to it.
    val slot = remember { FocusRequester() }
    val refocus = remember { booleanArrayOf(false) }
    val allowFocused = remember { booleanArrayOf(false) }
    SectionCard(stringResource(R.string.kbd_title)) {
        Desc(stringResource(R.string.kbd_desc))
        Desc(stringResource(R.string.kbd_keeps_nothing))
        StatusLine(s.keyboardOn, stringResource(if (s.keyboardOn) R.string.kbd_on_line else R.string.kbd_off_line))
        if (s.keyboardOn && !s.overlayAllowed) {
            WarnLine(stringResource(R.string.need_overlay))
            // The keyboard's own button follows: 16 dp between the two rings.
            OutlinedButton(vm::allowOverlayForKeyboard, Modifier.padding(bottom = StackPad).control().onFocusChanged { allowFocused[0] = it.isFocused }) { Text(stringResource(R.string.kbd_allow_overlay)) }
        }
        LaunchedEffect(s.overlayAllowed) { if (s.overlayAllowed && allowFocused[0]) { allowFocused[0] = false; slot.focusAfterSwap() } }
        if (asking && !s.keyboardOn) {
            Text(stringResource(R.string.kbd_disclosure_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.kbd_disclosure), style = MaterialTheme.typography.bodyMedium)
            val notNow = remember { FocusRequester() }
            ButtonGroup {
                Button(
                    onClick = {
                        vm.turnOnKeyboard { ok ->
                            refocus[0] = true
                            asking = false
                            if (!ok) runCatching { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    },
                    modifier = Modifier.control().weight(1f),
                ) { Text(stringResource(R.string.kbd_agree)) }
                OutlinedButton(onClick = { refocus[0] = true; asking = false }, modifier = Modifier.control().weight(1f).focusRequester(notNow)) { Text(stringResource(R.string.helper_not_now)) }
            }
            // Not now, not Agree: a quick second A never makes this the keyboard unread.
            LaunchedEffect(Unit) { runCatching { notNow.requestFocus() }; armClickGuard() }
        } else {
            BlockButton(
                stringResource(if (s.keyboardOn) R.string.kbd_turn_off else R.string.kbd_turn_on),
                filled = !s.keyboardOn,
                enabled = true,
                onClick = {
                    if (s.keyboardOn) {
                        vm.turnOffKeyboard { ok ->
                            // Not Hinge's change: Android's own picker chooses the keyboard.
                            if (!ok) context.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
                        }
                    } else {
                        asking = true
                    }
                },
                modifier = Modifier.control().focusRequester(slot),
            )
            // Back from the notice: focus to the button that opened it (Turn off once the keyboard is on), guard armed.
            LaunchedEffect(Unit) { if (refocus[0]) { refocus[0] = false; withFrameNanos { }; slot.focusAfterSwap() } }
        }
        StackGap()
        Label(stringResource(R.string.kbd_lang))
        // Each language in its own name, as keyboards list them.
        ChoiceChips(
            listOf(KbLang.EN to "English", KbLang.PT to "Português", KbLang.ES to "Español"),
            selected = lang,
            onSelect = vm::setKeyboardLang,
        )
        StackGap()
        Label(stringResource(R.string.kbd_try))
        var text by remember { mutableStateOf("") }
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            keyboardOptions = keysOnlyOnAsk(),
            placeholder = { Text(stringResource(R.string.kbd_try_hint)) },
            // One line: Up and Down leave the field instead of staying in it (the pad has no other way out).
            modifier = Modifier.fillMaxWidth().focusRing(8).onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                    Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                    // A on the field asks for the keys again (after ⌄), as a tap does.
                    Key.DirectionCenter, Key.Enter -> { keyboard?.show(); true }
                    else -> false
                }
            },
        )
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

/**
 * Which screen the gamepad goes to: Top, Bottom or Follow touch, always the real setting (AYANEO's
 * own panel writes the same one). Without access the chips are disabled with the reason above them.
 * [note]: the line on AYANEO's launcher taking B, X and Y, for the Input page.
 */
@Composable
fun ControllerCard(vm: HomeViewModel, note: Boolean) {
    val state by vm.state.collectAsStateWithLifecycle()
    val current by vm.controller.collectAsStateWithLifecycle()
    // On Input the chips are where the pad starts: entering the page as a whole could pick the
    // keyboard card's text field, whose focus opens the keyboard.
    // The option in use; without access the chips are disabled and the page starts on its first enabled control.
    val start = remember { FocusRequester() }
    val named = note && state.controllerWritable && current != null
    if (named) StartWhenFree(start)
    SectionCard(stringResource(R.string.ctl_title)) {
        if (state.backends.checked && !state.controllerWritable) WarnLine(stringResource(R.string.need_shell))
        ChoiceChips(
            listOf(
                PadScreen.TOP to stringResource(R.string.ctl_top),
                PadScreen.BOTTOM to stringResource(R.string.ctl_bottom),
                PadScreen.FOLLOW to stringResource(R.string.ctl_follow),
            ),
            selected = current,
            onSelect = vm::setController,
            enabled = state.controllerWritable,
            start = start.takeIf { named },
        )
        StackGap()
        current?.let {
            Desc(
                stringResource(
                    when (it) {
                        PadScreen.TOP -> R.string.ctl_top_desc
                        PadScreen.BOTTOM -> R.string.ctl_bottom_desc
                        PadScreen.FOLLOW -> R.string.ctl_follow_desc
                    },
                ),
            )
        }
        if (state.controllerFailed) {
            Text(stringResource(R.string.ctl_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (note) {
            Desc(stringResource(R.string.ctl_bxy_note))
            Desc(stringResource(R.string.ctl_volume_note))
        }
    }
}

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

/**
 * The touchpad: what it does, Start (the bottom screen becomes the pad until Done there), and its
 * speed. It runs in the Hinge helper: without it, the reason and where to turn it on.
 */
@Composable
private fun TouchpadCard(vm: HomeViewModel) {
    val active by vm.touchpadActive.collectAsStateWithLifecycle()
    val speed by vm.touchpadSpeed.collectAsStateWithLifecycle()
    val helper = vm.helperRunning()
    val state by vm.state.collectAsStateWithLifecycle()
    val chosen by vm.touchpadMode.collectAsStateWithLifecycle()
    val shell = state.backends.hasShell
    val mode = com.brumeh.pockethinge.input.PadMath.mode(chosen, shell)
    SectionCard(stringResource(R.string.tp_title)) {
        Desc(stringResource(R.string.tp_desc))
        Label(stringResource(R.string.tp_mode))
        // Without a shell only Touch works: the chips show it, off, with the reason below.
        ChoiceChips(
            listOf(
                com.brumeh.pockethinge.input.PadMode.MOUSE to stringResource(R.string.tp_mode_mouse),
                com.brumeh.pockethinge.input.PadMode.TOUCH to stringResource(R.string.tp_mode_touch),
            ),
            selected = mode,
            onSelect = vm::setTouchpadMode,
            enabled = shell,
        )
        Desc(stringResource(if (mode == com.brumeh.pockethinge.input.PadMode.MOUSE) R.string.tp_mode_mouse_desc else R.string.tp_mode_touch_desc))
        if (state.backends.checked && !shell) Desc(stringResource(R.string.tp_mouse_needs_shell))
        StackGap()
        if (!helper) WarnLine(stringResource(R.string.tp_needs_helper))
        if (active) StatusLine(true, stringResource(R.string.tp_on))
        // One control for Start and Stop: swapping buttons drops the focus, and Android hands it to another control,
        // here the keyboard card's text field, which opens the keyboard.
        BlockButton(
            stringResource(if (active) R.string.tp_stop else R.string.tp_start),
            filled = !active,
            enabled = active || helper,
            onClick = if (active) vm::stopTouchpad else vm::startTouchpad,
            modifier = Modifier.control(),
        )
        StackGap()
        Label(stringResource(R.string.tp_speed))
        ChoiceChips(
            listOf(
                PadSpeed.SLOW to stringResource(R.string.tp_slow),
                PadSpeed.NORMAL to stringResource(R.string.tp_normal),
                PadSpeed.FAST to stringResource(R.string.tp_fast),
            ),
            selected = speed,
            onSelect = vm::setTouchpadSpeed,
        )
    }
}
