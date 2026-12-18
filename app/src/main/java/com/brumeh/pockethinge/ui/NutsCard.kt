package com.brumeh.pockethinge.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.nuts.NutsLive
import com.brumeh.pockethinge.nuts.NutsProvider
import com.brumeh.pockethinge.nuts.NutsState

/**
 * Pocket Nuts on Home: connected with its AutoTDP target and power, or why not, with the one
 * action that helps. Nuts is read, and kept measuring, only while this card is on screen.
 */
@Composable
fun NutsCard(vm: HomeViewModel) {
    var state by remember { mutableStateOf<NutsState>(NutsState.Unknown) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.followNuts { state = it } }
    }
    val context = LocalContext.current
    SectionCard(stringResource(R.string.nuts_title)) {
        when (val s = state) {
            NutsState.Unknown -> Desc(stringResource(R.string.checking))
            is NutsState.Connected -> StatusLine(true, connected(s.live))
            is NutsState.Idle -> Desc(stringResource(R.string.nuts_idle))
            NutsState.NoAccess -> Desc(stringResource(R.string.nuts_update))
            NutsState.NotInstalled -> Desc(stringResource(R.string.nuts_missing))
        }
        val releases = stringResource(R.string.nuts_releases_url)
        when (state) {
            NutsState.Unknown -> Unit
            NutsState.NotInstalled, NutsState.NoAccess -> OutlinedButton(
                onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(releases))) } },
                modifier = Modifier.control(),
            ) { Text(stringResource(R.string.nuts_get)) }
            else -> OutlinedButton(onClick = { NutsProvider.open(context) }, modifier = Modifier.control()) {
                Text(stringResource(R.string.nuts_open))
            }
        }
    }
}

@Composable
private fun connected(l: NutsLive): String = stringResource(
    R.string.nuts_connected,
    if (l.fpsTarget > 0) stringResource(R.string.nuts_fps, l.fpsTarget) else stringResource(R.string.nuts_auto_off),
    l.watts?.let { stringResource(R.string.nuts_watts, it) } ?: "–",
)

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
