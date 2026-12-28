@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.brumeh.pockethinge.ui

import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.CompositionLocalProvider
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import android.view.ViewTreeObserver
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.focusable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.Screen
import com.brumeh.pockethinge.shell.ShizukuSetupState
import com.brumeh.pockethinge.shell.ShizukuState
import com.brumeh.pockethinge.ui.theme.HeroTint
import com.brumeh.pockethinge.ui.theme.OkColor
import com.brumeh.pockethinge.ui.theme.WarnColor
import kotlinx.coroutines.delay

private enum class Step { WELCOME, ACCESS, EXTRAS, READY }

private const val KEY_STEP = "onboarding_step"

/**
 * First run, kept simple for people new to all this: which device it is, system access (Shizuku
 * one step at a time, each one detected on its own), then what works with the access found.
 */
@Composable
fun OnboardingScreen(vm: HomeViewModel, startAtAccess: Boolean, onFinish: (Screen) -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // On disk, not just in saved state: while the user is in Settings or Shizuku, low-memory
    // handhelds kill the app and it would start over.
    val prefs = remember { context.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    var step by rememberSaveable {
        mutableStateOf(if (startAtAccess) Step.ACCESS else Step.entries.getOrElse(prefs.getInt(KEY_STEP, 0)) { Step.WELCOME })
    }
    LaunchedEffect(step) { prefs.edit { putInt(KEY_STEP, step.ordinal) } }
    // Back from Settings, Shizuku or the installer.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshAccess() }

    // Each step starts at its title, not where the previous one was scrolled to.
    // Up and Down scroll the step when no control is that way, so a long translation can be read without touch.
    val dpad = rememberDpadScroll()
    val scroll = dpad.state
    // With a D-pad, Android would hand focus to the last button and scroll the page down to it:
    // start each step on the (invisible) step indicator at the top instead.
    // Welcome starts on Continue, which stays on screen at the bottom, so the first A goes on.
    val top = remember { FocusRequester() }
    val next = remember { FocusRequester() }
    val home = remember { FocusRequester() }
    // Extras starts on the first permission still missing, or Continue when none is.
    val extrasFirst = remember { FocusRequester() }
    // Access starts on its step's own button, which fits without scrolling; the dots only while access is read.
    val access = remember { FocusRequester() }
    val start = when (step) {
        Step.WELCOME -> next
        Step.READY -> home
        Step.EXTRAS -> if (vm.helperOn() && android.provider.Settings.canDrawOverlays(context)) next else extrasFirst
        Step.ACCESS -> access
    }
    val place = { if (runCatching { start.requestFocus() }.isFailure || !start.holdsFocus()) runCatching { top.requestFocus() } }
    val controls = remember { PageControls() }
    val ringRoom = with(LocalDensity.current) { FocusLook.REACH.dp.toPx() }
    val scope = rememberCoroutineScope()
    val inputMode = LocalInputModeManager.current
    val focusIn = remember { booleanArrayOf(false) }
    val dotsFocused = remember { booleanArrayOf(false) }
    LaunchedEffect(step) {
        // Access also moves on by itself when access appears: a press meant for the old step must not hit the new one.
        armClickGuard()
        // The top first, then the start: placed after, its own scroll into view brings it in with its ring when it sits
        // low (Extras' first missing permission); a scroll to the top after it threw that away.
        scroll.scrollTo(0)
        withFrameNanos { }
        if (inputMode.inputMode == InputMode.Keyboard) place()
    }
    // The app opens in touch mode, where a focus request is dropped: focus on the first D-pad press.
    val view = LocalView.current
    DisposableEffect(view, start) {
        // Not only without focus: Compose's own first focus lands on the invisible step dots. Asked again a
        // frame later and when the window gets focus: on Android 12 (Konkr Pocket Block) the first request
        // came before the window had focus and was dropped, so only the second key placed it.
        // Nothing focused yet, or only the step dots: a retry must not undo a key that already moved focus on.
        val unplaced = { !focusIn[0] || dotsFocused[0] }
        // The first key after a touch only shows the focus: the step's start if it is whole on screen, else the topmost
        // control that is, else the step back at its top and its start.
        val afterTouch = {
            val shown = controls.shown(ringRoom, ringRoom)
            if (shown == null || !placeQuietly(scope) { controls.focusOnScreen(shown, start) }) scope.launch { scroll.scrollTo(0); place() }
        }
        val ownLeave = booleanArrayOf(false)
        val show: () -> Unit = {
            // A and Start keep touch mode, where clickables refuse focus: leave it first.
            if (view.isInTouchMode) {
                ownLeave[0] = true
                try { view.requestFocusFromTouch() } finally { ownLeave[0] = false }
            }
            view.post { afterTouch() }
        }
        showFocusAfterTouch = show
        val listener = ViewTreeObserver.OnTouchModeChangeListener { touch ->
            if (touch) firstPress.touch(android.os.SystemClock.uptimeMillis())
            if (ownLeave[0]) return@OnTouchModeChangeListener
            if (!touch && firstPress.leftTouch(android.os.SystemClock.uptimeMillis())) {
                view.post { afterTouch() }
                return@OnTouchModeChangeListener
            }
            if (!touch) {
                place()
                view.post { if (unplaced()) place() }
            }
        }
        val windowFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused && !view.isInTouchMode) view.post { if (unplaced()) place() }
        }
        view.viewTreeObserver.addOnTouchModeChangeListener(listener)
        view.viewTreeObserver.addOnWindowFocusChangeListener(windowFocus)
        onDispose {
            if (showFocusAfterTouch === show) showFocusAfterTouch = null
            view.viewTreeObserver.removeOnTouchModeChangeListener(listener)
            view.viewTreeObserver.removeOnWindowFocusChangeListener(windowFocus)
        }
    }

    CompositionLocalProvider(LocalPageControls provides controls, LocalInPane provides true) {
    Scaffold(
        Modifier.onFocusChanged { focusIn[0] = it.hasFocus }.dpadScrollKeys(dpad).onGloballyPositioned { controls.pane = it },
        bottomBar = {
            if (step == Step.WELCOME || step == Step.EXTRAS) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), contentAlignment = Alignment.CenterEnd) {
                    Button(onClick = { step = if (step == Step.WELCOME) Step.ACCESS else Step.READY }, modifier = Modifier.control().startable(next).testTag("ob_continue")) {
                        Text(stringResource(R.string.ob_continue))
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 1100.dp).fillMaxWidth().dpadScrollPane(dpad).moreBelowFade(scroll).verticalScroll(scroll).padding(bottom = PaneEnd).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // Read out when it takes the focus, instead of an empty stop.
                val dots = stringResource(R.string.ob_step_of, step.ordinal + 1, Step.entries.size)
                Box(Modifier.focusRequester(top).onFocusChanged { dotsFocused[0] = it.isFocused }.textOnly().focusable().semantics { contentDescription = dots }) { StepDots(step.ordinal) }
                when (step) {
                    Step.WELCOME -> Welcome(s)
                    Step.ACCESS -> Access(s, vm, access, onDone = { step = Step.EXTRAS })
                    Step.EXTRAS -> {
                        Text(stringResource(R.string.ob_extras_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                        Muted(stringResource(R.string.ob_extras_lead))
                        Panel { ExtrasRows(vm, first = extrasFirst, after = next) }
                    }
                    Step.READY -> Ready(s, home, onFinish)
                }
            }
        }
    }
    }
}

@Composable
private fun StepDots(current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(Step.entries.size) { i ->
            Box(
                Modifier
                    .height(10.dp)
                    .width(if (i == current) 28.dp else 10.dp)
                    .background(
                        // outlineVariant: 3.5:1 on the background, the non-text minimum for what tells the step count.
                        if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun Welcome(s: HomeState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(if (s.isPocketDs) R.string.ob_found else R.string.ob_not_ds).uppercase(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            if (s.isPocketDs) stringResource(R.string.device_name) else s.model,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Medium,
        )
        Pill(
            stringResource(if (s.isPocketDs) R.string.ob_recognized else R.string.ob_not_ds_sub),
            if (s.isPocketDs) OkColor else WarnColor,
            if (s.isPocketDs) Icons.Default.CheckCircle else Icons.Default.Warning,
        )
    }
    Panel {
        Text(stringResource(R.string.ob_can_do), style = MaterialTheme.typography.titleMedium)
        Feature(true, stringResource(R.string.ob_feat_screens), stringResource(R.string.ob_feat_screens_sub))
        Feature(true, stringResource(R.string.ob_feat_panel), stringResource(R.string.ob_feat_panel_sub))
    }
}

@Composable
private fun Access(s: HomeState, vm: HomeViewModel, action: FocusRequester, onDone: () -> Unit) {
    val b = s.backends
    // Root (xsu or su) or a ready Shizuku: nothing to set up.
    LaunchedEffect(b.checked, b.hasShell) { if (b.checked && b.hasShell) onDone() }
    val context = LocalContext.current
    val setup by vm.shizukuSetup.collectAsStateWithLifecycle()
    // The Settings switches and Shizuku change outside the app: look again every second and a half.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1500)
            vm.refreshAccess()
            tick++
        }
    }
    val developer = remember(tick) { globalOn(context, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED) }
    val wireless = remember(tick) { globalOn(context, "adb_wifi_enabled") }

    val installed = b.shizuku != ShizukuState.NOT_INSTALLED
    val running = b.shizuku == ShizukuState.NO_PERMISSION || b.shizuku == ShizukuState.READY
    val done = listOf(installed, developer || running, wireless || running, running, b.shizuku == ShizukuState.READY)
    val current = done.indexOfFirst { !it }.takeIf { it >= 0 } ?: done.lastIndex

    Text(stringResource(R.string.ob_access_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
    Muted(stringResource(R.string.ob_access_sub))
    if (!b.checked) {
        CircularProgressIndicator()
        return
    }
    val titles = listOf(
        R.string.ob_s1_title, R.string.ob_s2_title, R.string.ob_s3_title, R.string.ob_s4_title, R.string.ob_s5_title,
    )
    BoxWithConstraints {
        val wide = maxWidth >= 720.dp
        val list: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                titles.forEachIndexed { i, t -> StepRow(i + 1, stringResource(t), done[i], i == current) }
            }
        }
        val detail: @Composable () -> Unit = {
            Panel {
                Text(
                    stringResource(R.string.ob_step_of, current + 1, titles.size).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(stringResource(titles[current]), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(
                        listOf(R.string.ob_s1_how, R.string.ob_s2_how, R.string.ob_s3_how, R.string.ob_s4_how, R.string.ob_s5_how)[current],
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (current == 0) InstallProgress(setup)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val busy = setup is ShizukuSetupState.Downloading || setup is ShizukuSetupState.Installing
                    Button(
                        onClick = {
                            when (current) {
                                0 -> if (!busy) vm.installShizuku()
                                1 -> open(context, Settings.ACTION_DEVICE_INFO_SETTINGS)
                                2 -> open(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                3 -> vm.openShizuku()
                                else -> vm.requestShizukuPermission()
                            }
                        },
                        // Not disabled while Shizuku installs, which would drop the focus it has: presses do nothing meanwhile.
                        enabled = true,
                        modifier = Modifier.control().startable(action).testTag("ob_access_action"),
                    ) {
                        Text(
                            stringResource(
                                listOf(R.string.ob_s1_do, R.string.ob_s2_do, R.string.ob_s3_do, R.string.ob_s4_do, R.string.ob_s5_do)[current],
                            ),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Muted(stringResource(R.string.ob_checking))
                    }
                }
            }
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.weight(0.8f)) { list() }
                Box(Modifier.weight(1.2f)) { detail() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                detail()
                list()
            }
        }
    }
    // AYANEO firmware with no app root: offer the root-Shizuku path, which unlocks every feature.
    if (s.isPocketDs && !s.backends.hasRoot) {
        Panel(tint = HeroTint) {
            Text(stringResource(R.string.ob_rootsz_title), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.ob_rootsz_sub))
            val saved = s.rootStarterPath
            if (saved == null) {
                Button(
                    onClick = vm::saveRootStarter,
                    enabled = s.backends.shizuku != ShizukuState.NOT_INSTALLED,
                    modifier = Modifier.control().testTag("ob_rootsz_save"),
                ) { Text(stringResource(R.string.ob_rootsz_save)) }
                if (s.backends.shizuku == ShizukuState.NOT_INSTALLED) Muted(stringResource(R.string.ob_rootsz_need_shizuku))
            } else {
                Text(stringResource(R.string.ob_rootsz_steps, saved), style = MaterialTheme.typography.bodyLarge)
                ButtonGroup {
                    OutlinedButton(onClick = vm::openShizuku, modifier = Modifier.control().weight(1f)) { Text(stringResource(R.string.shizuku_open)) }
                    Button(onClick = vm::requestShizukuPermission, modifier = Modifier.control().weight(1f)) { Text(stringResource(R.string.ob_s5_do)) }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Muted(stringResource(R.string.ob_root_hint))
        TextButton(onClick = onDone, modifier = Modifier.control().testTag("ob_skip")) { Text(stringResource(R.string.ob_skip)) }
    }
}

@Composable
private fun InstallProgress(setup: ShizukuSetupState) {
    when (setup) {
        is ShizukuSetupState.Downloading -> {
            val p = setup.progress
            if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        ShizukuSetupState.Installing -> Muted(stringResource(R.string.shizuku_installing))
        ShizukuSetupState.WaitingForUser -> Muted(stringResource(R.string.shizuku_waiting_user))
        is ShizukuSetupState.Failed -> Text(
            if (setup.offline) stringResource(R.string.ob_s1_offline) else stringResource(R.string.shizuku_failed, setup.reason),
            color = if (setup.offline) WarnColor else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
        else -> Unit
    }
}

@Composable
private fun StepRow(n: Int, title: String, done: Boolean, current: Boolean) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (current) HeroTint else Color.Transparent, shape)
            .border(2.dp, if (current) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier
                .size(30.dp)
                .background(
                    when {
                        done -> OkColor.copy(alpha = 0.18f)
                        current -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(Icons.Default.Check, null, tint = OkColor, modifier = Modifier.size(18.dp))
            else Text("$n", color = if (current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (current) FontWeight.Medium else FontWeight.Normal,
            color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Ready(s: HomeState, home: FocusRequester, onFinish: (Screen) -> Unit) {
    val b = s.backends
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(
            if (b.hasShell) Icons.Default.Check else Icons.Default.Warning,
            null,
            tint = if (b.hasShell) OkColor else WarnColor,
            modifier = Modifier
                .size(52.dp)
                .background((if (b.hasShell) OkColor else WarnColor).copy(alpha = 0.16f), CircleShape)
                .padding(12.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(if (b.hasShell) R.string.ob_ready_title else R.string.ob_limited_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Medium,
            )
            Muted(
                stringResource(
                    when {
                        b.hasRoot -> R.string.ob_ready_root
                        b.hasShell -> R.string.ob_ready_shizuku
                        else -> R.string.ob_limited_sub
                    },
                ),
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Muted(stringResource(R.string.ob_later))
        Button(onClick = { onFinish(Screen.HOME) }, modifier = Modifier.control().focusRequester(home).testTag("ob_home")) { Text(stringResource(R.string.ob_home)) }
    }
}

@Composable
private fun Feature(ok: Boolean, title: String, sub: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            if (ok) Icons.Default.Check else Icons.Default.Close,
            null,
            tint = if (ok) OkColor else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (ok) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
            Muted(sub)
        }
    }
}

@Composable
private fun Pill(text: String, color: Color, icon: ImageVector) {
    Row(
        Modifier.background(color.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Text(text, color = color, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun Panel(tint: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = tint),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
    }
}

@Composable
private fun Muted(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

private fun globalOn(context: Context, name: String) =
    runCatching { Settings.Global.getInt(context.contentResolver, name, 0) == 1 }.getOrDefault(false)

private fun open(context: Context, action: String) {
    runCatching { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

