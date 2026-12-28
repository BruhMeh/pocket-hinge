package com.brumeh.pockethinge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onSizeChanged as androidxOnSizeChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.touch.GhostReportFile
import com.brumeh.pockethinge.touch.GhostReportMaker
import com.brumeh.pockethinge.touch.GhostService
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.launch

/**
 * Send report…'s preview, in place in the card: what would leave, the list of its parts and what is never in it, the
 * names switch, then Share file, the public warning and Open GitHub form. It keeps the focus; B closes it.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ReportPreview(vm: HomeViewModel, s: HomeState) {
    BackHandler { vm.closeReport() }
    val close = stringResource(R.string.ghost_rep_close)
    DisposableEffect(close) {
        vm.backLabel.value = close
        onDispose { if (vm.backLabel.value == close) vm.backLabel.value = null }
    }
    val read = remember { FocusRequester() }
    val group = remember { FocusRequester() }
    val keys = androidx.compose.ui.platform.LocalInputModeManager.current
    // Focused when it opens, and when the whole report's page gives the focus back. Send report… went with the row, and
    // Android puts that focus on the page's first control, maybe after this: for a few frames it comes back here.
    LaunchedEffect(Unit) {
        read.placeFocus()
        armClickGuard()
        repeat(CONFIRM_HOLD_FRAMES) {
            androidx.compose.runtime.withFrameNanos { }
            if (keys.inputMode == androidx.compose.ui.input.InputMode.Keyboard && !group.holdsFocus()) read.placeFocus()
        }
    }
    val text = s.reportText
    val context = LocalContext.current
    val github = remember { com.brumeh.pockethinge.Diagnostics.canOpenIssue(context) }
    val rounds = s.ghostRounds
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val block = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val size = remember { intArrayOf(0, 0) }
    val scope = rememberCoroutineScope()
    val controls = LocalPageControls.current
    // Opened by a tap no focus brings it into view (touch mode), and it opens below what was tapped: from its top, what fits.
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        if (keys.inputMode == androidx.compose.ui.input.InputMode.Touch) {
            val fits = (controls?.pane?.size?.height ?: 600) * 0.8f
            block.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, size[0].toFloat(), minOf(size[1].toFloat(), fits)))
        }
    }
    // It keeps the focus while open, as a confirm does: no direction leaves it, and Up or Down with no control that way
    // brings the block's top or foot into view instead of scrolling the page away from the focus.
    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(block)
            .androidxOnSizeChanged { size[0] = it.width; size[1] = it.height }
            .onPreviewKeyEvent { e ->
                val up = e.key == Key.DirectionUp
                if (!up && e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown && !focusManager.moveFocus(if (up) androidx.compose.ui.focus.FocusDirection.Up else androidx.compose.ui.focus.FocusDirection.Down)) {
                    val h = size[1].toFloat()
                    scope.launch { block.bringIntoView(androidx.compose.ui.geometry.Rect(0f, if (up) 0f else h - 1f, size[0].toFloat(), if (up) 1f else h)) }
                }
                true
            }
            .focusRequester(group)
            .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.ghost_rep_title), style = MaterialTheme.typography.titleSmall)
        val kb = (s.reportBytes + 1023) / 1024
        Muted(stringResource(R.string.ghost_rep_size, rounds.size, rounds.sumOf { it.touches.size }, kb))
        // Their space kept while the text is made, so Read doesn't move when it comes.
        (text?.lines()?.take(3) ?: List(3) { "" }).forEach { Text(it, style = mono) }
        // Focusable while the text is being made (the root reads take a moment on the DS), so it takes the focus on open;
        // A does nothing until the text is there.
        OutlinedButton({ if (text != null) vm.showWholeReport(true) }, Modifier.control().focusRequester(read)) { Text(stringResource(R.string.ghost_rep_read)) }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.ghost_rep_also_title), style = MaterialTheme.typography.titleSmall)
                listOf(
                    R.string.ghost_rep_also_round, R.string.ghost_rep_also_touch, R.string.ghost_rep_also_versions,
                    R.string.ghost_rep_also_settings, R.string.ghost_rep_also_counts, R.string.ghost_rep_also_root,
                ).forEach { Muted(stringResource(it)) }
            }
            Column(Modifier.width(230.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.ghost_rep_not_title), style = MaterialTheme.typography.titleSmall)
                stringArrayResource(R.array.ghost_rep_not).forEach { Muted(it) }
            }
        }
        val names = s.ghostServices.filter { it.who == GhostService.Who.OTHER }.map { it.name }
        SwitchRow(s.reportNames, vm::setReportNames) {
            Text(stringResource(R.string.ghost_rep_names), style = MaterialTheme.typography.bodyLarge)
            Muted(if (names.isEmpty()) stringResource(R.string.ghost_rep_names_none) else stringResource(R.string.ghost_rep_names_off, names.joinToString(", ")))
        }
        Button(vm::shareReport, Modifier.control(), enabled = text != null) { Text(stringResource(R.string.ghost_rep_share)) }
        Muted(stringResource(R.string.ghost_rep_share_desc))
        if (github) WarnLine(stringResource(R.string.ghost_rep_public))
        ButtonGroup {
            if (github) OutlinedButton(vm::githubReport, Modifier.control().weight(1f), enabled = text != null) { Text(stringResource(R.string.ghost_rep_github)) }
            OutlinedButton(vm::closeReport, Modifier.control().weight(1f)) { Text(close) }
        }
    }
}

/** The last Send report's outcome, until the next round. */
@Composable
internal fun ReportOutcomeLine(o: ReportOutcome, files: Pair<String, String>?) {
    val (txt, png) = files ?: (GhostReportFile.TXT to GhostReportFile.PNG)
    when (o) {
        ReportOutcome.SHARED -> Muted(stringResource(R.string.ghost_rep_shared, txt, png))
        ReportOutcome.GITHUB -> Muted(stringResource(R.string.ghost_rep_github_done, txt, png))
        ReportOutcome.FAILED -> WarnLine(stringResource(R.string.ghost_rep_failed))
        ReportOutcome.NONE -> Unit
    }
}

/**
 * The whole report as it would leave, on its own page: its exact text in the reader's monospace, the maps picture
 * after the last line. Up and Down scroll a line, L1 and R1 a page, B goes back to the preview.
 */
@Composable
internal fun WholeReport(vm: HomeViewModel, s: HomeState) {
    BackHandler { vm.showWholeReport(false) }
    val hint = stringResource(R.string.ghost_rep_whole_hint)
    DisposableEffect(hint) {
        hintOverride.value = hint
        onDispose { hintOverride.value = null }
    }
    val text = s.reportText.orEmpty().trimEnd()
    val lines = remember(text) { text.lines() }
    val controls = LocalPageControls.current
    val scope = rememberCoroutineScope()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var shown by remember { mutableStateOf(1 to lines.size) }
    val maps = remember(s.ghostRounds) { GhostReportMaker.maps(s.ghostRounds).asImageBitmap() }
    DisposableEffect(controls) {
        pageStep = { step -> controls?.scroll?.let { scope.launch { it.scrollBy(step * (controls.pane?.size?.height ?: 600) * 0.9f) } } }
        onDispose { pageStep = null }
    }
    // The page holds no control, so its pane has the focus: the keys are taken around the page, not on the text.
    Box(Modifier.onPreviewKeyEvent { e ->
        val scroll = controls?.scroll ?: return@onPreviewKeyEvent false
        val line = layout?.let { it.size.height.toFloat() / it.lineCount.coerceAtLeast(1) } ?: 40f
        val by = when (e.key) {
            Key.DirectionDown -> line
            Key.DirectionUp -> -line
            else -> return@onPreviewKeyEvent false
        }
        if (e.type == KeyEventType.KeyDown) scope.launch { scroll.scrollBy(by) }
        true
    }) {
        // The place in the text stays in view: a long text scrolls everything else on the page away.
        Page(R.string.ghost_rep_whole_title, vm, under = { Muted(stringResource(R.string.ghost_rep_whole_sub, shown.first, shown.second, layout?.lineCount ?: lines.size)) }) {
            Text(
                text,
                Modifier.fillMaxWidth().onGloballyPositioned { c ->
                    // Which lines the pane shows now, for the line under the title.
                    val l = layout ?: return@onGloballyPositioned
                    val pane = controls?.pane?.takeIf { it.isAttached }?.boundsInWindow() ?: return@onGloballyPositioned
                    val top = c.localToWindow(androidx.compose.ui.geometry.Offset.Zero).y
                    val first = l.getLineForVerticalPosition((pane.top - top).coerceAtLeast(0f)) + 1
                    val last = l.getLineForVerticalPosition((pane.bottom - top).coerceIn(0f, l.size.height.toFloat())) + 1
                    if (shown != first to last) shown = first to last
                },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                onTextLayout = { layout = it },
            )
            Image(maps, null, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Muted(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
