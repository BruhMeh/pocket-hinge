package com.brumeh.pockethinge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.input.PadScreen

/** Input: the controller lock; the keyboard and the touchpad join it with their cards. */
@Composable
fun InputScreen(vm: HomeViewModel) {
    Page(R.string.nav_input, vm) {
        ControllerCard(vm, note = true)
    }
}

/**
 * Which screen the gamepad goes to: Top, Bottom or Follow touch, always the real setting (AYANEO's
 * own panel writes the same one). Without access the chips are disabled with the reason above them.
 * [note]: the line on AYANEO's launcher taking B, X and Y, for the Input page.
 */
@Composable
fun ControllerCard(vm: HomeViewModel, note: Boolean) {
    val state by vm.state.collectAsStateWithLifecycle()
    val current by vm.controller.collectAsStateWithLifecycle()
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
        )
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
        if (note) Desc(stringResource(R.string.ctl_bxy_note))
    }
}

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
