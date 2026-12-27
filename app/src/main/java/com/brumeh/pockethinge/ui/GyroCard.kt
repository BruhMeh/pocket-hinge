package com.brumeh.pockethinge.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.input.GyroFix.Card
import com.brumeh.pockethinge.input.GyroFix.FirmwareText
import com.brumeh.pockethinge.input.GyroFix.Once
import com.brumeh.pockethinge.input.GyroSensor.Busy
import com.brumeh.pockethinge.input.GyroSensor.Line

/**
 * Input › Motion sensor, root only on the Pocket DS: offers the fix while the file is turned, then Undo; Put the original
 * back when an operation was left unfinished; the firmware notice until OK. Fix, Undo and Put back take turns in one
 * place, so the focus stays there.
 */
@Composable
fun GyroCard(vm: HomeViewModel) {
    val g by vm.gyro.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    if (g.notice != FirmwareText.NONE) {
        SectionCard(stringResource(R.string.gyro_title)) {
            Desc(stringResource(noticeText(g.notice)))
            // The card goes with OK: the focus goes to the control above it, the page's last one.
            OutlinedButton(onClick = { focus.moveFocus(FocusDirection.Up); vm.gyroAcknowledge() }, modifier = Modifier.control()) {
                Text(stringResource(R.string.gyro_ok))
            }
        }
        return
    }
    val card = g.decision.card
    if (card == Card.HIDDEN || card == Card.FIRMWARE_CHANGED) return
    // A once line is gone after this visit.
    DisposableEffect(Unit) { onDispose { vm.gyroOnceSeen() } }
    val c = rememberConfirm()
    SectionCard(stringResource(R.string.gyro_title)) {
        lineText(g.line)?.let { WarnLine(stringResource(it)) }
        when (card) {
            Card.OFFERED -> { Desc(stringResource(R.string.gyro_desc)); Desc(stringResource(R.string.gyro_fw)) }
            Card.DONE -> { StatusLine(true, stringResource(R.string.gyro_done)); Desc(stringResource(R.string.gyro_keeps)) }
            else -> WarnLine(stringResource(R.string.gyro_unfinished))
        }
        onceText(g.once)?.let { Desc(stringResource(it)) }
        if (c.open) {
            when (card) {
                Card.OFFERED -> ConfirmBlock(c, stringResource(R.string.gyro_fix_ask), stringResource(R.string.gyro_fix_detail), stringResource(R.string.gyro_fix_do), vm::gyroFix)
                Card.DONE -> ConfirmBlock(c, stringResource(R.string.gyro_undo_ask), stringResource(R.string.gyro_undo_detail), stringResource(R.string.gyro_undo_do), vm::gyroUndo)
                else -> ConfirmBlock(c, stringResource(R.string.gyro_put_back_ask), stringResource(R.string.gyro_put_back_detail), stringResource(R.string.gyro_put_back_do), vm::gyroUndo)
            }
        } else {
            val text = when {
                g.busy == Busy.FIXING -> R.string.gyro_fixing
                g.busy == Busy.UNDOING -> R.string.gyro_undoing
                card == Card.OFFERED -> R.string.gyro_fix
                card == Card.DONE -> R.string.fix_undo
                else -> R.string.gyro_put_back
            }
            // While it works the button stays, with the focus, and presses do nothing.
            ConfirmTrigger(c, stringResource(text), enabled = true, onAsk = { if (g.busy == Busy.NONE) c.ask() })
        }
    }
}

/**
 * The firmware notice on Home, shaped as the crash card: the first focus when the crash card is not there, right under
 * it when it is. One OK here or on Input clears both.
 */
@Composable
fun GyroNotice(vm: HomeViewModel) {
    val g by vm.gyro.collectAsStateWithLifecycle()
    val safety by vm.safety.collectAsStateWithLifecycle()
    if (g.notice == FirmwareText.NONE) return
    val ok = remember { FocusRequester() }
    val pageStart = LocalPageStart.current
    val first = safety.crashed.isEmpty()
    DisposableEffect(ok, first) {
        if (first) pageStart.value = ok
        onDispose { if (pageStart.value === ok) pageStart.value = null }
    }
    val inCard = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) { onDispose { if (inCard[0]) refocusPage() } }
    SectionCard(stringResource(R.string.gyro_title), Modifier.onFocusChanged { inCard[0] = it.hasFocus }) {
        Text(stringResource(noticeText(g.notice)), style = MaterialTheme.typography.bodyMedium)
        Button(onClick = vm::gyroAcknowledge, modifier = Modifier.control().fillMaxWidth().startable(ok)) { Text(stringResource(R.string.gyro_ok)) }
    }
}

private fun noticeText(t: FirmwareText) = when (t) {
    FirmwareText.NEW -> R.string.gyro_fw_right_new
    FirmwareText.OTHER -> R.string.gyro_fw_other
    else -> R.string.gyro_fw_right
}

private fun lineText(l: Line) = when (l) {
    Line.FAIL_NOCHANGE -> R.string.gyro_fail_nochange
    Line.FAIL_RESTART -> R.string.gyro_fail_restart
    Line.UNDO_FAIL_NOCHANGE -> R.string.gyro_undo_fail_nochange
    Line.UNDO_FAIL_RESTART -> R.string.gyro_undo_fail_restart
    Line.PUT_BACK_FAIL -> R.string.gyro_put_back_fail
    Line.NONE -> null
}

private fun onceText(o: Once) = when (o) {
    Once.RESTARTED_FIX -> R.string.gyro_restarted_fix
    Once.FIX_UNFINISHED -> R.string.gyro_fix_unfinished
    Once.RESTARTED_UNDO -> R.string.gyro_restarted_undo
    Once.UNDO_UNFINISHED -> R.string.gyro_undo_unfinished
    Once.FIRMWARE_REVERTED -> R.string.gyro_fw_reverted
    Once.NONE -> null
}

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
