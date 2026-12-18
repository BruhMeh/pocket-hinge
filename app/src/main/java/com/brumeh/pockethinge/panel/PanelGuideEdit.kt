package com.brumeh.pockethinge.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.keyboard.HingeIme
import com.brumeh.pockethinge.keyboard.KbLayer
import com.brumeh.pockethinge.keyboard.Key
import com.brumeh.pockethinge.keyboard.Keys

/** The main action's fill: Hinge's accent, dimmed (primaryContainer / onPrimaryContainer). */
internal val AccentDim = Color(0xFF1B3E47)
internal val OnAccentDim = Color(0xFFD4F4FA)

/** Add: Note or Checklist item, each with a line saying what it does. Cancel goes back to reading. */
@Composable
internal fun GuideAdd(s: PanelState, a: PanelActions) {
    Column(
        Modifier.fillMaxSize().padding(start = Side, end = Side, top = 52.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.guide_add_to, s.guide.name), color = TouchHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            SheetButton(stringResource(R.string.cancel), Modifier.width(160.dp)) { a.guideEditor(GuideEditor.NONE) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AddTile(Icons.Rounded.Link, stringResource(R.string.guide_add_guide), stringResource(R.string.guide_add_guide_line), Modifier.weight(1f)) {
                a.guideEditor(GuideEditor.LINK)
            }
            AddTile(Icons.Rounded.Edit, stringResource(R.string.guide_add_note), stringResource(R.string.guide_add_note_line), Modifier.weight(1f)) {
                a.guideEditor(GuideEditor.NOTE)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AddTile(Icons.Rounded.Checklist, stringResource(R.string.guide_add_item), stringResource(R.string.guide_add_item_line), Modifier.weight(1f)) {
                a.guideEditor(GuideEditor.ITEM)
            }
            AddTile(Icons.Rounded.Folder, stringResource(R.string.guide_add_file), stringResource(R.string.guide_add_file_line), Modifier.weight(1f)) {
                a.guideEditor(GuideEditor.FILE)
            }
        }
    }
}

@Composable
private fun AddTile(icon: ImageVector, title: String, line: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(120.dp).clip(RoundedCornerShape(16.dp)).background(Tile).border(1.dp, Edge, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = TouchHi, modifier = Modifier.size(28.dp))
        Column {
            Text(title, color = TouchHi, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(line, color = TouchLo, fontSize = 14.sp)
        }
    }
}

/**
 * The note or a new checklist item, typed with the panel's own keys (the window never takes focus,
 * so no keyboard can type here and the game keeps the controller). Tabs and the status line step aside.
 */
@Composable
internal fun GuideEditorView(s: PanelState, a: PanelActions) {
    val g = s.guide
    val note = g.editor == GuideEditor.NOTE
    val link = g.editor == GuideEditor.LINK
    val rename = g.editor == GuideEditor.RENAME
    // Done in the rename editor saves and goes back to Edit; elsewhere it closes the editor.
    val done = if (rename) a::guideRenameDone else ({ a.guideEditor(GuideEditor.NONE) })
    Column(Modifier.fillMaxSize().padding(start = Side, end = Side, top = 52.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(
                    when {
                        note -> R.string.guide_note_title
                        link -> R.string.guide_link_title
                        rename -> R.string.guide_rename_title
                        else -> R.string.guide_item_title
                    },
                    g.name,
                ),
                color = TouchHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            SheetButton(stringResource(if (link) R.string.cancel else R.string.panel_done), Modifier.width(160.dp)) { if (link) a.guideEditor(GuideEditor.NONE) else done() }
        }
        val address = link && PanelEdit.isAddress(g.draft)
        if (link) {
            Text(stringResource(R.string.guide_link_label), color = TouchLo, fontSize = 14.sp)
            Field(g.draft, Modifier.fillMaxWidth().height(56.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetButton(stringResource(R.string.guide_search), Modifier.weight(1f), fill = true, onClick = a::guideSearch)
                // Off (grey, no action) until the text is a web address: no error after the tap.
                SheetButton(stringResource(R.string.guide_add_address), Modifier.weight(1f), if (address) TouchHi else Edge) { if (address) a.guideAddAddress() }
            }
        } else if (rename) {
            Field(g.draft, Modifier.fillMaxWidth().height(56.dp))
        } else if (note) {
            Text(stringResource(R.string.guide_note_saved), color = TouchLo, fontSize = 14.sp)
            Field(g.draft, Modifier.fillMaxWidth().height(100.dp))
        } else {
            // The last two items, read only, so the new one's place is clear.
            g.notes.checks.takeLast(2).forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.CheckBoxOutlineBlank, null, tint = TouchLo, modifier = Modifier.size(18.dp))
                    Text(
                        if (c.text == g.justAdded) "${c.text} · ${stringResource(R.string.guide_just_added)}" else c.text,
                        color = TouchLo, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(stringResource(R.string.guide_item_new), color = TouchLo, fontSize = 14.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(g.draft, Modifier.weight(1f).height(56.dp))
                SheetButton(stringResource(R.string.guide_add), Modifier.width(120.dp), fill = true, onClick = a::guideEnter)
            }
        }
        Spacer(Modifier.weight(1f))
        PanelKeys(g.draft, address = address, onText = a::guideDraft, onEnter = a::guideEnter, onDone = done)
    }
}

/** The field: the text and a caret at its end (append only), the active 2 dp accent border; keeps the end in view. */
@Composable
private fun Field(text: String, modifier: Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(text) { scroll.scrollTo(scroll.maxValue) }
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(Bg).border(2.dp, Mark, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp).verticalScroll(scroll),
    ) {
        Text(
            buildAnnotatedString {
                append(text)
                withStyle(SpanStyle(color = Mark)) { append("|") }
            },
            color = TouchHi, fontSize = 16.sp,
        )
    }
}

/**
 * Hinge's bottom-keyboard layout drawn inside the panel: same rows, language, colours and 56 dp keys.
 * Each tap goes through [PanelEdit.press]; ⏎ is the editor's action, ⌄ is Done.
 */
@Composable
internal fun PanelKeys(text: String, address: Boolean = false, onText: (String) -> Unit, onEnter: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val lang = remember { HingeIme.lang(context) }
    var keys by remember { mutableStateOf(PanelEdit.KeyState()) }
    val rows = Keys.rows(keys.layer, lang)
    val widest = rows.filter { r -> r.all { it is Key.Text } }.maxOfOrNull { it.size } ?: 0
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colorResource(R.color.kbd_bg)).padding(4.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                // A short row of letters keeps the letters' width, centred.
                val gap = if (row.all { it is Key.Text }) (widest - row.size) / 2f else 0f
                if (gap > 0) Spacer(Modifier.weight(gap))
                row.forEach { k ->
                    val key = PanelEdit.slash(k, address)
                    val wide = when (key) {
                        Key.Space -> 4f
                        is Key.Text -> 1f
                        else -> 1.4f
                    }
                    KeyButton(key, keys, Modifier.weight(wide)) {
                        val r = PanelEdit.press(text, keys, key)
                        keys = r.keys
                        if (r.text != text) onText(r.text)
                        when (r.action) {
                            PanelEdit.Action.ENTER -> onEnter()
                            PanelEdit.Action.DONE -> onDone()
                            PanelEdit.Action.NONE -> Unit
                        }
                    }
                }
                if (gap > 0) Spacer(Modifier.weight(gap))
            }
        }
    }
}

@Composable
private fun KeyButton(key: Key, keys: PanelEdit.KeyState, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val name = com.brumeh.pockethinge.keyboard.keyName(LocalContext.current, key)
    val pressed by source.collectIsPressedAsState()
    val label = when (key) {
        is Key.Text -> Keys.typed(key.s, keys.shift && keys.layer != KbLayer.SYMBOLS)
        is Key.Layer -> stringResource(
            when (key.to) {
                KbLayer.LETTERS -> R.string.kbd_key_letters
                KbLayer.SYMBOLS -> R.string.kbd_key_symbols
                KbLayer.ACCENTS -> R.string.kbd_key_accents
            },
        )
        Key.Shift -> "⇧"
        Key.Back -> "⌫"
        Key.Enter -> "⏎"
        Key.Space -> stringResource(R.string.kbd_key_space)
        Key.Hide -> "⌄"
    }
    val fill = when {
        pressed || (key == Key.Shift && keys.shift) -> R.color.kbd_key_pressed
        key is Key.Text || key == Key.Space -> R.color.kbd_key
        else -> R.color.kbd_key_fn
    }
    Box(
        modifier.padding(3.dp).height(56.dp).clip(RoundedCornerShape(8.dp)).background(colorResource(fill))
            .clickable(interactionSource = source, indication = null, onClick = onClick).semantics { contentDescription = name ?: label },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = colorResource(R.color.kbd_text), fontSize = if (key is Key.Text) 22.sp else 16.sp) }
}

/** Add › File: the guides folder's PDF, image and text files; a tap adds one. Choosing the folder opens the picker on top. */
@Composable
internal fun GuideFiles(s: PanelState, a: PanelActions) {
    val g = s.guide
    Column(
        Modifier.fillMaxSize().padding(start = Side, end = Side, top = 52.dp, bottom = 96.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.guide_file_title, g.name), color = TouchHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            SheetButton(stringResource(R.string.panel_done), Modifier.width(160.dp)) { a.guideEditor(GuideEditor.NONE) }
        }
        if (g.folder == null) {
            Text(stringResource(R.string.guide_folder_none), color = TouchHi, fontSize = 16.sp)
            Row { SheetButton(stringResource(R.string.guide_folder_choose), Modifier.width(260.dp), fill = true, onClick = a::guideFolderPick) }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.guide_folder_in, g.folder), color = TouchLo, fontSize = 14.sp, modifier = Modifier.weight(1f))
            SheetButton(stringResource(R.string.guide_folder_change), Modifier.width(220.dp), onClick = a::guideFolderPick)
        }
        if (g.folderFiles.isEmpty()) Text(stringResource(R.string.guide_folder_empty), color = TouchLo, fontSize = 16.sp)
        val context = LocalContext.current
        g.folderFiles.forEach { (f, size) ->
            val added = g.notes.files.any { it.uri == f.uri }
            val kind = when (f.kind) {
                com.brumeh.pockethinge.companion.FileKind.PDF -> R.string.guide_kind_pdf
                com.brumeh.pockethinge.companion.FileKind.IMAGE -> R.string.guide_kind_image
                else -> R.string.guide_kind_text
            }
            Row(
                Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(16.dp)).background(Tile).border(1.dp, Edge, RoundedCornerShape(16.dp))
                    .clickable(enabled = !added) { a.guideAddFile(f) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    when (f.kind) {
                        com.brumeh.pockethinge.companion.FileKind.PDF -> Icons.Rounded.PictureAsPdf
                        com.brumeh.pockethinge.companion.FileKind.IMAGE -> Icons.Rounded.Image
                        else -> Icons.Rounded.Description
                    },
                    null, tint = TouchHi, modifier = Modifier.size(24.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(f.name, color = TouchHi, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${stringResource(kind)} · ${android.text.format.Formatter.formatShortFileSize(context, size)}", color = TouchLo, fontSize = 14.sp)
                }
                Icon(if (added) Icons.Rounded.Check else Icons.Rounded.Add, null, tint = if (added) Mark else TouchLo, modifier = Modifier.size(20.dp))
                Text(stringResource(if (added) R.string.guide_file_added else R.string.guide_file_add), color = if (added) Mark else TouchLo, fontSize = 16.sp)
            }
        }
    }
}

/**
 * Edit: every guide, file and checklist item with Remove; a tap on its text changes it with the
 * panel's keys. Remove asks in place, the question naming the item, Keep first.
 */
@Composable
internal fun GuideEdit(s: PanelState, a: PanelActions) {
    val g = s.guide
    val n = g.notes
    Column(
        Modifier.fillMaxSize().padding(start = Side, end = Side, top = 52.dp, bottom = 96.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.guide_editing, g.name), color = TouchHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            SheetButton(stringResource(R.string.panel_done), Modifier.width(160.dp), fill = true) { a.guideEditor(GuideEditor.NONE) }
        }
        Text(stringResource(R.string.guide_edit_line), color = TouchLo, fontSize = 14.sp)
        val rows = n.links.mapIndexed { i, l -> GuideTarget(GuideTarget.Part.LINK, i, l.title) to Icons.AutoMirrored.Rounded.OpenInNew } +
            n.files.mapIndexed { i, f -> GuideTarget(GuideTarget.Part.FILE, i, f.name) to Icons.Rounded.Description } +
            n.checks.mapIndexed { i, c -> GuideTarget(GuideTarget.Part.CHECK, i, c.text) to (if (c.done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank) } +
            g.saved.mapIndexed { i, sg ->
                GuideTarget(GuideTarget.Part.SAVED, i, sg.title) to (if (sg.kind == com.brumeh.pockethinge.companion.SavedKind.TEXT) Icons.Rounded.Description else Icons.Rounded.Image)
            }
        rows.forEach { (t, icon) ->
            if (g.confirm == t) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tile).border(1.dp, Edge, RoundedCornerShape(16.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.guide_remove_ask, t.text), color = TouchHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(if (t.part == GuideTarget.Part.SAVED) R.string.guide_remove_saved else R.string.guide_remove_gone), color = TouchLo, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetButton(stringResource(R.string.keep), Modifier.weight(1f)) { a.guideAsk(null) }
                        SheetButton(stringResource(R.string.guide_remove), Modifier.weight(1f), Red) { a.guideRemove(t) }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { GuideRow(t.text, icon) { a.guideRename(t) } }
                    SheetButton(stringResource(R.string.guide_remove), Modifier.width(120.dp).height(56.dp)) { a.guideAsk(t) }
                }
            }
        }
    }
}
