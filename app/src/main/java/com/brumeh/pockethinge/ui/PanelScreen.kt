package com.brumeh.pockethinge.ui

import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R

/** The bottom panel's settings on the top screen: the switch, when it goes quiet, and dimming while quiet. */
@Composable
fun PanelScreen(vm: HomeViewModel) {
    Page(R.string.nav_panel, vm) {
        PanelSwitchCard(vm, start = true)
        QuietCard(vm)
    }
}

@Composable
private fun QuietCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val after by vm.panelQuietAfter.collectAsStateWithLifecycle()
    val dim by vm.panelDim.collectAsStateWithLifecycle()
    val root = s.backends.hasRoot
    SectionCard(stringResource(R.string.panel_quiet_title)) {
        Text(stringResource(R.string.panel_quiet_after), style = MaterialTheme.typography.titleSmall)
        ChoiceChips(
            listOf(5 to stringResource(R.string.panel_seconds, 5), 10 to stringResource(R.string.panel_seconds, 10), 30 to stringResource(R.string.panel_seconds, 30)),
            selected = after,
            onSelect = vm::setPanelQuietAfter,
        )
        StackGap()
        // Root only (the bottom backlight): off and greyed without it, the reason above; it re-enables live.
        if (s.backends.checked && !root) WarnLine(stringResource(R.string.need_root_backlight))
        SwitchRow(checked = dim && root, onCheckedChange = { if (root) vm.setPanelDim(it) }, enabled = root) {
            Text(stringResource(R.string.panel_dim), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.panel_dim_desc), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
