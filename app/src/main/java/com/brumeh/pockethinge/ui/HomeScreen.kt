@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.brumeh.pockethinge.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.BuildConfig
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.shell.ShizukuSetupState
import com.brumeh.pockethinge.shell.ShizukuState
import com.brumeh.pockethinge.ui.theme.HeroTint
import com.brumeh.pockethinge.ui.theme.OkColor
import com.brumeh.pockethinge.ui.theme.WarnColor
import com.brumeh.pockethinge.update.UpdateState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Home: the device and its access first; each feature adds its card here as it lands. */
@Composable
fun HomeScreen(vm: HomeViewModel, onSetup: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    Page(R.string.nav_home, vm) {
        CrashCard(vm)
        GyroNotice(vm)
        LockedCard(vm)
        // Without access most cards below are disabled: this card comes first and its button is where focus starts.
        if (state.backends.checked && !state.backends.hasShell) {
            SectionCard(stringResource(R.string.section_access)) {
                Muted(stringResource(if (state.backends.shizuku == com.brumeh.pockethinge.shell.ShizukuState.NO_PERMISSION) R.string.access_grant else R.string.access_none))
                val guide = remember { androidx.compose.ui.focus.FocusRequester() }
                StartWhenFree(guide)
                Button(modifier = Modifier.control().startable(guide), onClick = onSetup) { Text(stringResource(R.string.access_guide)) }
            }
        }
        BothScreensCard(vm)
        DeviceHero(state)
        ControllerCard(vm, note = false)
        NutsCard(vm)
        PanelSwitchCard(vm)
        UpdateCard(update, onInstall = vm::installUpdate)
    }
}

/** Settings: access (the same steps as onboarding), updates and about. */
@Composable
fun SettingsScreen(vm: HomeViewModel, onSetup: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val setup by vm.shizukuSetup.collectAsStateWithLifecycle()
    Page(R.string.nav_settings, vm) {
        BackendsCard(state, onGrantShizuku = vm::requestShizukuPermission, onGuide = onSetup) { ShizukuSetup(state, setup, vm) }
        SafetyCard(vm)
        SectionCard(stringResource(R.string.extras_title)) { ExtrasRows(vm) }
        AutomationCard(vm)
        UpdateCard(update, onInstall = vm::installUpdate)
        SectionCard(stringResource(R.string.section_updates)) {
            Muted(stringResource(R.string.update_current, BuildConfig.VERSION_NAME))
            OutlinedButton(modifier = Modifier.control(), onClick = { vm.refresh(force = true) }) { Text(stringResource(R.string.update_check)) }
        }
        AboutCard()
    }
}

/** A page: top bar with refresh, then its cards in one scrolling column. [name] replaces [title]'s text; [under] stays under it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Page(title: Int, vm: HomeViewModel, name: String? = null, under: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Back from the system installer, Shizuku or Settings: re-read what is available.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    val scroll = rememberDpadScroll()
    // The first focus arriving on the DS scrolled the page part way (the title card cut off): a page
    // starts at its top when its first control fits there with the focus margin; later moves scroll as usual.
    val scope = rememberCoroutineScope()
    val entered = remember { booleanArrayOf(false) }
    val margin = with(LocalDensity.current) { FOCUS_MARGIN.toPx() }
    suspend fun startAtTop() {
        withFrameNanos { }
        val pane = scroll.pane?.takeIf { p -> p.isAttached } ?: return
        val r = scroll.focused?.takeIf { f -> f.isAttached }?.let { f -> pane.localBoundingBoxOf(f, clipBounds = false) }
        if (r == null || fitsAtTop(r.bottom + scroll.state.value, pane.size.height.toFloat(), margin)) scroll.state.animateScrollTo(0)
    }
    // A card that reads its data late (Home's screens) names a new page start, and the activity moves
    // focus there: start at the top again once it has.
    val pageStart = LocalPageStart.current.value
    val controls = LocalPageControls.current
    androidx.compose.runtime.DisposableEffect(controls, scroll) {
        controls?.scroll = scroll.state
        onDispose { if (controls?.scroll === scroll.state) controls.scroll = null }
    }
    // Only for an arrival (ArrivalTop): a page opened by touch gets its first focus from the first key after a touch,
    // which must not scroll, and neither may a start named after it.
    LaunchedEffect(pageStart) {
        if (pageStart != null && entered[0]) {
            delay(300)
            if (controls?.top?.take() != false) startAtTop()
        }
    }
    Scaffold(
        modifier = Modifier.dpadScrollKeys(scroll).onFocusChanged {
            if (it.hasFocus && !entered[0]) {
                entered[0] = true
                if (controls?.top?.take() != false) scope.launch { startAtTop() }
            }
        },
        topBar = {
            Column {
                TopAppBar(
                    expandedHeight = topBarHeight(),
                    title = { Text(name ?: stringResource(title), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    actions = {
                        if (state.loading) CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                        IconButton(onClick = { vm.refresh(force = true) }, modifier = Modifier.focusRing(inset = true)) {
                            Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh))
                        }
                    },
                )
                if (under != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 900.dp).fillMaxWidth().padding(horizontal = 16.dp)) { under() }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).onGloballyPositioned { controls?.pane = it }, contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 900.dp)
                    .fillMaxWidth()
                    .dpadScrollPane(scroll).moreBelowFade(scroll.state)
                    // With no control that can take focus the pane is the stop, with no ring: the first key scrolls it or opens the rail.
                    .then(if (controls != null) Modifier.focusRequester(controls.paneFocus).focusProperties { canFocus = controls.paneStop.value }.focusTarget() else Modifier)
                    .verticalScroll(scroll.state, enabled = !roundHold.value).padding(bottom = PaneEnd)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { androidx.compose.runtime.CompositionLocalProvider(LocalInPane provides true) { content() } }
        }
    }
}

/** A newer Pocket Hinge on GitHub: one tap downloads it and installs it in place. */
@Composable
private fun UpdateCard(update: UpdateState, onInstall: () -> Unit) {
    val release = when (update) {
        UpdateState.None -> return
        is UpdateState.Available -> update.release
        is UpdateState.Downloading -> update.release
        is UpdateState.Installing -> update.release
        is UpdateState.Failed -> update.release
    }
    val context = LocalContext.current
    SectionCard(stringResource(R.string.update_title, release.version)) {
        when (update) {
            is UpdateState.Downloading -> {
                val p = update.progress
                if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Muted(stringResource(R.string.update_downloading))
            }
            is UpdateState.Installing -> Muted(stringResource(R.string.update_installing))
            is UpdateState.Failed -> Text(
                when {
                    update.offline -> stringResource(R.string.ob_s1_offline)
                    update.rejected -> stringResource(R.string.update_rejected)
                    else -> stringResource(R.string.update_failed, update.reason)
                },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            else -> Muted(stringResource(R.string.update_desc, BuildConfig.VERSION_NAME))
        }
        val busy = update is UpdateState.Downloading || update is UpdateState.Installing
        ButtonGroup {
            // Not disabled while it downloads, which would drop the focus it has: presses do nothing meanwhile.
            Button(modifier = Modifier.control().weight(1f), onClick = { if (!busy) onInstall() }) { Text(stringResource(R.string.update_install)) }
            OutlinedButton(modifier = Modifier.control().weight(1f), onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.page))) }
            }) { Text(stringResource(R.string.update_notes)) }
        }
    }
}

/**
 * The top screen is 480 dp tall, where a 64 dp bar takes a seventh of it and the side rail already
 * names the page: 48 dp there, still room for 48 dp icon buttons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun topBarHeight() =
    if (LocalConfiguration.current.screenHeightDp < 520) 48.dp else TopAppBarDefaults.TopAppBarExpandedHeight

/** The card every screen groups its content in. */
@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        // The band: the title comes into view with the card's first control.
        Column(Modifier.focusBand().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

/** The device and which access works, in one row. */
@Composable
private fun DeviceHero(state: HomeState) {
    val b = state.backends
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    ) {
        Column(
            Modifier
                .background(Brush.horizontalGradient(listOf(HeroTint, MaterialTheme.colorScheme.surfaceContainer)))
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(if (state.isPocketDs) stringResource(R.string.device_name) else state.model, style = MaterialTheme.typography.headlineSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!state.isPocketDs) Chip(stringResource(R.string.device_not_ds), WarnColor, Icons.Default.Warning)
                if (b.checked) {
                    Chip(
                        stringResource(
                            when {
                                b.hasRoot -> R.string.hero_access_root
                                b.hasShell -> R.string.hero_access_shizuku
                                else -> R.string.hero_access_none
                            },
                        ),
                        if (b.hasShell) MaterialTheme.colorScheme.onSurfaceVariant else WarnColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, color: Color, icon: ImageVector? = null) {
    Row(
        Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, null, tint = color, modifier = Modifier.size(16.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
private fun BackendsCard(
    state: HomeState,
    onGrantShizuku: () -> Unit,
    onGuide: () -> Unit,
    setup: @Composable () -> Unit,
) {
    val b = state.backends
    // With root it has no button: its text is a stop when the page would pass it unseen.
    val run = rememberTextRun()
    SectionCard(stringResource(R.string.section_access), if (b.hasRoot) Modifier.textStop(run) else Modifier) {
        if (!b.checked) {
            Text(stringResource(R.string.checking), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        val available = stringResource(R.string.available)
        val unavailable = stringResource(R.string.unavailable)
        StatusLine(b.xsu, stringResource(R.string.xsu_status, if (b.xsu) available else unavailable))
        if (!b.xsu) StatusLine(b.root, stringResource(R.string.root_status, if (b.root) available else unavailable))
        // With root (xsu/su) the app never uses Shizuku: its state only shows when it is in use.
        if (!b.hasRoot || b.shizuku == ShizukuState.READY) {
            StatusLine(
                when (b.shizuku) {
                    ShizukuState.READY -> true
                    ShizukuState.NOT_INSTALLED -> false
                    else -> null
                },
                stringResource(R.string.shizuku_status, stringResource(b.shizuku.labelRes)),
            )
        }
        // State first, then what to do about it.
        val summary = when {
            b.hasRoot -> R.string.access_full
            b.hasShell -> R.string.access_shell
            // Shizuku runs and only Hinge's permission is missing: say that, not "install".
            b.shizuku == com.brumeh.pockethinge.shell.ShizukuState.NO_PERMISSION -> R.string.access_grant
            else -> R.string.access_none
        }
        Text(stringResource(summary), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (b.hasRoot) return@SectionCard
        // Without access the page starts on Grant when it shows, else on the step-by-step guide.
        val grant = remember { androidx.compose.ui.focus.FocusRequester() }
        val guide = remember { androidx.compose.ui.focus.FocusRequester() }
        val first = accessStart(b.hasRoot, b.hasShell, b.shizuku == ShizukuState.NO_PERMISSION)
        if (b.shizuku == ShizukuState.NO_PERMISSION) {
            if (first == AccessStart.GRANT) StartWhenFree(grant)
            Button(modifier = Modifier.control().startable(grant), onClick = onGrantShizuku) { Text(stringResource(R.string.grant_shizuku)) }
        }
        setup()
        if (!b.hasShell) {
            if (first == AccessStart.GUIDE) StartWhenFree(guide)
            Button(modifier = Modifier.control().startable(guide), onClick = onGuide) { Text(stringResource(R.string.access_guide)) }
        }
    }
}

/** Install and start Shizuku from the app; only shown without root, the one case that needs it. */
@Composable
private fun ShizukuSetup(state: HomeState, setup: ShizukuSetupState, vm: HomeViewModel) {
    val b = state.backends
    if (!b.checked) return
    val clipboard = LocalClipboardManager.current
    val busy = setup is ShizukuSetupState.Downloading || setup is ShizukuSetupState.Installing
    when (setup) {
        is ShizukuSetupState.Downloading -> {
            val p = setup.progress
            if (p != null) {
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                Muted(stringResource(R.string.shizuku_downloading, (p * 100).toInt()))
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Muted(stringResource(R.string.shizuku_downloading_indeterminate))
            }
        }
        ShizukuSetupState.Installing -> Muted(stringResource(R.string.shizuku_installing))
        ShizukuSetupState.WaitingForUser ->
            if (b.shizuku == ShizukuState.NOT_INSTALLED) Muted(stringResource(R.string.shizuku_waiting_user))
        is ShizukuSetupState.Failed -> Text(
            if (setup.offline) stringResource(R.string.ob_s1_offline) else stringResource(R.string.shizuku_failed, setup.reason),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
        ShizukuSetupState.Idle -> Unit
    }
    when (b.shizuku) {
        ShizukuState.NOT_INSTALLED -> {
            Muted(stringResource(R.string.shizuku_install_desc))
            Button(modifier = Modifier.control(), onClick = vm::installShizuku, enabled = !busy) { Text(stringResource(R.string.shizuku_install)) }
        }
        ShizukuState.NOT_RUNNING -> {
            Muted(stringResource(R.string.shizuku_start_hint))
            vm.shizukuAdbCommand?.let { cmd ->
                Text(cmd, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            ButtonGroup {
                Button(modifier = Modifier.control().weight(1f), onClick = vm::openShizuku) { Text(stringResource(R.string.shizuku_open)) }
                vm.shizukuAdbCommand?.let { cmd ->
                    OutlinedButton(modifier = Modifier.control().weight(1f), onClick = { clipboard.setText(AnnotatedString(cmd)) }) {
                        Text(stringResource(R.string.shizuku_copy_cmd))
                    }
                }
            }
            Muted(stringResource(R.string.shizuku_reboot_hint))
        }
        else -> Unit
    }
}

@Composable
private fun Muted(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

@Composable
fun StatusLine(ok: Boolean?, text: String, small: Boolean = false) {
    val (icon, tint) = when (ok) {
        true -> Icons.Default.CheckCircle to OkColor
        false -> Icons.Default.Cancel to MaterialTheme.colorScheme.error
        null -> Icons.Default.Warning to WarnColor
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(if (small) 16.dp else 18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = if (small) MaterialTheme.typography.bodySmall else LocalTextStyle.current)
    }
}

@Composable
private fun AboutCard() {
    val context = LocalContext.current
    val repo = stringResource(R.string.repo_url)
    SectionCard(stringResource(R.string.section_about)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)),
            )
            Column {
                Text(
                    stringResource(R.string.about_name_version, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(stringResource(R.string.about_joke), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(stringResource(R.string.about_slogan), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(R.string.about_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(modifier = Modifier.control(), onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repo))) }
        }) { Text(stringResource(R.string.about_source)) }
        Text(stringResource(R.string.about_family), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        ButtonGroup {
            for ((name, url) in listOf(R.string.app_nuts to R.string.repo_nuts, R.string.app_bolts to R.string.repo_bolts)) {
                val link = stringResource(url)
                OutlinedButton(modifier = Modifier.control().weight(1f), onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                }) { Text(stringResource(name)) }
            }
        }
        // For a report about the screens: versions, access, the panels and the last screen command (nothing personal).
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val github = androidx.compose.runtime.remember { com.brumeh.pockethinge.Diagnostics.canOpenIssue(context) }
        var pasteNote by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        if (github) {
            Button(modifier = Modifier.control(), onClick = {
                scope.launch {
                    pasteNote = runCatching {
                        !com.brumeh.pockethinge.Diagnostics.openIssue(context.applicationContext as com.brumeh.pockethinge.PocketHingeApp)
                    }.getOrDefault(false)
                }
            }) { Text(stringResource(R.string.about_github)) }
            Text(
                stringResource(if (pasteNote) R.string.about_github_clipboard else R.string.about_github_public),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val copied = stringResource(R.string.about_diag_done)
        OutlinedButton(modifier = Modifier.control(), onClick = {
            scope.launch {
                com.brumeh.pockethinge.Diagnostics.copy(context.applicationContext as com.brumeh.pockethinge.PocketHingeApp)
                android.widget.Toast.makeText(context, copied, android.widget.Toast.LENGTH_LONG).show()
            }
        }) { Text(stringResource(R.string.about_diag)) }
    }
}

/** While the bottom touch is locked: the way back, first on Home and the page's first focus. */
@Composable
private fun LockedCard(vm: HomeViewModel) {
    val locked by vm.touchLocked.collectAsStateWithLifecycle()
    if (locked == com.brumeh.pockethinge.touch.LockRoute.NONE) return
    val unlock = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val pageStart = LocalPageStart.current
    androidx.compose.runtime.DisposableEffect(unlock) {
        pageStart.value = unlock
        onDispose { if (pageStart.value === unlock) pageStart.value = null }
    }
    // Unlock takes the card away with its button: focus goes to the page's start as it is then.
    val inCard = androidx.compose.runtime.remember { booleanArrayOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (inCard[0]) refocusPage() } }
    SectionCard(stringResource(R.string.lock_on), Modifier.onFocusChanged { inCard[0] = it.hasFocus }) {
        Button(onClick = vm::unlockTouch, modifier = Modifier.control().startable(unlock)) { Text(stringResource(R.string.lock_unlock)) }
    }
}

/** The bottom panel's switch: it needs the shell (to see what each screen holds) and Display over other apps. */
@Composable
fun PanelSwitchCard(vm: HomeViewModel, start: Boolean = false) {
    val s by vm.state.collectAsStateWithLifecycle()
    val on by vm.panelOn.collectAsStateWithLifecycle()
    val shell = s.backends.hasShell
    // The helper's state is read, not observed: read again on resume and after the disclosure.
    var tick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var asking by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    // Turned on in Android's settings meanwhile: nothing left to ask.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { tick++; if (vm.helperOn()) asking = false }
    // The switch had the pad's focus when it was turned on: then Agree takes it.
    var padFocus by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var switchFocused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val switchFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    SectionCard(stringResource(R.string.panel_title)) {
        if (s.backends.checked && !shell) WarnLine(stringResource(R.string.need_shell))
        if (start) StartWhenFree(switchFocus)
        Box(Modifier.startable(switchFocus).onFocusChanged { switchFocused = it.hasFocus }) {
            SwitchRow(checked = on && shell, onCheckedChange = {
                if (shell) {
                    vm.setPanel(it)
                    asking = com.brumeh.pockethinge.panel.PanelLogic.askHelper(it, vm.helperOn())
                    padFocus = switchFocused
                    // The notice can open below: from this A on, not from when its Not now takes the focus.
                    if (switchFocused) com.brumeh.pockethinge.ui.armClickGuard()
                    tick++
                }
            }) {
                Text(stringResource(R.string.panel_switch), style = MaterialTheme.typography.bodyLarge)
                Muted(stringResource(R.string.panel_switch_desc))
            }
        }
        val running = androidx.compose.runtime.remember(tick) { vm.helperRunning() }
        if (asking && on) {
            HelperDisclosure(vm, takeFocus = padFocus) {
                asking = false
                // Its buttons go away: the pad's focus goes back to the switch, not to the card above.
                if (padFocus) runCatching { switchFocus.requestFocus() }
                // The service binds a moment after it is turned on.
                scope.launch { kotlinx.coroutines.delay(1500); tick++ }
            }
        } else if (on && shell && !running) {
            // AYANEO's launcher pages draw over app overlays when they come to the front; the helper's overlay stays on top.
            Muted(stringResource(R.string.panel_needs_helper))
        }
    }
}
