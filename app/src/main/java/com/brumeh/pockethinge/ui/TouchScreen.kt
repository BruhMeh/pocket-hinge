@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.brumeh.pockethinge.ui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.touch.CheckVerdict
import com.brumeh.pockethinge.touch.EdgeBack
import com.brumeh.pockethinge.touch.ToolVerdict
import com.brumeh.pockethinge.touch.TouchTest
import com.brumeh.pockethinge.touch.LockRoute
import com.brumeh.pockethinge.touch.TopRefresh

/** Touch doctor: the tests (Check, Accuracy, Ghost recorder), the bottom touch lock, and the fixes. */
@Composable
fun TouchScreen(vm: HomeViewModel) {
    // A test window must not stay on the bottom screen once Hinge's page is gone.
    DisposableEffect(Unit) { onDispose { vm.stopTest() } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { vm.stopTest() }
    // The Ghost recorder's Lock bottom touch moves focus to the lock card's button.
    val lock = rememberConfirm()
    val st by vm.state.collectAsStateWithLifecycle()
    if (st.reportOpen && st.reportWhole) { WholeReport(vm, st); return }
    Page(R.string.nav_touch, vm) {
        CheckCard(vm)
        AccuracyCard(vm)
        GhostCard(vm, lock.origin)
        LockCard(vm, lock)
        FixesCard(vm)
    }
}

/**
 * Lasting fixes, each with its state first and its own undo: the top's refresh rate (the bottom is
 * composed on the top's vsync) and the edge-Back strip. Without shell, disabled with the reason above.
 */
@Composable
private fun FixesCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val shell = s.backends.hasShell
    SectionCard(stringResource(R.string.touch_fixes)) {
        if (s.backends.checked && !shell) WarnLine(stringResource(R.string.need_shell))
        if (s.fixFailed) WarnLine(stringResource(R.string.fix_failed))

        Label(stringResource(R.string.fix_refresh_title))
        // Follows a change made while the card is shown (Pocket Nuts' pin, its release, the shell).
        val resolver = LocalContext.current.contentResolver
        DisposableEffect(resolver) {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = vm.refreshRateChanged()
            }
            TopRefresh.KEYS.forEach { resolver.registerContentObserver(Settings.System.getUriFor(it), false, observer) }
            onDispose { resolver.unregisterContentObserver(observer) }
        }
        val refresh = s.topRefresh?.let { TopRefresh.of(it) }
        when {
            // Nuts' pin is the reason for the rate: no "below 120 Hz" nudge, nothing to set or undo meanwhile.
            s.refreshHeld -> Desc(stringResource(R.string.fix_refresh_held))
            refresh != null -> Desc(stringResource(if (refresh.fast) R.string.fix_refresh_fast_desc else R.string.fix_refresh_slow_desc))
        }
        // Set and Undo take turns in one place: focus stays there when one replaces the other.
        val action = remember { FocusRequester() }
        val actionFocused = remember { booleanArrayOf(false) }
        val m = Modifier.control().focusRequester(action).onFocusChanged { actionFocused[0] = it.isFocused }
        when {
            s.refreshHeld -> Unit
            s.refreshChanged -> OutlinedButton(onClick = vm::undoTopRefresh, enabled = shell, modifier = m) {
                Text(stringResource(R.string.fix_undo))
            }
            refresh != null && !refresh.fast -> Button(onClick = vm::setTopFast, enabled = shell, modifier = m) {
                Text(stringResource(R.string.fix_refresh_set))
            }
        }
        LaunchedEffect(s.refreshChanged) { if (actionFocused[0]) action.focusAfterSwap() }
        StackGap()

        Label(stringResource(R.string.fix_edge_title))
        Desc(stringResource(R.string.fix_edge_desc))
        val edge = s.edgeBack?.let { EdgeBack.of(it) }
        ChoiceChips(
            listOf(
                EdgeBack.NORMAL to stringResource(R.string.fix_edge_normal),
                EdgeBack.NARROW to stringResource(R.string.fix_edge_narrow),
                EdgeBack.OFF to stringResource(R.string.fix_edge_off),
            ),
            selected = edge,
            onSelect = vm::setEdgeBack,
            enabled = shell,
        )
        if (edge == EdgeBack.OFF) {
            StackGap()
            Desc(stringResource(R.string.fix_edge_off_desc))
        }
    }
}

/**
 * Lock bottom touch: what it stops (all of it with root; taps but not edge Back without), a confirm
 * in place that names the ways back, then Unlock in the same place.
 */
@Composable
private fun LockCard(vm: HomeViewModel, confirm: Confirm) {
    val s by vm.state.collectAsStateWithLifecycle()
    val locked by vm.touchLocked.collectAsStateWithLifecycle()
    // Locked from this card's confirm or unlocked with its Unlock: once that has taken, focus goes to the button now in
    // the same place (Unlock, or Lock bottom touch), not to whatever Compose picks after the old one left.
    val changedHere = remember { booleanArrayOf(false) }
    LaunchedEffect(locked) {
        if (changedHere[0]) {
            changedHere[0] = false
            withFrameNanos { }
            confirm.origin.focusAfterSwap(confirm.originView)
        }
    }
    SectionCard(stringResource(R.string.lock_title)) {
        if (locked != LockRoute.NONE) {
            Text(stringResource(R.string.lock_on), style = MaterialTheme.typography.bodyLarge)
            Button(onClick = { changedHere[0] = true; vm.unlockTouch() }, modifier = Modifier.control().focusRequester(confirm.origin).bringIntoViewRequester(confirm.originView)) { Text(stringResource(R.string.lock_unlock)) }
            return@SectionCard
        }
        val route = if (s.backends.checked) vm.lockRoute() else LockRoute.NONE
        when (route) {
            LockRoute.ROOT -> Desc(stringResource(R.string.lock_desc_root))
            LockRoute.OVERLAY -> Desc(stringResource(R.string.lock_desc_overlay))
            LockRoute.NONE -> if (s.backends.checked) WarnLine(stringResource(R.string.lock_none))
        }
        if (confirm.open) {
            ConfirmBlock(
                confirm,
                ask = stringResource(R.string.lock_ask),
                detail = stringResource(R.string.lock_detail),
                action = stringResource(R.string.lock_confirm),
                onConfirm = { changedHere[0] = true; vm.lockTouch() },
            )
        } else {
            ConfirmTrigger(confirm, stringResource(R.string.lock_do), enabled = route != LockRoute.NONE)
        }
    }
}

/**
 * A test card's controls: Start, or while this test runs on the bottom, the line saying so and Stop
 * (focused: the pad stays on the top screen). Other tests' Start is disabled meanwhile.
 */
@Composable
private fun TestControls(vm: HomeViewModel, test: TouchTest, card: BringIntoViewRequester) {
    val s by vm.state.collectAsStateWithLifecycle()
    val slot = rememberTestSlot(vm, test, card)
    val running = s.testing == test
    if (running) {
        Text(stringResource(R.string.test_running), style = MaterialTheme.typography.bodyLarge)
        RunningStop(slot, vm::stopTest)
        Button(onClick = vm::stopTest, modifier = Modifier.control().focusRequester(slot)) { Text(stringResource(R.string.test_stop)) }
    } else {
        OutlinedButton(onClick = { vm.startTest(test) }, enabled = s.testing == null, modifier = Modifier.control().focusRequester(slot)) {
            Text(stringResource(R.string.test_start))
        }
    }
}

/**
 * The place a test's Start and Stop take turns in: focus goes there when [test] starts and comes back when it ends, and
 * then the whole card, its result included, comes into view.
 */
@Composable
internal fun rememberTestSlot(
    vm: HomeViewModel,
    test: TouchTest,
    card: BringIntoViewRequester,
    /** Brought into view after [card]: when the card is taller than the page, the focused control stays whole. */
    control: BringIntoViewRequester? = null,
    /** Takes the focus when nothing holds the slot (every control of the card disabled). */
    fallback: FocusRequester? = null,
): FocusRequester {
    val s by vm.state.collectAsStateWithLifecycle()
    val slot = remember { FocusRequester() }
    val ranHere = remember { booleanArrayOf(false) }
    val running = s.testing == test
    LaunchedEffect(running) {
        withFrameNanos { }
        if (running) {
            ranHere[0] = true
            runCatching { slot.requestFocus() }
        } else if (ranHere[0]) {
            ranHere[0] = false
            if (runCatching { slot.requestFocus() }.isFailure) fallback?.let { runCatching { it.requestFocus() } }
            withFrameNanos { }
            bringIntoViewSettled(card, control)
        }
    }
    return slot
}

@Composable
internal fun TestNeeds(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    if (s.testFailed) WarnLine(stringResource(R.string.test_none))
}

/** Check: about 30 s of targets; how fast taps arrive, which the panel misses, and the top's rate. */
@Composable
private fun CheckCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val card = remember { BringIntoViewRequester() }
    SectionCard(stringResource(R.string.check_title), Modifier.bringIntoViewRequester(card)) {
        Desc(stringResource(R.string.check_desc))
        s.check?.let { r ->
            Text(
                when (r.verdict) {
                    CheckVerdict.GOOD -> listOfNotNull(
                        stringResource(R.string.check_good, r.medianMs, r.total - r.missed, r.total),
                        // Below 120 Hz: a note, and where to change it when that button is on the page (not while Nuts holds the rate).
                        if (!r.topFast) stringResource(R.string.check_slow_top) else null,
                        if (!r.topFast && !s.refreshHeld && !s.refreshChanged) stringResource(R.string.check_slow_top_set) else null,
                    ).joinToString(" ")
                    CheckVerdict.MISSED -> stringResource(R.string.check_missed, r.missed, r.total)
                    CheckVerdict.SLOW_DELIVERY -> stringResource(R.string.check_slow_delivery, r.medianMs)
                },
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        TestNeeds(vm)
        TestControls(vm, TouchTest.CHECK, card)
    }
}

/** Accuracy per tool: 9 targets with one tool; how far off taps land and which the panel doesn't see. */
@Composable
private fun AccuracyCard(vm: HomeViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val names = mapOf(Tool.FINGER to stringResource(R.string.tool_finger), Tool.STYLUS to stringResource(R.string.tool_stylus))
    val card = remember { BringIntoViewRequester() }
    SectionCard(stringResource(R.string.acc_title), Modifier.bringIntoViewRequester(card)) {
        Desc(stringResource(R.string.acc_desc))
        ChoiceChips(names.toList(), selected = s.tool, onSelect = vm::setTool, enabled = s.testing == null)
        s.accuracy.forEach { (tool, r) ->
            Text(
                stringResource(R.string.acc_line, names.getValue(tool), String.format(java.util.Locale.getDefault(), "%.1f", r.meanMm), r.total - r.missed, r.total) + " " +
                    stringResource(
                        when (r.verdict) {
                            ToolVerdict.GOOD -> R.string.acc_good
                            ToolVerdict.MISSES -> R.string.acc_misses
                            ToolVerdict.IMPRECISE -> R.string.acc_imprecise
                        },
                    ),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        TestControls(vm, TouchTest.ACCURACY, card)
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
