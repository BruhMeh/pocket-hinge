package com.brumeh.pockethinge.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Screenshot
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
import com.brumeh.pockethinge.ui.theme.DisplayFont
import kotlinx.coroutines.flow.StateFlow

// Direction A "Quiet": dim Glance, family colours in Touch, colour only for attention.
private val Bg = Color(0xFF0B0C0E)
private val GlanceHi = Color(0xFF999A9C)
private val GlanceLo = Color(0xFF7F8082)
private val TouchHi = Color(0xFFE6E6E8)
private val TouchLo = Color(0xFFB4B5BC)
private val Tile = Color(0xFF17181B)
private val Edge = Color(0xFF6E6F76)
private val Pressed = Color(0xFF25262B)
private val Amber = Color(0xFFFFC857)
private val Red = Color(0xFFFF6B6B)
private val Mark = Color(0xFF3CCBE8)

/** 48 dp from each side: the edge-Back zones are 47 dp. */
private val Side = 48.dp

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
        Header(s, lo)
        Live(s, hi, lo)
        if (s.touch) {
            when (s.sheet) {
                Sheet.NONE -> {
                    Tiles(s, actions)
                    Tabs(actions)
                }
                else -> SheetView(s, actions)
            }
        }
    }
}

/** Game on the left, battery and time on the right; the centre stays clear for AYANEO's pill. Text only. */
@Composable
private fun Header(s: PanelState, lo: Color) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Side).height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(s.app, color = lo, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(260.dp))
        Spacer(Modifier.weight(1f))
        Text(s.clock, color = lo, fontSize = 14.sp)
    }
}

/** The big FPS, its target, AutoTDP's word; on the right power, temperature and time left. */
@Composable
private fun Live(s: PanelState, hi: Color, lo: Color) {
    val wordText = wordText(s.word)
    val a11y = stringResource(R.string.glance_a11y, s.fps, s.target ?: 0, wordText ?: "")
    Row(
        Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 56.dp)
            // One node for TalkBack, not a live region: a word that changes every few seconds must not interrupt.
            .semantics(mergeDescendants = true) { contentDescription = a11y },
    ) {
        Column(Modifier.weight(1f)) {
            // Chakra Petch draws "–" as a bar: the dash for "no reading" is in the body font.
            Text(
                s.fps, color = hi,
                style = TextStyle(
                    fontFamily = if (s.fps == "–") null else DisplayFont, fontSize = dpSp(136.dp), lineHeight = dpSp(140.dp),
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
            )
            Text(
                s.target?.let { stringResource(R.string.glance_target, it) } ?: stringResource(R.string.glance_fps),
                color = lo, fontSize = 14.sp,
            )
            Spacer(Modifier.height(4.dp))
            WordLine(s, hi, lo, wordText)
        }
        Column(Modifier.width(273.dp).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ValueRow(Icons.Rounded.Bolt, s.watts, "W", stringResource(R.string.glance_power), hi, lo, alert = false)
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

/** Six tiles near the thumbs: icon + one word, the state as a small value. */
@Composable
private fun Tiles(s: PanelState, a: PanelActions) {
    Column(
        Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 272.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TileView(if (s.shotDone) Icons.Rounded.Check else Icons.Rounded.Screenshot, stringResource(R.string.tile_screenshot), null, onClick = a::screenshot)
            TileView(Icons.Rounded.SwapVert, stringResource(R.string.tile_swap), null, onClick = a::swap)
            TileView(
                Icons.Rounded.SportsEsports, stringResource(R.string.tile_controller),
                when (s.controller) {
                    PadScreen.TOP -> stringResource(R.string.ctl_top)
                    PadScreen.BOTTOM -> stringResource(R.string.ctl_bottom)
                    PadScreen.FOLLOW -> stringResource(R.string.tile_follow)
                    null -> null
                },
                onClick = a::controller,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TileView(Icons.Rounded.Monitor, stringResource(R.string.tile_screens), null) { a.sheet(Sheet.SCREENS) }
            TileView(Icons.Rounded.VisibilityOff, stringResource(R.string.tile_bottom_off), null) { a.sheet(Sheet.CONFIRM_OFF) }
            TileView(Icons.Rounded.MoreHoriz, stringResource(R.string.tile_more), null) { a.sheet(Sheet.MORE) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TileView(icon: ImageVector, word: String, state: String?, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Row(
        Modifier.weight(1f).height(76.dp).alpha(if (enabled) 1f else 0.38f).clip(RoundedCornerShape(16.dp))
            .background(if (pressed) Pressed else Tile).border(1.dp, Edge, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, interactionSource = src, indication = null, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = TouchLo, modifier = Modifier.size(24.dp))
        Text(word, color = TouchHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        state?.let { Text(it, color = TouchLo, fontSize = 14.sp, maxLines = 1) }
    }
}

/** Panel (selected, the cyan mark) and Hide; Guide and Performance join later. */
@Composable
private fun Tabs(a: PanelActions) {
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.align(Alignment.BottomCenter).padding(start = Side, end = Side, bottom = 16.dp).fillMaxWidth().height(64.dp)
                .border(1.dp, Edge, RoundedCornerShape(16.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Seg(Icons.Rounded.Dashboard, stringResource(R.string.tab_panel), selected = true) {}
            Seg(Icons.Rounded.VisibilityOff, stringResource(R.string.tab_hide), selected = false, onClick = a::hide)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Seg(icon: ImageVector, word: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(12.dp)).background(if (selected) Pressed else Color.Transparent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, tint = if (selected) TouchHi else TouchLo, modifier = Modifier.size(24.dp))
            Text(word, color = if (selected) TouchHi else TouchLo, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        if (selected) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(28.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(Mark))
    }
}

/** A sheet over the lower half; Done (or Cancel) at the bottom right. */
@Composable
private fun SheetView(s: PanelState, a: PanelActions) {
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(285.dp).background(Bg)
                .padding(start = Side, end = Side, bottom = 16.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (s.sheet) {
                Sheet.SCREENS -> {
                    SheetSlider(stringResource(R.string.scr_top), s.topPct, true) { a.bright(true, it) }
                    SheetSlider(stringResource(R.string.scr_bottom), s.bottomPct, s.root) { a.bright(false, it) }
                    if (!s.root) Text(stringResource(R.string.need_root), color = Amber, fontSize = 14.sp)
                }
                Sheet.MORE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val hinge = androidx.compose.ui.platform.LocalContext.current.packageName
                        TileView(Icons.Rounded.Tune, stringResource(R.string.tile_keyboard), null) { a.open(hinge) }
                        // Not installed: dimmed and inert (the word alone fits; "Not installed" beside it did not).
                        TileView(Icons.Rounded.Bolt, stringResource(R.string.tile_nuts), null, enabled = a.installed(NUTS)) { a.open(NUTS) }
                        TileView(Icons.Rounded.SportsEsports, stringResource(R.string.tile_bolts), null, enabled = a.installed(BOLTS)) { a.open(BOLTS) }
                    }
                }
                Sheet.CONFIRM_SWAP -> {
                    Text(stringResource(R.string.swap_reopen_ask, s.reopen), color = Amber, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.swap_reopen_detail, s.reopen), color = TouchHi, fontSize = 16.sp)
                }
                Sheet.CONFIRM_OFF -> {
                    Text(stringResource(R.string.scr_off_ask_bottom), color = Amber, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(if (s.root) R.string.scr_off_ways_panel_root else R.string.scr_off_ways_panel), color = TouchHi, fontSize = 15.sp)
                }
                Sheet.NONE -> Unit
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val cancel = s.sheet == Sheet.CONFIRM_SWAP || s.sheet == Sheet.CONFIRM_OFF
                SheetButton(stringResource(if (cancel) R.string.keep else R.string.panel_done), Modifier.weight(1f)) { a.sheet(Sheet.NONE) }
                when (s.sheet) {
                    Sheet.CONFIRM_SWAP -> SheetButton(stringResource(R.string.swap_reopen_do), Modifier.weight(1f), Red, a::swapConfirmed)
                    Sheet.CONFIRM_OFF -> SheetButton(stringResource(R.string.scr_off_do), Modifier.weight(1f), Red, a::bottomOff)
                    else -> Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SheetButton(text: String, modifier: Modifier, colour: Color = TouchHi, onClick: () -> Unit) {
    Box(
        modifier.height(64.dp).clip(RoundedCornerShape(16.dp)).background(Tile).border(1.dp, if (colour == TouchHi) Edge else colour, RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = colour, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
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
        modifier = Modifier.fillMaxWidth().height(56.dp).systemGestureExclusion(),
    )
}

/** Sizes the mock gives in dp stay that size whatever the font scale (the FPS box is fixed). */
@Composable
private fun dpSp(d: Dp): TextUnit = with(androidx.compose.ui.platform.LocalDensity.current) { d.toSp() }

private const val NUTS = com.brumeh.pockethinge.BuildConfig.NUTS_PACKAGE
private const val BOLTS = "com.brumeh.retrosetup"
