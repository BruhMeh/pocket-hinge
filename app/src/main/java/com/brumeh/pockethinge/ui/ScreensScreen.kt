@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.brumeh.pockethinge.ui

import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.foundation.focusGroup
import androidx.activity.compose.BackHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.screens.Bright
import com.brumeh.pockethinge.screens.ScreenOffMode
import com.brumeh.pockethinge.screens.ShotFile
import com.brumeh.pockethinge.screens.ShotWhat
import com.brumeh.pockethinge.screens.TintKind

private enum class ScreensItem { BRIGHT, OFF, SHOTS }

/**
 * The two screens, master-detail: the list on the left, each with its state in one line; moving the
 * focus down the list shows that item on the right.
 */
@Composable
fun ScreensScreen(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val shots by vm.shots.collectAsStateWithLifecycle()
    val off by vm.screenOff.collectAsStateWithLifecycle()
    var item by rememberSaveable { mutableStateOf(ScreensItem.BRIGHT) }
    // A screen is off: its controls (the countdown, Both screens on) are what the page is for. Turning
    // the top off moves Hinge to the bottom and restarts the page, so this is checked on every start.
    LaunchedEffect(off.mode) { if (off.mode != ScreenOffMode.NONE) item = ScreensItem.OFF }
    val top = s.topBright?.let { Bright.topPct(it) }
    val bottom = s.bottomBright?.toIntOrNull()?.let { Bright.toPct(it) }
    val dash = stringResource(R.string.scr_unset)
    val brightSub = stringResource(
        R.string.scr_bright_sub,
        top?.let { stringResource(R.string.scr_pct, it) } ?: stringResource(R.string.scr_auto),
        bottom?.let { stringResource(R.string.scr_pct, it) } ?: dash,
    )
    val shotsSub = stringResource(
        R.string.scr_shots_sub,
        stringResource(when (shots.what) {
            ShotWhat.AUTO -> R.string.shot_auto
            ShotWhat.TOP -> R.string.shot_top
            ShotWhat.BOTTOM -> R.string.shot_bottom
            ShotWhat.BOTH -> R.string.shot_both
        }),
        stringResource(if (shots.file == ShotFile.ONE) R.string.shot_one else R.string.shot_two),
    )
    // Each item's control, and the pane beside the list: A or Right on an item go into the pane, on its first control
    // that takes the focus (nothing when none does); Left from the pane, or B, comes back to that item.
    val items = remember { ScreensItem.entries.associateWith { FocusRequester() } }
    val pane = remember { FocusRequester() }
    var inPane by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val keys = LocalInputModeManager.current
    val enter: () -> Unit = {
        // After the pane of a newly picked item is composed; never after a tap, which would put a ring in it.
        // Placed for the user: the guard arms once a control in the pane holds the focus, so a double A on the item does
        // not press the pane's first control unseen.
        if (keys.inputMode == InputMode.Keyboard) scope.launch { withFrameNanos { }; pane.placeFocus() }
    }
    // A second B goes Home; an open confirm's own B, composed inside the pane, cancels it first.
    BackHandler(enabled = inPane) { items.getValue(item).placeFocus() }
    Page(R.string.nav_screens, vm) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.width(232.dp).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ListItem(stringResource(R.string.scr_bright_title), brightSub, item == ScreensItem.BRIGHT, items.getValue(ScreensItem.BRIGHT), enter, followFocus = off.mode == ScreenOffMode.NONE) { item = ScreensItem.BRIGHT }
                val offSub = stringResource(when (off.mode) {
                    ScreenOffMode.NONE -> R.string.scr_off_none
                    ScreenOffMode.BOTTOM -> R.string.scr_off_bottom_state
                    ScreenOffMode.TOP -> R.string.scr_off_top_state
                })
                ListItem(stringResource(R.string.scr_off_title), offSub, item == ScreensItem.OFF, items.getValue(ScreensItem.OFF), enter) { item = ScreensItem.OFF }
                ListItem(stringResource(R.string.shot_title), shotsSub, item == ScreensItem.SHOTS, items.getValue(ScreensItem.SHOTS), enter, followFocus = off.mode == ScreenOffMode.NONE) { item = ScreensItem.SHOTS }
            }
            Column(
                Modifier.weight(1f).focusRequester(pane).onFocusChanged { inPane = it.hasFocus }
                    // Left out of the pane returns to its own item, not to the nearest one, which would swap the pane.
                    .focusProperties { exit = { dir -> if (dir == FocusDirection.Left) items.getValue(item) else FocusRequester.Default } }
                    .focusGroup(),
            ) {
                when (item) {
                    ScreensItem.BRIGHT -> BrightnessCard(vm)
                    ScreensItem.OFF -> ScreenOffCard(vm)
                    ScreensItem.SHOTS -> ScreenshotsCard(vm)
                }
            }
        }
    }
}

/**
 * A list row: selected while focused or last focused, so the detail beside it is its own. With
 * [followFocus] off only a press selects it (a first focus landing on it must not swap the detail).
 * [focus] is its control; A and Right also [enter] the detail.
 */
@Composable
private fun ListItem(title: String, sub: String, selected: Boolean, focus: FocusRequester, enter: () -> Unit, followFocus: Boolean = true, onSelect: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    // The item in use is where the page starts.
    if (selected) StartWhenFree(focus)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .focusRing(12, inset = true)
            .startable(focus)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .onFocusChanged { if (it.isFocused && followFocus) onSelect() }
            .onPreviewKeyEvent { e ->
                if (e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) { onSelect(); enter() }
                true
            }
            .clickable { onSelect(); enter() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Brightness per screen or the same on both, and the bottom tint. The top needs the shell, the
 * bottom root (AYANEO's slider meanwhile); without the access each control is disabled with why.
 */
@Composable
private fun BrightnessCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val same by vm.sameBright.collectAsStateWithLifecycle()
    val tint by vm.tint.collectAsStateWithLifecycle()
    val shell = s.backends.hasShell
    val root = s.backends.hasRoot
    SectionCard(stringResource(R.string.scr_bright_title)) {
        if (s.backends.checked && !shell) WarnLine(stringResource(R.string.need_shell))
        if (s.screenFailed) WarnLine(stringResource(R.string.scr_failed))
        // It sets the bottom backlight too: disabled without root, the reason above it.
        if (s.backends.checked && !root) WarnLine(stringResource(R.string.need_root_backlight))
        SwitchRow(checked = same && root, onCheckedChange = vm::setSameBright, enabled = root) {
            Text(stringResource(R.string.scr_same), style = MaterialTheme.typography.bodyLarge)
        }
        val top = s.topBright?.let { Bright.topPct(it) }
        PctSlider(stringResource(R.string.scr_top), top, enabled = shell) { vm.setBright(top = true, pct = it) }
        if (s.topBright != null && top == null) Desc(stringResource(R.string.scr_auto_desc))
        val bottom = s.bottomBright?.toIntOrNull()?.let { Bright.toPct(it) }
        PctSlider(stringResource(R.string.scr_bottom), bottom, enabled = root, reason = stringResource(R.string.need_root).takeIf { s.backends.checked && !root }) { vm.setBright(top = false, pct = it) }

        Label(stringResource(R.string.scr_tint))
        ChoiceChips(
            listOf(
                TintKind.OFF to stringResource(R.string.scr_tint_off),
                TintKind.WARM to stringResource(R.string.scr_tint_warm),
                TintKind.COOL to stringResource(R.string.scr_tint_cool),
            ),
            selected = tint.kind,
            onSelect = { vm.setTint(tint.copy(kind = it)) },
        )
        StackGap()
        Desc(stringResource(R.string.scr_tint_desc))
        if (tint.kind != TintKind.OFF) {
            PctSlider(stringResource(R.string.scr_intensity), tint.intensity, enabled = true) { vm.setTint(tint.copy(intensity = it)) }
        }
    }
}

/**
 * A labelled 5 %-step slider; the pad moves it one step per press. Null value: not known yet (shown at the left, disabled).
 * [reason]: why it is disabled, shown above it with its label.
 */
@Composable
private fun PctSlider(label: String, pct: Int?, enabled: Boolean, reason: String? = null, onChange: (Int) -> Unit) {
    reason?.let { WarnLine(it) }
    Text(
        if (pct != null) stringResource(R.string.scr_slider, label, pct) else label,
        style = MaterialTheme.typography.titleSmall,
    )
    val v = (pct ?: 0).toFloat()
    Slider(
        value = v,
        onValueChange = { onChange(it.toInt().coerceAtLeast(1)) },
        valueRange = 0f..100f,
        steps = 19,
        enabled = enabled && pct != null,
        // The ring is drawn outside the slider: the padding keeps it off the label above.
        // 8 + the column's 8: the label and what follows sit 16 dp off the ring.
        modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth().heightIn(min = ControlHeight).focusRing(24)
            .dpadSlider(v, 0f..100f, 5f) { onChange(it.toInt().coerceAtLeast(1)) }
            .semantics { contentDescription = label },
    )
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
        StackGap()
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
        StackGap()
        if (shots.file == ShotFile.ONE) Desc(stringResource(R.string.shot_one_desc))
        Desc(stringResource(R.string.shot_where))
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
