@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.brumeh.pockethinge.ui

import androidx.compose.ui.graphics.drawscope.Stroke

import com.brumeh.pockethinge.touch.TouchSignal

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.Diagnostics
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.touch.GhostBlock
import com.brumeh.pockethinge.touch.GhostFactor
import com.brumeh.pockethinge.touch.GhostKind
import com.brumeh.pockethinge.touch.GhostLive
import com.brumeh.pockethinge.touch.GhostMaybe
import com.brumeh.pockethinge.touch.GhostNext
import com.brumeh.pockethinge.touch.GhostPattern
import com.brumeh.pockethinge.touch.GhostPower
import com.brumeh.pockethinge.touch.GhostRead
import com.brumeh.pockethinge.touch.GhostResult
import com.brumeh.pockethinge.touch.GhostRound
import com.brumeh.pockethinge.touch.GhostRules
import com.brumeh.pockethinge.touch.GhostService
import com.brumeh.pockethinge.touch.GhostSoFar
import com.brumeh.pockethinge.touch.GhostSteps
import com.brumeh.pockethinge.touch.GhostVerdict
import com.brumeh.pockethinge.touch.Spot
import com.brumeh.pockethinge.touch.TouchTest
import com.brumeh.pockethinge.touch.clock
import com.brumeh.pockethinge.touch.ghostPower
import com.brumeh.pockethinge.ui.theme.WarnColor
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * What the card's filled button does: a round of [kind] (10 minutes with [long]; [asked]: after the list of services to
 * turn off, [again] for a repeat), or with no [kind], Copy diagnostics.
 */
private data class GhostTarget(val kind: GhostKind?, val label: String, val long: Boolean = false, val asked: Boolean = false, val again: Boolean = false)

/**
 * The Ghost recorder: rounds of 60 s (or 10 min) on the bottom screen while nobody touches it, each read as a result,
 * the rounds side by side, what they rule out and one next step. The bottom only shows the countdown and the map.
 */
@Composable
internal fun GhostCard(vm: HomeViewModel, lock: FocusRequester) {
    val s by vm.state.collectAsStateWithLifecycle()
    // When a round ends: from the result down to the focused button in view, or when that is taller than the page,
    // the button whole with as much above it as fits. With no button to take the focus, the Lock card's.
    val head = remember { BringIntoViewRequester() }
    val control = remember { BringIntoViewRequester() }
    val slot = rememberTestSlot(vm, TouchTest.GHOST, head, control, lock)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.readGhostServices() }
    val running = s.testing == TouchTest.GHOST
    val view = LocalView.current
    DisposableEffect(running) {
        roundHold.value = running
        view.keepScreenOn = running
        onDispose {
            roundHold.value = false
            view.keepScreenOn = false
        }
    }
    SectionCard(stringResource(R.string.ghost_title)) {
        val live = s.ghostLive
        if (running && live != null) RoundLive(vm, live, slot) else Rounds(vm, s, slot, lock, head, control)
    }
}

// ---------------------------------------------------------------- while a round runs

/**
 * Started by a tap, the focus request that scrolls Stop into view is dropped (touch mode), and the page's scroll is held
 * for the round: so the round brings itself into view, and again when its next part takes the place of the last.
 */
@Composable
private fun RoundLive(vm: HomeViewModel, g: GhostLive, slot: FocusRequester) {
    BackHandler { vm.stopGhost(left = false) }
    val view = LocalView.current
    val whole = remember { BringIntoViewRequester() }
    LaunchedEffect(g.check, g.countdown == null) {
        withFrameNanos { }
        if (view.isInTouchMode) bringIntoViewSettled(whole)
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(whole), verticalArrangement = Arrangement.spacedBy(8.dp)) { RoundPart(vm, g, slot) }
}

@Composable
private fun RoundPart(vm: HomeViewModel, g: GhostLive, slot: FocusRequester) {
    val n = g.kind.ordinal + 1
    val title = stringArrayResource(R.array.ghost_kind_title)[g.kind.ordinal]
    val countdown = g.countdown
    // The check's Stop and the countdown's are two controls: once the check gives way, the focus goes back to Stop.
    val keys = androidx.compose.ui.platform.LocalInputModeManager.current
    val wasCheck = remember { booleanArrayOf(g.check) }
    LaunchedEffect(g.check) {
        if (wasCheck[0] && !g.check && keys.inputMode == androidx.compose.ui.input.InputMode.Keyboard) {
            withFrameNanos { }
            runCatching { slot.requestFocus() }
        }
        wasCheck[0] = g.check
    }
    if (g.check) { CheckLive(vm, slot, title, n); return }
    // One Stop call for the whole round: the countdown turning into the recording keeps the same control, so the focus
    // stays on it (a new Stop would leave the focus to whatever Compose picks next).
    if (g.kind == GhostKind.TOP_ONLY) TopOnlyLive(vm, g, slot, title, n) else {
        if (countdown != null) {
            if (g.checkFailed) WarnLine(stringResource(R.string.ghost_check_failed))
            Strong(stringResource(R.string.ghost_cd_title, n, title, countdown))
            Text(stringResource(R.string.ghost_cd_body), style = MaterialTheme.typography.bodyLarge)
            Muted(stringResource(R.string.ghost_cd_stop))
        } else {
            Strong(stringResource(R.string.ghost_rec_title, n, title))
            Progress(g, stringResource(R.string.ghost_rec_time, clock(g.elapsedMs), clock(g.lengthMs)), stringResource(R.string.ghost_rec_touches, g.touches))
            g.power?.let { PowerLine(it) }
            Muted(stringResource(R.string.ghost_rec_hands))
        }
        StopButton(vm, slot, 160.dp)
    }
}

/** Round 2: the title and Stop in one row, then the tap box. */
@Composable
private fun TopOnlyLive(vm: HomeViewModel, g: GhostLive, slot: FocusRequester, title: String, n: Int) {
    val countdown = g.countdown
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Strong(
                if (countdown != null) stringResource(R.string.ghost_cd_title, n, title, countdown)
                else stringResource(R.string.ghost_r2_title, title, clock(g.lengthMs - g.elapsedMs)),
                Modifier.weight(1f),
            )
            Spacer(Modifier.width(16.dp))
            StopButton(vm, slot, 140.dp)
        }
        if (countdown != null) {
            if (g.checkFailed) WarnLine(stringResource(R.string.ghost_check_failed))
            Text(stringResource(R.string.ghost_cd_body), style = MaterialTheme.typography.bodyLarge)
            Muted(stringResource(R.string.ghost_cd_stop))
        } else {
            // With the column's 8 dp: Stop stays 24 dp clear of the box, so a tap at its corner can't reach it.
            Spacer(Modifier.height(16.dp))
            TapBox(vm, g)
            Progress(g, stringResource(R.string.ghost_r2_hint), stringResource(R.string.ghost_r2_bottom, g.touches))
        }
    }
}

/**
 * Before the first round since the DS started, with root: one tap on the bottom proves the touchscreen's signal comes
 * through. Stop keeps the focus as in the round; Right reaches "Start without the check", which hands it back to Stop.
 */
@Composable
private fun CheckLive(vm: HomeViewModel, slot: FocusRequester, title: String, n: Int) {
    val skip = remember { FocusRequester() }
    Strong(stringResource(R.string.ghost_check_title, n, title))
    Text(stringResource(R.string.ghost_check_body), style = MaterialTheme.typography.bodyLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        StopButton(vm, slot, 160.dp, right = skip)
        OutlinedButton(
            { vm.ghostSkipCheck(); runCatching { slot.requestFocus() } },
            Modifier.control().focusRequester(skip).focusProperties { left = slot; up = FocusRequester.Cancel; down = FocusRequester.Cancel; right = FocusRequester.Cancel },
        ) { Text(stringResource(R.string.ghost_check_skip)) }
    }
}

/** Keeps the focus for the whole round (the pad can't move it away); A, B or a tap stop the round without a result. */
@Composable
private fun StopButton(vm: HomeViewModel, slot: FocusRequester, width: Dp, right: FocusRequester? = null) {
    val stop = { vm.stopGhost(left = false) }
    RunningStop(slot, stop)
    OutlinedButton(
        stop,
        Modifier.control().width(width).focusRequester(slot).focusProperties {
            up = FocusRequester.Cancel
            down = FocusRequester.Cancel
            left = FocusRequester.Cancel
            this.right = right ?: FocusRequester.Cancel
        },
    ) { Text(stringResource(R.string.test_stop)) }
}

@Composable
private fun Progress(g: GhostLive, left: String, right: String) {
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(left, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(right, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val frac = if (g.lengthMs > 0) g.elapsedMs.toFloat() / g.lengthMs else 0f
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.outline))
        }
    }
}

@Composable
private fun PowerLine(p: GhostPower) {
    val t = p.tempC?.roundToInt()
    val text = when {
        p.charging && t != null -> stringResource(R.string.ghost_rec_charging, t)
        p.charging -> stringResource(R.string.ghost_pow_charging)
        t != null -> stringResource(R.string.ghost_rec_battery, t)
        else -> stringResource(R.string.ghost_rec_battery_plain)
    }
    IconLine(if (p.charging) Icons.Rounded.Bolt else Icons.Rounded.BatteryStd, MaterialTheme.colorScheme.onSurfaceVariant, AnnotatedString(text), MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * Round 2's tap box: lit for 1 s every 3 s. A tap shows a press and counts; it never scrolls the page (the touch is
 * used up here, and the page's scroll is held for the round).
 */
@Composable
private fun TapBox(vm: HomeViewModel, g: GhostLive) {
    var pressed by remember { mutableStateOf(false) }
    val on = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().height(150.dp).clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .background(if (pressed) on.copy(alpha = 0.12f) else Color.Transparent)
            .border(2.dp, if (g.lit) on else MaterialTheme.colorScheme.outlineVariant, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    pressed = true
                    vm.ghostTap()
                    do {
                        val e = awaitPointerEvent()
                        e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                    pressed = false
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Rounded.TouchApp, null, tint = if (g.lit) on else muted, modifier = Modifier.size(32.dp))
        Text(stringResource(if (g.lit) R.string.ghost_r2_now else R.string.ghost_r2_wait), color = if (g.lit) on else muted, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.ghost_r2_taps, g.taps, g.onTime), style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

// ---------------------------------------------------------------- before a round, results, so far

@Composable
private fun Rounds(vm: HomeViewModel, s: HomeState, slot: FocusRequester, lock: FocusRequester, head: BringIntoViewRequester, control: BringIntoViewRequester) {
    val locked by vm.touchLocked.collectAsStateWithLifecycle()
    val off by vm.screenOff.collectAsStateWithLifecycle()
    val charging = rememberCharging()
    val bottomOn = rememberBottomOn(vm)
    val rounds = s.ghostRounds
    val soFar = remember(rounds) { GhostSteps.soFar(rounds) }
    val stopped = s.ghostStopped
    val target = target(s, soFar)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var otherOpen by remember { mutableStateOf(false) }
    val otherButton = remember { FocusRequester() }
    val otherView = remember { BringIntoViewRequester() }
    val confirm = rememberConfirm()
    // Set by a pick in Other round… only: coming back to the page with a round picked moves no focus.
    val picked = remember { booleanArrayOf(false) }
    // Read on every pass: the lock and Hinge's screen off recompose this as flows.
    @Suppress("UNUSED_VARIABLE") val follow = locked to off
    val reason = vm.ghostBlock(target.kind, charging, bottomOn)
    val longReason = vm.ghostBlock(GhostKind.STILL, false, bottomOn)
    // Another test on the bottom: nothing starts meanwhile.
    val idle = s.testing == null
    val canStart = reason == null && idle
    val showLong = target.kind != null && !target.long && !target.asked && s.ghostChosen == null && stopped == null && (rounds.isEmpty() || soFar.step.row in 1..3)
    val canLong = showLong && longReason == null && idle
    val hasRounds = rounds.isNotEmpty()
    // After a stopped round too, even with none recorded: a stopped 10 minutes is not the only way on.
    val canOther = hasRounds || stopped != null
    // The slot (focus when a round ends or a round is picked) sits on the first enabled control, never a disabled one:
    // a Start that turns on later doesn't take the focus. Other round… sits next to Start, so a Start disabled by the
    // charger leaves the focus, and the view, on the result.
    val first = when {
        target.asked -> null
        canStart -> 0
        canLong -> 1
        canOther -> 3
        soFar.lock -> 2
        else -> -1
    }
    fun Modifier.slotIf(i: Int) = if (first == i) focusRequester(slot).bringIntoViewRequester(control) else this
    val start = {
        val k = target.kind
        if (k != null) vm.startGhost(k, target.long, target.asked)
        else scope.launch {
            Diagnostics.copy(context.applicationContext as PocketHingeApp)
            android.widget.Toast.makeText(context, context.getString(R.string.about_diag_done), android.widget.Toast.LENGTH_LONG).show()
        }
        Unit
    }
    val last = if (stopped == null) rounds.lastOrNull() else null
    val compare = if (stopped == null) compareLine(rounds, soFar) else null
    // With the services list as the next step, the map and the compare line go below it: the headline and the list
    // stay in view together.
    val detailAbove = !target.asked || otherOpen
    // A round with another app's service on, followed by the services list: one line in the list says so (the list has
    // the names), so the headline and the list still fit the page.
    val badInBlock = target.asked && !otherOpen && last?.badRound4 == true

    // The result down to the buttons, in view when a round ends; nothing in it grows with the number of rounds.
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(head), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!hasRounds && stopped == null) Muted(stringResource(R.string.ghost_desc))
        if (stopped != null) {
            WarnLine(stringResource(if (stopped.left) R.string.ghost_stopped_left else R.string.ghost_stopped_user, stopped.kind.ordinal + 1, clock(stopped.atMs)))
            if (stopped.left) Muted(stringResource(R.string.ghost_stopped_left_detail))
        }
        // The result is text with no control of its own, down to the map and the compare line: one run, a part a stop only
        // when the D-pad would pass it without showing it whole (larger text).
        val headRun = rememberTextRun()
        last?.let { r ->
            Column(Modifier.textStop(headRun), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ResultHead(r, s.ghostEndNames?.takeIf { it.first == r.startedAt }?.second, warn = !badInBlock)
                panelLine(r)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                // Under the first checked result only: what it tells and what it doesn't.
                if (r.screen != null && rounds.dropLast(1).none { it.screen != null }) Muted(stringResource(R.string.ghost_panel_explain))
            }
        }
        if (detailAbove) {
            last?.let { Column(Modifier.textStop(headRun), verticalArrangement = Arrangement.spacedBy(8.dp)) { ResultDetail(it) } }
            compare?.let { Text(it, Modifier.textStop(headRun), style = MaterialTheme.typography.bodyLarge) }
        }
        if (otherOpen) return@Column
        TestNeeds(vm)
        reason?.let {
            WarnLine(stringResource(when (it) {
                GhostBlock.LOCKED -> R.string.ghost_block_locked
                GhostBlock.BOTTOM_OFF -> R.string.ghost_block_off
                GhostBlock.CHARGING -> R.string.ghost_block_charging
            }))
        }
        if (target.kind == GhostKind.NO_PROTECTOR) WarnLine(stringResource(R.string.ghost_protector_warn))
        if (target.asked) {
            ServicesBlock(target, s.ghostServices, slot, control, canStart, start, badRound = last?.takeIf { badInBlock }?.let { it.kind.ordinal + 1 })
        } else {
            SameRow { m ->
                Button(start, m.control().slotIf(0), enabled = canStart) { Text(target.label, textAlign = TextAlign.Center) }
                if (showLong) {
                    OutlinedButton({ vm.startGhost(GhostKind.STILL, long = true) }, m.control().slotIf(1), enabled = canLong) {
                        Text(stringResource(R.string.ghost_record_long), textAlign = TextAlign.Center)
                    }
                }
                if (canOther) {
                    OutlinedButton({ otherOpen = true }, m.control().focusRequester(otherButton).bringIntoViewRequester(otherView).slotIf(3)) { Text(stringResource(R.string.ghost_other), textAlign = TextAlign.Center) }
                }
            }
        }
    }
    if (otherOpen) {
        OtherRounds(onPick = { k -> otherOpen = false; picked[0] = true; vm.chooseGhost(k) }, onClose = {
            otherOpen = false
            scope.launch { withFrameNanos { }; otherButton.focusAfterSwap(head, otherView) }
        })
        return
    }
    LaunchedEffect(s.ghostChosen) {
        if (s.ghostChosen != null && picked[0]) {
            picked[0] = false
            withFrameNanos { }
            if (!slot.placeFocus()) lock.placeFocus()
            // As at the end of a round: the result and the picked round's Start in view.
            withFrameNanos { }
            bringIntoViewSettled(head, control)
        }
    }
    if (!detailAbove) {
        last?.let { ResultDetail(it) }
        compare?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    }
    last?.let { if (GhostRead.read(it).verdict.let { v -> v == GhostVerdict.TOO_FEW || v == GhostVerdict.SEEN }) Muted(stringResource(R.string.ghost_pill)) }
    if (hasRounds) {
        // Between the round buttons and Clear rounds: each is a stop only when it would be passed unseen.
        val run = rememberTextRun()
        Column(Modifier.textStop(run), verticalArrangement = Arrangement.spacedBy(8.dp)) { RoundsTable(rounds) }
        Column(Modifier.textStop(run), verticalArrangement = Arrangement.spacedBy(8.dp)) { SoFar(rounds, soFar) }
    }
    ReportOutcomeLine(s.reportOutcome, s.reportFiles)
    if (s.reportOpen) {
        ReportPreview(vm, s)
        return
    }
    if (confirm.open) {
        ConfirmBlock(
            confirm,
            ask = pluralStringResource(R.plurals.ghost_clear_ask, rounds.size, rounds.size),
            detail = stringResource(R.string.ghost_clear_detail),
            action = stringResource(R.string.ghost_clear_do),
            onConfirm = {
                vm.clearGhost()
                // Every round goes, Clear rounds with them: focus goes to the card's filled Start, not back to Clear rounds,
                // now or when the next round's result brings that button back.
                confirm.refocus = false
                scope.launch { withFrameNanos { }; withFrameNanos { }; if (!slot.focusAfterSwap(head, control)) lock.placeFocus() }
            },
        )
        return
    }
    if (soFar.lock || canOther) {
        SameRow { m ->
            if (soFar.lock) {
                // Only moves focus to the Lock bottom touch card on this page; it never locks by itself.
                OutlinedButton({ lock.placeFocus() }, m.control().slotIf(2)) { Text(stringResource(R.string.lock_title), textAlign = TextAlign.Center) }
            }
            if (canOther && target.asked) {
                OutlinedButton({ otherOpen = true }, m.control().focusRequester(otherButton).bringIntoViewRequester(otherView)) { Text(stringResource(R.string.ghost_other), textAlign = TextAlign.Center) }
            }
            // Once a kept round saw a touch: what would leave, read first.
            if (rounds.any { it.touches.isNotEmpty() }) OutlinedButton(vm::openReport, m.control()) { Text(stringResource(R.string.ghost_send), textAlign = TextAlign.Center) }
            if (hasRounds) ConfirmTrigger(confirm, stringResource(R.string.ghost_clear), enabled = true, modifier = m)
        }
    }
}

/** The filled button: a round picked in Other round…, the stopped round again, or the next step's. */
@Composable
private fun target(s: HomeState, f: GhostSoFar): GhostTarget {
    val names = stringArrayResource(R.array.ghost_kind_title)
    fun short(k: GhostKind) = names[k.ordinal].replaceFirstChar { it.lowercase(Locale.getDefault()) }
    val record = stringResource(R.string.ghost_record_long)
    s.ghostChosen?.let { k ->
        return GhostTarget(k, stringResource(R.string.ghost_start_round, k.ordinal + 1, short(k)), asked = k == GhostKind.SERVICES_OFF)
    }
    s.ghostStopped?.let { st ->
        return GhostTarget(st.kind, if (st.long) record else stringResource(R.string.ghost_start_again, st.kind.ordinal + 1), st.long, st.asked, st.asked)
    }
    val n = com.brumeh.pockethinge.touch.GhostNextRounds.of(s.ghostRounds, f)
    val label = when {
        // Most touches came only through Android: the services round, said as such.
        f.step.row == 0 && f.step.next == GhostNext.ROUND_4 -> stringResource(R.string.ghost_btn_services_off)
        else -> null
    } ?: when (f.step.next) {
        GhostNext.ROUND_1 -> stringResource(R.string.ghost_start_round, 1, short(GhostKind.STILL))
        GhostNext.ROUND_2 -> stringResource(R.string.ghost_btn_round2)
        GhostNext.ROUND_2_AGAIN, GhostNext.ONLY_WHILE_TAPPING, GhostNext.ROUND_2_NO_SERVICES -> stringResource(R.string.ghost_start_again, 2)
        GhostNext.ROUND_4 -> stringResource(R.string.ghost_start_plain, 4)
        GhostNext.ROUND_4_AGAIN -> stringResource(R.string.ghost_start_again, 4)
        GhostNext.NO_CHARGER -> stringResource(R.string.ghost_btn_no_charger)
        GhostNext.CLEAN_DRY -> stringResource(R.string.ghost_btn_clean)
        GhostNext.NO_PROTECTOR -> stringResource(R.string.ghost_btn_protector)
        GhostNext.CHARGER_BACK_IN -> stringResource(R.string.ghost_btn_charger_back)
        GhostNext.SERVICES_BACK_ON -> stringResource(R.string.ghost_btn_services_back)
        GhostNext.OTHER_CHARGER -> stringResource(R.string.ghost_btn_other_charger)
        GhostNext.FIND_THE_APP -> stringResource(R.string.ghost_btn_one_service)
        GhostNext.SUPPORT -> stringResource(R.string.about_diag)
        else -> record
    }
    return GhostTarget(n.kind, label, n.long, n.asked, n.again)
}

/** Round 4, or round 2 again: the services on, by name, and while another app's is on, its settings first. */
@Composable
private fun ServicesBlock(t: GhostTarget, services: List<GhostService>, slot: FocusRequester, control: BringIntoViewRequester, enabled: Boolean, start: () -> Unit, badRound: Int?) {
    val kind = t.kind ?: return
    val context = LocalContext.current
    val othersOn = services.any { it.who == GhostService.Who.OTHER }
    Strong(stringResource(if (t.again) R.string.ghost_svc_title_again else R.string.ghost_svc_title, kind.ordinal + 1))
    if (badRound != null) WarnLine(stringResource(R.string.ghost_svc_bad, badRound)) else Muted(stringResource(R.string.ghost_svc_on))
    if (services.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 16.dp, vertical = 8.dp)) {
            @Composable
            fun Line(name: String, note: String?) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                note?.let { Muted(it) }
            }
            services.filter { it.who == GhostService.Who.OTHER }.forEach { Line(it.name, null) }
            // AYANEO's services share one row: the list, the headline and Start fit the page with another app's on.
            services.filter { it.who == GhostService.Who.AYANEO }.takeIf { it.isNotEmpty() }?.let { a ->
                Line(a.joinToString(", ") { it.name }, stringResource(R.string.ghost_svc_keep))
            }
            services.filter { it.who == GhostService.Who.HINGE }.forEach { Line(it.name, stringResource(R.string.ghost_svc_hinge)) }
        }
    }
    Text(stringResource(R.string.ghost_svc_how), style = MaterialTheme.typography.bodyMedium)
    val open = { runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; Unit }
    // Which of the two is filled follows the services; each stays one control, so focus on it survives the swap.
    val startFirst = !othersOn
    // The slot never sits on a disabled Start; Start turning on later moves no focus.
    val slotOnStart = startFirst && enabled
    val inBlock = remember { booleanArrayOf(false, false) }
    SameRow { r ->
        val m = r.control()
        BlockButton(stringResource(R.string.ghost_svc_open), filled = !startFirst, enabled = true, open,
            m.onFocusChanged { inBlock[0] = it.isFocused }.then(if (!slotOnStart) Modifier.focusRequester(slot).bringIntoViewRequester(control) else Modifier))
        BlockButton(t.label, filled = startFirst, enabled = enabled, start,
            m.onFocusChanged { inBlock[1] = it.isFocused }.then(if (slotOnStart) Modifier.focusRequester(slot).bringIntoViewRequester(control) else Modifier))
    }
    // The filled one changed while focus was in the block: focus follows it (Start once all are off, Open again when one
    // comes back on). Focus elsewhere on the page stays where it is.
    val was = remember { booleanArrayOf(startFirst) }
    LaunchedEffect(startFirst) {
        if (was[0] != startFirst && (inBlock[0] || inBlock[1])) {
            withFrameNanos { }
            runCatching { slot.requestFocus() }
        }
        was[0] = startFirst
    }
}

/**
 * Buttons side by side at equal widths, all as tall as the tallest, so a label that wraps in a translation doesn't leave
 * its neighbour shorter. [content] gets each button's width and height modifier.
 */
@Composable
private fun SameRow(content: @Composable RowScope.(Modifier) -> Unit) =
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(FocusGap)) { content(Modifier.weight(1f).fillMaxHeight()) }

/** A button drawn filled or outlined; one control either way, so its focus survives the change. */
@Composable
fun BlockButton(text: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) = Button(
    onClick, modifier, enabled = enabled,
    colors = if (filled) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors(),
    border = if (filled) null else ButtonDefaults.outlinedButtonBorder(enabled),
) { Text(text, textAlign = TextAlign.Center) }

/** Other round…: all six, each with its line; B closes the list. */
@Composable
private fun OtherRounds(onPick: (GhostKind) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val lines = stringArrayResource(R.array.ghost_kind_line)
    val first = remember { FocusRequester() }
    GhostKind.entries.forEachIndexed { i, k ->
        OutlinedButton({ onPick(k) }, Modifier.control().fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier)) {
            Text(lines[i], Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        first.placeFocus()
    }
}

/**
 * The newest round's headline: whether something touched the screen, the line under it when nothing did, and when a
 * service was on, the warning (unless [warn] is off: the services list says it). The map and the touch lines come in
 * [ResultDetail].
 */
@Composable
private fun ResultHead(r: GhostRound, endNames: List<String>?, warn: Boolean) {
    val res = remember(r) { GhostRead.read(r) }
    val len = stringResource(if (r.long) R.string.ghost_len_long else R.string.ghost_len_round)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (res.verdict) {
        GhostVerdict.NOTHING -> {
            // Not the green check: no touches in one round is not "all good".
            IconLine(Icons.Outlined.Info, muted, bold(stringResource(R.string.ghost_res_none, len)))
            // After a 10 minute run, not "record for 10 minutes" again.
            Muted(stringResource(if (r.long) R.string.ghost_res_none_detail_long else R.string.ghost_res_none_detail))
        }
        GhostVerdict.TOO_FEW -> IconLine(Icons.Outlined.Info, muted, bold(pluralStringResource(R.plurals.ghost_res_few, res.touches, res.touches, len), stringResource(R.string.ghost_res_few_tail)))
        GhostVerdict.SEEN -> IconLine(Icons.Rounded.WarningAmber, WarnColor, bold(stringResource(R.string.ghost_res_seen, res.touches, len)))
        GhostVerdict.STOPPED -> Unit
    }
    if (r.badRound4 && warn) {
        // The names read at this round's end, kept in memory; after a restart the line goes without them.
        val names = endNames.orEmpty().joinToString(", ")
        WarnLine(
            if (names.isEmpty()) stringResource(R.string.ghost_bad_plain, r.kind.ordinal + 1)
            else stringResource(R.string.ghost_bad, r.kind.ordinal + 1, names),
        )
    }
}

/** Whether the touchscreen itself reported the round's touches, or why it wasn't checked; null for a round before the check, or with no touches. */
@Composable
private fun panelLine(r: GhostRound): AnnotatedString? {
    if (r.screen == null && r.notChecked == null) return null
    val seen = r.screen.orEmpty()
    val n = seen.count { it }
    return when (TouchSignal.line(r.notChecked, seen)) {
        TouchSignal.Line.ALL_SEEN -> bold(stringResource(R.string.ghost_panel_all, seen.size))
        TouchSignal.Line.NONE_SEEN -> bold(stringResource(R.string.ghost_panel_none, seen.size), stringResource(R.string.ghost_panel_none_tail))
        TouchSignal.Line.MIXED -> bold(stringResource(R.string.ghost_panel_mixed, n, seen.size), stringResource(R.string.ghost_panel_mixed_tail, seen.size - n))
        TouchSignal.Line.NO_ROOT -> bold(stringResource(R.string.ghost_panel_noroot), stringResource(R.string.ghost_panel_noroot_tail))
        TouchSignal.Line.NOT_READ -> bold(stringResource(R.string.ghost_panel_failed), stringResource(R.string.ghost_panel_failed_tail))
        TouchSignal.Line.SKIPPED -> bold(stringResource(R.string.ghost_panel_skipped), stringResource(R.string.ghost_panel_skipped_tail))
        null -> null
    }
}

/** The newest round's map with its touch or pattern lines, and in round 2 when the taps covered too much, that line. */
@Composable
private fun ResultDetail(r: GhostRound) {
    val res = remember(r) { GhostRead.read(r) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (res.verdict) {
        GhostVerdict.TOO_FEW -> {
            val spots = stringArrayResource(R.array.ghost_spot)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { MiniMap(r); MapLegend(r) }
                Column(Modifier.weight(1f)) {
                    r.touches.forEach { c ->
                        Text(stringResource(R.string.ghost_touch_line, clock(c.atMs), spots[spotIndex(GhostRead.spot(c.x, c.y, r.widthDp, r.heightDp))], c.ms), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (res.singles) Text(stringResource(R.string.ghost_singles), style = MaterialTheme.typography.bodyMedium, color = muted)
                }
            }
        }
        GhostVerdict.SEEN -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { MiniMap(r); MapLegend(r) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(patternLine(res), style = MaterialTheme.typography.bodyMedium)
                if (res.backSwipes > 0) Text(pluralStringResource(R.plurals.ghost_back, res.backSwipes, res.backSwipes), style = MaterialTheme.typography.bodyMedium)
                if (res.swaps > 0) Text(pluralStringResource(R.plurals.ghost_swap, res.swaps, res.swaps), style = MaterialTheme.typography.bodyMedium)
            }
        }
        else -> Unit
    }
    res.fewTaps?.let { Text(stringResource(R.string.ghost_few_taps, it), style = MaterialTheme.typography.bodyMedium) }
    if (res.tooOften) Text(stringResource(R.string.ghost_too_often, res.coverPct ?: 0), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun patternLine(res: GhostResult): String {
    val others = res.gestures > 0
    val spots = stringArrayResource(R.array.ghost_spot)
    return when (val p = res.pattern) {
        is GhostPattern.SameSpot -> stringResource(if (others) R.string.ghost_pat_spot_others else R.string.ghost_pat_spot, p.matching, p.of, spots[spotIndex(p.spot)])
        is GhostPattern.AfterTopTap -> stringResource(
            if (others) R.string.ghost_pat_tap_others else R.string.ghost_pat_tap, p.matching, p.of, p.coverPct, maxOf(1, (100.0 / maxOf(1, p.coverPct)).roundToInt()),
        )
        is GhostPattern.NearEdges -> stringResource(if (others) R.string.ghost_pat_edges_others else R.string.ghost_pat_edges, p.matching, p.of)
        is GhostPattern.None -> stringResource(if (others) R.string.ghost_pat_none_others else R.string.ghost_pat_none)
        null -> ""
    }
}

/** Index into `ghost_spot`: the four edges, then the thirds, row by row from the top left. */
private fun spotIndex(s: Spot) = s.edge?.ordinal ?: (4 + s.down.ordinal * 3 + s.across.ordinal)

/** The bottom screen at a quarter: the edge strips shaded, each touch a dot. */
@Composable
private fun MiniMap(r: GhostRound) {
    val w = 180.dp
    val h = w * (r.heightDp / r.widthDp.coerceAtLeast(1f))
    val dot = MaterialTheme.colorScheme.onSurface
    val edge = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.size(w, h).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0C0D0F)).border(1.dp, edge, RoundedCornerShape(8.dp))) {
        val k = size.width / r.widthDp.coerceAtLeast(1f)
        val strip = GhostRules.EDGE_DP * k
        drawRect(Color(0xFF1A1B1F), Offset.Zero, Size(strip, size.height))
        drawRect(Color(0xFF1A1B1F), Offset(size.width - strip, 0f), Size(strip, size.height))
        // By shape: a filled dot seen by the touchscreen (and every touch when it wasn't checked), a ring only by Android.
        val marks = TouchSignal.marks(r.screen, r.touches.size)
        r.touches.forEachIndexed { i, c ->
            if (marks[i] == TouchSignal.Mark.ONLY_ANDROID) drawCircle(dot, 4.dp.toPx(), Offset(c.x * k, c.y * k), style = Stroke(1.5.dp.toPx()))
            else drawCircle(dot, 4.dp.toPx(), Offset(c.x * k, c.y * k))
        }
    }
}

/** Under a checked round's map: what the two marks mean. */
@Composable
private fun MapLegend(r: GhostRound) {
    if (r.screen.isNullOrEmpty()) return
    Muted("● " + stringResource(R.string.ghost_legend_panel) + "   ○ " + stringResource(R.string.ghost_legend_android))
}

@Composable
private fun RoundsTable(rounds: List<GhostRound>) {
    // Power wide enough for "Charging 30 °C" on one line in every language; the last column has room to give.
    val weights = listOf(150f, 150f, 80f, 80f, 265f)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val tableNames = stringArrayResource(R.array.ghost_kind_table)
    @Composable
    fun Line(cells: List<String>, head: Boolean) {
        Row(Modifier.fillMaxWidth()) {
            cells.forEachIndexed { i, text ->
                Text(
                    text, Modifier.weight(weights[i]).padding(top = if (head) 6.dp else 8.dp, bottom = if (head) 6.dp else 8.dp, end = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = if (head || i == 1) muted else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(if (head) MaterialTheme.colorScheme.outlineVariant else Color(0xFF2A2B30)))
    }
    Column(Modifier.fillMaxWidth()) {
        Line(listOf(R.string.ghost_col_round, R.string.ghost_col_power, R.string.ghost_col_touches, R.string.ghost_col_panel, R.string.ghost_col_look).map { stringResource(it) }, head = true)
        rounds.takeLast(6).forEach { r ->
            var name = stringResource(R.string.ghost_table_name, r.kind.ordinal + 1, tableNames[r.kind.ordinal])
            if (r.servicesAsked && r.kind == GhostKind.TOP_ONLY) name = stringResource(R.string.ghost_table_asked, name)
            if (r.long) name = stringResource(R.string.ghost_table_long, name)
            val pow = stringResource(if (r.powerStart.charging) R.string.ghost_pow_charging else R.string.ghost_pow_battery)
            val power = r.powerStart.tempC?.let { stringResource(R.string.ghost_pow_temp, pow, it.roundToInt()) } ?: pow
            Line(listOf(name, power, r.touches.size.toString(), TouchSignal.screen(r.screen), look(r)), head = false)
        }
    }
}

/** The table's "What it looks like". */
@Composable
private fun look(r: GhostRound): String {
    val res = remember(r) { GhostRead.read(r) }
    val spots = stringArrayResource(R.array.ghost_spot)
    val text = when {
        res.fewTaps != null -> stringResource(R.string.ghost_look_few_taps)
        res.tooOften -> stringResource(R.string.ghost_look_often)
        res.verdict == GhostVerdict.NOTHING -> stringResource(R.string.ghost_look_nothing)
        res.verdict == GhostVerdict.TOO_FEW -> stringResource(R.string.ghost_look_few)
        else -> when (val p = res.pattern) {
            is GhostPattern.SameSpot -> stringResource(R.string.ghost_look_spot, spots[spotIndex(p.spot)], p.matching)
            is GhostPattern.AfterTopTap -> stringResource(R.string.ghost_look_tap, p.matching)
            is GhostPattern.NearEdges -> stringResource(R.string.ghost_look_edges, p.matching)
            else -> res.afterTaps?.takeIf { it > 0 }?.let { stringResource(R.string.ghost_look_none_taps, it) } ?: stringResource(R.string.ghost_look_none)
        }
    }
    return if (r.badRound4) stringResource(R.string.ghost_look_bad, text) else text
}

/**
 * Under the table, right after a change: the touches went away (one clean round can be luck: put it back first), came
 * back, or stayed (that change alone doesn't explain them).
 */
@Composable
private fun compareLine(rounds: List<GhostRound>, f: GhostSoFar): String? {
    val last = rounds.lastIndex
    if (last < 0) return null
    f.maybe.firstOrNull { last in it.from }?.let { m ->
        val with = rounds[m.from[0]].touches.size
        return when (m.factor) {
            GhostFactor.CHARGER -> m.back?.let { stringResource(R.string.ghost_cmp_charger_back, it) } ?: stringResource(R.string.ghost_cmp_charger_gone, with)
            GhostFactor.SERVICES -> m.back?.let { stringResource(R.string.ghost_cmp_services_back, it) } ?: stringResource(R.string.ghost_cmp_services_gone, with)
            GhostFactor.MOISTURE -> stringResource(R.string.ghost_cmp_clean_gone, with)
            GhostFactor.PROTECTOR -> stringResource(R.string.ghost_cmp_protector_gone)
            GhostFactor.HANDS -> null
        }
    }
    val r = rounds[last]
    val n = r.touches.size
    if (n <= GhostRules.TOO_FEW_MAX) return null
    return when {
        r.kind == GhostKind.NO_CHARGER && r.unplugged -> stringResource(R.string.ghost_cmp_charger_still, n)
        r.kind == GhostKind.SERVICES_OFF && r.servicesOff -> stringResource(R.string.ghost_cmp_services_still, n)
        r.kind == GhostKind.CLEAN_DRY -> stringResource(R.string.ghost_cmp_clean_still, n)
        r.kind == GhostKind.NO_PROTECTOR -> stringResource(R.string.ghost_cmp_protector_still, n)
        else -> null
    }
}

/** So far: what was seen, what is ruled out, what may matter (only when something does), and the one next step. */
@Composable
private fun SoFar(rounds: List<GhostRound>, f: GhostSoFar) {
    Strong(stringResource(R.string.ghost_sofar))
    val seenKind = f.seenKind
    val seen = if (f.seenTouches > 0 && seenKind != null) pluralStringResource(R.plurals.ghost_seen, f.seenTouches, f.seenTouches, seenKind.ordinal + 1)
    else pluralStringResource(R.plurals.ghost_seen_none, f.rounds, f.rounds, f.minutes)
    val outs = stringArrayResource(R.array.ghost_out)
    val out = if (f.ruledOut.isEmpty()) stringResource(R.string.ghost_out_none) else f.ruledOut.joinToString("; ") { outs[it.ordinal] } + "."
    val maybe = f.maybe.map { maybeText(it, rounds) }
    Bullet(stringResource(R.string.ghost_seen_label), seen)
    Bullet(stringResource(R.string.ghost_out_label), out)
    if (maybe.isNotEmpty()) Bullet(stringResource(R.string.ghost_maybe_label), maybe.joinToString("; "))
    Bullet(stringResource(R.string.ghost_next_label), nextText(f))
}

@Composable
private fun maybeText(m: GhostMaybe, rounds: List<GhostRound>): String = when (m.factor) {
    GhostFactor.CHARGER -> m.back?.let { stringResource(R.string.ghost_maybe_charger_back, it) } ?: stringResource(R.string.ghost_maybe_charger_gone)
    GhostFactor.SERVICES -> m.back?.let { stringResource(R.string.ghost_maybe_services_back, it) }
        ?: if (m.from.getOrNull(1)?.let { rounds.getOrNull(it)?.kind } == GhostKind.TOP_ONLY) stringResource(R.string.ghost_maybe_services_gone_tap)
        else stringResource(R.string.ghost_maybe_services_gone)
    GhostFactor.MOISTURE -> stringResource(R.string.ghost_maybe_clean)
    GhostFactor.PROTECTOR -> stringResource(R.string.ghost_maybe_protector)
    GhostFactor.HANDS -> ""
}

@Composable
private fun nextText(f: GhostSoFar): String = when (f.step.next) {
    GhostNext.ROUND_1 -> stringResource(R.string.ghost_next_round1)
    GhostNext.ROUND_2 -> stringResource(R.string.ghost_next_round2)
    GhostNext.ROUND_2_AGAIN -> stringResource(R.string.ghost_next_round2_again)
    GhostNext.NOTHING_SHORT -> stringResource(R.string.ghost_next_nothing_short, f.step.minutes)
    GhostNext.NOTHING_LONG -> stringResource(R.string.ghost_next_nothing_long, f.step.minutes)
    GhostNext.TOO_FEW_SHORT -> stringResource(R.string.ghost_next_few_short)
    GhostNext.TOO_FEW_LONG -> stringResource(R.string.ghost_next_few_long)
    GhostNext.ROUND_2_NO_SERVICES -> stringResource(R.string.ghost_next_round2_services)
    GhostNext.ONLY_WHILE_TAPPING -> stringResource(R.string.ghost_next_only_tapping)
    GhostNext.CHARGER_BACK_IN -> stringResource(R.string.ghost_next_charger_back)
    GhostNext.SERVICES_BACK_ON -> stringResource(R.string.ghost_next_services_back)
    GhostNext.OTHER_CHARGER -> stringResource(R.string.ghost_next_other_charger)
    GhostNext.FIND_THE_APP -> stringResource(R.string.ghost_next_find_app)
    GhostNext.CLEAN_GONE -> stringResource(R.string.ghost_next_clean_gone)
    GhostNext.PROTECTOR_GONE -> stringResource(R.string.ghost_next_protector_gone)
    GhostNext.QUIET -> stringResource(R.string.ghost_next_quiet, f.step.before)
    GhostNext.NO_CHARGER -> stringResource(R.string.ghost_next_no_charger)
    GhostNext.ROUND_4 -> stringResource(R.string.ghost_next_round4)
    GhostNext.ROUND_4_AGAIN -> stringResource(R.string.ghost_next_round4_again)
    GhostNext.CLEAN_DRY -> stringResource(R.string.ghost_next_clean)
    GhostNext.NO_PROTECTOR -> stringResource(R.string.ghost_next_protector)
    GhostNext.SUPPORT -> stringResource(R.string.ghost_next_support)
    GhostNext.AGAIN -> stringResource(R.string.ghost_next_again)
}

// ---------------------------------------------------------------- small pieces

/** The bottom screen on or off, followed while the card is shown: the block on Start goes as soon as it is back on. */
@Composable
private fun rememberBottomOn(vm: HomeViewModel): Boolean {
    val context = LocalContext.current
    var on by remember { mutableStateOf(vm.bottomOn()) }
    DisposableEffect(context) {
        val dm = context.getSystemService(DisplayManager::class.java)
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) { on = vm.bottomOn() }
            override fun onDisplayRemoved(displayId: Int) { on = vm.bottomOn() }
            override fun onDisplayChanged(displayId: Int) { on = vm.bottomOn() }
        }
        dm.registerDisplayListener(l, Handler(Looper.getMainLooper()))
        onDispose { dm.unregisterDisplayListener(l) }
    }
    return on
}

/** The charge state, followed while the card is shown: round 3's Start waits for the charger to come out. */
@Composable
private fun rememberCharging(): Boolean {
    val context = LocalContext.current
    var charging by remember { mutableStateOf(ghostPower(context).charging) }
    DisposableEffect(context) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
        }
        ContextCompat.registerReceiver(context, r, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(r) }
    }
    return charging
}

private fun bold(head: String, tail: String? = null) = buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(head) }
    if (!tail.isNullOrEmpty()) {
        append(" ")
        append(tail)
    }
}

@Composable
private fun IconLine(icon: ImageVector, tint: Color, text: AnnotatedString, color: Color = MaterialTheme.colorScheme.onSurface) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.padding(top = 1.dp).size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

@Composable
private fun Bullet(label: String, text: String) = Text(
    buildAnnotatedString {
        append("• ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(label) }
        append(" ")
        append(text)
    },
    style = MaterialTheme.typography.bodyLarge,
)

@Composable
private fun Strong(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)

@Composable
private fun Muted(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
