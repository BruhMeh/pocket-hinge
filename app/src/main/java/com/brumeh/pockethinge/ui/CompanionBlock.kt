@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.brumeh.pockethinge.ui

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.companion.Check
import com.brumeh.pockethinge.companion.Companion
import com.brumeh.pockethinge.companion.Link

/**
 * One game's guides, notes, checklist and files. [page]: the game's own page in Guides, open at once,
 * with its saved guides listed first (read on the bottom screen, so here only listed and removed).
 */
@Composable
fun CompanionBlock(vm: HomeViewModel, key: String, name: String, page: Boolean = false) {
    val edits by vm.companionEdits.collectAsStateWithLifecycle()
    val savedEdits by vm.savedEdits.collectAsStateWithLifecycle()
    val n = remember(key, edits) { vm.gameNotes(key) }
    val saved = remember(key, savedEdits) { vm.savedGuides(key) }
    var open by rememberSaveable(key) { mutableStateOf(page) }
    if (!open) {
        OutlinedButton({ open = true }, Modifier.control()) {
            Text(if (n.count == 0) stringResource(R.string.comp_open) else stringResource(R.string.comp_open_n, n.count))
        }
        return
    }
    // After a row is added focus goes to it; after one is removed, to the next row, else the previous one, else the
    // page's start. Rows are named by their list and place.
    val rows = remember(key) { RowFocus() }
    val pageStart = LocalPageStart.current
    LaunchedEffect(rows) {
        androidx.compose.runtime.snapshotFlow { rows.want }.collect { w ->
            if (w !== RowFocus.START) return@collect
            rows.want = null
            withFrameNanos { }
            pageStart.value?.focusAfterSwap()
        }
    }
    // Rows with Remove, fields and buttons stack here: 16 dp between rings; a heading keeps its hint at 8.
    Column(verticalArrangement = Arrangement.spacedBy(FocusGap)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Head(stringResource(R.string.comp_guides))
            Hint(stringResource(if (saved.isEmpty()) R.string.comp_links_where else R.string.cat_saved_where))
        }
        saved.forEachIndexed { i, g ->
            Removable(g.title, rows, "saved" to i, onRemove = { rows.removed("saved", i, saved.size); vm.removeSaved(key, g.id) }, detail = R.string.guide_remove_saved) {
                Column {
                    Text(
                        if (g.author.isBlank()) g.title else stringResource(R.string.guide_by, g.title, g.author),
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val size = android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current, g.bytes)
                    Hint(
                        stringResource(if (g.kind == com.brumeh.pockethinge.companion.SavedKind.TEXT) R.string.guide_saved_text else R.string.guide_saved_image, size) +
                            (g.at.takeIf { it.isNotEmpty() }?.let { " · " + stringResource(R.string.guide_at, it) } ?: ""),
                        oneLine = true,
                    )
                }
            }
        }
        n.links.forEachIndexed { i, l ->
            Removable(l.title, rows, "links" to i, onRemove = { rows.removed("links", i, n.links.size); vm.saveNotes(key, n.copy(links = n.links.filterIndexed { j, _ -> j != i })) }) {
                Column {
                    Text(l.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Hint(l.url, oneLine = true)
                }
            }
        }
        var bad by remember { mutableStateOf(false) }
        AddField(stringResource(R.string.comp_link_hint), stringResource(R.string.comp_link_add)) { typed ->
            val url = Companion.linkUrl(typed)
            bad = url == null
            if (url != null) { rows.want = "links" to n.links.size; vm.saveNotes(key, n.copy(links = n.links + Link(url.substringAfter("://").trimEnd('/'), url))) }
            url != null
        }
        if (bad) WarnLine(stringResource(R.string.comp_link_bad))
        val faqs = Companion.gameFaqsSearch(name)
        if (n.links.none { it.url == faqs.url }) {
            // It goes once used: focus goes to the row it added. It hands its focus up first, as the link field's Add
            // keeps it: a focused control that goes is refocused by Android on the page's first control.
            val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
            OutlinedButton({
                rows.want = "links" to n.links.size
                focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                vm.saveNotes(key, n.copy(links = n.links + faqs))
            }, Modifier.control()) { Text(stringResource(R.string.comp_add_gamefaqs)) }
        }

        Head(stringResource(R.string.comp_notes))
        var text by remember(key) { mutableStateOf(n.text) }
        PadField(text, stringResource(R.string.comp_notes_hint), singleLine = false) {
            text = it
            vm.saveNotes(key, vm.gameNotes(key).copy(text = it))
        }

        Head(stringResource(R.string.comp_checklist))
        n.checks.forEachIndexed { i, c ->
            Removable(c.text, rows, "checks" to i, onRemove = { rows.removed("checks", i, n.checks.size); vm.saveNotes(key, n.copy(checks = n.checks.filterIndexed { j, _ -> j != i })) }) {
                Row(
                    Modifier.fillMaxWidth().rowFocus().toggleable(c.done, role = Role.Checkbox) { done ->
                        vm.saveNotes(key, n.copy(checks = n.checks.mapIndexed { j, x -> if (j == i) x.copy(done = done) else x }))
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(c.done, onCheckedChange = null)
                    Text(
                        c.text,
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = if (c.done) TextDecoration.LineThrough else null,
                        color = if (c.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        AddField(stringResource(R.string.comp_check_hint), stringResource(R.string.comp_check_add)) { t ->
            t.isNotBlank().also { if (it) { rows.want = "checks" to n.checks.size; vm.saveNotes(key, n.copy(checks = n.checks + Check(t.trim(), false))) } }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Head(stringResource(R.string.comp_files))
            Hint(stringResource(R.string.comp_files_hint))
        }
        var cantOpen by remember { mutableStateOf(false) }
        n.files.forEachIndexed { i, f ->
            Removable(f.name, rows, "files" to i, onRemove = { rows.removed("files", i, n.files.size); vm.removeFile(key, f) }, detail = R.string.comp_file_remove_detail) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    OutlinedButton({ cantOpen = !vm.openFileOnTop(f) }, Modifier.control()) { Text(stringResource(R.string.comp_file_open)) }
                }
            }
        }
        if (cantOpen) WarnLine(stringResource(R.string.comp_file_no_app))
        val pick = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri -> if (uri != null) { rows.want = "files" to n.files.size; vm.addFile(key, uri) } }
        OutlinedButton({ runCatching { pick.launch(arrayOf("application/pdf", "image/*", "text/*")) } }, Modifier.control()) {
            Text(stringResource(R.string.comp_file_add))
        }
        Hint(stringResource(R.string.comp_kept_here))
        if (!page) OutlinedButton({ open = false }, Modifier.control()) { Text(stringResource(R.string.comp_close)) }
    }
}

/**
 * Where focus goes after a row is added or removed: the row named [want] (its list and place) once it is composed, or
 * the page's start ([START]).
 */
internal class RowFocus {
    var want by mutableStateOf<Any?>(null)

    /** Row [index] of [size] in [list] goes: the next row (which takes its place), else the previous one, else the start. */
    fun removed(list: String, index: Int, size: Int) { want = afterRemoval(index, size)?.let { list to it } ?: START }

    companion object { val START = Any() }
}

/** Frames a new row asks for the focus; it stops once it held it for [ROW_HOLD_FRAMES] in a row. */
private const val ROW_FOCUS_FRAMES = 12
private const val ROW_HOLD_FRAMES = 3

/** The place, in the list left after row [index] of [size] went, of the row that takes the focus: the next, else the previous; null when none is left. */

internal fun afterRemoval(index: Int, size: Int): Int? = when {
    size <= 1 -> null
    index < size - 1 -> index
    else -> index - 1
}

/** A row with Remove, which asks in place first, saying what is lost ([detail]). [id] names it for [rows]. */
@Composable
private fun Removable(what: String, rows: RowFocus, id: Pair<String, Int>, onRemove: () -> Unit, detail: Int = R.string.comp_remove_detail, content: @Composable () -> Unit) {
    val confirm = rememberConfirm()
    val controls = LocalPageControls.current
    // Watched, not keyed on the request: taking it (want = null) must not restart this and cancel the focus it places.
    LaunchedEffect(rows, id) {
        androidx.compose.runtime.snapshotFlow { rows.want }.collect { w ->
            if (w != id || confirm.open) return@collect
            rows.want = null
            // A new row: asked until it held the focus a few frames in a row, since Android's refocus of the page's first
            // control can land after a request; never again once a key moved on.
            val keys = controls?.keys
            var held = 0
            repeat(ROW_FOCUS_FRAMES) {
                withFrameNanos { }
                if (controls?.keys != keys) return@collect
                if (confirm.origin.holdsFocus()) { if (++held >= ROW_HOLD_FRAMES) return@collect } else { held = 0; confirm.origin.placeFocus() }
            }
        }
    }
    if (confirm.open) {
        ConfirmBlock(
            confirm,
            ask = stringResource(R.string.comp_remove_ask, what),
            detail = stringResource(detail),
            action = stringResource(R.string.comp_remove),
            // The row is gone: focus goes to the one after it, not back to this Remove.
            onConfirm = { confirm.refocus = false; onRemove() },
            keep = stringResource(R.string.keep),
        )
        return
    }
    // A checklist row or a file's Open sits beside Remove: 16 dp between the rings.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FocusGap)) {
        Column(Modifier.weight(1f)) { content() }
        OutlinedButton(confirm::ask, Modifier.control().focusRequester(confirm.origin)) { Text(stringResource(R.string.comp_remove)) }
    }
    LaunchedEffect(Unit) { if (confirm.refocus) { confirm.refocus = false; confirm.origin.focusAfterSwap() } }
}

/** A field and its Add button; [add] returns whether it took the text (then the field empties). */
@Composable
private fun AddField(hint: String, action: String, add: (String) -> Boolean) {
    var text by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FocusGap)) {
        Column(Modifier.weight(1f)) { PadField(text, hint, singleLine = true) { text = it } }
        OutlinedButton({ if (add(text)) text = "" }, Modifier.control(), enabled = text.isNotBlank()) { Text(action) }
    }
}

/** A text field the pad can leave: see [PadTextField]. */
@Composable
private fun PadField(value: String, hint: String, singleLine: Boolean, onChange: (String) -> Unit) =
    PadTextField(value, onChange, hint, singleLine, minLines = if (singleLine) 1 else 3)

@Composable
private fun Head(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Hint(text: String, oneLine: Boolean = false) = Text(
    text,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodySmall,
    maxLines = if (oneLine) 1 else Int.MAX_VALUE,
    overflow = TextOverflow.Ellipsis,
)
