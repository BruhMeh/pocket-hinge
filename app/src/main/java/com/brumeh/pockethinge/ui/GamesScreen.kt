@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.brumeh.pockethinge.ui

import androidx.compose.foundation.layout.padding
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.apps.GameRules
import com.brumeh.pockethinge.apps.OpensOn
import com.brumeh.pockethinge.apps.Placement

/** Games: the apps seen on the top screen, newest first, each with the screen it opens on. */
@Composable
fun GamesScreen(vm: HomeViewModel) {
    val all by vm.games.collectAsStateWithLifecycle()
    // Sorted once when the section opens (newest first); apps seen while it is open go at the end.
    val frozen = remember { all.map { it.pkg } }
    val list = GameRules.keepOrder(frozen, all) { it.pkg }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++; vm.refreshGame() }
    val emu by vm.emuGames.collectAsStateWithLifecycle()
    val now by vm.currentGame.collectAsStateWithLifecycle()
    Page(R.string.nav_games, vm) {
        val helperOn = remember(tick) { vm.helperOn() }
        if (!helperOn) SectionCard(stringResource(R.string.helper_title)) { HelperRow(vm, onChanged = { tick++ }) }
        if (emu.isNotEmpty()) Label(stringResource(R.string.comp_emu_title))
        if (remember(tick) { !vm.canFindGames() }) SectionCard(stringResource(R.string.comp_find_title)) { SourceRows(vm) }
        emu.forEach { g ->
            SectionCard(g.name) {
                val emulator = remember(g.pkg) { vm.gameLabel(g.pkg) }
                Desc(stringResource(if (now?.key == g.key) R.string.comp_in_now else R.string.comp_in, emulator))
                CompanionBlock(vm, g.key, g.name)
            }
        }
        if (emu.isNotEmpty()) Label(stringResource(R.string.comp_apps_title))
        if (list.isEmpty()) Desc(stringResource(R.string.games_empty))
        list.forEach { e ->
            val name = remember(e.pkg) { vm.gameLabel(e.pkg) }
            SectionCard(name) {
                Desc(stringResource(R.string.games_opens_on))
                ChoiceChips(
                    listOf(
                        OpensOn.TOP to stringResource(R.string.opens_top),
                        OpensOn.BOTTOM to stringResource(R.string.opens_bottom),
                        null to stringResource(R.string.opens_unset),
                    ),
                    selected = e.rule,
                    onSelect = { vm.setOpensOn(e.pkg, it) },
                )
                StackGap()
                if (Placement.reopensOnMove(e.pkg)) Desc(stringResource(R.string.games_reopen_note))
                val confirm = rememberConfirm()
                if (confirm.open) {
                    ConfirmBlock(
                        confirm,
                        ask = stringResource(R.string.close_ask, name),
                        detail = stringResource(R.string.close_detail, name),
                        action = stringResource(R.string.swap_reopen_do),
                        onConfirm = { vm.openGame(e.pkg) },
                        keep = stringResource(R.string.keep),
                    )
                } else {
                    OutlinedButton(
                        onClick = { vm.checkOpen(e.pkg) { ends -> if (ends) confirm.ask() else vm.openGame(e.pkg) } },
                        modifier = Modifier.control().focusRequester(confirm.origin),
                    ) { Text(stringResource(R.string.games_open)) }
                    androidx.compose.runtime.LaunchedEffect(Unit) { if (confirm.refocus) { confirm.refocus = false; runCatching { confirm.origin.requestFocus() } } }
                }
                ProfileRows(vm, e.pkg)
                CompanionBlock(vm, com.brumeh.pockethinge.companion.Companion.APP + e.pkg, name)
            }
        }
    }
}

/**
 * The extra permissions, each with what it unlocks: the Hinge helper (after the prominent disclosure)
 * and showing over other apps. In onboarding's Extras step and in Settings. [first] goes on the first
 * missing one's button, for the step's first focus.
 */
@Composable
fun ExtrasRows(vm: HomeViewModel, first: FocusRequester? = null) {
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val helperOn = remember(tick) { vm.helperOn() }
    Label(stringResource(R.string.helper_title))
    HelperRow(vm, onChanged = { tick++ }, focus = first?.takeIf { !helperOn })
    StackGap()
    Label(stringResource(R.string.overlay_title))
    OverlayRow(vm, focus = first?.takeIf { helperOn })
}

/** The helper's state, or Turn on… → the disclosure in place → Agree and turn on / Not now. */
@Composable
private fun HelperRow(vm: HomeViewModel, onChanged: () -> Unit, focus: FocusRequester? = null) {
    var asking by remember { mutableStateOf(false) }
    val on = vm.helperOn()
    Desc(stringResource(R.string.helper_unlocks))
    when {
        on -> StatusLine(true, stringResource(R.string.helper_on_line))
        asking -> HelperDisclosure(vm) { asking = false; onChanged() }
        else -> OutlinedButton(
            onClick = { asking = true },
            modifier = Modifier.control().let { m -> focus?.let { m.focusRequester(it) } ?: m },
        ) { Text(stringResource(R.string.helper_turn_on)) }
    }
}

/**
 * Google's prominent disclosure, in place: what the helper reads and what it doesn't, then Agree and
 * turn on (Android's own screen when Hinge can't do it) / Not now. [onDone] runs after either.
 * [takeFocus]: Agree takes focus, for the pad; not after a tap, where the page's first focus would
 * scroll it back to its top.
 */
@Composable
internal fun HelperDisclosure(vm: HomeViewModel, takeFocus: Boolean = true, onDone: () -> Unit) {
    val context = LocalContext.current
    val agree = remember { FocusRequester() }
    // The whole block in view, title included: a zero-size marker below the buttons scrolled Home to its top.
    val block = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.foundation.layout.Column(
        Modifier.bringIntoViewRequester(block),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.helper_disclosure_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.helper_disclosure), style = MaterialTheme.typography.bodyMedium)
        ButtonGroup {
            Button(
                onClick = {
                    vm.turnOnHelper { ok ->
                        if (!ok) runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        onDone()
                    }
                },
                modifier = Modifier.control().weight(1f).focusRequester(agree),
            ) { Text(stringResource(R.string.helper_agree)) }
            OutlinedButton(onClick = onDone, modifier = Modifier.control().weight(1f)) { Text(stringResource(R.string.helper_not_now)) }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (takeFocus) runCatching { agree.requestFocus() }
        androidx.compose.runtime.withFrameNanos { }
        block.bringIntoView()
    }
}

@Composable
private fun OverlayRow(vm: HomeViewModel, focus: FocusRequester? = null) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val allowed = remember(tick) { Settings.canDrawOverlays(context) }
    Desc(stringResource(R.string.overlay_unlocks))
    if (allowed) {
        StatusLine(true, stringResource(R.string.overlay_on_line))
    } else {
        OutlinedButton(
            onClick = {
                vm.allowOverlay { ok ->
                    if (!ok) runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                    tick++
                }
            },
            modifier = Modifier.control().let { m -> focus?.let { m.focusRequester(it) } ?: m },
        ) { Text(stringResource(R.string.overlay_allow)) }
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Desc(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

/**
 * Without Shizuku or root: one folder grant per source, asked here with the reason. Each row says
 * whether its file is there, since the picker lets the user choose any folder.
 */
@Composable
private fun SourceRows(vm: HomeViewModel) {
    val grants by vm.gameGrants.collectAsStateWithLifecycle()
    var asked by remember { mutableStateOf<com.brumeh.pockethinge.companion.Source?>(null) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> val s = asked; if (uri != null && s != null) vm.grantSource(s, uri) }
    Desc(stringResource(R.string.comp_find_why))
    listOf(
        com.brumeh.pockethinge.companion.Source.ESDE to "ES-DE",
        com.brumeh.pockethinge.companion.Source.COCOON to "Cocoon",
        com.brumeh.pockethinge.companion.Source.RETROARCH to "RetroArch",
    ).forEach { (src, label) ->
        Label(label)
        val granted = grants[src] != null
        if (granted) {
            val found = remember(grants) { vm.sourceFound(src) }
            StatusLine(found, stringResource(if (found) R.string.comp_src_ok else R.string.comp_src_missing, src.file))
        }
        OutlinedButton(
            onClick = { asked = src; runCatching { pick.launch(null) } },
            modifier = Modifier.control(),
        ) { Text(stringResource(if (granted) R.string.comp_src_change else R.string.comp_src_pick, label)) }
    }
}

/**
 * The app's screen profile: set while it is in front on the top screen, put back when it leaves.
 * Rows that need the shell are disabled without it; a dual-screen emulator keeps its bottom screen.
 */
@Composable
private fun ProfileRows(vm: HomeViewModel, pkg: String) {
    var p by remember(pkg) { mutableStateOf(vm.profile(pkg)) }
    fun save(n: com.brumeh.pockethinge.apps.Profile) { p = n; vm.setProfile(pkg, n) }
    val shell = remember { vm.canFindGames() }
    val unset = stringResource(R.string.opens_unset)
    // Under Open app (or its confirm's buttons).
    StackGap()
    Label(stringResource(R.string.prof_title))
    Desc(stringResource(if (shell) R.string.prof_desc else R.string.prof_needs_shell))
    Desc(stringResource(R.string.prof_controller))
    ChoiceChips(
        listOf(
            com.brumeh.pockethinge.input.PadScreen.TOP to stringResource(R.string.ctl_top),
            com.brumeh.pockethinge.input.PadScreen.FOLLOW to stringResource(R.string.ctl_follow),
            null to unset,
        ),
        selected = p.controller,
        onSelect = { save(p.copy(controller = it)) },
        enabled = shell,
    )
    StackGap()
    Desc(stringResource(R.string.prof_top))
    ChoiceChips(
        listOf<Pair<Int?, String>>(null to unset) + listOf(20, 40, 60, 80, 100).map { it to stringResource(R.string.scr_pct, it) },
        selected = p.topPct,
        onSelect = { save(p.copy(topPct = it)) },
        minWidth = 88.dp,
        enabled = shell,
    )
    StackGap()
    Desc(stringResource(R.string.prof_bottom_off))
    if (com.brumeh.pockethinge.apps.ProfileRules.dualScreen(pkg)) {
        Desc(stringResource(R.string.prof_dual))
    } else {
        // On asks Android for notifications first: "Both screens on" there is one of the ways back.
        val context = LocalContext.current
        val ask = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
        ) { save(p.copy(bottomOff = true)) }
        ChoiceChips(
            listOf(true to stringResource(R.string.prof_on), false to stringResource(R.string.fix_edge_off)),
            selected = p.bottomOff,
            onSelect = { on ->
                val granted = context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (on && !granted) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) else save(p.copy(bottomOff = on))
            },
            enabled = shell,
        )
        StackGap()
        Desc(stringResource(R.string.prof_bottom_ways))
    }
}
