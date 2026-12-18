@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.brumeh.pockethinge.ui

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.touch.EdgeBack
import com.brumeh.pockethinge.touch.TopRefresh

/** Touch: the fixes for the bottom screen's touch; the checks join them in their own cards. */
@Composable
fun TouchScreen(vm: HomeViewModel) {
    Page(R.string.nav_touch, vm) {
        FixesCard(vm)
    }
}

/**
 * Lasting fixes, each with its state first and its own undo: the top's refresh rate (the bottom is
 * composed on the top's vsync) and the edge-Back strip. Without shell, disabled with the reason above.
 */
@Composable
private fun FixesCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val shell = s.backends.hasShell
    SectionCard(stringResource(R.string.touch_fixes)) {
        if (s.backends.checked && !shell) WarnLine(stringResource(R.string.need_shell))
        if (s.fixFailed) WarnLine(stringResource(R.string.fix_failed))

        Label(stringResource(R.string.fix_refresh_title))
        val refresh = s.topRefresh?.let { TopRefresh.of(it) }
        if (refresh != null) Desc(stringResource(if (refresh.fast) R.string.fix_refresh_fast_desc else R.string.fix_refresh_slow_desc))
        // Set and Undo take turns in one place: focus stays there when one replaces the other.
        val action = remember { FocusRequester() }
        val actionFocused = remember { booleanArrayOf(false) }
        val m = Modifier.control().focusRequester(action).onFocusChanged { actionFocused[0] = it.isFocused }
        when {
            s.refreshChanged -> OutlinedButton(onClick = vm::undoTopRefresh, enabled = shell, modifier = m) {
                Text(stringResource(R.string.fix_undo))
            }
            refresh != null && !refresh.fast -> Button(onClick = vm::setTopFast, enabled = shell, modifier = m) {
                Text(stringResource(R.string.fix_refresh_set))
            }
        }
        LaunchedEffect(s.refreshChanged) { if (actionFocused[0]) runCatching { action.requestFocus() } }

        Label(stringResource(R.string.fix_edge_title))
        Desc(stringResource(R.string.fix_edge_desc))
        val edge = s.edgeBack?.let { EdgeBack.of(it) }
        ChoiceChips(
            listOf(
                EdgeBack.NORMAL to stringResource(R.string.fix_edge_normal),
                EdgeBack.NARROW to stringResource(R.string.fix_edge_narrow),
                EdgeBack.OFF to stringResource(R.string.fix_edge_off),
            ),
            selected = edge,
            onSelect = vm::setEdgeBack,
            enabled = shell,
        )
        if (edge == EdgeBack.OFF) Desc(stringResource(R.string.fix_edge_off_desc))
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
