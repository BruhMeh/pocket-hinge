package com.brumeh.pockethinge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.screens.ShotFile
import com.brumeh.pockethinge.screens.ShotWhat

/** The two screens: for now what a screenshot captures and how both screens are saved. */
@Composable
fun ScreensScreen(vm: HomeViewModel) {
    Page(R.string.nav_screens, vm) {
        ScreenshotsCard(vm)
    }
}

/** Screenshot's settings, used by Home's Screenshot both. Without shell, disabled with the reason above. */
@Composable
private fun ScreenshotsCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val shots by vm.shots.collectAsStateWithLifecycle()
    val shell = s.backends.hasShell
    SectionCard(stringResource(R.string.shot_title)) {
        if (s.backends.checked && !shell) WarnLine(stringResource(R.string.need_shell))
        Label(stringResource(R.string.shot_what))
        ChoiceChips(
            listOf(
                ShotWhat.AUTO to stringResource(R.string.shot_auto),
                ShotWhat.TOP to stringResource(R.string.shot_top),
                ShotWhat.BOTTOM to stringResource(R.string.shot_bottom),
                ShotWhat.BOTH to stringResource(R.string.shot_both),
            ),
            selected = shots.what,
            onSelect = vm::setShotWhat,
            enabled = shell,
        )
        if (shots.what == ShotWhat.AUTO) Desc(stringResource(R.string.shot_auto_desc))
        Label(stringResource(R.string.shot_saved_as))
        ChoiceChips(
            listOf(
                ShotFile.ONE to stringResource(R.string.shot_one),
                ShotFile.TWO to stringResource(R.string.shot_two),
            ),
            selected = shots.file,
            onSelect = vm::setShotFile,
            enabled = shell,
        )
        if (shots.file == ShotFile.ONE) Desc(stringResource(R.string.shot_one_desc))
        Desc(stringResource(R.string.shot_where))
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
