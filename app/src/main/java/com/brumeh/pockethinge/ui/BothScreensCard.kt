@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.brumeh.pockethinge.ui

import android.app.Activity
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.apps.Placement
import com.brumeh.pockethinge.apps.ScreenTask
import com.brumeh.pockethinge.screens.ScreenOffMode

/**
 * Home's first card: what each screen shows, Screenshot both, Swap screens, Bottom off… and Close bottom app. Ending a running
 * app (closing it, or reopening one that breaks when moved) asks first, in place, with the loss stated.
 */
@Composable
fun BothScreensCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val screens = s.screens
    val shell = s.backends.hasShell
    val confirm = rememberConfirm()
    val closing = rememberConfirm()
    val bottomOff = rememberConfirm()
    val off by vm.screenOff.collectAsStateWithLifecycle()
    val wasOff = remember { booleanArrayOf(false) }
    if (off.mode != ScreenOffMode.NONE) wasOff[0] = true
    val closeFocused = remember { booleanArrayOf(false) }
    val swapFocused = remember { booleanArrayOf(false) }
    val plan = screens?.let { Placement.swap(it) }
    val canSwap = shell && plan?.empty == false
    // Screenshot both is the page's first control while it can take focus, unless a card above that
    // needs the focus first (crash, touch lock) has named itself: checked when the page start changes.
    val pageStart = LocalPageStart.current
    val shot = remember { FocusRequester() }
    LaunchedEffect(shell) {
        if (!shell) {
            if (pageStart.value === shot) pageStart.value = null
            return@LaunchedEffect
        }
        snapshotFlow { pageStart.value }.collect { if (it == null) pageStart.value = shot }
    }
    DisposableEffect(Unit) { onDispose { if (pageStart.value === shot) pageStart.value = null } }
    val activity = LocalContext.current as? Activity
    fun name(t: ScreenTask?) = t?.let { s.labels[it.pkg] ?: it.pkg }
    // While a confirm is open the whole card shows, title included: the block alone left the title out.
    val card = remember { BringIntoViewRequester() }
    val asking = confirm.open || closing.open || bottomOff.open
    LaunchedEffect(asking) {
        if (!asking) return@LaunchedEffect
        // After ConfirmBlock has focused Keep and brought itself in.
        withFrameNanos { }
        withFrameNanos { }
        card.bringIntoView()
    }
    SectionCard(stringResource(R.string.home_both), Modifier.bringIntoViewRequester(card)) {
        if (s.backends.checked && !shell) WarnLine(stringResource(R.string.need_shell))
        val home = stringResource(R.string.home_screen)
        Text(stringResource(R.string.home_top, name(screens?.top) ?: home), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.home_bottom, name(screens?.bottom) ?: home), style = MaterialTheme.typography.bodyLarge)
        if (shell && screens != null && plan?.empty == true) Desc(stringResource(R.string.swap_nothing))
        if (s.placeFailed) WarnLine(stringResource(R.string.place_failed))
        if (off.mode != ScreenOffMode.NONE) {
            ScreenOffNow(vm)
            return@SectionCard
        }
        // Back on (Undo, the countdown, the notification): the focused button is gone, so focus
        // returns to Bottom off… instead of falling to the top bar.
        LaunchedEffect(Unit) { if (wasOff[0]) { wasOff[0] = false; withFrameNanos { }; runCatching { bottomOff.origin.requestFocus() } } }
        if (bottomOff.open) {
            ConfirmBlock(
                bottomOff, stringResource(R.string.scr_off_ask_bottom), waysBack(s.backends.hasRoot),
                stringResource(R.string.scr_off_do), { vm.turnScreenOff(ScreenOffMode.BOTTOM) },
            )
            return@SectionCard
        }
        if (confirm.open && plan != null) {
            val names = plan.reopens.joinToString(", ") { name(it.first).orEmpty() }
            ConfirmBlock(
                confirm,
                ask = stringResource(R.string.swap_reopen_ask, names),
                detail = stringResource(R.string.swap_reopen_detail, names),
                action = stringResource(R.string.swap_reopen_do),
                onConfirm = vm::swap,
                keep = stringResource(R.string.keep),
            )
            return@SectionCard
        }
        val bottom = name(screens?.bottom)
        if (closing.open && bottom != null) {
            ConfirmBlock(
                closing,
                ask = stringResource(R.string.close_ask, bottom),
                detail = stringResource(R.string.close_detail, bottom),
                action = stringResource(R.string.close_do),
                onConfirm = vm::closeBottom,
                keep = stringResource(R.string.keep),
            )
            return@SectionCard
        }
        ButtonGroup {
            // Hinge steps aside so the picture shows the app under it; the toast comes after the capture.
            Button(
                onClick = { activity?.moveTaskToBack(true); vm.screenshot() },
                enabled = shell,
                modifier = Modifier.control().weight(1f).focusRequester(shot),
            ) { Text(stringResource(R.string.act_screenshot)) }
            OutlinedButton(
                onClick = { if (plan?.reopens?.isNotEmpty() == true) confirm.ask() else vm.swap() },
                enabled = canSwap,
                modifier = Modifier.control().weight(1f).focusRequester(confirm.origin).onFocusChanged { swapFocused[0] = it.isFocused },
            ) { Text(stringResource(R.string.act_swap)) }
            ConfirmTrigger(bottomOff, stringResource(R.string.act_bottom_off), shell, Modifier.weight(1f), askWithNotifications(bottomOff))
            val canClose = shell && screens?.bottom != null
            OutlinedButton(
                onClick = closing::ask,
                enabled = canClose,
                modifier = Modifier.control().weight(1f).focusRequester(closing.origin).onFocusChanged { closeFocused[0] = it.isFocused },
            ) { Text(stringResource(R.string.act_close_bottom)) }
            // Closed: the button goes disabled under the focus, which Compose would drop to the top bar.
            LaunchedEffect(canClose) { if (!canClose && closeFocused[0]) runCatching { shot.requestFocus() } }
            LaunchedEffect(canSwap) { if (!canSwap && swapFocused[0]) runCatching { shot.requestFocus() } }
        }
        LaunchedEffect(Unit) {
            if (confirm.refocus) { confirm.refocus = false; runCatching { confirm.origin.requestFocus() } }
            if (closing.refocus) { closing.refocus = false; runCatching { closing.origin.requestFocus() } }
        }
    }
}

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
