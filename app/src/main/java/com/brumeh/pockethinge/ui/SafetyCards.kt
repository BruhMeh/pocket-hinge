@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.brumeh.pockethinge.ui

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R

/**
 * After a crash, on Home: what the crash handler put back, with its undo first (first focus) and
 * "Keep as it is". Nothing shows without a crash.
 */
@Composable
fun CrashCard(vm: HomeViewModel) {
    val s by vm.safety.collectAsStateWithLifecycle()
    if (s.crashed.isEmpty()) return
    val apply = remember { FocusRequester() }
    val pageStart = LocalPageStart.current
    DisposableEffect(apply) {
        pageStart.value = apply
        onDispose { if (pageStart.value === apply) pageStart.value = null }
    }
    // Either button takes the card away with it: focus goes to the page's start as it is then.
    val inCard = androidx.compose.runtime.remember { booleanArrayOf(false) }
    DisposableEffect(Unit) { onDispose { if (inCard[0]) refocusPage() } }
    val names = s.crashed.map { stringResource(it) }.joinToString(", ")
    SectionCard(stringResource(R.string.crash_title), Modifier.onFocusChanged { inCard[0] = it.hasFocus }) {
        Text(stringResource(R.string.crash_body, names), style = MaterialTheme.typography.bodyMedium)
        ButtonGroup {
            Button(onClick = vm::applyAgain, modifier = Modifier.control().weight(1f).startable(apply)) { Text(stringResource(R.string.crash_apply)) }
            OutlinedButton(onClick = vm::keepAsItIs, modifier = Modifier.control().weight(1f)) { Text(stringResource(R.string.crash_keep)) }
        }
    }
}

/**
 * Settings › Safety: who puts things back when Hinge stops or is removed, what Hinge changed and what
 * it goes back to (text, no focus stops), "Put everything back" with a confirm in place, and the
 * wake switch.
 */
@Composable
fun SafetyCard(vm: HomeViewModel) {
    val s by vm.safety.collectAsStateWithLifecycle()
    val confirm = rememberConfirm()
    DisposableEffect(Unit) { onDispose(vm::safetyLeft) }
    // Once all is back, Put everything back is disabled and cannot keep the focus: it goes to the wake switch.
    val wake = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val putBack = androidx.compose.runtime.remember { booleanArrayOf(false) }
    androidx.compose.runtime.LaunchedEffect(s.canPutBack) { if (putBack[0] && s.canPutBack == 0) { putBack[0] = false; wake.focusAfterSwap() } }
    SectionCard(stringResource(R.string.safe_title)) {
        Label(stringResource(R.string.safe_stops))
        Desc(
            stringResource(
                when (s.watchdog) {
                    true -> R.string.safe_watchdog
                    false -> R.string.safe_watchdog_idle
                    null -> R.string.safe_noroot
                },
            ),
        )
        Label(stringResource(R.string.safe_changed))
        if (s.changed.isEmpty()) {
            Desc(stringResource(R.string.safe_nochange))
        } else {
            s.changed.forEach { r ->
                Text(
                    stringResource(if (r.held) R.string.safe_row_held else R.string.safe_row, stringResource(r.label), r.now, r.was),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        // Not one of the list's entries: Put everything back leaves it, and its own card undoes it.
        val gyro by vm.gyro.collectAsStateWithLifecycle()
        if (gyro.kept) Desc(stringResource(R.string.safe_gyro_kept))
        if (s.failed) WarnLine(stringResource(R.string.safe_failed))
        else if (s.heldLeft) Desc(stringResource(R.string.safe_held_left))
        if (confirm.open) {
            ConfirmBlock(
                confirm,
                ask = pluralStringResource(R.plurals.safe_confirm, s.canPutBack, s.canPutBack),
                detail = stringResource(R.string.safe_confirm_detail),
                action = stringResource(R.string.safe_put_back_do),
                onConfirm = { putBack[0] = true; vm.putEverythingBack() },
            )
        } else {
            // Only held entries: nothing can go back now, and the held row says why.
            ConfirmTrigger(confirm, stringResource(R.string.safe_put_back), enabled = s.canPutBack > 0)
        }
        SwitchRow(s.wake, vm::setWake, Modifier.padding(top = StackPad).focusRequester(wake)) {
            Text(stringResource(R.string.safe_wake), style = MaterialTheme.typography.bodyLarge)
            Desc(s.lastWake?.let { stringResource(R.string.safe_last_wake, it) } ?: stringResource(R.string.safe_wake_desc))
        }
    }
}

/**
 * A switch and its label as one control: the whole row toggles, takes the D-pad focus and is read
 * with its label.
 */
@Composable
fun SwitchRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: @Composable ColumnScope.() -> Unit) {
    Row(
        modifier
            .rowFocus()
            .fillMaxWidth()
            .heightIn(min = ControlHeight)
            .clip(RoundedCornerShape(8.dp))
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), content = label)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(52.dp, 32.dp), contentAlignment = Alignment.Center) {
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
