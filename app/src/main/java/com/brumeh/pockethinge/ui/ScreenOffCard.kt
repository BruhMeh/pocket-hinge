@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.brumeh.pockethinge.ui

import android.Manifest
import android.app.NotificationManager
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.screens.ScreenOffMode
import com.brumeh.pockethinge.ui.theme.WarnColor

/**
 * Screens › Screen off: Bottom off… and Top off…, each asking in place with every way back named
 * first; once off, the countdown (Keep / Undo) or Both screens on, here on the screen that stays on.
 */
@Composable
fun ScreenOffCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val off by vm.screenOff.collectAsStateWithLifecycle()
    val shell = s.backends.hasShell
    val bottom = rememberConfirm()
    val top = rememberConfirm()
    val lastOff = remember { arrayOfNulls<ScreenOffMode>(1) }
    SectionCard(stringResource(R.string.scr_off_title)) {
        if (s.backends.checked && !shell) WarnLine(stringResource(R.string.need_shell))
        if (s.screenFailed) WarnLine(stringResource(R.string.scr_failed))
        if (off.mode != ScreenOffMode.NONE) {
            lastOff[0] = off.mode
            ScreenOffNow(vm)
            return@SectionCard
        }
        // Back on: the focused button is gone; focus returns to the trigger that turned it off.
        LaunchedEffect(Unit) {
            val was = lastOff[0] ?: return@LaunchedEffect
            lastOff[0] = null
            withFrameNanos { }
            (if (was == ScreenOffMode.TOP) top else bottom).origin.focusAfterSwap()
        }
        Text(stringResource(R.string.scr_off_none), style = MaterialTheme.typography.bodyLarge)
        val ways = waysBack(s.backends.hasRoot)
        if (bottom.open) {
            ConfirmBlock(bottom, stringResource(R.string.scr_off_ask_bottom), ways, stringResource(R.string.scr_off_do), { vm.turnScreenOff(ScreenOffMode.BOTTOM) })
            return@SectionCard
        }
        if (top.open) {
            ConfirmBlock(
                top, stringResource(R.string.scr_off_ask_top),
                // With root only the top's panel goes off; AYANEO's top-off mode moves its apps to the bottom.
                if (s.backends.hasRoot) stringResource(R.string.scr_off_ways_top_root) else ways + "\n" + stringResource(R.string.scr_off_top_note),
                stringResource(R.string.scr_off_do_top), { vm.turnScreenOff(ScreenOffMode.TOP) },
            )
            return@SectionCard
        }
        ButtonGroup {
            ConfirmTrigger(bottom, stringResource(R.string.act_bottom_off), shell, Modifier.weight(1f), askWithNotifications(bottom))
            ConfirmTrigger(top, stringResource(R.string.act_top_off), shell, Modifier.weight(1f), askWithNotifications(top))
        }
    }
}

/** Every way back, named before a screen goes off; the notification only when Android shows Hinge's. */
@Composable
fun waysBack(root: Boolean): String {
    val notify = LocalContext.current.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    return stringResource(
        when {
            root && notify -> R.string.scr_off_ways_root
            notify -> R.string.scr_off_ways
            root -> R.string.scr_off_ways_root_nn
            else -> R.string.scr_off_ways_nn
        },
    )
}

/**
 * Opens [c] after asking Android once for notifications: without them Hinge's notification, one of
 * the ways back, is hidden. The confirm opens whatever the answer; its text follows it.
 */
@Composable
fun askWithNotifications(c: Confirm): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { c.ask() }
    return {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) c.ask()
        else launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/**
 * A screen is off: which one, then the countdown with Keep / Undo (Undo focused, the safe choice),
 * or Both screens on once kept. The page starts on it, so the pad lands there after the switch.
 */
@Composable
fun ScreenOffNow(vm: HomeViewModel) {
    val off by vm.screenOff.collectAsStateWithLifecycle()
    val safe = remember { FocusRequester() }
    val pageStart = LocalPageStart.current
    DisposableEffect(Unit) {
        pageStart.value = safe
        onDispose { if (pageStart.value === safe) pageStart.value = null }
    }
    Text(
        stringResource(if (off.mode == ScreenOffMode.TOP) R.string.scr_off_top_state else R.string.scr_off_bottom_state),
        style = MaterialTheme.typography.bodyLarge,
    )
    val left = off.countdown
    if (left != null) {
        Text(stringResource(R.string.scr_off_confirm, left), style = MaterialTheme.typography.titleSmall, color = WarnColor)
        ButtonGroup {
            OutlinedButton(vm::keepScreenOff, Modifier.control().weight(1f)) { Text(stringResource(R.string.keep)) }
            Button(vm::bothScreensOn, Modifier.control().weight(1f).focusRequester(safe)) { Text(stringResource(R.string.scr_undo)) }
        }
    } else {
        Button(vm::bothScreensOn, Modifier.control().focusRequester(safe)) { Text(stringResource(R.string.scr_both_on)) }
    }
    // Keep replaces the two buttons with one: focus follows to it.
    LaunchedEffect(left == null) { safe.focusAfterSwap() }
}
