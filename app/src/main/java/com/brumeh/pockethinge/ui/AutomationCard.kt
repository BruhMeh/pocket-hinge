package com.brumeh.pockethinge.ui

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.automation.AutoCommand

/**
 * Settings › Automation: the switch (on makes a new token), the token and Copy, how to send a
 * command, and the last five commands with what came of each.
 */
@Composable
fun AutomationCard(vm: HomeViewModel) {
    val token by vm.autoToken.collectAsStateWithLifecycle()
    val log by vm.autoLog.collectAsStateWithLifecycle()
    val context = LocalContext.current
    SectionCard(stringResource(R.string.auto_title)) {
        SwitchRow(checked = token != null, onCheckedChange = vm::setAutomation) {
            Text(stringResource(R.string.auto_switch), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.auto_desc), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        val t = token ?: return@SectionCard
        StackGap()
        Text(stringResource(R.string.auto_token, AutoCommand.shown(t)), style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
        OutlinedButton(
            onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Pocket Hinge token", t))
            },
            modifier = Modifier.control(),
        ) { Text(stringResource(R.string.auto_copy)) }
        StackGap()
        // How to send a command and the last ones run on to the next card: a part is a stop only when it would be passed unseen.
        val run = rememberTextRun()
        Text(stringResource(R.string.auto_how, context.packageName, AutoCommand.ACTION), style = MaterialTheme.typography.bodySmall, modifier = Modifier.textStop(run))
        Text(
            "screens · controller · brightness_top · brightness_bottom · bottom_touch · swap · close_bottom · panel · screenshot · file",
            fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.textStop(run),
        )
        Column(Modifier.textStop(run), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.auto_last), style = MaterialTheme.typography.titleSmall)
            if (log.isEmpty()) Text(stringResource(R.string.auto_none), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            log.forEach { l ->
                Text("${l.time} · ${l.keys.ifEmpty { "–" }} · ${resultText(l.result)}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun resultText(code: String): String {
    val p = code.split(':', limit = 3)
    return when (p[0]) {
        "ok" -> stringResource(R.string.auto_ok)
        "partly" -> stringResource(R.string.auto_partly)
        "root" -> stringResource(R.string.auto_err_root)
        "shell" -> stringResource(R.string.auto_err_shell)
        "overlay" -> stringResource(R.string.auto_err_overlay)
        "panel" -> stringResource(R.string.auto_err_panel)
        "value" -> stringResource(R.string.auto_err_value, p.getOrElse(1) { "" }, p.getOrElse(2) { "" })
        "unknown" -> stringResource(R.string.auto_err_unknown, p.getOrElse(1) { "" })
        "token" -> stringResource(R.string.auto_err_token)
        "asleep" -> stringResource(R.string.auto_err_asleep)
        "empty" -> stringResource(R.string.auto_err_empty)
        "swap" -> stringResource(R.string.auto_err_swap, code.substringAfter(':'))
        else -> code
    }
}
