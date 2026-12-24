@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.brumeh.pockethinge.ui

import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.padding
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import com.brumeh.pockethinge.Screen
import com.brumeh.pockethinge.ui.theme.OkColor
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

/**
 * Guides: one row per game, the game playing now pinned first, then games in emulators and Android
 * games, newest first. A opens the game's page: its saved guides, links, note, checklist and files.
 */
@Composable
fun GuidesScreen(vm: HomeViewModel) {
    var open by rememberSaveable { mutableStateOf(vm.takePage(Screen.GUIDES)) }
    // The row B came back from: focus returns to it, found by its game (the list can reorder meanwhile).
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val page = open
    if (page != null) {
        BackHandler { val b = vm.backTo; vm.backTo = null; if (b != null) vm.link(b.first, b.second, null) else { opened = page; open = null } }
        BackLabel(vm, if (vm.backTo != null) R.string.nav_apps else R.string.nav_guides)
        GamePage(vm, page)
        return
    }
    vm.backTo = null
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++; vm.refreshGame() }
    val apps by vm.games.collectAsStateWithLifecycle()
    val emu by vm.emuGames.collectAsStateWithLifecycle()
    val now by vm.currentGame.collectAsStateWithLifecycle()
    val edits by vm.companionEdits.collectAsStateWithLifecycle()
    val saved by vm.savedEdits.collectAsStateWithLifecycle()
    // In the order of when the section opened, so rows don't move under the cursor.
    val all = remember { Catalog.guides(emu, apps, now, vm.frontApp(), vm::isGame, vm::gameLabel) }
    Page(R.string.nav_guides, vm) {
        if (remember(tick) { !vm.helperOn() }) SectionCard(stringResource(R.string.helper_title)) { HelperRow(vm, onChanged = { tick++ }) }
        if (remember(tick) { !vm.canFindGames() }) SectionCard(stringResource(R.string.comp_find_title)) { SourceRows(vm) }
        if (all.isEmpty()) Desc(stringResource(R.string.games_empty))
        var group: Catalog.Group? = null
        all.forEachIndexed { i, g ->
            if (g.group != group) {
                group = g.group
                Label(stringResource(when (g.group) { Catalog.Group.PLAYING -> R.string.cat_playing; Catalog.Group.EMULATOR -> R.string.comp_emu_title; Catalog.Group.ANDROID -> R.string.cat_android }))
            }
            val where = if (g.group == Catalog.Group.ANDROID || g.key.startsWith(com.brumeh.pockethinge.companion.Companion.APP)) stringResource(R.string.cat_app) else stringResource(R.string.comp_in, vm.gameLabel(g.pkg))
            val things = remember(g.key, edits, saved) { Catalog.things(vm.gameNotes(g.key), vm.savedGuides(g.key).size) }
            ListRow(
                g.name,
                if (g.group == Catalog.Group.PLAYING) stringResource(R.string.cat_now, where) else "$where · ${ago(g.seen)}",
                dot = g.group == Catalog.Group.PLAYING,
                end = thingsText(things),
                start = backToRow(all.map { it.key }, opened, g.key, i),
            ) { open = g.key }
        }
    }
}

/** A game's page in Guides. Saved guides are read on the bottom screen; here they are listed and removed. */
@Composable
private fun GamePage(vm: HomeViewModel, key: String) {
    val emu by vm.emuGames.collectAsStateWithLifecycle()
    val now by vm.currentGame.collectAsStateWithLifecycle()
    val game = emu.firstOrNull { it.key == key }
    val pkg = game?.pkg ?: key.removePrefix(com.brumeh.pockethinge.companion.Companion.APP)
    val app = remember(pkg) { vm.gameLabel(pkg) }
    val name = game?.name ?: app
    Page(R.string.nav_guides, vm, name = name) {
        val where = if (game != null) stringResource(R.string.comp_in, app) else stringResource(R.string.cat_app)
        Desc(if (now?.key == key || (game == null && vm.frontApp() == pkg)) stringResource(R.string.cat_now, where) else where)
        OutlinedButton({ vm.link(Screen.APPS, pkg, Screen.GUIDES to key) }, Modifier.control().pageStart()) {
            Text(stringResource(R.string.cat_screen_settings, app))
        }
        SectionCard(stringResource(R.string.comp_open)) { CompanionBlock(vm, key, name, page = true) }
    }
}

/** Apps: one row per app seen on top, the one on top when Hinge opened first; A opens its screen settings. */
@Composable
fun AppsScreen(vm: HomeViewModel) {
    var open by rememberSaveable { mutableStateOf(vm.takePage(Screen.APPS)) }
    // The row B came back from: focus returns to it, found by its app (the list can reorder meanwhile).
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val page = open
    if (page != null) {
        BackHandler { val b = vm.backTo; vm.backTo = null; if (b != null) vm.link(b.first, b.second, null) else { opened = page; open = null } }
        BackLabel(vm, if (vm.backTo != null) R.string.nav_guides else R.string.nav_apps)
        AppPage(vm, page)
        return
    }
    vm.backTo = null
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++; vm.refreshGame() }
    val played by vm.games.collectAsStateWithLifecycle()
    // An app removed since keeps its settings for a return, but has no page to show.
    val apps = remember(played, tick) { played.filter { vm.installed(it.pkg) } }
    val now by vm.currentGame.collectAsStateWithLifecycle()
    val front = remember { vm.frontApp() }
    val frozen = remember { Catalog.apps(apps, front).map { it.pkg } }
    val list = GameRules.keepOrder(frozen, apps) { it.pkg }
    Page(R.string.nav_apps, vm) {
        if (remember(tick) { !vm.helperOn() }) SectionCard(stringResource(R.string.helper_title)) { HelperRow(vm, onChanged = { tick++ }) }
        if (list.isEmpty()) Desc(stringResource(R.string.games_empty))
        list.forEachIndexed { i, e ->
            val top = e.pkg == front
            if (i == 0 && top) Label(stringResource(R.string.cat_on_top))
            if ((i == 0 && !top) || (i == 1 && list[0].pkg == front)) Label(stringResource(R.string.cat_other_apps))
            val name = remember(e.pkg) { vm.gameLabel(e.pkg) }
            val set = remember(e.pkg, e.rule, tick) { Catalog.set(e.rule, vm.profile(e.pkg)) }
            ListRow(
                name,
                if (top) now?.takeIf { it.pkg == e.pkg }?.let { stringResource(R.string.cat_playing_game, it.name) } ?: stringResource(R.string.cat_on_top)
                else ago(e.lastSeen).replaceFirstChar { it.uppercase() },
                dot = top,
                end = setText(set, vm.profile(e.pkg).topPct),
                start = backToRow(list.map { it.pkg }, opened, e.pkg, i),
            ) { open = e.pkg }
        }
    }
}

/** An app's page: Open app, Opens on, While it's in front; an emulator also lists the games played in it. */
@Composable
private fun AppPage(vm: HomeViewModel, pkg: String) {
    val apps by vm.games.collectAsStateWithLifecycle()
    val emu by vm.emuGames.collectAsStateWithLifecycle()
    val e = apps.firstOrNull { it.pkg == pkg }
    val name = remember(pkg) { vm.gameLabel(pkg) }
    Page(R.string.nav_apps, vm, name = name) {
        SectionCard(stringResource(R.string.games_opens_on)) {
            // The option in use, "Not set" included, is where the page starts.
            val opens = remember { FocusRequester() }
            StartWhenFree(opens)
            ChoiceChips(
                listOf(
                    OpensOn.TOP to stringResource(R.string.opens_top),
                    OpensOn.BOTTOM to stringResource(R.string.opens_bottom),
                    null to stringResource(R.string.opens_unset),
                ),
                selected = e?.rule,
                onSelect = { vm.setOpensOn(pkg, it) },
                start = opens,
            )
            StackGap()
            if (Placement.reopensOnMove(pkg)) Desc(stringResource(R.string.games_reopen_note))
            val confirm = rememberConfirm()
            if (confirm.open) {
                ConfirmBlock(
                    confirm,
                    ask = stringResource(R.string.close_ask, name),
                    detail = stringResource(R.string.close_detail, name),
                    action = stringResource(R.string.swap_reopen_do),
                    onConfirm = { vm.openGame(pkg) },
                    keep = stringResource(R.string.keep),
                )
            } else {
                OutlinedButton(
                    onClick = { vm.checkOpen(pkg) { ends -> if (ends) confirm.ask() else vm.openGame(pkg) } },
                    modifier = Modifier.control().focusRequester(confirm.origin),
                ) { Text(stringResource(R.string.games_open)) }
                androidx.compose.runtime.LaunchedEffect(Unit) { if (confirm.refocus) { confirm.refocus = false; confirm.origin.focusAfterSwap() } }
            }
            ProfileRows(vm, pkg)
        }
        SectionCard(stringResource(R.string.keeps_bottom_title)) {
            SwitchRow(checked = e?.keepsBottom ?: false, onCheckedChange = { vm.setKeepsBottom(pkg, it) }) {
                Text(stringResource(R.string.keeps_bottom_switch), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.keeps_bottom_desc), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        val played = emu.filter { it.pkg == pkg }.sortedByDescending { it.lastSeen }
        if (played.isNotEmpty()) {
            Label(stringResource(R.string.cat_played_in))
            played.forEach { g -> ListRow(g.name, ago(g.lastSeen).replaceFirstChar { it.uppercase() }) { vm.link(Screen.GUIDES, g.key, Screen.APPS to pkg) } }
        } else if (emu.none { it.pkg == pkg }) {
            // An Android game: its guides and notes are in Guides.
            ListRow(stringResource(R.string.comp_open), stringResource(R.string.nav_guides)) {
                vm.link(Screen.GUIDES, com.brumeh.pockethinge.companion.Companion.APP + pkg, Screen.APPS to pkg)
            }
        }
    }
}

/** A 64 dp row: title, a second line (with the green dot for "now"), what it holds on the right, and ›. */
@Composable
private fun ListRow(title: String, sub: String, dot: Boolean = false, end: String? = null, start: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().let { if (start) it.pageStart() else it }.rowFocus().heightIn(min = 64.dp)
            .clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dot) Box(Modifier.padding(end = 6.dp).size(8.dp).clip(CircleShape).background(OkColor))
                Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (end != null) Text(end, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** While a page shows, the hint bar names where B goes: [to], the list or the page a link came from. */
@Composable
private fun BackLabel(vm: HomeViewModel, to: Int) {
    val label = stringResource(to)
    androidx.compose.runtime.DisposableEffect(label) {
        vm.backLabel.value = label
        onDispose { if (vm.backLabel.value == label) vm.backLabel.value = null }
    }
}

/** This control is where the page's focus starts (the activity sends it there). */
@Composable
private fun Modifier.pageStart(): Modifier {
    val r = remember { FocusRequester() }
    val start = LocalPageStart.current
    androidx.compose.runtime.DisposableEffect(r) {
        start.value = r
        onDispose { if (start.value === r) start.value = null }
    }
    return startable(r)
}

/** Whether the row [key] at [index] is the list's start: the row B came back from ([opened]), else the first one. */
internal fun backToRow(keys: List<String>, opened: String?, key: String, index: Int): Boolean =
    if (opened != null && opened in keys) key == opened else index == 0

/** "today", "yesterday", "3 days ago", in Hinge's language (Android's relative dates follow the system's). */
@Composable
private fun ago(at: Long): String = when (val d = Catalog.daysAgo(at, System.currentTimeMillis(), java.time.ZoneId.systemDefault())) {
    0L -> stringResource(R.string.cat_today)
    1L -> stringResource(R.string.cat_yesterday)
    else -> pluralStringResource(R.plurals.cat_days_ago, d.toInt(), d.toInt())
}

@Composable
private fun thingsText(t: Catalog.Things): String {
    if (t.none) return stringResource(R.string.cat_nothing_yet)
    return listOfNotNull(
        t.guides.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.cat_guides, it, it) },
        stringResource(R.string.cat_note).takeIf { t.note },
        t.checks.takeIf { it > 0 }?.let { stringResource(R.string.guide_done_count, t.done, it) },
        t.files.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.cat_files, it, it) },
    ).joinToString(" · ")
}

@Composable
private fun setText(set: List<Catalog.Set>, topPct: Int?): String {
    if (set.isEmpty()) return stringResource(R.string.cat_nothing_set)
    return set.map {
        when (it) {
            Catalog.Set.OPENS_TOP -> stringResource(R.string.cat_opens_top)
            Catalog.Set.OPENS_BOTTOM -> stringResource(R.string.cat_opens_bottom)
            Catalog.Set.CONTROLLER_TOP -> stringResource(R.string.cat_ctl_top)
            Catalog.Set.CONTROLLER_FOLLOW -> stringResource(R.string.cat_ctl_follow)
            Catalog.Set.TOP_BRIGHTNESS -> stringResource(R.string.cat_top_pct, topPct ?: 0)
            Catalog.Set.BOTTOM_OFF -> stringResource(R.string.cat_bottom_off)
        }
    }.joinToString(" · ").replaceFirstChar { it.uppercase() }
}

/**
 * The extra permissions, each with what it unlocks: the Hinge helper (after the prominent disclosure)
 * and showing over other apps. In onboarding's Extras step and in Settings. [first] goes on the first
 * missing one's button, for the step's first focus.
 */
@Composable
fun ExtrasRows(vm: HomeViewModel, first: FocusRequester? = null, after: FocusRequester? = null) {
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    // Put everything back can turn the helper off while this shows: Safety's state changes with it.
    val safety by vm.safety.collectAsStateWithLifecycle()
    val helperOn = remember(tick, safety) { vm.helperOn() }
    val context = LocalContext.current
    // A permission button goes once granted: focus to the next one still there, else to [after] (else the page's start).
    val overlay = remember { FocusRequester() }
    val pageStart = LocalPageStart.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val next: (FocusRequester?) -> Unit = { r ->
        scope.launch {
            androidx.compose.runtime.withFrameNanos { }
            (r ?: after ?: pageStart.value)?.focusAfterSwap()
        }
    }
    Label(stringResource(R.string.helper_title))
    HelperRow(vm, onChanged = { tick++ }, focus = first?.takeIf { !helperOn }, on = helperOn, onOn = { next(overlay.takeIf { !Settings.canDrawOverlays(context) }) })
    StackGap()
    Label(stringResource(R.string.overlay_title))
    OverlayRow(vm, own = overlay, focus = first?.takeIf { helperOn }, onGone = { next(null) })
}

/** The helper's state, or Turn on… → the disclosure in place → Agree and turn on / Not now. */
@Composable
private fun HelperRow(vm: HomeViewModel, onChanged: () -> Unit, focus: FocusRequester? = null, on: Boolean = vm.helperOn(), onOn: () -> Unit = ::refocusPage) {
    var asking by remember { mutableStateOf(false) }
    val own = remember { FocusRequester() }
    // The notice closed and the helper is still off: focus back to Turn on, which opened it.
    val back = remember { booleanArrayOf(false) }
    Desc(stringResource(R.string.helper_unlocks))
    when {
        on -> StatusLine(true, stringResource(R.string.helper_on_line))
        // Turned on: this button is gone, [onOn] says where focus goes.
        asking -> HelperDisclosure(vm) { asking = false; onChanged(); if (vm.helperOn()) onOn() else back[0] = true }
        else -> {
            OutlinedButton(
                onClick = { asking = true },
                modifier = Modifier.control().focusRequester(own).let { m -> focus?.let { m.focusRequester(it) } ?: m },
            ) { Text(stringResource(R.string.helper_turn_on)) }
            androidx.compose.runtime.LaunchedEffect(Unit) { if (back[0]) { back[0] = false; androidx.compose.runtime.withFrameNanos { }; own.focusAfterSwap() } }
        }
    }
}

/**
 * Google's prominent disclosure, in place: what the helper reads and what it doesn't, then Agree and
 * turn on (Android's own screen when Hinge can't do it) / Not now. [onDone] runs after either.
 * [takeFocus]: Not now takes focus, for the pad, so a quick second A never agrees unread; not after a
 * tap, where the page's first focus would scroll it back to its top.
 */
@Composable
internal fun HelperDisclosure(vm: HomeViewModel, takeFocus: Boolean = true, onDone: () -> Unit) {
    val context = LocalContext.current
    val notNow = remember { FocusRequester() }
    // Its buttons go away and the focus moves, back to the panel switch or (Android) to the page's first control:
    // a quick second A must not press it.
    val done = { if (takeFocus) armClickGuard(); onDone() }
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
                        done()
                    }
                },
                modifier = Modifier.control().weight(1f),
            ) { Text(stringResource(R.string.helper_agree)) }
            OutlinedButton(onClick = done, modifier = Modifier.control().weight(1f).focusRequester(notNow)) { Text(stringResource(R.string.helper_not_now)) }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (takeFocus) { runCatching { notNow.requestFocus() }; armClickGuard() }
        androidx.compose.runtime.withFrameNanos { }
        block.bringIntoView()
    }
}

@Composable
private fun OverlayRow(vm: HomeViewModel, own: FocusRequester, focus: FocusRequester? = null, onGone: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val allowed = remember(tick) { Settings.canDrawOverlays(context) }
    // Allowed while its button had the focus: the button goes, [onGone] says where focus goes.
    val had = remember { booleanArrayOf(false) }
    androidx.compose.runtime.LaunchedEffect(allowed) { if (allowed && had[0]) { had[0] = false; onGone() } }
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
            modifier = Modifier.control().focusRequester(own).onFocusChanged { had[0] = it.isFocused }.let { m -> focus?.let { m.focusRequester(it) } ?: m },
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
    // Under Open app (or its confirm's buttons). Without access the block is disabled options and their reason: one
    // text stop, when it would be passed unseen.
    StackGap()
    val run = rememberTextRun()
    androidx.compose.foundation.layout.Column(
        if (shell) Modifier else Modifier.textStop(run),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) { ProfileBlock(vm, pkg, p, ::save, shell, unset) }
}

@Composable
private fun ProfileBlock(vm: HomeViewModel, pkg: String, p: com.brumeh.pockethinge.apps.Profile, save: (com.brumeh.pockethinge.apps.Profile) -> Unit, shell: Boolean, unset: String) {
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
