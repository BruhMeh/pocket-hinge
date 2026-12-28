package com.brumeh.pockethinge.panel

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.ui.graphics.asImageBitmap
import com.brumeh.pockethinge.companion.FileKind
import com.brumeh.pockethinge.companion.FileRef
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DesktopAccessDisabled
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.input.PadScreen
import com.brumeh.pockethinge.panel.PanelLogic.Word
import com.brumeh.pockethinge.screens.ShotFile
import com.brumeh.pockethinge.screens.ShotSettings
import com.brumeh.pockethinge.screens.ShotWhat
import com.brumeh.pockethinge.ui.theme.DisplayFont
import kotlinx.coroutines.flow.StateFlow

// Direction A "Quiet": dim Glance, family colours in Touch, colour only for attention.
internal val Bg = Color(0xFF0B0C0E)
internal val GlanceHi = Color(0xFF999A9C)
internal val GlanceLo = Color(0xFF7F8082)
internal val TouchHi = Color(0xFFE6E6E8)
internal val TouchLo = Color(0xFFB4B5BC)
internal val Tile = Color(0xFF17181B)
internal val Edge = Color(0xFF6E6F76)
internal val Pressed = Color(0xFF25262B)
internal val Amber = Color(0xFFFFC857)
internal val Red = Color(0xFFFF6B6B)
internal val Mark = Color(0xFF3CCBE8)

/** 48 dp from each side: the edge-Back zones are 47 dp. */
internal val Side = 48.dp

@Composable
fun PanelContent(stateFlow: StateFlow<PanelState>, actions: PanelActions) {
    val s by stateFlow.collectAsStateWithLifecycle()
    val hi = if (s.touch) TouchHi else GlanceHi
    val lo = if (s.touch) TouchLo else GlanceLo
    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            // The first touch in Glance only wakes: it is consumed before any control sees it.
            .pointerInput(s.touch) {
                awaitEachGesture {
                    val down = awaitFirstDown(pass = PointerEventPass.Initial)
                    actions.touched(wake = !s.touch)
                    if (!s.touch) {
                        down.consume()
                        do {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            e.changes.forEach { it.consume() }
                        } while (e.changes.any { it.pressed })
                    }
                }
            },
    ) {
        val perf = s.touch && s.tab == PanelTab.PERFORMANCE && s.sheet == Sheet.NONE
        val guide = s.touch && s.tab == PanelTab.GUIDE && s.sheet == Sheet.NONE
        val web = s.guide.web
        if (guide && web != null) {
            WebPage(web, s.guide, actions)
            return@Box
        }
        if (guide && s.guide.editor in listOf(GuideEditor.NOTE, GuideEditor.ITEM, GuideEditor.LINK, GuideEditor.RENAME)) {
            GuideEditorView(s, actions)
            return@Box
        }
        val reading = s.guide.reading
        if (guide && reading != null) {
            if (reading.kind == com.brumeh.pockethinge.companion.SavedKind.TEXT) TextReader(reading, actions, s.onTop) else MapViewer(reading, actions)
            return@Box
        }
        val file = s.guide.file
        if (guide && file != null) {
            FileView(file, actions)
            return@Box
        }
        Header(s, lo, compact = perf || guide)
        // The Screens sheet reaches up into the live block: the block steps aside rather than show cut digits.
        if (!perf && !guide && !(s.touch && s.sheet == Sheet.SCREENS)) Live(s, hi, lo)
        if (s.touch) {
            when (s.sheet) {
                Sheet.NONE -> {
                    when {
                        perf -> Performance(s, actions)
                        guide -> when (s.guide.editor) {
                            GuideEditor.ADD -> GuideAdd(s, actions)
                            GuideEditor.FILE -> GuideFiles(s, actions)
                            GuideEditor.EDIT -> GuideEdit(s, actions)
                            else -> Guide(s, actions)
                        }
                        else -> Tiles(s, actions)
                    }
                    Tabs(s, actions)
                }
                else -> SheetView(s, actions)
            }
        }
    }
}

/** Game on the left, battery and time on the right; the centre stays clear for AYANEO's pill. Text only. */
@Composable
private fun Header(s: PanelState, lo: Color, compact: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Side).height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(s.app, color = lo, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(260.dp))
        Spacer(Modifier.weight(1f))
        // Performance has no room for the live block: its numbers shrink into the header.
        Text(if (compact) "${s.fps} FPS · ${s.temp} °C · ${s.clock}" else s.clock, color = lo, fontSize = 14.sp)
    }
}

/** The big FPS, its target, AutoTDP's word; on the right power, temperature and time left. */
@Composable
private fun Live(s: PanelState, hi: Color, lo: Color) {
    val wordText = wordText(s.word)
    // "AutoTDP off" already names AutoTDP; no target is said rather than read as "target 0".
    val a11y = listOfNotNull(
        stringResource(R.string.glance_a11y_fps, s.fps),
        s.target?.takeIf { it > 0 }?.let { stringResource(R.string.glance_a11y_target, it) },
        wordText?.takeIf { it.isNotBlank() }?.let { if (it.contains("AutoTDP")) it else "AutoTDP $it" },
    ).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 56.dp)
            // One node for TalkBack, not a live region: a word that changes every few seconds must not interrupt.
            .semantics(mergeDescendants = true) { contentDescription = a11y },
    ) {
        Column(Modifier.weight(1f)) {
            // No reading: a dim dash at the values' size in the same box, not a giant bar.
            Box(Modifier.height(140.dp), contentAlignment = Alignment.CenterStart) {
                if (s.fps == "–") {
                    Text("—", color = lo, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Text(
                        s.fps, color = hi,
                        style = TextStyle(
                            fontFamily = DisplayFont, fontSize = dpSp(136.dp), lineHeight = dpSp(140.dp),
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                    )
                }
            }
            Text(
                s.target?.let { stringResource(R.string.glance_target, it) } ?: stringResource(R.string.glance_fps),
                color = lo, fontSize = 14.sp,
            )
            Spacer(Modifier.height(4.dp))
            WordLine(s, hi, lo, wordText)
        }
        Column(Modifier.width(273.dp).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // On the charger Nuts reads no watts: a word instead of a blank.
            val charging = s.charging && s.watts == "–"
            ValueRow(
                Icons.Rounded.Bolt, if (charging) stringResource(R.string.glance_charging) else s.watts, if (charging) "" else "W",
                stringResource(R.string.glance_power), hi, lo, alert = false,
            )
            ValueRow(
                if (s.tempAlert) Icons.Rounded.Warning else Icons.Rounded.Thermostat, s.temp, "°C",
                stringResource(if (s.hot) R.string.glance_hot else R.string.glance_cpu), hi, lo, alert = s.tempAlert,
            )
            // Time left, then the battery level as its label (the level alone while charging).
            ValueRow(
                if (s.batteryAlert) Icons.Rounded.Warning else Icons.Rounded.BatteryStd, s.timeLeft ?: s.battery, "",
                if (s.timeLeft != null) s.battery else stringResource(R.string.glance_battery), hi, lo, alert = s.batteryAlert,
            )
        }
    }
}

@Composable
private fun wordText(w: Word?): String? = w?.let {
    stringResource(
        when (it) {
            Word.HOLDING -> R.string.glance_holding
            Word.CUT -> R.string.glance_cut
            Word.RAISED -> R.string.glance_raised
            Word.REVERTED -> R.string.glance_reverted
            Word.WAITING -> R.string.glance_waiting
            Word.OFF -> R.string.glance_auto_off
            Word.LIMIT_SYSTEM -> R.string.glance_limit_system
            Word.LIMIT_REACH -> R.string.glance_limit_reach
        },
    )
}

/** "AutoTDP" + glyph + Nuts' word; the limits in Nuts' overlay colours (system: red dot, reach: amber), each with a mark. */
@Composable
private fun WordLine(s: PanelState, hi: Color, lo: Color, text: String?) {
    val w = s.word
    if (w == null) {
        val line = when (s.nutsLine) {
            PanelLogic.NutsLine.MISSING -> R.string.glance_nuts_missing
            PanelLogic.NutsLine.UPDATE -> R.string.glance_nuts_update
            PanelLogic.NutsLine.IDLE -> R.string.glance_nuts_idle
            PanelLogic.NutsLine.NONE -> null
        }
        line?.let { Text(stringResource(it), color = lo, fontSize = 16.sp) }
        return
    }
    if (w == Word.OFF) {
        Text(text.orEmpty(), color = lo, fontSize = 16.sp)
        return
    }
    val colour = when (w) {
        Word.LIMIT_SYSTEM -> Red
        Word.LIMIT_REACH -> Amber
        else -> hi
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.glance_autotdp), color = lo, fontSize = 14.sp)
        when (w) {
            Word.LIMIT_SYSTEM -> Box(Modifier.size(10.dp).clip(CircleShape).background(Red))
            Word.LIMIT_REACH -> Icon(Icons.Rounded.Warning, null, tint = Amber, modifier = Modifier.size(20.dp))
            else -> Icon(glyph(w), null, tint = hi, modifier = Modifier.size(20.dp))
        }
        Text(
            if (s.touch && s.mode != null) stringResource(R.string.glance_mode, text.orEmpty(), s.mode) else text.orEmpty(),
            color = colour, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
    }
}

/** Nuts' overlay legend (= ▼ ▲ ↺ ‖) as icons. */
private fun glyph(w: Word): ImageVector = when (w) {
    Word.CUT -> Icons.Rounded.ArrowDownward
    Word.RAISED -> Icons.Rounded.ArrowUpward
    Word.REVERTED -> Icons.Rounded.Undo
    Word.WAITING -> Icons.Rounded.Pause
    else -> Icons.Rounded.DragHandle
}

@Composable
private fun ValueRow(icon: ImageVector, value: String, unit: String, label: String, hi: Color, lo: Color, alert: Boolean) {
    Row(Modifier.height(56.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, tint = if (alert) Amber else lo, modifier = Modifier.size(24.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
            Text(value, color = if (alert) Amber else hi, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(unit, color = if (alert) Amber else lo, fontSize = 18.sp, maxLines = 1, modifier = Modifier.padding(bottom = 3.dp))
        }
        Text(label, color = if (alert) Amber else lo, fontSize = 14.sp)
    }
}

private class TileSpec(
    val icon: ImageVector, val word: String, val state: String? = null, val enabled: Boolean = true,
    val onLongClick: (() -> Unit)? = null, val onClick: () -> Unit,
)

/**
 * Six tiles near the thumbs: icon + one word, the state as a small value. Two rows of three on the bottom; on the
 * top screen (shorter and wider) one row of six, the icon above the word, just above the tabs.
 */
@Composable
private fun Tiles(s: PanelState, a: PanelActions) {
    val tiles = listOf(
        TileSpec(
            if (s.shotDone) Icons.Rounded.Check else Icons.Rounded.Screenshot, stringResource(R.string.tile_screenshot),
            onLongClick = { a.sheet(Sheet.SHOT_ONCE) }, onClick = a::screenshot,
        ),
        TileSpec(Icons.Rounded.SwapVert, stringResource(R.string.tile_swap), onClick = a::swap),
        TileSpec(
            Icons.Rounded.SportsEsports, stringResource(R.string.tile_controller),
            when (s.controller) {
                PadScreen.TOP -> stringResource(R.string.ctl_top)
                PadScreen.BOTTOM -> stringResource(R.string.ctl_bottom)
                PadScreen.FOLLOW -> stringResource(R.string.tile_follow)
                null -> null
            },
            onClick = a::controller,
        ),
        TileSpec(Icons.Rounded.Monitor, stringResource(R.string.tile_screens)) { a.sheet(Sheet.SCREENS) },
        // Needs the Hinge helper: dimmed and inert without it (Input › Touchpad says why). With the game on the bottom
        // there is no free bottom screen to be a touchpad.
        TileSpec(Icons.Rounded.Mouse, stringResource(R.string.tile_touchpad), enabled = a.padAvailable() && !s.onTop, onClick = a::touchpad),
        TileSpec(Icons.Rounded.MoreHoriz, stringResource(R.string.tile_more)) { a.sheet(Sheet.MORE) },
    )
    if (s.onTop) {
        Box(Modifier.fillMaxSize()) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(start = Side, end = Side, bottom = 96.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) { tiles.forEach { StackTile(it) } }
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 272.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { TileView(it.icon, it.word, it.state, it.enabled, it.onLongClick, it.onClick) }
            }
        }
    }
}

/** A top-screen tile: 84 dp tall, the icon above the word, the state small under it. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun androidx.compose.foundation.layout.RowScope.StackTile(t: TileSpec) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Column(
        Modifier.weight(1f).height(84.dp).alpha(if (t.enabled) 1f else 0.38f).clip(RoundedCornerShape(16.dp))
            .background(if (pressed) Pressed else Tile).border(1.dp, Edge, RoundedCornerShape(16.dp))
            .combinedClickable(enabled = t.enabled, interactionSource = src, indication = null, onLongClick = t.onLongClick, onClick = t.onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(t.icon, null, tint = TouchLo, modifier = Modifier.size(24.dp))
        Text(t.word, color = TouchHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        t.state?.let { Text(it, color = TouchLo, fontSize = 13.sp, maxLines = 1) }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun androidx.compose.foundation.layout.RowScope.TileView(
    icon: ImageVector, word: String, state: String?, enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Row(
        Modifier.weight(1f).height(76.dp).alpha(if (enabled) 1f else 0.38f).clip(RoundedCornerShape(16.dp))
            .background(if (pressed) Pressed else Tile).border(1.dp, Edge, RoundedCornerShape(16.dp))
            .combinedClickable(enabled = enabled, interactionSource = src, indication = null, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = TouchLo, modifier = Modifier.size(24.dp))
        // The state goes under the word when both do not fit side by side (a long word, a larger font size).
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(word, color = TouchHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.align(Alignment.CenterVertically).padding(end = if (state == null) 0.dp else 12.dp))
            state?.let { Text(it, color = TouchLo, fontSize = 14.sp, maxLines = 1, modifier = Modifier.align(Alignment.CenterVertically)) }
        }
    }
}

/** Panel, Guide, Performance (the selected one with the cyan mark) and Hide. */
@Composable
private fun Tabs(s: PanelState, a: PanelActions) {
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.align(Alignment.BottomCenter).padding(start = Side, end = Side, bottom = 16.dp).fillMaxWidth().height(64.dp)
                .border(1.dp, Edge, RoundedCornerShape(16.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Seg(Icons.Rounded.Dashboard, stringResource(R.string.tab_panel), selected = s.tab == PanelTab.PANEL) { a.tab(PanelTab.PANEL) }
            Seg(Icons.AutoMirrored.Rounded.MenuBook, stringResource(R.string.tab_guide), selected = s.tab == PanelTab.GUIDE) { a.tab(PanelTab.GUIDE) }
            Seg(Icons.Rounded.Speed, stringResource(R.string.tab_perf), selected = s.tab == PanelTab.PERFORMANCE) { a.tab(PanelTab.PERFORMANCE) }
            Seg(Icons.Rounded.VisibilityOff, stringResource(R.string.tab_hide), selected = false, onClick = a::hide)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Seg(icon: ImageVector, word: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(12.dp)).background(if (selected) Pressed else Color.Transparent)
            .selectable(selected, role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, tint = if (selected) TouchHi else TouchLo, modifier = Modifier.size(24.dp))
            Text(word, color = if (selected) TouchHi else TouchLo, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        if (selected) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(28.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(Mark))
    }
}

/**
 * Pocket Nuts' controls for the game on top, saved to its Nuts profile: the FPS target (Off turns
 * AutoTDP off), mode, fan and Nuts' overlay. Without Nuts, the reason and Get Pocket Nuts.
 */
@Composable
private fun Performance(s: PanelState, a: PanelActions) {
    // Clear of the tabs (16 dp + 64 dp + 16 dp gap), as the Guide tab: the overlay hint under four rows ran onto them.
    val scroll = rememberScrollState()
    LaunchedEffect(s.perf.overlayBlocked, s.perf.refused) { if (s.perf.overlayBlocked || s.perf.refused) scroll.animateScrollTo(scroll.maxValue) }
    Column(
        Modifier.fillMaxSize().padding(start = Side, end = Side, top = 52.dp, bottom = 96.dp).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val p = s.perf
        val reason = when (p.state) {
            com.brumeh.pockethinge.nuts.NutsState.NotInstalled -> R.string.perf_needs_nuts
            com.brumeh.pockethinge.nuts.NutsState.NoAccess -> R.string.glance_nuts_update
            com.brumeh.pockethinge.nuts.NutsState.Unknown -> null
            else -> null
        }
        if (reason != null) {
            Text(stringResource(reason), color = TouchHi, fontSize = 16.sp)
            if (p.state == com.brumeh.pockethinge.nuts.NutsState.NotInstalled) {
                val url = stringResource(R.string.nuts_releases_url)
                Row { SheetButton(stringResource(R.string.nuts_get), Modifier.width(260.dp)) { a.openUrl(url) } }
            }
            return@Column
        }
        if (p.control == false) {
            // AutoTDP, mode and fan act only under Nuts' control; turning it on is asked first (every game).
            Text(stringResource(R.string.perf_control_off), color = TouchHi, fontSize = 16.sp)
            Row { SheetButton(stringResource(R.string.perf_control_on), Modifier.width(320.dp)) { a.sheet(Sheet.CONFIRM_CONTROL) } }
        } else {
            PerfRow(stringResource(R.string.perf_target), listOf("0", "30", "40", "60", "90", "120"), p.target.toString(), { if (it == "0") stringResource(R.string.perf_off) else it }) { a.nuts("fps", it) }
            PerfRow(stringResource(R.string.perf_mode), listOf("smooth", "balanced", "aggressive"), p.mode, { stringResource(perfName(it)) }) { a.nuts("mode", it) }
            PerfRow(stringResource(R.string.perf_fan), listOf("auto", "quiet", "balanced", "cool", "ayaneo"), p.fan, { stringResource(perfName(it)) }) { a.nuts("fan", it) }
        }
        if (p.refused) Text(stringResource(R.string.perf_refused), color = TouchHi, fontSize = 16.sp)
        PerfRow(stringResource(R.string.perf_overlay), listOf("off", "mini", "compact", "full"), p.overlay, { stringResource(perfName(it)) }) { a.nuts("overlay", it) }
        if (p.overlayBlocked) {
            Text(stringResource(R.string.perf_overlay_blocked), color = TouchHi, fontSize = 16.sp)
            Row { SheetButton(stringResource(R.string.perf_overlay_allow), Modifier.width(320.dp), onClick = a::nutsOverlayPermission) }
        }
    }
}

private fun perfName(v: String) = when (v) {
    "smooth" -> R.string.perf_smooth
    "balanced" -> R.string.perf_balanced
    "aggressive" -> R.string.perf_aggressive
    "auto" -> R.string.perf_auto
    "quiet" -> R.string.perf_quiet
    "cool" -> R.string.perf_cool
    "ayaneo" -> R.string.perf_ayaneo
    "mini" -> R.string.perf_mini
    "compact" -> R.string.perf_compact
    "full" -> R.string.perf_full
    else -> R.string.perf_off
}

/** A label and one row of 56 dp choices; the chosen one has a neutral fill and a check (no accent). */
@Composable
private fun PerfRow(label: String, values: List<String>, selected: String?, name: @Composable (String) -> String, onPick: (String) -> Unit) {
    Text(label, color = TouchLo, fontSize = 14.sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { v ->
            val on = v == selected
            Row(
                Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(16.dp)).background(if (on) Pressed else Tile)
                    .border(1.dp, Edge, RoundedCornerShape(16.dp))
                    .selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { onPick(v) },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                if (on) Icon(Icons.Rounded.Check, null, tint = TouchHi, modifier = Modifier.size(18.dp).padding(end = 2.dp))
                Text(name(v), color = if (on) TouchHi else TouchLo, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** A sheet over the lower half; Done (or Cancel) at the bottom right. */
@Composable
private fun SheetView(s: PanelState, a: PanelActions) {
    Box(Modifier.fillMaxSize()) {
        Column(
            // Screens holds two sliders and Bottom off: taller than the others.
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (s.sheet == Sheet.SCREENS) 380.dp else 285.dp).background(Bg)
                .padding(start = Side, end = Side, bottom = 16.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (s.sheet) {
                Sheet.SCREENS -> {
                    SheetSlider(stringResource(R.string.scr_top), s.topPct, true) { a.bright(true, it) }
                    SheetSlider(stringResource(R.string.scr_bottom), s.bottomPct, s.root) { a.bright(false, it) }
                    if (!s.root) Text(stringResource(R.string.need_root), color = Amber, fontSize = 14.sp)
                    // Screen off lives here since the touchpad took its tile: the panel's screen, so the top while the
                    // game is on the bottom (root only there: AYANEO's top-off mode would move the top's apps over the game).
                    if (!s.onTop || s.root) {
                        Row { TileView(Icons.Rounded.DesktopAccessDisabled, stringResource(if (s.onTop) R.string.tile_top_off else R.string.tile_bottom_off), null) { a.sheet(Sheet.CONFIRM_OFF) } }
                    }
                }
                Sheet.MORE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TileView(Icons.Rounded.Tune, stringResource(R.string.tile_keyboard), null, onClick = a::keyboard)
                        // Not installed: dimmed and inert (the word alone fits; "Not installed" beside it did not).
                        val nuts = com.brumeh.pockethinge.nuts.NutsProvider.PACKAGES.firstOrNull(a::installed)
                        TileView(Icons.Rounded.Bolt, stringResource(R.string.tile_nuts), null, enabled = nuts != null) { nuts?.let(a::open) }
                        val bolts = remember { BOLTS.firstOrNull(a::installed) }
                        TileView(Icons.Rounded.SportsEsports, stringResource(R.string.tile_bolts), null, enabled = bolts != null) { bolts?.let(a::open) }
                    }
                }
                Sheet.CONFIRM_SWAP -> {
                    Text(stringResource(R.string.swap_reopen_ask, s.reopen), color = Amber, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.swap_reopen_detail, s.reopen), color = TouchHi, fontSize = 16.sp)
                }
                Sheet.CONFIRM_OFF -> {
                    Text(stringResource(if (s.onTop) R.string.scr_off_ask_top else R.string.scr_off_ask_bottom), color = Amber, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    val ways = when {
                        s.onTop -> R.string.scr_off_ways_top_root
                        s.root -> R.string.scr_off_ways_panel_root
                        else -> R.string.scr_off_ways_panel
                    }
                    Text(stringResource(ways), color = TouchHi, fontSize = 15.sp)
                }
                Sheet.CONFIRM_CONTROL -> {
                    Text(stringResource(R.string.perf_control_ask), color = Amber, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.perf_control_detail), color = TouchHi, fontSize = 15.sp)
                }
                Sheet.SHOT_ONCE -> {
                    Text(stringResource(R.string.shot_pick), color = TouchHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TileView(Icons.Rounded.Screenshot, stringResource(R.string.shot_pick_top), null) { a.shotOnce(ShotSettings(ShotWhat.TOP)) }
                        TileView(Icons.Rounded.Screenshot, stringResource(R.string.shot_pick_bottom), null) { a.shotOnce(ShotSettings(ShotWhat.BOTTOM)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TileView(Icons.Rounded.Screenshot, stringResource(R.string.shot_pick_one), null) { a.shotOnce(ShotSettings(ShotWhat.BOTH, ShotFile.ONE)) }
                        TileView(Icons.Rounded.Screenshot, stringResource(R.string.shot_pick_two), null) { a.shotOnce(ShotSettings(ShotWhat.BOTH, ShotFile.TWO)) }
                    }
                }
                Sheet.NONE -> Unit
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val label = when (s.sheet) {
                    Sheet.CONFIRM_SWAP -> R.string.keep
                    Sheet.CONFIRM_CONTROL -> R.string.helper_not_now
                    // Not Keep: the countdown's Keep keeps the screen off.
                    Sheet.SHOT_ONCE, Sheet.CONFIRM_OFF -> R.string.cancel
                    else -> R.string.panel_done
                }
                SheetButton(stringResource(label), Modifier.weight(1f)) { a.sheet(Sheet.NONE) }
                when (s.sheet) {
                    Sheet.CONFIRM_SWAP -> SheetButton(stringResource(R.string.swap_reopen_do), Modifier.weight(1f), Red, onClick = a::swapConfirmed)
                    Sheet.CONFIRM_OFF -> SheetButton(stringResource(if (s.onTop) R.string.scr_off_do_top else R.string.scr_off_do), Modifier.weight(1f), Red, onClick = a::screenOff)
                    Sheet.CONFIRM_CONTROL -> SheetButton(stringResource(R.string.perf_control_do), Modifier.weight(1f), onClick = a::nutsControlOn)
                    else -> Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * The game's links, notes and checklist on the bottom while playing. Add opens what to add (typed with
 * the panel's own keys); the note card opens the note. Other game lists the games to pick.
 */
@Composable
private fun Guide(s: PanelState, a: PanelActions) {
    val g = s.guide
    Column(
        Modifier.fillMaxSize().padding(start = Side, end = Side, top = 52.dp, bottom = 96.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (g.picking || g.key == null) {
            Text(stringResource(R.string.guide_pick), color = TouchHi, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            val choices = remember { a.guideChoices() }
            if (choices.isEmpty()) Text(stringResource(R.string.guide_pick_none), color = TouchLo, fontSize = 16.sp)
            choices.forEach { (k, n) -> GuideRow(n, if (k == g.key) Icons.Rounded.Check else null) { a.guidePick(k) } }
            if (g.key != null) Row { SheetButton(stringResource(R.string.cancel), Modifier.width(200.dp)) { a.guidePicking(false) } }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(g.name, color = TouchHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            SheetButton(stringResource(R.string.guide_add), Modifier.width(120.dp), fill = true) { a.guideEditor(GuideEditor.ADD) }
            if (g.notes.count + g.saved.size > 0) SheetButton(stringResource(R.string.guide_edit), Modifier.width(104.dp)) { a.guideEditor(GuideEditor.EDIT) }
            SheetButton(stringResource(R.string.guide_other), Modifier.width(176.dp)) { a.guidePicking(true) }
        }
        val n = g.notes
        if (n.count + g.saved.size == 0) Text(stringResource(R.string.guide_empty), color = TouchLo, fontSize = 16.sp)
        if (n.links.isNotEmpty() || g.saved.isNotEmpty()) {
            Text(stringResource(R.string.comp_guides), color = TouchLo, fontSize = 14.sp)
            g.saved.forEach { sg -> SavedRow(sg) { a.guideOpenSaved(sg) } }
            val web = stringResource(R.string.guide_web)
            n.links.forEach { l -> GuideRow(l.title, Icons.AutoMirrored.Rounded.OpenInNew, end = web) { a.guideWeb(l.url) } }
        }
        if (n.files.isNotEmpty()) {
            Text(stringResource(R.string.comp_files), color = TouchLo, fontSize = 14.sp)
            n.files.forEach { f ->
                val icon = when (f.kind) {
                    FileKind.PDF -> Icons.Rounded.PictureAsPdf
                    FileKind.IMAGE -> Icons.Rounded.Image
                    FileKind.TEXT -> Icons.Rounded.Description
                    FileKind.OTHER -> Icons.AutoMirrored.Rounded.OpenInNew
                }
                GuideRow(f.name, icon) { if (f.kind == FileKind.OTHER) a.guideOpenTop(f) else a.guideFile(f) }
            }
        }
        if (n.text.isNotBlank()) {
            Text(stringResource(R.string.comp_notes), color = TouchLo, fontSize = 14.sp)
            // Three lines here keep the checklist in view; the whole note is in its editor.
            val edit = stringResource(R.string.guide_note_edit)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tile).border(1.dp, Edge, RoundedCornerShape(16.dp))
                    .clickable(onClickLabel = edit) { a.guideEditor(GuideEditor.NOTE) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(n.text, color = TouchHi, fontSize = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.Edit, edit, tint = TouchLo, modifier = Modifier.size(24.dp))
            }
        }
        if (n.checks.isNotEmpty()) {
            val (done, all) = PanelEdit.done(n.checks)
            Text("${stringResource(R.string.comp_checklist)} · ${stringResource(R.string.guide_done_count, done, all)}", color = TouchLo, fontSize = 14.sp)
            n.checks.forEachIndexed { i, c ->
                GuideRow(
                    c.text,
                    if (c.done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    done = c.done,
                    checked = c.done,
                ) { a.guideToggle(i) }
            }
        }
    }
}

/** One 56 dp row: an icon, then the text. */
@Composable
internal fun GuideRow(text: String, icon: ImageVector?, done: Boolean = false, checked: Boolean? = null, end: String? = null, onClick: () -> Unit) {
    // A checklist row is a checkbox to TalkBack (role and state), as on the top screen.
    val tap = if (checked != null) {
        Modifier.toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Checkbox) { onClick() }
    } else {
        Modifier.clickable(onClick = onClick)
    }
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).background(Tile)
            .border(1.dp, Edge, RoundedCornerShape(16.dp)).then(tap).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = if (done) TouchLo else TouchHi, modifier = Modifier.size(24.dp))
        Text(
            text, color = if (done) TouchLo else TouchHi, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textDecoration = if (done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f),
        )
        if (end != null) Text(end, color = TouchLo, fontSize = 14.sp)
    }
}

/** A saved guide: "<title> by <author>", when it was saved, and its type and size on the right. */
@Composable
private fun SavedRow(g: com.brumeh.pockethinge.companion.SavedGuide, onClick: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val size = android.text.format.Formatter.formatShortFileSize(ctx, g.bytes)
    val text = g.kind == com.brumeh.pockethinge.companion.SavedKind.TEXT
    val date = android.text.format.DateFormat.getMediumDateFormat(ctx).format(java.util.Date(g.savedAt))
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).background(Tile)
            .border(1.dp, Edge, RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(if (text) Icons.Rounded.Description else Icons.Rounded.Image, null, tint = TouchHi, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (g.author.isBlank()) g.title else stringResource(R.string.guide_by, g.title, g.author),
                color = TouchHi, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val saved = stringResource(R.string.guide_saved_on, date)
            Text(if (g.at.isEmpty()) saved else saved + " · " + stringResource(R.string.guide_at, g.at), color = TouchLo, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(stringResource(if (text) R.string.guide_saved_text else R.string.guide_saved_image, size), color = TouchLo, fontSize = 14.sp)
    }
}

/**
 * A link opened inside the panel: the page as the site serves it. Save guide keeps a copy only at the
 * user's tap, and only on a guide, map or chart page. Back, Save guide and Close sit at the bottom near
 * the thumbs; the page stays clear of the pill and the edge-Back zones.
 */
@Composable
private fun WebPage(url: String, g: GuideState, a: PanelActions) {
    var view by remember { androidx.compose.runtime.mutableStateOf<android.webkit.WebView?>(null) }
    // The page on screen now, and what kind of guide page it is (null: not one), for Save guide.
    var page by remember { androidx.compose.runtime.mutableStateOf(url) }
    var found by remember { androidx.compose.runtime.mutableStateOf<GuidePage.Found?>(null) }
    // A map's picture is being read inside the page.
    var reading by remember { androidx.compose.runtime.mutableStateOf(false) }
    // Why the page can't show (Android's WebView off or missing, or its page process gone): the message instead.
    var broken by remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun measure(v: android.webkit.WebView, at: String) {
        if (broken == null) v.evaluateJavascript(GuidePage.MEASURE) { r -> if (page == at) found = r?.let(GuidePage::parse)?.let(GuidePage::kind) }
    }
    fun web(ctx: android.content.Context) = android.webkit.WebView(ctx).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // A first visit (no cookies yet) can get the site's default page instead of the
        // one asked for (GameFAQs' search does): loaded once more.
        // The second load drops the first from history, so Back doesn't land on the same page.
        var again = android.webkit.CookieManager.getInstance().getCookie(url) == null
        var forget = false
        webViewClient = object : android.webkit.WebViewClient() {
            override fun onPageStarted(v: android.webkit.WebView, started: String, icon: android.graphics.Bitmap?) {
                page = started
                found = null
            }

            override fun onPageFinished(v: android.webkit.WebView, got: String) {
                page = got
                if (again) { again = false; forget = true; v.loadUrl(url) } else if (forget) { forget = false; v.clearHistory() }
                // Measured again a moment later: some pages fill in their text after loading.
                measure(v, got)
                scope.launch { kotlinx.coroutines.delay(1_500); if (page == got) measure(v, got) }
            }

            // The page's process died or was ended to free memory: this view can't be used any more, so it goes.
            override fun onRenderProcessGone(v: android.webkit.WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                view = null
                found = null
                broken = R.string.guide_web_gone
                return true
            }
        }
        loadUrl(url)
        view = this
    }
    broken?.let { why ->
        Column(Modifier.fillMaxSize().padding(start = Side, end = Side, top = 48.dp, bottom = 16.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Tile)) {
                Text(stringResource(why), color = TouchHi, fontSize = 16.sp, modifier = Modifier.padding(16.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                SheetButton(stringResource(R.string.comp_close), Modifier.weight(1f)) { a.guideWeb(null) }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(start = Side, end = Side, top = 48.dp, bottom = 16.dp)) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                // With Android's WebView turned off or missing, making one (or the cookie store) throws.
                try { web(ctx) } catch (e: Exception) {
                    android.util.Log.w("PocketHinge", "No WebView: $e")
                    broken = R.string.guide_web_off
                    android.view.View(ctx)
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onRelease = { (it as? android.webkit.WebView)?.destroy() },
        )
        val f = found
        val state = when {
            f == null -> null
            f.kind == GuidePage.Kind.IMAGE -> if (g.saved.any { it.url == page }) com.brumeh.pockethinge.companion.SaveState.Saved else com.brumeh.pockethinge.companion.SaveState.New
            else -> com.brumeh.pockethinge.companion.GuideSave.state(g.saved, page)
        }
        val busy = g.saving != null || reading
        when {
            f == null -> Text(stringResource(R.string.guide_save_off), color = TouchLo, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            g.saveFailed == page -> Text(stringResource(R.string.guide_save_failed), color = TouchHi, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetButton(stringResource(R.string.guide_back), Modifier.weight(1f)) {
                val v = view
                if (v != null && v.canGoBack()) v.goBack() else a.guideWeb(null)
            }
            val on = f != null && state != com.brumeh.pockethinge.companion.SaveState.Saved && !busy
            val label = when {
                g.saving == page || reading -> stringResource(R.string.guide_saving)
                state == com.brumeh.pockethinge.companion.SaveState.Saved -> stringResource(R.string.guide_saved)
                state is com.brumeh.pockethinge.companion.SaveState.More -> stringResource(R.string.guide_save_page, state.n)
                else -> stringResource(R.string.guide_save)
            }
            SheetButton(label, Modifier.weight(1f), if (on) TouchHi else Edge, fill = on) {
                val v = view ?: return@SheetButton
                if (!on || f == null) return@SheetButton
                val at = page
                if (f.kind != GuidePage.Kind.IMAGE) {
                    v.evaluateJavascript(GuidePage.text(f.kind)) { r -> a.guideSave(at, f, GuidePage.unquote(r).orEmpty()) }
                    return@SheetButton
                }
                reading = true
                v.evaluateJavascript(GuideImage.start(f.image.orEmpty()), null)
                scope.launch {
                    // The page reads its picture in the background; asked every 200 ms, for up to 20 s.
                    var got: String? = null
                    for (i in 0 until 100) {
                        kotlinx.coroutines.delay(200)
                        if (broken != null) break
                        got = kotlinx.coroutines.suspendCancellableCoroutine { c -> v.evaluateJavascript(GuideImage.POLL) { r -> c.resumeWith(Result.success(GuidePage.unquote(r))) } }
                        if (got != null) break
                    }
                    reading = false
                    a.guideSave(at, f, got.orEmpty())
                }
            }
            SheetButton(stringResource(R.string.comp_close), Modifier.weight(1f)) { a.guideWeb(null) }
        }
    }
}

/**
 * One of the user's files drawn in the panel: text as monospace lines, an image to the panel's
 * width, a PDF one page at a time with PdfRenderer. Read only, straight from the file's link.
 */
@Composable
private fun FileView(f: FileRef, a: PanelActions) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var page by remember(f.uri) { androidx.compose.runtime.mutableIntStateOf(0) }
    var pages by remember(f.uri) { androidx.compose.runtime.mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(start = Side, end = Side, top = 48.dp, bottom = 16.dp)) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Tile)) {
            val width = constraints.maxWidth
            // Null while loading; Gone when the file can no longer be read.
            val content by androidx.compose.runtime.produceState<Any?>(null, f.uri, page, width) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { FileRender.load(ctx, f, page, width) }.getOrNull() ?: FileRender.Gone
                }
            }
            when (val c = content) {
                null -> Unit
                FileRender.Gone -> Text(stringResource(R.string.guide_file_gone), color = TouchHi, fontSize = 16.sp, modifier = Modifier.padding(16.dp))
                is FileRender.Lines -> androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().padding(8.dp)) {
                    items(c.lines.size) { i ->
                        Text(c.lines[i], color = TouchHi, fontSize = 12.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
                is FileRender.Picture -> {
                    androidx.compose.runtime.LaunchedEffect(c.pages) { pages = c.pages }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), true)) {
                        androidx.compose.foundation.Image(c.bitmap.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (f.kind == FileKind.PDF && pages > 1) {
                SheetButton(stringResource(R.string.guide_prev), Modifier.weight(1f), if (page > 0) TouchHi else Edge) { if (page > 0) page-- }
                Text(stringResource(R.string.guide_page, page + 1, pages), color = TouchLo, fontSize = 16.sp)
                SheetButton(stringResource(R.string.guide_next), Modifier.weight(1f), if (page < pages - 1) TouchHi else Edge) { if (page < pages - 1) page++ }
            }
            SheetButton(stringResource(R.string.comp_close), Modifier.weight(1f)) { a.guideFile(null) }
        }
    }
}

@Composable
internal fun SheetButton(text: String, modifier: Modifier, colour: Color = TouchHi, fill: Boolean = false, onClick: () -> Unit) {
    // fill: the screen's main action, in the accent's dim fill.
    Box(
        modifier.height(64.dp).clip(RoundedCornerShape(16.dp)).background(if (fill) AccentDim else Tile)
            .border(1.dp, if (fill) AccentDim else if (colour == TouchHi) Edge else colour, RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (fill) OnAccentDim else colour, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

/** 5 % steps; kept out of the edge-Back gesture. */
@Composable
private fun SheetSlider(label: String, pct: Int?, enabled: Boolean, onChange: (Int) -> Unit) {
    Text(if (pct != null) "$label · $pct %" else label, color = TouchHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    Slider(
        value = (pct ?: 0).toFloat(),
        onValueChange = { onChange(it.toInt().coerceAtLeast(1)) },
        valueRange = 0f..100f,
        steps = 19,
        enabled = enabled && pct != null,
        colors = SliderDefaults.colors(thumbColor = Mark, activeTrackColor = Mark, inactiveTrackColor = Pressed),
        // TalkBack names it, not only its value: the label above is a separate text.
        modifier = Modifier.fillMaxWidth().height(56.dp).systemGestureExclusion().semantics { contentDescription = label },
    )
}

/** Sizes the mock gives in dp stay that size whatever the font scale (the FPS box is fixed). */
@Composable
private fun dpSp(d: Dp): TextUnit = with(androidx.compose.ui.platform.LocalDensity.current) { d.toSp() }

/** Pocket Bolts, release then debug build. */
private val BOLTS = listOf("com.brumeh.pocketbolts", "com.brumeh.pocketbolts.debug")
